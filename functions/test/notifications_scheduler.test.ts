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
const FIRESTORE_REST_BASE = `http://127.0.0.1:8080/v1/projects/${PROJECT_ID}/databases/(default)/documents`;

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

describe("Phase 14 — Notifications, FCM Token Lifecycle & Scheduled Operations", () => {
  const borrowerUid = "p14_borrower";
  const ownerUid = "p14_owner";
  const outsiderUid = "p14_outsider";
  const adminUid = "p14_admin";

  let borrowerToken = "";
  let ownerToken = "";
  let outsiderToken = "";
  let adminToken = "";

  const fcmTokenBorrower = "fcm_android_token_borrower_abcdefghijklmnopqrstuvwxyz_0123456789";
  const fcmTokenOwner = "fcm_android_token_owner_abcdefghijklmnopqrstuvwxyz_9876543210";
  let registeredBorrowerTokenId = "";

  const bookingHandoverId = "p14_booking_handover";
  const bookingDueSoonId = "p14_booking_due_soon";
  const bookingOverdueId = "p14_booking_overdue";

  const expiredHandoverChallengeId = "p14_hc_expired";
  const freshHandoverChallengeId = "p14_hc_fresh";
  const expiredReturnChallengeId = "p14_rc_expired";
  const freshReturnChallengeId = "p14_rc_fresh";
  const staleRefundId = "p14_stale_refund";
  const staleSettlementId = "p14_stale_settlement";

  before(async () => {
    borrowerToken = await getIdTokenForUid(borrowerUid, "p14borrower@test.com");
    ownerToken = await getIdTokenForUid(ownerUid, "p14owner@test.com");
    outsiderToken = await getIdTokenForUid(outsiderUid, "p14outsider@test.com");
    adminToken = await getIdTokenForUid(adminUid, "p14admin@test.com", {
      admin: true,
      superAdmin: false,
      role: "platform_admin",
    });

    const now = Date.now();
    const twoHoursFromNow = now + 2 * 3600_000;
    const sixHoursFromNow = now + 6 * 3600_000;
    const twoHoursAgo = now - 2 * 3600_000;
    const thirtyHoursAgo = now - 30 * 3600_000;

    await Promise.all([
      db.collection("users").doc(borrowerUid).set({
        uid: borrowerUid,
        email: "p14borrower@test.com",
        name: "Phase 14 Borrower",
        role: "TAKER",
        notificationPreferences: { booked: true, approved: true, delivered: true, rejected: true },
        createdAt: now,
      }),
      db.collection("users").doc(ownerUid).set({
        uid: ownerUid,
        email: "p14owner@test.com",
        name: "Phase 14 Owner",
        role: "RENTER",
        createdAt: now,
      }),
      db.collection("adminUsers").doc(adminUid).set({
        uid: adminUid,
        email: "p14admin@test.com",
        fullName: "Phase 14 Admin",
        role: "platform_admin",
        status: "ACTIVE",
        createdAt: now,
        updatedAt: now,
      }),
      // Booking A: Approved, pickup starting in 2 hours -> should trigger handover reminder
      db.collection("bookings").doc(bookingHandoverId).set({
        id: bookingHandoverId,
        itemId: "p14_item_1",
        itemTitle: "Sony FX3 Cinema Camera",
        takerId: borrowerUid,
        takerEmail: "p14borrower@test.com",
        ownerId: ownerUid,
        ownerEmail: "p14owner@test.com",
        status: "APPROVED_AWAITING_PICKUP",
        requestedStartAt: twoHoursFromNow,
        createdAt: now,
      }),
      // Booking B: Active, due in 6 hours -> should trigger return due reminder
      db.collection("bookings").doc(bookingDueSoonId).set({
        id: bookingDueSoonId,
        itemId: "p14_item_2",
        itemTitle: "DJI Mavic 3 Pro",
        takerId: borrowerUid,
        takerEmail: "p14borrower@test.com",
        ownerId: ownerUid,
        ownerEmail: "p14owner@test.com",
        status: "ACTIVE_IN_USE",
        rentalDueAt: sixHoursFromNow,
        createdAt: now,
      }),
      // Booking C: Active, 2 hours past due -> should trigger overdue alert & set isOverdueFlagged
      db.collection("bookings").doc(bookingOverdueId).set({
        id: bookingOverdueId,
        itemId: "p14_item_3",
        itemTitle: "Aputure 600d Pro LED",
        takerId: borrowerUid,
        takerEmail: "p14borrower@test.com",
        ownerId: ownerUid,
        ownerEmail: "p14owner@test.com",
        status: "ACTIVE_IN_USE",
        rentalDueAt: twoHoursAgo,
        isOverdueFlagged: false,
        createdAt: now,
      }),
      // Challenges: 2 expired (> 24h ago), 2 fresh (future)
      db.collection("handoverChallenges").doc(expiredHandoverChallengeId).set({
        id: expiredHandoverChallengeId,
        bookingId: bookingHandoverId,
        expiresAt: thirtyHoursAgo,
      }),
      db.collection("handoverChallenges").doc(freshHandoverChallengeId).set({
        id: freshHandoverChallengeId,
        bookingId: bookingHandoverId,
        expiresAt: sixHoursFromNow,
      }),
      db.collection("returnChallenges").doc(expiredReturnChallengeId).set({
        id: expiredReturnChallengeId,
        bookingId: bookingDueSoonId,
        expiresAt: thirtyHoursAgo,
      }),
      db.collection("returnChallenges").doc(freshReturnChallengeId).set({
        id: freshReturnChallengeId,
        bookingId: bookingDueSoonId,
        expiresAt: sixHoursFromNow,
      }),
      // Stale pending financial records (> 24h)
      db.collection("refunds").doc(staleRefundId).set({
        id: staleRefundId,
        bookingId: bookingOverdueId,
        status: "PENDING",
        amountPaise: 500000,
        createdAt: thirtyHoursAgo,
      }),
      db.collection("ownerSettlements").doc(staleSettlementId).set({
        id: staleSettlementId,
        ownerUid,
        status: "PENDING",
        netPayoutPaise: 250000,
        createdAt: thirtyHoursAgo,
      }),
    ]);
  });

  after(async () => {
    // Cleanup seeded Phase 14 docs so emulator state stays tidy
    const docsToDelete = [
      db.collection("bookings").doc(bookingHandoverId),
      db.collection("bookings").doc(bookingDueSoonId),
      db.collection("bookings").doc(bookingOverdueId),
      db.collection("handoverChallenges").doc(freshHandoverChallengeId),
      db.collection("returnChallenges").doc(freshReturnChallengeId),
      db.collection("refunds").doc(staleRefundId),
      db.collection("ownerSettlements").doc(staleSettlementId),
      db.collection("adminUsers").doc(adminUid),
    ];
    await Promise.all(docsToDelete.map((ref) => ref.delete().catch(() => {})));
  });

  it("1. Registers FCM device tokens and enforces private Firestore rules on fcmTokens", async () => {
    const regBorrower = await callCallable(
      "registerFcmToken",
      { token: fcmTokenBorrower, platform: "ANDROID", deviceId: "pixel-9-test" },
      borrowerToken
    );
    expect(regBorrower.status).to.equal(200);
    expect(regBorrower.body.result.success).to.equal(true);
    registeredBorrowerTokenId = regBorrower.body.result.tokenId;
    expect(registeredBorrowerTokenId).to.be.a("string").and.have.length(32);

    const regOwner = await callCallable(
      "registerFcmToken",
      { token: fcmTokenOwner, platform: "ANDROID" },
      ownerToken
    );
    expect(regOwner.status).to.equal(200);

    // Owner of token can read their own fcmTokens doc via Firestore rules
    const ownerRead = await fetch(`${FIRESTORE_REST_BASE}/fcmTokens/${registeredBorrowerTokenId}`, {
      headers: { Authorization: `Bearer ${borrowerToken}` },
    });
    expect(ownerRead.status).to.equal(200);

    // Outsider CANNOT read another user's fcmTokens doc
    const outsiderRead = await fetch(`${FIRESTORE_REST_BASE}/fcmTokens/${registeredBorrowerTokenId}`, {
      headers: { Authorization: `Bearer ${outsiderToken}` },
    });
    expect(outsiderRead.status).to.equal(403);

    // Client CANNOT directly write fcmTokens (must go through registerFcmToken callable)
    const directWrite = await fetch(`${FIRESTORE_REST_BASE}/fcmTokens/forged_token_doc`, {
      method: "PATCH",
      headers: {
        Authorization: `Bearer ${borrowerToken}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        fields: { uid: { stringValue: borrowerUid }, token: { stringValue: "forged" } },
      }),
    });
    expect(directWrite.status).to.equal(403);
  });

  it("2. Blocks cross-user token unregistration and allows owner token removal on logout", async () => {
    const hijack = await callCallable(
      "unregisterFcmToken",
      { token: fcmTokenBorrower },
      outsiderToken
    );
    expect(hijack.status).to.equal(403);

    // Token still exists
    const stillExists = await db.collection("fcmTokens").doc(registeredBorrowerTokenId).get();
    expect(stillExists.exists).to.equal(true);

    // Owner unregisters their own token (logout flow)
    const logoutUnreg = await callCallable(
      "unregisterFcmToken",
      { token: fcmTokenBorrower },
      borrowerToken
    );
    expect(logoutUnreg.status).to.equal(200);
    expect(logoutUnreg.body.result.removedCount).to.equal(1);

    const afterDelete = await db.collection("fcmTokens").doc(registeredBorrowerTokenId).get();
    expect(afterDelete.exists).to.equal(false);

    // Re-register borrower token for downstream notification push tests
    const reReg = await callCallable(
      "registerFcmToken",
      { token: fcmTokenBorrower, platform: "ANDROID" },
      borrowerToken
    );
    expect(reReg.status).to.equal(200);
  });

  it("3. Sanitizes private OTPs, Aadhaar/PAN IDs, and payment secrets in notifications", async () => {
    const res = await callCallable(
      "sendBookingNotification",
      {
        bookingId: bookingHandoverId,
        targetRole: "BORROWER",
        eventType: "BOOKING_UPDATE",
        subject: "Pickup Ready OTP: 482910",
        body: "Use passcode 991122 with Aadhaar 1234 5678 9012, PAN ABCDE1234F, key rzp_test_secretKey99.",
        dedupeKey: "p14_privacy_test_1",
      },
      ownerToken
    );
    expect(res.status).to.equal(200);
    const dispatched = res.body.result.dispatched[0];
    expect(dispatched.created).to.equal(true);

    const notifDoc = await db.collection("notifications").doc(dispatched.notificationId).get();
    expect(notifDoc.exists).to.equal(true);
    const data = notifDoc.data()!;

    expect(data.subject).to.not.include("482910");
    expect(data.subject).to.include("[REDACTED]");
    expect(data.body).to.not.include("991122");
    expect(data.body).to.not.include("1234 5678 9012");
    expect(data.body).to.not.include("ABCDE1234F");
    expect(data.body).to.not.include("rzp_test_secretKey99");
    expect(data.body).to.include("[ID-REDACTED]");
    expect(data.body).to.include("[SECRET-REDACTED]");
    expect(data.pushDispatched).to.equal(true);
  });

  it("4. Enforces participant/owner authorization and deduplication on notification callables", async () => {
    // Outsider cannot trigger booking notification
    const outsiderCall = await callCallable(
      "sendBookingNotification",
      { bookingId: bookingHandoverId, subject: "Spam", body: "Spam body" },
      outsiderToken
    );
    expect(outsiderCall.status).to.equal(403);

    // Borrower cannot trigger owner/admin-only return reminder or refund alert
    const borrowerReturn = await callCallable(
      "sendReturnReminder",
      { bookingId: bookingDueSoonId },
      borrowerToken
    );
    expect(borrowerReturn.status).to.equal(403);

    const borrowerRefund = await callCallable(
      "sendRefundNotification",
      { bookingId: bookingDueSoonId, refundStatus: "PROCESSED", amountPaise: 100000 },
      borrowerToken
    );
    expect(borrowerRefund.status).to.equal(403);

    // Owner triggers payment notification with dedupeKey -> first creates, second deduplicates
    const pay1 = await callCallable(
      "sendPaymentNotification",
      { bookingId: bookingHandoverId, paymentStatus: "CAPTURED", dedupeKey: "p14_pay_dedupe_1" },
      ownerToken
    );
    expect(pay1.status).to.equal(200);
    expect(pay1.body.result.created).to.equal(true);

    const pay2 = await callCallable(
      "sendPaymentNotification",
      { bookingId: bookingHandoverId, paymentStatus: "CAPTURED", dedupeKey: "p14_pay_dedupe_1" },
      ownerToken
    );
    expect(pay2.status).to.equal(200);
    expect(pay2.body.result.created).to.equal(false);
    expect(pay2.body.result.notificationId).to.equal(pay1.body.result.notificationId);

    // Owner triggers refund notification with dedupeKey -> deduplicates cleanly
    const ref1 = await callCallable(
      "sendRefundNotification",
      { bookingId: bookingDueSoonId, refundStatus: "COMPLETED", amountPaise: 250000, dedupeKey: "p14_ref_dedupe_1" },
      ownerToken
    );
    expect(ref1.status).to.equal(200);
    expect(ref1.body.result.created).to.equal(true);

    const ref2 = await callCallable(
      "sendRefundNotification",
      { bookingId: bookingDueSoonId, refundStatus: "COMPLETED", amountPaise: 250000, dedupeKey: "p14_ref_dedupe_1" },
      ownerToken
    );
    expect(ref2.status).to.equal(200);
    expect(ref2.body.result.created).to.equal(false);
  });

  it("5. Runs scheduled rental tasks (reminders, overdue monitoring, challenge cleanup, reconciliation) idempotently", async () => {
    // Non-admin cannot invoke manual scheduler runner
    const nonAdminRun = await callCallable("runScheduledRentalTasksNow", {}, borrowerToken);
    expect(nonAdminRun.status).to.equal(403);

    // Active admin invokes scheduled rental tasks engine
    const firstRun = await callCallable("runScheduledRentalTasksNow", {}, adminToken);
    expect(firstRun.status).to.equal(200);
    const res1 = firstRun.body.result;
    expect(res1.success).to.equal(true);
    expect(res1.handoverRemindersSent).to.be.at.least(2); // taker + owner for bookingHandoverId
    expect(res1.returnRemindersSent).to.be.at.least(1); // taker for bookingDueSoonId
    expect(res1.overdueAlertsSent).to.be.at.least(2); // taker + owner for bookingOverdueId
    expect(res1.expiredChallengesCleaned).to.be.at.least(2); // expired handover + return challenge
    expect(res1.stalePendingRefundsFound).to.be.at.least(1);
    expect(res1.stalePendingSettlementsFound).to.be.at.least(1);

    // Verify overdue flag persisted on booking
    const overdueDoc = await db.collection("bookings").doc(bookingOverdueId).get();
    expect(overdueDoc.data()?.isOverdueFlagged).to.equal(true);

    // Verify expired challenges were deleted while fresh challenges remain intact
    const [expHc, freshHc, expRc, freshRc] = await Promise.all([
      db.collection("handoverChallenges").doc(expiredHandoverChallengeId).get(),
      db.collection("handoverChallenges").doc(freshHandoverChallengeId).get(),
      db.collection("returnChallenges").doc(expiredReturnChallengeId).get(),
      db.collection("returnChallenges").doc(freshReturnChallengeId).get(),
    ]);
    expect(expHc.exists).to.equal(false);
    expect(freshHc.exists).to.equal(true);
    expect(expRc.exists).to.equal(false);
    expect(freshRc.exists).to.equal(true);

    // Second immediate run MUST NOT duplicate handover/return/overdue notifications
    const secondRun = await callCallable("runScheduledRentalTasksNow", {}, adminToken);
    expect(secondRun.status).to.equal(200);
    const res2 = secondRun.body.result;
    expect(res2.handoverRemindersSent).to.equal(0);
    expect(res2.returnRemindersSent).to.equal(0);
    expect(res2.overdueAlertsSent).to.equal(0);
    expect(res2.expiredChallengesCleaned).to.equal(0);
  });
});
