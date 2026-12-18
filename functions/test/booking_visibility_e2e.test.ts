import * as assert from "assert";
import * as admin from "firebase-admin";
import {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
  RulesTestEnvironment,
} from "@firebase/rules-unit-testing";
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

async function createAuthUserAndToken(uid: string, email: string, claims: Record<string, any> = {}): Promise<string> {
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
  assert.ok(json.idToken, `Failed to sign in ${email}: ${JSON.stringify(json)}`);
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

describe("RentSphere Critical Booking Visibility & Persistence E2E (2 Accounts + Unrelated Account)", function () {
  this.timeout(90000);

  let rulesEnv: RulesTestEnvironment;
  let borrowerAToken = "";
  let ownerBToken = "";

  const BORROWER_A_UID = "vis_borrower_a";
  const OWNER_B_UID = "vis_owner_b";
  const UNRELATED_C_UID = "vis_unrelated_c";
  const ITEM_ID = "vis_item_sony_fx3";

  before(async () => {
    const rules = fs.readFileSync(path.resolve(__dirname, "../../../firestore.rules"), "utf8");
    rulesEnv = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: { host: "127.0.0.1", port: 8080, rules },
    });

    borrowerAToken = await createAuthUserAndToken(BORROWER_A_UID, "borrowera@rentsphere.test", { role: "TAKER" });
    ownerBToken = await createAuthUserAndToken(OWNER_B_UID, "ownerb@rentsphere.test", { role: "RENTER" });
    await createAuthUserAndToken(UNRELATED_C_UID, "unrelatedc@rentsphere.test", { role: "TAKER" });

    const now = Date.now();
    await db.collection("users").doc(BORROWER_A_UID).set({
      uid: BORROWER_A_UID,
      email: "borrowera@rentsphere.test",
      fullName: "Borrower Account A",
      role: "TAKER",
      activeRole: "TAKER",
      borrowerEnabled: true,
      renterEnabled: true,
      status: "ACTIVE",
      kycVerified: true,
      kycStatus: "VERIFIED",
      city: "Bengaluru",
      state: "Karnataka",
      pinCode: "560001",
      createdAt: now,
    });
    await db.collection("users").doc(OWNER_B_UID).set({
      uid: OWNER_B_UID,
      email: "ownerb@rentsphere.test",
      fullName: "Owner Account B",
      role: "RENTER",
      activeRole: "RENTER",
      borrowerEnabled: true,
      renterEnabled: true,
      status: "ACTIVE",
      kycVerified: true,
      kycStatus: "VERIFIED",
      city: "Bengaluru",
      state: "Karnataka",
      pinCode: "560001",
      createdAt: now,
    });
    await db.collection("users").doc(UNRELATED_C_UID).set({
      uid: UNRELATED_C_UID,
      email: "unrelatedc@rentsphere.test",
      fullName: "Unrelated User C",
      role: "TAKER",
      status: "ACTIVE",
      createdAt: now,
    });

    await db.collection("items").doc(ITEM_ID).set({
      id: ITEM_ID,
      ownerId: OWNER_B_UID,
      ownerName: "Owner Account B",
      ownerEmail: "ownerb@rentsphere.test",
      title: "Sony FX3 Cinema Camera",
      category: "Cameras",
      description: "Full-frame cinema camera with 24-70mm GM II lens.",
      pricingUnit: "PER_DAY",
      dailyRateInr: 2200,
      dailyRatePaise: 220000,
      securityDepositInr: 5000,
      securityDepositPaise: 500000,
      city: "Bengaluru",
      state: "Karnataka",
      pinCode: "560001",
      pickupPinCode: "560001",
      totalStock: 3,
      availableStock: 3,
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
      imageUrl: "https://example.com/fx3.webp",
      imageUrls: ["https://example.com/fx3.webp"],
      createdAt: now,
      updatedAt: now,
    });
  });

  after(async () => {
    if (rulesEnv) await rulesEnv.cleanup();
  });

  it("Borrower A creates a real booking, both Borrower A and Owner B query it via Firestore rules, duplicate tap is idempotent, and Owner B approves it", async () => {
    const startMs = Date.now() + 86_400_000;
    const endMs = startMs + 2 * 86_400_000;
    const idempKey = `idemp_vis_${Date.now()}`;

    const createRes = await callCallable("createRentalBooking", borrowerAToken, {
      itemId: ITEM_ID,
      durationMode: "twenty_four_hour_periods",
      requestedStartAt: startMs,
      requestedEndAt: endMs,
      numberOfPeriods: 2,
      selectedScope: "HYPER_LOCAL",
      deliveryMethod: "CUSTOMER_PICKUP",
      returnMethod: "customer_drop_off",
      paymentMethod: "CASH_ON_DELIVERY",
      destinationPinCode: "560001",
      quantity: 1,
      idempotencyKey: idempKey,
    });
    assert.strictEqual(createRes.status, 200, `createRentalBooking failed: ${JSON.stringify(createRes.body)}`);
    const bookingId = createRes.body.result.bookingId as string;
    assert.ok(bookingId, "Expected bookingId returned by createRentalBooking");

    // Verify exact Firestore document fields written cleanly (non-null timestamps + takerId/ownerId)
    const rawDoc = await db.collection("bookings").doc(bookingId).get();
    assert.strictEqual(rawDoc.exists, true);
    const data = rawDoc.data()!;
    assert.strictEqual(data.takerId, BORROWER_A_UID);
    assert.strictEqual(data.ownerId, OWNER_B_UID);
    assert.strictEqual(data.status, "PENDING_APPROVAL");
    assert.strictEqual(data.actualHandoverAt, 0);
    assert.strictEqual(data.rentalStartedAt, 0);
    assert.strictEqual(data.rentalDueAt, 0);
    assert.strictEqual(data.durationDays, 2);
    assert.strictEqual(data.requestedStartTimestamp, startMs);

    // Duplicate button tap with same idempotencyKey must NOT create a second booking
    const dupRes = await callCallable("createRentalBooking", borrowerAToken, {
      itemId: ITEM_ID,
      durationMode: "twenty_four_hour_periods",
      requestedStartAt: startMs,
      requestedEndAt: endMs,
      numberOfPeriods: 2,
      selectedScope: "HYPER_LOCAL",
      deliveryMethod: "CUSTOMER_PICKUP",
      returnMethod: "customer_drop_off",
      paymentMethod: "CASH_ON_DELIVERY",
      destinationPinCode: "560001",
      quantity: 1,
      idempotencyKey: idempKey,
    });
    assert.strictEqual(dupRes.status, 200);
    assert.strictEqual(dupRes.body.result.bookingId, bookingId);
    assert.strictEqual(dupRes.body.result.idempotentReplay, true);

    // CRITICAL: Exact Android client Firestore `list` query for Borrower A (through firestore.rules!)
    const borrowerDb = rulesEnv.authenticatedContext(BORROWER_A_UID, { role: "TAKER" }).firestore();
    const borrowerList = await assertSucceeds(
      borrowerDb.collection("bookings").where("takerId", "==", BORROWER_A_UID).get()
    );
    assert.strictEqual(borrowerList.docs.length, 1);
    assert.strictEqual(borrowerList.docs[0].id, bookingId);
    assert.strictEqual(borrowerList.docs[0].data().status, "PENDING_APPROVAL");

    // CRITICAL: Exact Android client Firestore `list` query for Owner B (through firestore.rules!)
    const ownerDb = rulesEnv.authenticatedContext(OWNER_B_UID, { role: "RENTER" }).firestore();
    const ownerList = await assertSucceeds(
      ownerDb.collection("bookings").where("ownerId", "==", OWNER_B_UID).get()
    );
    assert.strictEqual(ownerList.docs.length, 1);
    assert.strictEqual(ownerList.docs[0].id, bookingId);

    // Owner B approves booking -> status updates to APPROVED_AWAITING_PICKUP for both accounts
    const approveRes = await callCallable("approveRentalBooking", ownerBToken, { bookingId });
    assert.strictEqual(approveRes.status, 200, `approveRentalBooking failed: ${JSON.stringify(approveRes.body)}`);

    // Fresh session reads (simulating app restart / logout + login) see updated status
    const borrowerAfter = await assertSucceeds(
      borrowerDb.collection("bookings").where("takerId", "==", BORROWER_A_UID).get()
    );
    assert.strictEqual(borrowerAfter.docs[0].data().status, "APPROVED_AWAITING_PICKUP");

    const ownerAfter = await assertSucceeds(
      ownerDb.collection("bookings").where("ownerId", "==", OWNER_B_UID).get()
    );
    assert.strictEqual(ownerAfter.docs[0].data().status, "APPROVED_AWAITING_PICKUP");

    // Seed a completed booking + second booking -> verify multiple bookings & completed history visible
    const completedId = "vis_booking_completed_hist";
    await db.collection("bookings").doc(completedId).set({
      id: completedId,
      itemId: ITEM_ID,
      itemTitle: "Sony FX3 Cinema Camera",
      takerId: BORROWER_A_UID,
      ownerId: OWNER_B_UID,
      status: "COMPLETED",
      durationDays: 1,
      actualHandoverAt: 0,
      rentalStartedAt: 0,
      rentalDueAt: 0,
      createdAt: Date.now() - 86_400_000,
      updatedAt: Date.now() - 3600_000,
    });
    const borrowerMulti = await assertSucceeds(
      borrowerDb.collection("bookings").where("takerId", "==", BORROWER_A_UID).get()
    );
    assert.strictEqual(borrowerMulti.docs.length, 2);

    // SECURITY ISOLATION: Unrelated user C cannot get, list, or mutate Borrower A / Owner B's bookings
    const unrelatedDb = rulesEnv.authenticatedContext(UNRELATED_C_UID, { role: "TAKER" }).firestore();
    await assertFails(unrelatedDb.collection("bookings").doc(bookingId).get());
    await assertFails(unrelatedDb.collection("bookings").where("takerId", "==", BORROWER_A_UID).get());
    await assertFails(unrelatedDb.collection("bookings").where("ownerId", "==", OWNER_B_UID).get());
    await assertFails(unrelatedDb.collection("bookings").get());

    // Direct client writes remain strictly denied even for booking participants
    await assertFails(borrowerDb.collection("bookings").doc(bookingId).update({ status: "COMPLETED" }));
    await assertFails(ownerDb.collection("bookings").doc(bookingId).update({ status: "COMPLETED" }));
  });
});
