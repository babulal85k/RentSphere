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

describe("Phase 7 — Booking Engine, State Machine & Atomic Reservations Suite", () => {
  const ownerUid = "p7_owner_1";
  const b1Uid = "p7_borrower_1";
  const b2Uid = "p7_borrower_2";
  const strangerUid = "p7_stranger_1";
  const adminUid = "p7_admin_1";

  let ownerToken = "";
  let b1Token = "";
  let b2Token = "";
  let strangerToken = "";
  let adminToken = "";

  const singleUnitItemId = "p7_single_camera";
  const unapprovedItemId = "p7_pending_lens";

  before(async () => {
    ownerToken = await getIdTokenForUid(ownerUid, "p7owner@test.com");
    b1Token = await getIdTokenForUid(b1Uid, "p7b1@test.com");
    b2Token = await getIdTokenForUid(b2Uid, "p7b2@test.com");
    strangerToken = await getIdTokenForUid(strangerUid, "p7stranger@test.com");
    adminToken = await getIdTokenForUid(adminUid, "p7admin@test.com", { admin: true, role: "platform_admin" });

    for (const [uid, name, role] of [
      [ownerUid, "P7 Owner", "RENTER"],
      [b1Uid, "Borrower One", "TAKER"],
      [b2Uid, "Borrower Two", "TAKER"],
      [strangerUid, "Stranger", "TAKER"],
    ] as const) {
      await db.collection("users").doc(uid).set({
        uid,
        fullName: name,
        email: `${uid}@test.com`,
        role,
        activeRole: role,
        status: "ACTIVE",
        isBanned: false,
        kycVerified: true,
        kycStatus: "VERIFIED",
      });
    }

    await db.collection("adminUsers").doc(adminUid).set({
      uid: adminUid,
      email: "p7admin@test.com",
      fullName: "P7 Admin",
      role: "platform_admin",
      permissions: ["ALL_ACCESS"],
      status: "ACTIVE",
    });

    await db.collection("items").doc(singleUnitItemId).set({
      id: singleUnitItemId,
      ownerId: ownerUid,
      ownerEmail: "p7owner@test.com",
      title: "Leica Q3",
      dailyRateInr: 4000,
      securityDepositInr: 10000,
      totalStock: 1,
      reservedStock: 0,
      activeRentalStock: 0,
      underMaintenanceStock: 0,
      damagedUnavailableStock: 0,
      availableStock: 1,
      approvedByAdmin: true,
      moderationStatus: "APPROVED",
      isAvailable: true,
      inventoryStatus: "ACTIVE",
      allowCustomerPickup: true,
      allowVendorDelivery: true,
      serviceablePinCodes: ["411001"],
      rentalSettings: {
        supportedDurationModes: ["fixed_date_time", "twenty_four_hour_periods"],
        defaultDurationMode: "twenty_four_hour_periods",
        minimumDurationHours: 24,
        maximumDurationHours: 720,
        minimumPeriods: 1,
        maximumPeriods: 30,
        bufferHours: 0,
        minimumAdvanceBookingHours: 0,
        maximumAdvanceBookingDays: 90,
      },
    });

    await db.collection("items").doc(unapprovedItemId).set({
      id: unapprovedItemId,
      ownerId: ownerUid,
      title: "Pending 50mm Lens",
      dailyRateInr: 800,
      securityDepositInr: 2000,
      totalStock: 1,
      approvedByAdmin: false,
      moderationStatus: "PENDING_REVIEW",
      isAvailable: false,
      inventoryStatus: "ACTIVE",
    });
  });

  it("blocks booking unapproved items in validateBooking & createRentalBooking", async () => {
    const startAt = Date.now() + 3600_000;
    const endAt = startAt + 24 * 3600_000;
    const valRes = await callCallable(
      "validateBooking",
      {
        itemId: unapprovedItemId,
        durationMode: "twenty_four_hour_periods",
        requestedStartAt: startAt,
        requestedEndAt: endAt,
        numberOfPeriods: 1,
        deliveryMethod: "CUSTOMER_PICKUP",
      },
      b1Token
    );
    expect(valRes.status).to.equal(400);

    const okVal = await callCallable(
      "validateBooking",
      {
        itemId: singleUnitItemId,
        durationMode: "twenty_four_hour_periods",
        requestedStartAt: startAt,
        requestedEndAt: endAt,
        numberOfPeriods: 1,
        deliveryMethod: "CUSTOMER_PICKUP",
      },
      b1Token
    );
    expect(okVal.status).to.equal(200);
    expect(okVal.body.result.valid).to.equal(true);
    expect(okVal.body.result.availableUnits).to.equal(1);
  });

  it("prevents concurrent double-booking of the last remaining unit (1 succeeds, 1 fails)", async () => {
    const startAt = Date.now() + 7200_000;
    const endAt = startAt + 48 * 3600_000;
    const reqPayload = {
      itemId: singleUnitItemId,
      durationMode: "twenty_four_hour_periods",
      requestedStartAt: startAt,
      requestedEndAt: endAt,
      numberOfPeriods: 2,
      deliveryMethod: "CUSTOMER_PICKUP",
      returnMethod: "CUSTOMER_DROP_OFF",
      paymentMethod: "CASH_ON_DELIVERY",
    };

    const [r1, r2] = await Promise.all([
      callCallable("createRentalBooking", reqPayload, b1Token),
      callCallable("createRentalBooking", reqPayload, b2Token),
    ]);

    const statuses = [r1.status, r2.status].sort();
    expect(statuses).to.deep.equal([200, 400]);

    const winner = r1.status === 200 ? r1.body.result : r2.body.result;
    const winnerBookingId = winner.bookingId as string;

    // Verify reservation & stock update exist
    const resSnap = await db.collection("inventoryReservations").doc(winnerBookingId).get();
    expect(resSnap.exists).to.equal(true);
    expect(resSnap.data()?.status).to.equal("RESERVED");

    const itemAfter = (await db.collection("items").doc(singleUnitItemId).get()).data()!;
    expect(itemAfter.reservedStock).to.equal(1);
    expect(itemAfter.availableStock).to.equal(0);

    // Clean up winner via approve -> cancel so subsequent tests can use item
    const winnerToken = r1.status === 200 ? b1Token : b2Token;
    const approveRes = await callCallable("approveRentalBooking", { bookingId: winnerBookingId }, ownerToken);
    expect(approveRes.status).to.equal(200);
    expect(approveRes.body.result.status).to.equal("APPROVED_AWAITING_PICKUP");

    // Invalid transition check: cannot decline an already APPROVED_AWAITING_PICKUP booking
    const invalidDecline = await callCallable(
      "declineRentalBooking",
      { bookingId: winnerBookingId, reason: "Late decline" },
      ownerToken
    );
    expect(invalidDecline.status).to.equal(400);

    // Cancel before handover -> releases reservation & restores stock
    const cancelRes = await callCallable(
      "cancelRentalBooking",
      { bookingId: winnerBookingId, reason: "Plans changed" },
      winnerToken
    );
    expect(cancelRes.status).to.equal(200);
    expect(cancelRes.body.result.status).to.equal("CANCELLED");

    const itemRestored = (await db.collection("items").doc(singleUnitItemId).get()).data()!;
    expect(itemRestored.reservedStock).to.equal(0);
    expect(itemRestored.availableStock).to.equal(1);

    // Verify timeline events and authorization guard
    const strangerTimeline = await callCallable("getBookingTimeline", { bookingId: winnerBookingId }, strangerToken);
    expect(strangerTimeline.status).to.equal(403);

    const detailsRes = await callCallable("getBookingDetails", { bookingId: winnerBookingId }, winnerToken);
    expect(detailsRes.status).to.equal(200);
    expect(detailsRes.body.result.booking.pickupOtp).to.equal(undefined);
    expect(detailsRes.body.result.timeline.map((e: any) => e.eventType)).to.deep.equal([
      "BOOKING_CREATED",
      "BOOKING_APPROVED",
      "BOOKING_CANCELLED",
    ]);
  });

  it("enforces owner decline release and automatic PENDING_PAYMENT reservation expiry", async () => {
    const startAt = Date.now() + 5 * 86400_000;
    const endAt = startAt + 24 * 3600_000;

    // 1. Test owner decline
    const bReq = await callCallable(
      "createRentalBooking",
      {
        itemId: singleUnitItemId,
        durationMode: "twenty_four_hour_periods",
        requestedStartAt: startAt,
        requestedEndAt: endAt,
        numberOfPeriods: 1,
        deliveryMethod: "CUSTOMER_PICKUP",
        paymentMethod: "CASH_ON_DELIVERY",
      },
      b1Token
    );
    expect(bReq.status).to.equal(200);
    const declineBookingId = bReq.body.result.bookingId as string;

    // Borrower cannot approve their own booking
    const unauthApprove = await callCallable("approveRentalBooking", { bookingId: declineBookingId }, b1Token);
    expect(unauthApprove.status).to.equal(403);

    const decRes = await callCallable(
      "declineRentalBooking",
      { bookingId: declineBookingId, reason: "Maintenance scheduled" },
      ownerToken
    );
    expect(decRes.status).to.equal(200);
    expect(decRes.body.result.status).to.equal("DECLINED");

    // 2. Test PENDING_PAYMENT TTL expiry
    const payBookingRes = await callCallable(
      "createRentalBooking",
      {
        itemId: singleUnitItemId,
        durationMode: "twenty_four_hour_periods",
        requestedStartAt: startAt,
        requestedEndAt: endAt,
        numberOfPeriods: 1,
        deliveryMethod: "CUSTOMER_PICKUP",
        paymentMethod: "ONLINE_ESCROW",
        requirePaymentBeforeApproval: true,
      },
      b2Token
    );
    expect(payBookingRes.status).to.equal(200);
    const payBookingId = payBookingRes.body.result.bookingId as string;
    expect(payBookingRes.body.result.booking.status).to.equal("PENDING_PAYMENT");

    // Backdate expiresAt to simulate TTL expiry
    const expiredTs = Date.now() - 10_000;
    await db.collection("inventoryReservations").doc(payBookingId).update({ expiresAt: expiredTs });
    await db.collection("bookings").doc(payBookingId).update({ reservationExpiresAt: expiredTs });

    const expRun = await callCallable("expireStaleReservationsNow", {}, adminToken);
    expect(expRun.status).to.equal(200);
    expect(expRun.body.result.expiredCount).to.be.greaterThanOrEqual(1);

    const expiredBooking = (await db.collection("bookings").doc(payBookingId).get()).data()!;
    expect(expiredBooking.status).to.equal("EXPIRED");

    const itemFinal = (await db.collection("items").doc(singleUnitItemId).get()).data()!;
    expect(itemFinal.reservedStock).to.equal(0);
    expect(itemFinal.availableStock).to.equal(1);
  });
});
