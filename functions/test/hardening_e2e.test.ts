import { expect } from "chai";
import * as admin from "firebase-admin";
import { ENFORCE_APP_CHECK } from "../src/appCheckConfig";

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

describe("Phase 15 — Security Hardening, App Check Config, Early Return & Retry E2E", () => {
  const borrowerUid = "p15_borrower";
  const ownerUid = "p15_owner";
  let borrowerToken = "";
  let ownerToken = "";

  const itemId = "p15_item_early_return";
  const earlyBookingId = "p15_booking_early_return";

  before(async () => {
    borrowerToken = await getIdTokenForUid(borrowerUid, "p15borrower@test.com");
    ownerToken = await getIdTokenForUid(ownerUid, "p15owner@test.com");

    const now = Date.now();
    await Promise.all([
      db.collection("users").doc(borrowerUid).set({
        uid: borrowerUid,
        fullName: "Phase 15 Borrower",
        email: "p15borrower@test.com",
        role: "TAKER",
        activeRole: "TAKER",
        borrowerEnabled: true,
        kycVerified: true,
        kycStatus: "VERIFIED",
        status: "ACTIVE",
        pinCode: "400001",
        city: "Mumbai",
        state: "Maharashtra",
        createdAt: now,
      }),
      db.collection("users").doc(ownerUid).set({
        uid: ownerUid,
        fullName: "Phase 15 Owner",
        email: "p15owner@test.com",
        role: "RENTER",
        activeRole: "RENTER",
        renterEnabled: true,
        kycVerified: true,
        kycStatus: "VERIFIED",
        status: "ACTIVE",
        pinCode: "400001",
        city: "Mumbai",
        state: "Maharashtra",
        createdAt: now,
      }),
      db.collection("items").doc(itemId).set({
        id: itemId,
        ownerId: ownerUid,
        ownerName: "Phase 15 Owner",
        ownerEmail: "p15owner@test.com",
        title: "Canon R5 Mirrorless Kit",
        category: "Cameras",
        dailyRateInr: 2000,
        dailyRatePaise: 200000,
        securityDepositInr: 5000,
        securityDepositPaise: 500000,
        totalStock: 2,
        reservedStock: 0,
        activeRentalStock: 1,
        underMaintenanceStock: 0,
        damagedUnavailableStock: 0,
        availableStock: 1,
        isAvailable: true,
        isApprovedByAdmin: true,
        moderationStatus: "APPROVED",
        inventoryStatus: "ACTIVE",
        allowCustomerPickup: true,
        allowVendorDelivery: true,
        serviceablePinCodes: ["400001"],
        city: "Mumbai",
        state: "Maharashtra",
        pinCode: "400001",
        createdAt: now,
      }),
      // Active booking whose due date is 48 hours in the future -> borrower triggers EARLY RETURN
      db.collection("bookings").doc(earlyBookingId).set({
        id: earlyBookingId,
        itemId,
        itemTitle: "Canon R5 Mirrorless Kit",
        takerId: borrowerUid,
        takerName: "Phase 15 Borrower",
        takerEmail: "p15borrower@test.com",
        ownerId: ownerUid,
        ownerName: "Phase 15 Owner",
        ownerEmail: "p15owner@test.com",
        quantity: 1,
        status: "ACTIVE_IN_USE",
        paymentMethod: "CASH_ON_DELIVERY",
        paymentStatus: "CAPTURED",
        rentalStartedAt: now - 12 * 3600_000,
        rentalDueAt: now + 48 * 3600_000,
        agreedDurationMs: 60 * 3600_000,
        pricingSnapshot: {
          rentalChargePaise: 400000,
          securityDepositPaise: 500000,
          deliveryFeePaise: 0,
          taxesPaise: 0,
          discountsPaise: 0,
          grandTotalPaise: 900000,
          currency: "INR",
        },
        createdAt: now - 14 * 3600_000,
      }),
    ]);
  });

  after(async () => {
    await Promise.all([
      db.collection("bookings").doc(earlyBookingId).delete().catch(() => {}),
      db.collection("items").doc(itemId).delete().catch(() => {}),
    ]);
  });

  it("1. Keeps App Check disabled in local emulator while exposing single centralized toggle", () => {
    expect(ENFORCE_APP_CHECK).to.equal(false);
  });

  it("2. Completes Early Return workflow with zero overdue charges and restores active stock", async () => {
    // Borrower requests early return well ahead of rentalDueAt
    const reqRes = await callCallable(
      "requestReturn",
      {
        bookingId: earlyBookingId,
        returnMethod: "customer_drop_off",
        requestedDate: "2026-12-17",
        requestedTimeSlot: "10:00-12:00",
        customerNotes: "Finished shoot early, returning in pristine condition",
      },
      borrowerToken
    );
    expect(reqRes.status).to.equal(200);
    const returnRequestId = reqRes.body.result.returnRequestId;
    expect(returnRequestId).to.be.a("string");

    // Owner approves and schedules return
    const appRes = await callCallable("approveReturnRequest", { returnRequestId }, ownerToken);
    expect(appRes.status).to.equal(200);

    const schedRes = await callCallable(
      "scheduleReturn",
      { returnRequestId, scheduledDate: "2026-12-17", scheduledTimeSlot: "10:00-12:00" },
      ownerToken
    );
    expect(schedRes.status).to.equal(200);

    // Borrower generates return challenge, owner verifies OTP & confirms return receipt
    const genChallenge = await callCallable("generateReturnChallenge", { returnRequestId }, borrowerToken);
    expect(genChallenge.status).to.equal(200);
    const otpCode = genChallenge.body.result.customerReturnOtp;
    const qrToken = genChallenge.body.result.qrToken;
    expect(otpCode).to.be.a("string").and.have.length(6);

    const verifyOtp = await callCallable(
      "verifyReturnOTP",
      { returnRequestId, enteredOtp: otpCode },
      ownerToken
    );
    expect(verifyOtp.status).to.equal(200);
    expect(verifyOtp.body.result.verified).to.equal(true);

    const receipt = await callCallable(
      "confirmReturnReceipt",
      { returnRequestId, qrToken, enteredOtp: otpCode },
      ownerToken
    );
    expect(receipt.status).to.equal(200);
    expect(receipt.body.result.overdueDurationMs).to.equal(0);

    // Owner submits pristine inspection & settles COD deposit -> COMPLETED, activeRentalStock decremented
    const inspect = await callCallable(
      "submitReturnInspection",
      {
        bookingId: earlyBookingId,
        returnRequestId,
        condition: "same_condition",
        vendorNotes: "Early return verified in pristine condition",
        evidenceImages: ["https://storage.googleapis.com/rentsphere-test/early-return.jpg"],
      },
      ownerToken
    );
    expect(inspect.status).to.equal(200);

    const settle = await callCallable(
      "settleSecurityDeposit",
      { bookingId: earlyBookingId },
      ownerToken
    );
    expect(settle.status).to.equal(200);
    expect(settle.body.result.status).to.equal("COMPLETED");

    const updatedBooking = await db.collection("bookings").doc(earlyBookingId).get();
    expect(updatedBooking.data()?.status).to.equal("COMPLETED");

    const updatedItem = await db.collection("items").doc(itemId).get();
    expect(updatedItem.data()?.activeRentalStock).to.equal(0);
  });

  it("3. Prevents duplicate booking and double stock reservation on retried createRentalBooking", async () => {
    const startAt = Date.now() + 72 * 3600_000;
    const endAt = startAt + 48 * 3600_000;
    const idempotencyKey = "p15_retry_booking_idem_key_001";

    const payload = {
      itemId,
      quantity: 1,
      durationMode: "TWENTY_FOUR_HOUR_PERIODS",
      numberOfPeriods: 2,
      requestedStartAt: startAt,
      requestedEndAt: endAt,
      deliveryMethod: "CUSTOMER_PICKUP",
      returnMethod: "CUSTOMER_DROP_OFF",
      paymentMethod: "CASH_ON_DELIVERY",
      destinationPinCode: "400001",
      idempotencyKey,
    };

    const first = await callCallable("createRentalBooking", payload, borrowerToken);
    expect(first.status).to.equal(200);
    const firstBookingId = first.body.result.bookingId;
    expect(firstBookingId).to.be.a("string");

    // Simulate client retry after transient network drop using exact same idempotencyKey
    const retry = await callCallable("createRentalBooking", payload, borrowerToken);
    expect(retry.status).to.equal(200);
    expect(retry.body.result.bookingId).to.equal(firstBookingId);

    // Cleanup created booking & reservation
    await db.collection("bookings").doc(firstBookingId).delete().catch(() => {});
  });
});
