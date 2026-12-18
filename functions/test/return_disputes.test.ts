import { expect } from "chai";
import * as admin from "firebase-admin";
import * as crypto from "crypto";
import * as http from "http";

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
const TEST_KEY_SECRET = process.env.RAZORPAY_KEY_SECRET || "rzp_test_sandbox_secret_123";
const TEST_WEBHOOK_SECRET = process.env.RAZORPAY_WEBHOOK_SECRET || TEST_KEY_SECRET;
const SANDBOX_PORT = 5919;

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

function signWebhookPayload(rawJson: string): string {
  return crypto.createHmac("sha256", TEST_WEBHOOK_SECRET).update(rawJson).digest("hex");
}

describe("Phase 12 — Return, Inspection, Deposit Settlement & Dispute Arbitration Suite", () => {
  const borrowerUid = "p12_borrower_1";
  const ownerUid = "p12_owner_1";
  const outsiderUid = "p12_outsider_1";
  const adminUid = "p12_admin_1";

  let borrowerToken = "";
  let ownerToken = "";
  let outsiderToken = "";
  let adminToken = "";

  const itemId = "p12_drone_kit";
  const bookingDisputeId = "p12_booking_dispute";
  const bookingAsyncRefundId = "p12_booking_async";

  let sandboxServer: http.Server;
  let refundMode: "processed" | "pending" = "processed";
  let refundSeq = 1;

  before(async () => {
    sandboxServer = http.createServer((req, res) => {
      const chunks: Buffer[] = [];
      req.on("data", (c) => chunks.push(c));
      req.on("end", () => {
        const raw = Buffer.concat(chunks).toString("utf8");
        const body = raw ? JSON.parse(raw) : {};
        const url = (req.url || "").replace(/^\/v1/, "");

        if (req.method === "POST" && url.endsWith("/refund")) {
          const payId = url.split("/")[2] || "pay_p12";
          const refId = `rfnd_p12_${refundSeq++}`;
          res.writeHead(200, { "Content-Type": "application/json" });
          res.end(
            JSON.stringify({
              id: refId,
              payment_id: payId,
              amount: body.amount,
              currency: "INR",
              status: refundMode,
            })
          );
          return;
        }
        res.writeHead(404, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ error: { description: `Unhandled mock route ${url}` } }));
      });
    });

    await new Promise<void>((resolve) => sandboxServer.listen(SANDBOX_PORT, "127.0.0.1", () => resolve()));

    borrowerToken = await getIdTokenForUid(borrowerUid, "p12borrower@test.com");
    ownerToken = await getIdTokenForUid(ownerUid, "p12owner@test.com");
    outsiderToken = await getIdTokenForUid(outsiderUid, "p12outsider@test.com");
    adminToken = await getIdTokenForUid(adminUid, "p12admin@test.com", { admin: true, role: "platform_admin" });

    const now = Date.now();
    const handoverAt = now - 24 * 3600_000;
    const dueAt = now + 24 * 3600_000;

    await Promise.all([
      db.collection("adminUsers").doc(adminUid).set({
        uid: adminUid,
        email: "p12admin@test.com",
        status: "ACTIVE",
        role: "PLATFORM_ADMIN",
      }),
      db.collection("users").doc(borrowerUid).set({
        uid: borrowerUid,
        fullName: "Phase12 Borrower",
        email: "p12borrower@test.com",
        role: "TAKER",
        activeRole: "TAKER",
        status: "ACTIVE",
        isBanned: false,
        kycVerified: true,
        kycStatus: "VERIFIED",
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("users").doc(ownerUid).set({
        uid: ownerUid,
        fullName: "Phase12 Owner",
        email: "p12owner@test.com",
        role: "RENTER",
        activeRole: "RENTER",
        renterEnabled: true,
        status: "ACTIVE",
        isBanned: false,
        kycVerified: true,
        kycStatus: "VERIFIED",
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("users").doc(outsiderUid).set({
        uid: outsiderUid,
        fullName: "Phase12 Outsider",
        email: "p12outsider@test.com",
        role: "TAKER",
        activeRole: "TAKER",
        status: "ACTIVE",
        isBanned: false,
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("items").doc(itemId).set({
        id: itemId,
        ownerId: ownerUid,
        title: "DJI Mavic 3 Pro Kit",
        category: "Drones",
        status: "APPROVED",
        listingStatus: "APPROVED",
        isApproved: true,
        isAvailable: true,
        totalStock: 3,
        reservedStock: 0,
        activeRentalStock: 2,
        underMaintenanceStock: 0,
        damagedUnavailableStock: 0,
        availableStock: 1,
        dailyRateInr: 2000,
        depositInr: 3000,
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("handoverRecords").doc("hr_p12_dispute").set({
        id: "hr_p12_dispute",
        bookingId: bookingDisputeId,
        vendorId: ownerUid,
        customerId: borrowerUid,
        productCondition: "EXCELLENT",
        status: "completed",
        createdAt: handoverAt,
      }),
      db.collection("bookings").doc(bookingDisputeId).set({
        id: bookingDisputeId,
        itemId,
        itemTitle: "DJI Mavic 3 Pro Kit",
        takerId: borrowerUid,
        takerName: "Phase12 Borrower",
        takerEmail: "p12borrower@test.com",
        ownerId: ownerUid,
        ownerEmail: "p12owner@test.com",
        status: "ACTIVE_IN_USE",
        quantity: 1,
        handoverRecordId: "hr_p12_dispute",
        actualHandoverAt: handoverAt,
        rentalStartedAt: handoverAt,
        rentalDueAt: dueAt,
        rentalDurationMs: 48 * 3600_000,
        pricingSnapshot: {
          rentalChargePaise: 200000,
          securityDepositPaise: 300000,
          platformCommissionPaise: 20000,
          grandTotalPaise: 500000,
        },
        createdAt: handoverAt,
        updatedAt: now,
      }),
      db.collection("inventoryReservations").doc(bookingDisputeId).set({
        id: bookingDisputeId,
        bookingId: bookingDisputeId,
        itemId,
        ownerId: ownerUid,
        takerId: borrowerUid,
        quantity: 1,
        status: "ACTIVE_IN_USE",
        createdAt: handoverAt,
        updatedAt: now,
      }),
      db.collection("payments").doc("pay_p12_dispute").set({
        id: "pay_p12_dispute",
        bookingId: bookingDisputeId,
        takerId: borrowerUid,
        ownerId: ownerUid,
        provider: "RAZORPAY",
        gatewayOrderId: "order_p12_1",
        gatewayPaymentId: "pay_gw_p12_1",
        amountPaise: 500000,
        capturedAmountPaise: 500000,
        refundedAmountPaise: 0,
        status: "CAPTURED",
        createdAt: handoverAt,
      }),
      db.collection("securityDeposits").doc(bookingDisputeId).set({
        id: bookingDisputeId,
        bookingId: bookingDisputeId,
        takerId: borrowerUid,
        ownerId: ownerUid,
        amountPaise: 300000,
        depositMode: "COLLECTED_DEPOSIT",
        status: "HELD",
        refundedAmountPaise: 0,
        deductedAmountPaise: 0,
        createdAt: handoverAt,
      }),
      // Second booking for async refund pending -> webhook settlement completion test
      db.collection("bookings").doc(bookingAsyncRefundId).set({
        id: bookingAsyncRefundId,
        itemId,
        itemTitle: "DJI Mavic 3 Pro Kit",
        takerId: borrowerUid,
        takerName: "Phase12 Borrower",
        takerEmail: "p12borrower@test.com",
        ownerId: ownerUid,
        ownerEmail: "p12owner@test.com",
        status: "RETURN_INSPECTED",
        inspectionCondition: "normal_wear",
        claimAmountPaise: 0,
        lateFeePaise: 0,
        quantity: 1,
        pricingSnapshot: {
          rentalChargePaise: 200000,
          securityDepositPaise: 300000,
          platformCommissionPaise: 20000,
          grandTotalPaise: 500000,
        },
        createdAt: handoverAt,
        updatedAt: now,
      }),
      db.collection("inventoryReservations").doc(bookingAsyncRefundId).set({
        id: bookingAsyncRefundId,
        bookingId: bookingAsyncRefundId,
        itemId,
        ownerId: ownerUid,
        takerId: borrowerUid,
        quantity: 1,
        status: "RETURN_RECEIVED",
        createdAt: handoverAt,
        updatedAt: now,
      }),
      db.collection("payments").doc("pay_p12_async").set({
        id: "pay_p12_async",
        bookingId: bookingAsyncRefundId,
        takerId: borrowerUid,
        ownerId: ownerUid,
        provider: "RAZORPAY",
        gatewayOrderId: "order_p12_2",
        gatewayPaymentId: "pay_gw_p12_2",
        amountPaise: 500000,
        capturedAmountPaise: 500000,
        refundedAmountPaise: 0,
        status: "CAPTURED",
        createdAt: handoverAt,
      }),
      db.collection("securityDeposits").doc(bookingAsyncRefundId).set({
        id: bookingAsyncRefundId,
        bookingId: bookingAsyncRefundId,
        takerId: borrowerUid,
        ownerId: ownerUid,
        amountPaise: 300000,
        depositMode: "COLLECTED_DEPOSIT",
        status: "HELD",
        refundedAmountPaise: 0,
        deductedAmountPaise: 0,
        createdAt: handoverAt,
      }),
    ]);
  });

  after(async () => {
    await new Promise<void>((resolve) => sandboxServer.close(() => resolve()));
  });

  it("executes return OTP/QR receipt verification, links handover beforeCondition in inspection, and allows participant reads", async () => {
    const reqRes = await callCallable(
      "requestReturn",
      { bookingId: bookingDisputeId, returnMethod: "VENDOR_PICKUP", pickupLocation: "Bengaluru" },
      borrowerToken
    );
    expect(reqRes.status).to.equal(200);
    const returnRequestId = reqRes.body.result.returnRequestId as string;

    const appRes = await callCallable("approveReturnRequest", { returnRequestId }, ownerToken);
    expect(appRes.status).to.equal(200);

    const schedRes = await callCallable(
      "scheduleReturn",
      { returnRequestId, scheduledTimestamp: Date.now() + 1800_000 },
      ownerToken
    );
    expect(schedRes.status).to.equal(200);

    const chRes = await callCallable("generateReturnChallenge", { returnRequestId }, borrowerToken);
    expect(chRes.status).to.equal(200);
    const qrToken = chRes.body.result.qrToken as string;
    const returnOtp = chRes.body.result.customerReturnOtp as string;

    // Wrong OTP on confirmReturnReceipt rejected with 403 and increments attemptCount
    const wrongReceipt = await callCallable(
      "confirmReturnReceipt",
      { returnRequestId, qrToken, enteredOtp: "000000" },
      ownerToken
    );
    expect(wrongReceipt.status).to.equal(403);
    const chSnapAfterWrong = await db.collection("returnChallenges").doc(returnRequestId).get();
    expect(chSnapAfterWrong.data()?.attemptCount).to.equal(1);

    // Valid OTP+QR transitions booking to RETURN_RECEIVED
    const receiptRes = await callCallable(
      "confirmReturnReceipt",
      { returnRequestId, qrToken, enteredOtp: returnOtp },
      ownerToken
    );
    expect(receiptRes.status).to.equal(200);
    expect(receiptRes.body.result.bookingId).to.equal(bookingDisputeId);

    // Owner submits return inspection with ₹1,500 minor damage claim & photo evidence
    const inspRes = await callCallable(
      "submitReturnInspection",
      {
        returnRequestId,
        condition: "minor_damage",
        missingAccessories: ["Propeller guard"],
        evidenceImages: ["https://storage.googleapis.com/test/ret_dmg1.jpg"],
        vendorNotes: "Hairline crack on front arm and missing guard",
        claimAmountPaise: 150000,
      },
      ownerToken
    );
    expect(inspRes.status).to.equal(200);
    const inspection = inspRes.body.result.inspection;
    expect(inspection.beforeCondition).to.equal("EXCELLENT");
    expect(inspection.claimAmountPaise).to.equal(150000);
    expect(inspection.takerId).to.equal(borrowerUid);
    expect(inspection.ownerId).to.equal(ownerUid);

    // Both borrower & owner can read the inspection via Firestore rules, outsider cannot
    const borrowerRead = await fetch(`${FIRESTORE_REST_BASE}/returnInspections/${inspection.id}`, {
      headers: { Authorization: `Bearer ${borrowerToken}` },
    });
    expect(borrowerRead.status).to.equal(200);

    const outsiderRead = await fetch(`${FIRESTORE_REST_BASE}/returnInspections/${inspection.id}`, {
      headers: { Authorization: `Bearer ${outsiderToken}` },
    });
    expect(outsiderRead.status).to.equal(403);

    // Borrower contests inspection
    const contestRes = await callCallable(
      "respondToReturnInspection",
      { inspectionId: inspection.id, decision: "CONTESTED", notes: "Propeller guard was never packed at handover" },
      borrowerToken
    );
    expect(contestRes.status).to.equal(200);
  });

  it("blocks automatic deposit deductions during open disputes, tracks multi-party evidence, and enforces admin-only resolution", async () => {
    // Borrower opens formal dispute
    const openRes = await callCallable(
      "createDispute",
      {
        bookingId: bookingDisputeId,
        category: "DAMAGE_CLAIM",
        reason: "Contested damage claim amount",
        description: "Crack pre-dated pickup and ₹1,500 claim is excessive",
        disputedAmountPaise: 150000,
        evidenceImages: ["https://storage.googleapis.com/test/borrower_proof1.jpg"],
      },
      borrowerToken
    );
    expect(openRes.status).to.equal(200);
    const disputeId = openRes.body.result.disputeId as string;

    // Duplicate open dispute blocked
    const dupRes = await callCallable(
      "createDispute",
      { bookingId: bookingDisputeId, category: "DAMAGE_CLAIM", reason: "Dup", disputedAmountPaise: 50000 },
      ownerToken
    );
    expect(dupRes.status).to.equal(409);

    // Deposit settlement blocked while dispute is OPEN
    const blockedSettle = await callCallable("settleSecurityDeposit", { bookingId: bookingDisputeId }, ownerToken);
    expect(blockedSettle.status).to.equal(400);

    const blockedLegacy = await callCallable("processDepositRefund", { bookingId: bookingDisputeId }, ownerToken);
    expect(blockedLegacy.status).to.equal(400);

    // Owner submits formal response & counter-evidence; outsider is blocked
    const outsiderEv = await callCallable(
      "submitDisputeEvidence",
      { disputeId, notes: "Hijack attempt" },
      outsiderToken
    );
    expect(outsiderEv.status).to.equal(403);

    const ownerResp = await callCallable(
      "respondToDispute",
      {
        disputeId,
        response: "Verified pre-handover photo showed intact arm",
        evidenceImages: ["https://storage.googleapis.com/test/owner_proof2.jpg"],
      },
      ownerToken
    );
    expect(ownerResp.status).to.equal(200);

    // Non-admin cannot arbitrate
    const ownerResolve = await callCallable(
      "resolveDispute",
      {
        disputeId,
        decision: "FULL_CLAIM_TO_OWNER",
        resolutionSummary: "Self-approval attempt",
      },
      ownerToken
    );
    expect(ownerResolve.status).to.equal(403);

    // Admin arbitrates PARTIAL_DEDUCTION (₹800 = 80,000 paise)
    const adminResolve = await callCallable(
      "resolveDispute",
      {
        disputeId,
        decision: "PARTIAL_DEDUCTION",
        approvedDeductionPaise: 80000,
        resolutionSummary: "Partial guard replacement approved at ₹800; ₹2,200 refunded to borrower.",
      },
      adminToken
    );
    expect(adminResolve.status).to.equal(200);
    expect(adminResolve.body.result.approvedDeductionPaise).to.equal(80000);
    expect(adminResolve.body.result.refundToBorrowerPaise).to.equal(220000);
    expect(adminResolve.body.result.bookingStatus).to.equal("DEPOSIT_SETTLEMENT_PENDING");

    // Admin settles deposit against sandbox payment gateway (₹2,200 refund)
    refundMode = "processed";
    const settleRes = await callCallable(
      "settleSecurityDeposit",
      { bookingId: bookingDisputeId, idempotencyKey: "settle_p12_dispute_1" },
      adminToken
    );
    expect(settleRes.status).to.equal(200);
    expect(settleRes.body.result.status).to.equal("COMPLETED");
    expect(settleRes.body.result.refundedDepositPaise).to.equal(220000);
    expect(settleRes.body.result.deductedAmountPaise).to.equal(80000);

    // Stock released cleanly from activeRentalStock -> availableStock
    const itemSnap = await db.collection("items").doc(itemId).get();
    expect(itemSnap.data()?.activeRentalStock).to.equal(1);
    expect(itemSnap.data()?.availableStock).to.equal(2);
  });

  it("holds booking in DEPOSIT_SETTLEMENT_PENDING on pending gateway refund until webhook confirms completion", async () => {
    refundMode = "pending";
    const settlePending = await callCallable(
      "settleSecurityDeposit",
      { bookingId: bookingAsyncRefundId, idempotencyKey: "settle_p12_async_1" },
      ownerToken
    );
    expect(settlePending.status).to.equal(200);
    expect(settlePending.body.result.status).to.equal("DEPOSIT_SETTLEMENT_PENDING");
    expect(settlePending.body.result.refundStatus).to.equal("PENDING");
    const gwRefundId = settlePending.body.result.gatewayRefundId as string;

    // Booking must NOT prematurely show COMPLETED before webhook arrives
    const pendingBooking = await db.collection("bookings").doc(bookingAsyncRefundId).get();
    expect(pendingBooking.data()?.status).to.equal("DEPOSIT_SETTLEMENT_PENDING");

    // Signed refund.processed webhook completes settlement and releases final unit of stock
    const webhookPayload = JSON.stringify({
      event: "refund.processed",
      payload: {
        refund: {
          entity: {
            id: gwRefundId,
            payment_id: "pay_gw_p12_2",
            amount: 300000,
            status: "processed",
          },
        },
      },
    });
    const whResp = await fetch(`${FUNCTIONS_BASE}/processRefundWebhook`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "x-razorpay-signature": signWebhookPayload(webhookPayload),
        "x-razorpay-event-id": "evt_p12_refund_done_1",
      },
      body: webhookPayload,
    });
    expect(whResp.status).to.equal(200);

    const completedBooking = await db.collection("bookings").doc(bookingAsyncRefundId).get();
    expect(completedBooking.data()?.status).to.equal("COMPLETED");
    expect(completedBooking.data()?.refundedDepositPaise).to.equal(300000);

    const itemSnap = await db.collection("items").doc(itemId).get();
    expect(itemSnap.data()?.activeRentalStock).to.equal(0);
    expect(itemSnap.data()?.availableStock).to.equal(3);
  });
});
