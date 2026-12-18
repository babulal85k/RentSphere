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

async function getIdTokenForUid(uid: string, email: string): Promise<string> {
  try {
    await auth.deleteUser(uid);
  } catch {
    // ignore
  }
  await auth.createUser({ uid, email, password: "TestPassword123!" });
  const customToken = await auth.createCustomToken(uid);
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

describe("Phase 10 — Owner / Renter Studio, Manual Tracking, Inventory & Payout Onboarding Suite", () => {
  const ownerUid = "p10_owner_1";
  const unverifiedOwnerUid = "p10_owner_unverified";
  const borrowerUid = "p10_borrower_1";
  const adminUid = "p10_admin_1";

  let ownerToken = "";
  let unverifiedToken = "";
  let borrowerToken = "";
  let adminToken = "";

  const itemId = "p10_cinema_rig";
  const bookingId = "p10_booking_1";

  before(async () => {
    ownerToken = await getIdTokenForUid(ownerUid, "p10owner@test.com");
    unverifiedToken = await getIdTokenForUid(unverifiedOwnerUid, "p10unverified@test.com");
    borrowerToken = await getIdTokenForUid(borrowerUid, "p10borrower@test.com");
    await getIdTokenForUid(adminUid, "p10admin@test.com");
    await auth.setCustomUserClaims(adminUid, { admin: true, role: "platform_admin" });
    await db.collection("adminUsers").doc(adminUid).set({
      uid: adminUid,
      email: "p10admin@test.com",
      status: "ACTIVE",
      role: "PLATFORM_ADMIN",
    });
    const customAdmToken = await auth.createCustomToken(adminUid, { admin: true });
    const admSignResp = await fetch(`${AUTH_EMULATOR_BASE}/accounts:signInWithCustomToken?key=fake-api-key`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ token: customAdmToken, returnSecureToken: true }),
    });
    adminToken = ((await admSignResp.json()) as { idToken: string }).idToken;

    await db.collection("users").doc(ownerUid).set({
      uid: ownerUid,
      fullName: "Studio Owner",
      email: "p10owner@test.com",
      role: "RENTER",
      activeRole: "RENTER",
      renterEnabled: true,
      status: "ACTIVE",
      isBanned: false,
      kycVerified: true,
      kycStatus: "VERIFIED",
    });

    await db.collection("users").doc(unverifiedOwnerUid).set({
      uid: unverifiedOwnerUid,
      fullName: "Unverified Owner",
      email: "p10unverified@test.com",
      role: "RENTER",
      activeRole: "RENTER",
      renterEnabled: true,
      status: "ACTIVE",
      isBanned: false,
      kycVerified: false,
      kycStatus: "NOT_SUBMITTED",
    });

    await db.collection("users").doc(borrowerUid).set({
      uid: borrowerUid,
      fullName: "Borrower One",
      email: "p10borrower@test.com",
      role: "TAKER",
      activeRole: "TAKER",
      status: "ACTIVE",
      isBanned: false,
      kycVerified: true,
      kycStatus: "VERIFIED",
    });

    await db.collection("items").doc(itemId).set({
      id: itemId,
      ownerId: ownerUid,
      ownerName: "Studio Owner",
      ownerEmail: "p10owner@test.com",
      title: "ARRI Alexa Mini LF Kit",
      category: "Cameras",
      dailyRateInr: 4500,
      securityDepositInr: 15000,
      isAvailable: true,
      approvedByAdmin: true,
      moderationStatus: "APPROVED",
      inventoryStatus: "ACTIVE",
      totalStock: 4,
      reservedStock: 1,
      activeRentalStock: 0,
      underMaintenanceStock: 0,
      damagedUnavailableStock: 0,
      availableStock: 3,
    });

    await db.collection("bookings").doc(bookingId).set({
      id: bookingId,
      itemId,
      itemTitle: "ARRI Alexa Mini LF Kit",
      quantity: 1,
      takerId: borrowerUid,
      takerName: "Borrower One",
      takerEmail: "p10borrower@test.com",
      ownerId: ownerUid,
      ownerEmail: "p10owner@test.com",
      status: "APPROVED_AWAITING_PICKUP",
      createdAt: Date.now(),
    });
  });

  it("enforces owner-only delivery tracking updates without fabricating random tracking numbers", async () => {
    // Borrower cannot spoof delivery tracking updates
    const forbidden = await callCallable(
      "updateDeliveryTracking",
      { bookingId, deliveryStatus: "DELIVERED" },
      borrowerToken
    );
    expect(forbidden.status).to.equal(403);

    // DELIVERY_FAILED requires explicit failureReason
    const missingReason = await callCallable(
      "updateDeliveryTracking",
      { bookingId, deliveryStatus: "DELIVERY_FAILED" },
      ownerToken
    );
    expect(missingReason.status).to.equal(400);

    // Manual update without external tracking ID marks MANUAL_STATUS_ONLY and does NOT generate fake ID
    const manualRes = await callCallable(
      "updateDeliveryTracking",
      { bookingId, deliveryStatus: "PICKUP_SCHEDULED", notes: "Owner scheduled local handover at 5 PM" },
      ownerToken
    );
    expect(manualRes.status).to.equal(200);
    expect(manualRes.body.result.trackingSource).to.equal("MANUAL_STATUS_ONLY");
    expect(manualRes.body.result.trackingId).to.equal(null);

    // Carrier update with genuine tracking ID marks MANUAL_OR_CARRIER_ENTRY & logs bookingEvent
    const carrierRes = await callCallable(
      "updateDeliveryTracking",
      {
        bookingId,
        deliveryStatus: "DISPATCHED",
        assignedPartnerName: "Blue Dart Aviation",
        trackingId: "BD-AWB-778899",
      },
      ownerToken
    );
    expect(carrierRes.status).to.equal(200);
    expect(carrierRes.body.result.trackingSource).to.equal("MANUAL_OR_CARRIER_ENTRY");
    expect(carrierRes.body.result.trackingId).to.equal("BD-AWB-778899");

    const updatedBooking = await db.collection("bookings").doc(bookingId).get();
    expect(updatedBooking.data()!.deliveryTrackingStatus).to.equal("DISPATCHED");
    expect(updatedBooking.data()!.trackingNumber).to.equal("BD-AWB-778899");
  });

  it("recalculates stock breakdown with maintenance/damage units and blocks reductions below committed stock", async () => {
    // Update stock to total=4, maint=1, damaged=1 -> available=1 (with 1 booking active/reserved)
    const okInv = await callCallable(
      "updateInventory",
      {
        itemId,
        totalStock: 4,
        underMaintenanceStock: 1,
        damagedUnavailableStock: 1,
        inventoryStatus: "ACTIVE",
        reason: "Unit #2 in sensor service",
      },
      ownerToken
    );
    expect(okInv.status).to.equal(200);
    expect(okInv.body.result.stock.availableStock).to.equal(1);

    // Attempt reducing totalStock=2 while maint=1 + damaged=1 -> usable=0 < 1 committed booking -> REJECTED!
    const badInv = await callCallable(
      "updateInventory",
      {
        itemId,
        totalStock: 2,
        underMaintenanceStock: 1,
        damagedUnavailableStock: 1,
        inventoryStatus: "ACTIVE",
        reason: "Invalid stock drop test",
      },
      ownerToken
    );
    expect(badInv.status).to.equal(400);
    expect(badInv.body?.error?.status).to.equal("FAILED_PRECONDITION");
  });

  it("enforces KYC gate and admin approval for owner payout onboarding without storing raw bank account numbers", async () => {
    // Unverified KYC owner cannot onboard for payouts
    const unverifiedRes = await callCallable(
      "submitPayoutOnboarding",
      {
        accountHolderName: "Unverified Owner",
        bankAccountNumber: "123456789012",
        ifscCode: "HDFC0001234",
      },
      unverifiedToken
    );
    expect(unverifiedRes.status).to.equal(400);
    expect(unverifiedRes.body?.error?.status).to.equal("FAILED_PRECONDITION");

    // Verified owner submits valid bank onboarding -> stored masked with PENDING_PROVIDER_APPROVAL
    const submitRes = await callCallable(
      "submitPayoutOnboarding",
      {
        accountHolderName: "Studio Owner",
        bankAccountNumber: "98765432101234",
        ifscCode: "HDFC0001234",
      },
      ownerToken
    );
    expect(submitRes.status).to.equal(200);
    expect(submitRes.body.result.payoutOnboardingStatus).to.equal("PENDING_PROVIDER_APPROVAL");
    expect(submitRes.body.result.payoutBankSummary).to.include("****1234");
    expect(submitRes.body.result.payoutBankSummary).to.not.include("98765432101234");

    // Owner cannot self-approve linkedPayoutAccountId
    const selfReview = await callCallable(
      "reviewPayoutOnboarding",
      { ownerUid, approved: true, linkedPayoutAccountId: "acc_forged" },
      ownerToken
    );
    expect(selfReview.status).to.equal(403);

    // Admin approves & links provider account ID
    const adminApprove = await callCallable(
      "reviewPayoutOnboarding",
      { ownerUid, approved: true, linkedPayoutAccountId: "acc_p10_verified_01" },
      adminToken
    );
    expect(adminApprove.status).to.equal(200);
    expect(adminApprove.body.result.payoutOnboardingStatus).to.equal("VERIFIED");

    const ownerDoc = await db.collection("users").doc(ownerUid).get();
    expect(ownerDoc.data()!.linkedPayoutAccountId).to.equal("acc_p10_verified_01");
    expect(ownerDoc.data()!.payoutOnboardingStatus).to.equal("VERIFIED");
    expect(JSON.stringify(ownerDoc.data())).to.not.include("98765432101234");
  });
});
