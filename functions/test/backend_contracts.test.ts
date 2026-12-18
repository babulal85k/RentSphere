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
    // ignore if missing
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

describe("Phase 3 — Repaired Rental Backend Authorization & Contract Suite", () => {
  const borrowerUid = "p3_borrower_1";
  const ownerUid = "p3_owner_1";
  const strangerUid = "p3_stranger_1";
  let borrowerToken = "";
  let ownerToken = "";
  let strangerToken = "";
  const itemId = "p3_item_camera";

  before(async () => {
    borrowerToken = await getIdTokenForUid(borrowerUid, "p3borrower@test.com");
    ownerToken = await getIdTokenForUid(ownerUid, "p3owner@test.com");
    strangerToken = await getIdTokenForUid(strangerUid, "p3stranger@test.com");

    await db.collection("users").doc(borrowerUid).set({
      uid: borrowerUid,
      fullName: "P3 Borrower",
      email: "p3borrower@test.com",
      role: "TAKER",
      status: "ACTIVE",
      isBanned: false,
    });
    await db.collection("users").doc(ownerUid).set({
      uid: ownerUid,
      fullName: "P3 Owner",
      email: "p3owner@test.com",
      role: "RENTER",
      status: "ACTIVE",
      isBanned: false,
    });
    await db.collection("users").doc(strangerUid).set({
      uid: strangerUid,
      fullName: "P3 Stranger",
      email: "p3stranger@test.com",
      role: "TAKER",
      status: "ACTIVE",
      isBanned: false,
    });

    await db.collection("items").doc(itemId).set({
      id: itemId,
      ownerId: ownerUid,
      ownerEmail: "p3owner@test.com",
      title: "Canon EOS R5",
      dailyRateInr: 2000,
      dailyRatePaise: 200000,
      securityDepositInr: 5000,
      securityDepositPaise: 500000,
      approvedByAdmin: true,
      moderationStatus: "APPROVED",
      isAvailable: true,
      inventoryStatus: "ACTIVE",
      totalStock: 2,
      underMaintenanceStock: 0,
      damagedUnavailableStock: 0,
      allowCustomerPickup: true,
      allowVendorDelivery: true,
      serviceablePinCodes: ["400001"],
      vendorDeliveryFeeInr: 100,
      latitude: 18.9388,
      longitude: 72.8354,
    });
  });

  it("rejects unauthenticated calls to all protected return and settlement endpoints", async () => {
    const checks = await Promise.all([
      callCallable("approveReturnRequest", { returnRequestId: "rr_missing" }),
      callCallable("scheduleReturn", { returnRequestId: "rr_missing" }),
      callCallable("assignReturnPickup", { returnRequestId: "rr_missing", staffId: "s1", staffName: "Staff" }),
      callCallable("scanReturnQR", { returnRequestId: "rr_missing", qrToken: "tok" }),
      callCallable("verifyReturnOTP", { returnRequestId: "rr_missing", enteredOtp: "123456" }),
      callCallable("submitReturnInspection", { returnRequestId: "rr_missing", condition: "same_condition" }),
      callCallable("processDepositRefund", { bookingId: "b_missing" }),
    ]);

    for (const res of checks) {
      expect(res.status).to.equal(401);
      expect(res.body.error?.status).to.equal("UNAUTHENTICATED");
    }
  });

  let sharedBookingId = "";
  let sharedReturnRequestId = "";

  it("enforces pricing/booking contracts, idempotency, and handover OTP/QR authorization", async () => {
    const priceRes = await callCallable("calculateBookingPrice", {
      itemId,
      durationMode: "TWENTY_FOUR_HOUR_PERIODS",
      numberOfPeriods: 3,
      quantity: 1,
    });
    expect(priceRes.status).to.equal(200);
    expect(priceRes.body.result.taxesPaise).to.be.a("number");
    expect(priceRes.body.result.grandTotalPaise).to.be.greaterThan(0);

    const selfBookRes = await callCallable(
      "createRentalBooking",
      {
        itemId,
        durationMode: "TWENTY_FOUR_HOUR_PERIODS",
        numberOfPeriods: 2,
        deliveryMethod: "CUSTOMER_PICKUP",
        returnMethod: "CUSTOMER_DROP_OFF",
      },
      ownerToken
    );
    expect(selfBookRes.status).to.equal(400);

    const idempotencyKey = `idem_${Date.now()}`;
    const bookRes = await callCallable(
      "createRentalBooking",
      {
        itemId,
        durationMode: "TWENTY_FOUR_HOUR_PERIODS",
        numberOfPeriods: 2,
        deliveryMethod: "CUSTOMER_PICKUP",
        returnMethod: "VENDOR_PICKUP",
        idempotencyKey,
      },
      borrowerToken
    );
    expect(bookRes.status).to.equal(200);
    sharedBookingId = bookRes.body.result.bookingId as string;
    expect(sharedBookingId).to.be.a("string");

    const replayRes = await callCallable(
      "createRentalBooking",
      {
        itemId,
        durationMode: "TWENTY_FOUR_HOUR_PERIODS",
        numberOfPeriods: 2,
        deliveryMethod: "CUSTOMER_PICKUP",
        returnMethod: "VENDOR_PICKUP",
        idempotencyKey,
      },
      borrowerToken
    );
    expect(replayRes.status).to.equal(200);
    expect(replayRes.body.result.bookingId).to.equal(sharedBookingId);
    expect(replayRes.body.result.idempotentReplay).to.equal(true);

    await db.collection("bookings").doc(sharedBookingId).update({ status: "APPROVED_AWAITING_PICKUP" });

    const strangerChallenge = await callCallable("generateHandoverChallenge", { bookingId: sharedBookingId }, strangerToken);
    expect(strangerChallenge.status).to.equal(403);

    const ownerChallenge = await callCallable("generateHandoverChallenge", { bookingId: sharedBookingId }, ownerToken);
    expect(ownerChallenge.status).to.equal(200);
    expect(ownerChallenge.body.result.customerOtp).to.equal(undefined);

    const borrowerChallenge = await callCallable("generateHandoverChallenge", { bookingId: sharedBookingId }, borrowerToken);
    expect(borrowerChallenge.status).to.equal(200);
    const { qrToken, customerOtp } = borrowerChallenge.body.result;
    expect(customerOtp).to.be.a("string");

    const borrowerVerifyHandover = await callCallable(
      "verifyHandoverOTP",
      { bookingId: sharedBookingId, enteredOtp: customerOtp },
      borrowerToken
    );
    expect(borrowerVerifyHandover.status).to.equal(403);

    const scanHandover = await callCallable("scanHandoverQR", { bookingId: sharedBookingId, qrToken }, ownerToken);
    expect(scanHandover.status).to.equal(200);
    const verifyHandover = await callCallable("verifyHandoverOTP", { bookingId: sharedBookingId, enteredOtp: customerOtp }, ownerToken);
    expect(verifyHandover.status).to.equal(200);
    expect(verifyHandover.body.result.verified).to.equal(true);

    const confirmHandover = await callCallable(
      "confirmHandover",
      { bookingId: sharedBookingId, qrToken, enteredOtp: customerOtp, condition: "excellent", accessories: ["Battery"] },
      ownerToken
    );
    expect(confirmHandover.status).to.equal(200);
  });

  it("enforces return workflow, inspection authorization, and atomic deposit settlement", async () => {
    const reqReturn = await callCallable(
      "requestReturn",
      { bookingId: sharedBookingId, returnMethod: "VENDOR_PICKUP", pickupLocation: "Mumbai Fort" },
      borrowerToken
    );
    expect(reqReturn.status).to.equal(200);
    sharedReturnRequestId = reqReturn.body.result.returnRequestId as string;

    const borrowerApproveReturn = await callCallable("approveReturnRequest", { returnRequestId: sharedReturnRequestId }, borrowerToken);
    expect(borrowerApproveReturn.status).to.equal(403);

    const approveReturn = await callCallable("approveReturnRequest", { returnRequestId: sharedReturnRequestId }, ownerToken);
    expect(approveReturn.status).to.equal(200);

    const schedReturn = await callCallable(
      "scheduleReturn",
      { returnRequestId: sharedReturnRequestId, scheduledTimestamp: Date.now() + 3600000 },
      ownerToken
    );
    expect(schedReturn.status).to.equal(200);

    const ownerGenRet = await callCallable("generateReturnChallenge", { returnRequestId: sharedReturnRequestId }, ownerToken);
    expect(ownerGenRet.status).to.equal(200);
    expect(ownerGenRet.body.result.customerReturnOtp).to.equal(undefined);

    const borrowerGenRet = await callCallable("generateReturnChallenge", { returnRequestId: sharedReturnRequestId }, borrowerToken);
    expect(borrowerGenRet.status).to.equal(200);
    const retQrToken = borrowerGenRet.body.result.qrToken as string;
    const retOtp = borrowerGenRet.body.result.customerReturnOtp as string;

    const strangerScanRet = await callCallable(
      "scanReturnQR",
      { returnRequestId: sharedReturnRequestId, qrToken: retQrToken },
      strangerToken
    );
    expect(strangerScanRet.status).to.equal(403);

    const ownerScanRet = await callCallable(
      "scanReturnQR",
      { returnRequestId: sharedReturnRequestId, qrToken: retQrToken },
      ownerToken
    );
    expect(ownerScanRet.status).to.equal(200);

    const ownerVerifyRet = await callCallable(
      "verifyReturnOTP",
      { returnRequestId: sharedReturnRequestId, enteredOtp: retOtp },
      ownerToken
    );
    expect(ownerVerifyRet.status).to.equal(200);
    expect(ownerVerifyRet.body.result.verified).to.equal(true);

    const earlyInspection = await callCallable(
      "submitReturnInspection",
      { returnRequestId: sharedReturnRequestId, condition: "same_condition" },
      ownerToken
    );
    expect(earlyInspection.status).to.equal(400);

    const receiptRes = await callCallable(
      "confirmReturnReceipt",
      { returnRequestId: sharedReturnRequestId, qrToken: retQrToken, enteredOtp: retOtp },
      ownerToken
    );
    expect(receiptRes.status).to.equal(200);

    const borrowerInspect = await callCallable(
      "submitReturnInspection",
      { returnRequestId: sharedReturnRequestId, condition: "same_condition" },
      borrowerToken
    );
    expect(borrowerInspect.status).to.equal(403);

    const ownerInspect = await callCallable(
      "submitReturnInspection",
      { returnRequestId: sharedReturnRequestId, condition: "normal_wear", vendorNotes: "Normal use" },
      ownerToken
    );
    expect(ownerInspect.status).to.equal(200);

    const borrowerRefund = await callCallable("processDepositRefund", { bookingId: sharedBookingId }, borrowerToken);
    expect(borrowerRefund.status).to.equal(403);

    const ownerRefund = await callCallable("processDepositRefund", { bookingId: sharedBookingId }, ownerToken);
    expect(ownerRefund.status).to.equal(200);
    expect(ownerRefund.body.result.status).to.equal("COMPLETED");

    const dupRefund = await callCallable("processDepositRefund", { bookingId: sharedBookingId }, ownerToken);
    expect(dupRefund.status).to.equal(409);
  });
});
