import { expect } from "chai";
import * as admin from "firebase-admin";

const PROJECT_ID = "rentsphere-9a9a2";
process.env.GCLOUD_PROJECT = PROJECT_ID;
process.env.FIRESTORE_EMULATOR_HOST = process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8080";
process.env.FIREBASE_AUTH_EMULATOR_HOST = process.env.FIREBASE_AUTH_EMULATOR_HOST || "127.0.0.1:9099";

if (admin.apps.length === 0) {
  admin.initializeApp({ projectId: PROJECT_ID });
}

const db = admin.firestore();
const auth = admin.auth();
const FUNCTIONS_BASE = `http://127.0.0.1:5001/${PROJECT_ID}/us-central1`;
const AUTH_EMULATOR_BASE = `http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1`;

async function getIdTokenForUid(uid: string, email: string, claims?: Record<string, any>): Promise<string> {
  try {
    await auth.deleteUser(uid);
  } catch {
    // ignore
  }
  await auth.createUser({ uid, email, password: "TestPassword123!" });
  if (claims) {
    await auth.setCustomUserClaims(uid, claims);
  }
  const customToken = await auth.createCustomToken(uid, claims);
  const resp = await fetch(`${AUTH_EMULATOR_BASE}/accounts:signInWithCustomToken?key=fake-api-key`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ token: customToken, returnSecureToken: true }),
  });
  const json = (await resp.json()) as { idToken?: string };
  if (!json.idToken) {
    throw new Error(`Failed to obtain emulator idToken: ${JSON.stringify(json)}`);
  }
  return json.idToken;
}

async function callCallable(fnName: string, data: Record<string, any>, idToken?: string): Promise<{ status: number; body: any }> {
  const headers: Record<string, string> = { "Content-Type": "application/json" };
  if (idToken) {
    headers["Authorization"] = `Bearer ${idToken}`;
  }
  const resp = await fetch(`${FUNCTIONS_BASE}/${fnName}`, {
    method: "POST",
    headers,
    body: JSON.stringify({ data }),
  });
  const body = await resp.json();
  return { status: resp.status, body };
}

describe("Phase 6 — Rental Listing, Moderation & Inventory Engine Suite", () => {
  const ownerVerifiedUid = "p6_owner_verified";
  const ownerUnverifiedUid = "p6_owner_unverified";
  const borrowerOnlyUid = "p6_borrower_only";
  const adminUid = "p6_mod_admin";

  let ownerVerifiedToken = "";
  let ownerUnverifiedToken = "";
  let borrowerToken = "";
  let adminToken = "";
  let createdItemId = "";

  before(async () => {
    ownerVerifiedToken = await getIdTokenForUid(ownerVerifiedUid, "p6owner1@test.com");
    ownerUnverifiedToken = await getIdTokenForUid(ownerUnverifiedUid, "p6owner2@test.com");
    borrowerToken = await getIdTokenForUid(borrowerOnlyUid, "p6borrower@test.com");
    adminToken = await getIdTokenForUid(adminUid, "p6admin@test.com", { admin: true, role: "platform_admin" });

    await db.collection("users").doc(ownerVerifiedUid).set({
      uid: ownerVerifiedUid,
      fullName: "Verified Owner",
      email: "p6owner1@test.com",
      role: "RENTER",
      activeRole: "RENTER",
      renterEnabled: true,
      kycVerified: true,
      kycStatus: "VERIFIED",
      status: "ACTIVE",
      isBanned: false,
      city: "Pune",
      state: "Maharashtra",
      pinCode: "411001",
    });

    await db.collection("users").doc(ownerUnverifiedUid).set({
      uid: ownerUnverifiedUid,
      fullName: "Unverified Owner",
      email: "p6owner2@test.com",
      role: "RENTER",
      activeRole: "RENTER",
      renterEnabled: true,
      kycVerified: false,
      kycStatus: "PENDING",
      status: "ACTIVE",
      isBanned: false,
    });

    await db.collection("users").doc(borrowerOnlyUid).set({
      uid: borrowerOnlyUid,
      fullName: "Borrower Only",
      email: "p6borrower@test.com",
      role: "TAKER",
      activeRole: "TAKER",
      borrowerEnabled: true,
      renterEnabled: false,
      kycVerified: true,
      kycStatus: "VERIFIED",
      status: "ACTIVE",
      isBanned: false,
    });

    await db.collection("adminUsers").doc(adminUid).set({
      uid: adminUid,
      email: "p6admin@test.com",
      fullName: "Moderation Admin",
      role: "platform_admin",
      permissions: ["MODERATE_ITEMS", "ALL_ACCESS"],
      status: "ACTIVE",
    });
    await db.collection("users").doc(adminUid).set({
      uid: adminUid,
      email: "p6admin@test.com",
      fullName: "Moderation Admin",
      role: "ADMIN",
      kycVerified: true,
      kycStatus: "VERIFIED",
      status: "ACTIVE",
      isBanned: false,
    });
  });

  it("rejects unauthenticated listing creation and moderation calls", async () => {
    expect((await callCallable("createRentalItem", { title: "X", category: "Cameras", dailyRateInr: 500 })).status).to.be.greaterThanOrEqual(400);
    expect((await callCallable("approveListing", { itemId: "nonexistent" })).status).to.be.greaterThanOrEqual(400);
    expect((await callCallable("rejectListing", { itemId: "nonexistent", reason: "Bad" })).status).to.be.greaterThanOrEqual(400);
  });

  it("blocks listing creation when KYC is incomplete or owner capability is disabled, and validates PINs", async () => {
    const noKyc = await callCallable(
      "createRentalItem",
      { title: "Drone", category: "Drones", dailyRateInr: 1500, city: "Pune", state: "Maharashtra", pinCode: "411001" },
      ownerUnverifiedToken
    );
    expect(noKyc.status).to.equal(400);

    const noRenterCap = await callCallable(
      "createRentalItem",
      { title: "Drone", category: "Drones", dailyRateInr: 1500, city: "Pune", state: "Maharashtra", pinCode: "411001" },
      borrowerToken
    );
    expect(noRenterCap.status).to.equal(400);

    const badPin = await callCallable(
      "createRentalItem",
      { title: "Drone", category: "Drones", dailyRateInr: 1500, city: "Pune", state: "Maharashtra", pinCode: "000000" },
      ownerVerifiedToken
    );
    expect(badPin.status).to.equal(400);
  });

  it("creates listing in PENDING_REVIEW (ignoring client self-approval/stock) and calculates server availableStock", async () => {
    const res = await callCallable(
      "createRentalItem",
      {
        title: "Sony FX3 Cinema Line",
        category: "Cameras",
        brand: "Sony",
        model: "FX3",
        condition: "LIKE_NEW",
        description: "Full-frame cinema camera with 24-70mm GM II lens.",
        dailyRateInr: 3500,
        securityDepositInr: 15000,
        city: "Pune",
        state: "Maharashtra",
        pinCode: "411001",
        totalStock: 4,
        underMaintenanceStock: 1,
        damagedUnavailableStock: 0,
        availableStock: 999, // must be ignored
        approvedByAdmin: true, // must be ignored
        serviceablePinCodes: ["411001", "411004"],
      },
      ownerVerifiedToken
    );
    expect(res.status).to.equal(200);
    expect(res.body.result.moderationStatus).to.equal("PENDING_REVIEW");
    expect(res.body.result.availableStock).to.equal(3);

    createdItemId = res.body.result.itemId;
    const saved = (await db.collection("items").doc(createdItemId).get()).data()!;
    expect(saved.approvedByAdmin).to.equal(false);
    expect(saved.isAvailable).to.equal(false);
    expect(saved.availableStock).to.equal(3);
    expect(saved.brand).to.equal("Sony");

    // Unapproved listing is blocked from public getRentalItemDetails
    const guestFetch = await callCallable("getRentalItemDetails", { itemId: createdItemId });
    expect(guestFetch.status).to.equal(403);
  });

  it("prevents owner self-approval, supports reject -> resubmit -> approve moderation lifecycle", async () => {
    // Non-admin / owner cannot approve listing
    const selfApprove = await callCallable("approveListing", { itemId: createdItemId }, ownerVerifiedToken);
    expect(selfApprove.status).to.equal(403);

    // Even if an admin creates their own listing, self-approval is blocked
    const adminOwnCreate = await callCallable(
      "createRentalItem",
      { title: "Admin Item", category: "Tools", dailyRateInr: 400, city: "Mumbai", state: "Maharashtra", pinCode: "400001" },
      adminToken
    );
    expect(adminOwnCreate.status).to.equal(200);
    const adminSelfApprove = await callCallable("approveListing", { itemId: adminOwnCreate.body.result.itemId }, adminToken);
    expect(adminSelfApprove.status).to.equal(400);

    // Admin requests changes -> owner resubmits -> admin approves
    const changesRes = await callCallable(
      "rejectListing",
      { itemId: createdItemId, reason: "Add lens hood photo", requestChanges: true },
      adminToken
    );
    expect(changesRes.status).to.equal(200);
    expect(changesRes.body.result.moderationStatus).to.equal("CHANGES_REQUESTED");

    const resubmitRes = await callCallable("submitListingForReview", { itemId: createdItemId }, ownerVerifiedToken);
    expect(resubmitRes.status).to.equal(200);
    expect(resubmitRes.body.result.moderationStatus).to.equal("PENDING_REVIEW");

    const approveRes = await callCallable("approveListing", { itemId: createdItemId }, adminToken);
    expect(approveRes.status).to.equal(200);
    expect(approveRes.body.result.moderationStatus).to.equal("APPROVED");

    // Approved listing is now publicly readable via getRentalItemDetails
    const publicFetch = await callCallable("getRentalItemDetails", { itemId: createdItemId });
    expect(publicFetch.status).to.equal(200);
    expect(publicFetch.body.result.stock.availableStock).to.equal(3);
  });

  it("tracks stock atomically against active bookings and prevents overselling/negative inventory", async () => {
    // Simulate 2 active units committed
    await db.collection("bookings").doc("p6_active_b1").set({
      id: "p6_active_b1",
      itemId: createdItemId,
      takerId: borrowerOnlyUid,
      ownerId: ownerVerifiedUid,
      quantity: 2,
      status: "ACTIVE_IN_USE",
      actualHandoverAt: Date.now(),
      rentalDueAt: Date.now() + 86400000,
    });

    const calcRes = await callCallable("calculateAvailableStock", { itemId: createdItemId });
    expect(calcRes.status).to.equal(200);
    expect(calcRes.body.result.activeRentalStock).to.equal(2);
    expect(calcRes.body.result.availableStock).to.equal(1); // 4 total - 1 maint - 2 active = 1

    // Attempt to mark 2 damaged (leaving only 1 usable, which is < 2 committed) -> blocked
    const invalidReduce = await callCallable(
      "updateInventory",
      { itemId: createdItemId, totalStock: 4, underMaintenanceStock: 1, damagedUnavailableStock: 2, reason: "Test check" },
      ownerVerifiedToken
    );
    expect(invalidReduce.status).to.equal(400);

    // Deleting listing while active booking exists is blocked
    const delBlocked = await callCallable("deleteRentalItem", { itemId: createdItemId }, ownerVerifiedToken);
    expect(delBlocked.status).to.equal(400);

    // Complete booking -> inventory adjust -> suspend -> delete succeeds
    await db.collection("bookings").doc("p6_active_b1").update({ status: "COMPLETED" });

    const invOk = await callCallable(
      "updateInventory",
      { itemId: createdItemId, totalStock: 5, underMaintenanceStock: 1, damagedUnavailableStock: 1, reason: "Stock intake" },
      ownerVerifiedToken
    );
    expect(invOk.status).to.equal(200);
    expect(invOk.body.result.stock.availableStock).to.equal(3);

    const suspendRes = await callCallable(
      "suspendListing",
      { itemId: createdItemId, reason: "Temporary safety hold" },
      adminToken
    );
    expect(suspendRes.status).to.equal(200);
    expect(suspendRes.body.result.moderationStatus).to.equal("SUSPENDED");

    const delOk = await callCallable("deleteRentalItem", { itemId: createdItemId }, ownerVerifiedToken);
    expect(delOk.status).to.equal(200);
    expect(delOk.body.result.deleted).to.equal(true);
  });
});
