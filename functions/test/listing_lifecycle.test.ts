import * as assert from "assert";
import * as admin from "firebase-admin";
import { initializeTestEnvironment, assertFails, assertSucceeds, RulesTestEnvironment } from "@firebase/rules-unit-testing";
import * as fs from "fs";
import * as path from "path";

const PROJECT_ID = "rentsphere-9a9a2";
const FUNCTIONS_BASE = `http://127.0.0.1:5001/${PROJECT_ID}/us-central1`;
const AUTH_EMULATOR_HOST = "http://127.0.0.1:9099";

process.env.FIRESTORE_EMULATOR_HOST = "127.0.0.1:8080";
process.env.FIREBASE_AUTH_EMULATOR_HOST = "127.0.0.1:9099";
process.env.GCLOUD_PROJECT = PROJECT_ID;

if (admin.apps.length === 0) {
  admin.initializeApp({ projectId: PROJECT_ID });
}
const db = admin.firestore();
const authAdmin = admin.auth();

async function ensureAuthUserAndToken(
  uid: string,
  email: string,
  claims: Record<string, any> = {}
): Promise<string> {
  try {
    await authAdmin.deleteUser(uid);
  } catch {
    // ignore if absent
  }
  await authAdmin.createUser({ uid, email, password: "TestPassword123!", emailVerified: true });
  await authAdmin.setCustomUserClaims(uid, claims);

  const resp = await fetch(`${AUTH_EMULATOR_HOST}/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=fake-api-key`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ email, password: "TestPassword123!", returnSecureToken: true }),
  });
  const json: any = await resp.json();
  assert.ok(json.idToken, `Failed to get ID token for ${email}: ${JSON.stringify(json)}`);
  return json.idToken;
}

async function callCallable(name: string, idToken: string, data: Record<string, any> = {}): Promise<{ status: number; body: any }> {
  const resp = await fetch(`${FUNCTIONS_BASE}/${name}`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${idToken}`,
    },
    body: JSON.stringify({ data }),
  });
  const body = await resp.json().catch(() => ({}));
  return { status: resp.status, body };
}

async function seedListing(itemId: string, ownerId: string, overrides: Record<string, any> = {}) {
  const now = Date.now();
  await db.collection("items").doc(itemId).set({
    id: itemId,
    ownerId,
    ownerName: "Owner Test",
    ownerEmail: "owner@rentsphere.test",
    title: `Camera Kit ${itemId}`,
    category: "Cameras",
    description: "Professional DSLR camera kit for studio rentals.",
    pricingUnit: "PER_DAY",
    dailyRateInr: 1200,
    dailyRatePaise: 120000,
    securityDepositInr: 3000,
    securityDepositPaise: 300000,
    city: "Bengaluru",
    state: "Karnataka",
    pinCode: "560001",
    pickupPinCode: "560001",
    totalStock: 2,
    availableStock: 2,
    reservedStock: 0,
    activeRentalStock: 0,
    underMaintenanceStock: 0,
    damagedUnavailableStock: 0,
    inventoryStatus: "ACTIVE",
    approvedByAdmin: true,
    isApprovedByAdmin: true,
    isAvailable: true,
    available: true,
    moderationStatus: "APPROVED",
    allowCustomerPickup: true,
    allowVendorDelivery: true,
    imageUrl: "https://example.com/camera.webp",
    imageUrls: ["https://example.com/camera.webp"],
    createdAt: now,
    updatedAt: now,
    ...overrides,
  });
}

describe("RentSphere Admin Listing Lifecycle & Safe Deletion (Emulator Suite)", function () {
  this.timeout(90000);

  let rulesEnv: RulesTestEnvironment;
  let modAdminToken = "";
  let limitedAdminToken = "";
  let ownerToken = "";
  let borrowerToken = "";

  const MOD_ADMIN_UID = "life_mod_admin";
  const LIMITED_ADMIN_UID = "life_limited_admin";
  const OWNER_UID = "life_owner_1";
  const BORROWER_UID = "life_borrower_1";

  before(async () => {
    const rules = fs.readFileSync(path.resolve(__dirname, "../../../firestore.rules"), "utf8");
    rulesEnv = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: { host: "127.0.0.1", port: 8080, rules },
    });

    modAdminToken = await ensureAuthUserAndToken(MOD_ADMIN_UID, "modadmin@rentsphere.test", {
      admin: true,
      role: "ADMIN",
      permissions: ["LISTINGS_VIEW", "LISTINGS_MODERATE", "MODERATE_ITEMS", "VIEW_AUDIT_LOGS"],
    });
    limitedAdminToken = await ensureAuthUserAndToken(LIMITED_ADMIN_UID, "supportonly@rentsphere.test", {
      admin: true,
      role: "ADMIN",
      permissions: ["SUPPORT_VIEW", "SUPPORT_MANAGE"],
    });
    ownerToken = await ensureAuthUserAndToken(OWNER_UID, "owner@rentsphere.test", {
      role: "RENTER",
    });
    borrowerToken = await ensureAuthUserAndToken(BORROWER_UID, "borrower@rentsphere.test", {
      role: "TAKER",
    });

    const now = Date.now();
    await db.collection("users").doc(MOD_ADMIN_UID).set({
      uid: MOD_ADMIN_UID,
      email: "modadmin@rentsphere.test",
      role: "ADMIN",
      status: "ACTIVE",
      adminPermissions: ["LISTINGS_VIEW", "LISTINGS_MODERATE", "MODERATE_ITEMS", "VIEW_AUDIT_LOGS"],
      createdAt: now,
    });
    await db.collection("adminUsers").doc(MOD_ADMIN_UID).set({
      uid: MOD_ADMIN_UID,
      email: "modadmin@rentsphere.test",
      role: "ADMIN",
      status: "ACTIVE",
      permissions: ["LISTINGS_VIEW", "LISTINGS_MODERATE", "MODERATE_ITEMS", "VIEW_AUDIT_LOGS"],
      createdAt: now,
    });

    await db.collection("users").doc(LIMITED_ADMIN_UID).set({
      uid: LIMITED_ADMIN_UID,
      email: "supportonly@rentsphere.test",
      role: "ADMIN",
      status: "ACTIVE",
      adminPermissions: ["SUPPORT_VIEW", "SUPPORT_MANAGE"],
      createdAt: now,
    });
    await db.collection("adminUsers").doc(LIMITED_ADMIN_UID).set({
      uid: LIMITED_ADMIN_UID,
      email: "supportonly@rentsphere.test",
      role: "ADMIN",
      status: "ACTIVE",
      permissions: ["SUPPORT_VIEW", "SUPPORT_MANAGE"],
      createdAt: now,
    });

    await db.collection("users").doc(OWNER_UID).set({
      uid: OWNER_UID,
      email: "owner@rentsphere.test",
      fullName: "Owner Verified",
      role: "RENTER",
      renterEnabled: true,
      borrowerEnabled: true,
      status: "ACTIVE",
      kycVerified: true,
      kycStatus: "VERIFIED",
      city: "Bengaluru",
      state: "Karnataka",
      pinCode: "560001",
      createdAt: now,
    });
    await db.collection("users").doc(BORROWER_UID).set({
      uid: BORROWER_UID,
      email: "borrower@rentsphere.test",
      fullName: "Borrower Verified",
      role: "TAKER",
      borrowerEnabled: true,
      status: "ACTIVE",
      kycVerified: true,
      kycStatus: "VERIFIED",
      city: "Bengaluru",
      state: "Karnataka",
      pinCode: "560001",
      createdAt: now,
    });
  });

  after(async () => {
    if (rulesEnv) await rulesEnv.cleanup();
  });

  it("1. Permanently deletes a listing with no bookings, disputes, payments, or retention records", async () => {
    const itemId = "life_item_clean_del";
    await seedListing(itemId, OWNER_UID);

    const summary = await callCallable("getListingLifecycleSummary", modAdminToken, { itemId });
    assert.strictEqual(summary.status, 200);
    assert.strictEqual(summary.body.result.canPermanentlyDelete, true);
    assert.strictEqual(summary.body.result.recommendedAction, "DELETE");

    const del = await callCallable("deleteRentalItem", modAdminToken, {
      itemId,
      reason: "Duplicate draft listing with zero booking history",
    });
    assert.strictEqual(del.status, 200);
    assert.strictEqual(del.body.result.deleted, true);

    const docAfter = await db.collection("items").doc(itemId).get();
    assert.strictEqual(docAfter.exists, false);
  });

  it("2. Blocks permanent deletion when pending booking, active booking, open dispute, or outstanding settlement exist", async () => {
    // 2a. Pending booking
    const pendingItem = "life_item_pending";
    await seedListing(pendingItem, OWNER_UID);
    await db.collection("bookings").doc("life_b_pending").set({
      id: "life_b_pending",
      itemId: pendingItem,
      ownerId: OWNER_UID,
      takerId: BORROWER_UID,
      status: "PENDING_APPROVAL",
      createdAt: Date.now(),
    });
    const delPending = await callCallable("deleteRentalItem", modAdminToken, {
      itemId: pendingItem,
      reason: "Attempt delete with pending request",
    });
    assert.strictEqual(delPending.status, 400);
    assert.strictEqual(delPending.body.error.details.code, "LISTING_DELETION_BLOCKED");
    assert.strictEqual(delPending.body.error.details.pendingRequestsCount, 1);
    assert.strictEqual(delPending.body.error.details.recommendedAction, "SUSPEND");

    // 2b. Active booking
    const activeItem = "life_item_active";
    await seedListing(activeItem, OWNER_UID);
    await db.collection("bookings").doc("life_b_active").set({
      id: "life_b_active",
      itemId: activeItem,
      ownerId: OWNER_UID,
      takerId: BORROWER_UID,
      status: "ACTIVE_IN_USE",
      createdAt: Date.now(),
    });
    const delActive = await callCallable("deleteRentalItem", modAdminToken, {
      itemId: activeItem,
      reason: "Attempt delete with active rental",
    });
    assert.strictEqual(delActive.status, 400);
    assert.strictEqual(delActive.body.error.details.activeBookingsCount, 1);

    // 2c. Open dispute
    const disputeItem = "life_item_dispute";
    await seedListing(disputeItem, OWNER_UID);
    await db.collection("bookings").doc("life_b_dispute").set({
      id: "life_b_dispute",
      itemId: disputeItem,
      ownerId: OWNER_UID,
      takerId: BORROWER_UID,
      status: "DISPUTED",
      createdAt: Date.now(),
    });
    await db.collection("disputes").doc("life_d_open").set({
      id: "life_d_open",
      itemId: disputeItem,
      bookingId: "life_b_dispute",
      status: "OPEN",
      createdAt: Date.now(),
    });
    const delDispute = await callCallable("deleteRentalItem", modAdminToken, {
      itemId: disputeItem,
      reason: "Attempt delete with open dispute",
    });
    assert.strictEqual(delDispute.status, 400);
    assert.strictEqual(delDispute.body.error.details.openDisputesCount, 1);

    // 2d. Outstanding settlement
    const settleItem = "life_item_settlement";
    await seedListing(settleItem, OWNER_UID);
    await db.collection("bookings").doc("life_b_settle").set({
      id: "life_b_settle",
      itemId: settleItem,
      ownerId: OWNER_UID,
      takerId: BORROWER_UID,
      status: "COMPLETED",
      createdAt: Date.now(),
    });
    await db.collection("ownerSettlements").doc("life_s_pending").set({
      id: "life_s_pending",
      itemId: settleItem,
      bookingId: "life_b_settle",
      ownerId: OWNER_UID,
      status: "PENDING",
      createdAt: Date.now(),
    });
    const delSettle = await callCallable("deleteRentalItem", modAdminToken, {
      itemId: settleItem,
      reason: "Attempt delete with pending settlement",
    });
    assert.strictEqual(delSettle.status, 400);
    assert.strictEqual(delSettle.body.error.details.outstandingSettlementsCount, 1);
  });

  it("3. Completed booking blocks permanent delete (retention) and allows Archive while hiding from public discovery", async () => {
    const itemId = "life_item_completed";
    await seedListing(itemId, OWNER_UID);
    await db.collection("bookings").doc("life_b_completed").set({
      id: "life_b_completed",
      itemId,
      ownerId: OWNER_UID,
      takerId: BORROWER_UID,
      status: "COMPLETED",
      createdAt: Date.now(),
    });

    const del = await callCallable("deleteRentalItem", modAdminToken, {
      itemId,
      reason: "Attempt delete completed listing",
    });
    assert.strictEqual(del.status, 400);
    assert.strictEqual(del.body.error.details.completedBookingsCount, 1);
    assert.strictEqual(del.body.error.details.recommendedAction, "ARCHIVE");

    // Archive succeeds, hides from public reads, prevents new bookings, preserves booking & listing
    const arch = await callCallable("archiveListing", modAdminToken, {
      itemId,
      reason: "Owner retired equipment; preserving historical tax & booking records.",
    });
    assert.strictEqual(arch.status, 200);
    assert.strictEqual(arch.body.result.moderationStatus, "ARCHIVED");
    assert.strictEqual(arch.body.result.inventoryStatus, "ARCHIVED");

    // Public cannot read archived listing via Firestore rules, authorized admin can
    const publicDb = rulesEnv.unauthenticatedContext().firestore();
    await assertFails(publicDb.collection("items").doc(itemId).get());

    const adminDb = rulesEnv.authenticatedContext(MOD_ADMIN_UID, {
      admin: true,
      permissions: ["LISTINGS_VIEW", "LISTINGS_MODERATE"],
    }).firestore();
    await assertSucceeds(adminDb.collection("items").doc(itemId).get());

    // Borrower cannot create new booking on archived listing
    const startMs = Date.now() + 86_400_000;
    const bookArch = await callCallable("createRentalBooking", borrowerToken, {
      itemId,
      quantity: 1,
      durationMode: "DAILY",
      periods: 1,
      requestedStartAt: startMs,
      requestedEndAt: startMs + 86_400_000,
      deliveryMethod: "CUSTOMER_PICKUP",
      returnMethod: "CUSTOMER_DROP_OFF",
      paymentMethod: "COD",
      deliveryPinCode: "560001",
    });
    assert.strictEqual(bookArch.status, 400);

    // Historical booking still intact
    const bDoc = await db.collection("bookings").doc("life_b_completed").get();
    assert.strictEqual(bDoc.exists, true);
  });

  it("4. Suspends listing (hides from public, blocks new bookings, preserves active bookings) and reactivates cleanly", async () => {
    const itemId = "life_item_suspend_cycle";
    await seedListing(itemId, OWNER_UID);
    await db.collection("bookings").doc("life_b_susp_active").set({
      id: "life_b_susp_active",
      itemId,
      ownerId: OWNER_UID,
      takerId: BORROWER_UID,
      status: "ACTIVE_IN_USE",
      createdAt: Date.now(),
    });

    const susp = await callCallable("suspendListing", modAdminToken, {
      itemId,
      reason: "Safety inspection required before accepting further rentals.",
    });
    assert.strictEqual(susp.status, 200);
    assert.strictEqual(susp.body.result.moderationStatus, "SUSPENDED");
    assert.strictEqual(susp.body.result.suspendedBy, MOD_ADMIN_UID);

    // Public cannot read suspended listing
    const publicDb = rulesEnv.unauthenticatedContext().firestore();
    await assertFails(publicDb.collection("items").doc(itemId).get());

    // New booking blocked while suspended
    const startMs = Date.now() + 86_400_000;
    const bookSusp = await callCallable("createRentalBooking", borrowerToken, {
      itemId,
      quantity: 1,
      durationMode: "DAILY",
      periods: 1,
      requestedStartAt: startMs,
      requestedEndAt: startMs + 86_400_000,
      deliveryMethod: "CUSTOMER_PICKUP",
      returnMethod: "CUSTOMER_DROP_OFF",
      paymentMethod: "COD",
      deliveryPinCode: "560001",
    });
    assert.strictEqual(bookSusp.status, 400);

    // Active booking preserved untouched
    const existingBooking = await db.collection("bookings").doc("life_b_susp_active").get();
    assert.strictEqual(existingBooking.exists, true);
    assert.strictEqual(existingBooking.data()?.status, "ACTIVE_IN_USE");

    // Admin reactivates listing cleanly
    const react = await callCallable("reactivateListing", modAdminToken, {
      itemId,
      reason: "Equipment passed safety re-inspection.",
    });
    assert.strictEqual(react.status, 200);
    assert.strictEqual(react.body.result.moderationStatus, "APPROVED");
    assert.strictEqual(react.body.result.approvedByAdmin, true);

    await assertSucceeds(publicDb.collection("items").doc(itemId).get());
  });

  it("5. Rejects unauthorized admin (lacking MODERATE_ITEMS / LISTINGS_MODERATE permission) and prevents direct client deletion", async () => {
    const itemId = "life_item_unauth";
    await seedListing(itemId, OWNER_UID);

    const delUnauth = await callCallable("deleteRentalItem", limitedAdminToken, {
      itemId,
      reason: "Support-only admin attempting unauthorized delete",
    });
    assert.strictEqual(delUnauth.status, 403);

    const suspUnauth = await callCallable("suspendListing", limitedAdminToken, {
      itemId,
      reason: "Support-only admin attempting unauthorized suspend",
    });
    assert.strictEqual(suspUnauth.status, 403);

    const archUnauth = await callCallable("archiveListing", limitedAdminToken, {
      itemId,
      reason: "Support-only admin attempting unauthorized archive",
    });
    assert.strictEqual(archUnauth.status, 403);

    // Firestore rules still forbid direct client deletion even by authorized admins
    const modAdminDb = rulesEnv.authenticatedContext(MOD_ADMIN_UID, {
      admin: true,
      permissions: ["LISTINGS_MODERATE", "MODERATE_ITEMS"],
    }).firestore();
    await assertFails(modAdminDb.collection("items").doc(itemId).delete());

    // Listing remains untouched
    const itemDoc = await db.collection("items").doc(itemId).get();
    assert.strictEqual(itemDoc.exists, true);
  });
});
