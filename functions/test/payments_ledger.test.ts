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

// Sandbox server credentials must match those passed to emulator env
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

function hmacHex(secret: string, body: string): string {
  return crypto.createHmac("sha256", secret).update(body).digest("hex");
}

describe("Phase 8 — Payment Gateway Abstraction, Webhooks, Deposits & Balanced Ledger Suite", () => {
  let sandboxServer: http.Server;
  const mockOrders = new Map<string, any>();
  const mockPayments = new Map<string, any>();
  const mockRefunds = new Map<string, any>();
  const mockTransfers = new Map<string, any>();
  let orderCounter = 1;
  let payCounter = 1;
  let refundCounter = 1;
  let transferCounter = 1;

  const ownerUid = "p8_owner_1";
  const borrowerUid = "p8_borrower_1";
  const adminUid = "p8_admin_1";

  let ownerToken = "";
  let borrowerToken = "";
  let adminToken = "";

  const itemId = "p8_item_camera";
  let bookingOnlineId = "";
  let bookingCodId = "";
  let bookingWebhookId = "";

  before(async () => {
    // Local Razorpay v1 REST sandbox server
    sandboxServer = http.createServer((req, res) => {
      const chunks: Buffer[] = [];
      req.on("data", (c) => chunks.push(c));
      req.on("end", () => {
        const raw = Buffer.concat(chunks).toString("utf8");
        const body = raw ? JSON.parse(raw) : {};
        const url = req.url || "";

        res.setHeader("Content-Type", "application/json");

        if (req.method === "POST" && url === "/v1/orders") {
          const id = `order_test_${orderCounter++}`;
          const order = { id, amount: body.amount, currency: body.currency || "INR", status: "created", receipt: body.receipt };
          mockOrders.set(id, order);
          res.statusCode = 200;
          res.end(JSON.stringify(order));
          return;
        }

        const payMatch = url.match(/^\/v1\/payments\/([^/]+)$/);
        if (req.method === "GET" && payMatch) {
          const p = mockPayments.get(payMatch[1]);
          if (!p) {
            res.statusCode = 404;
            res.end(JSON.stringify({ error: { description: "Payment not found" } }));
            return;
          }
          res.statusCode = 200;
          res.end(JSON.stringify(p));
          return;
        }

        const refundCreateMatch = url.match(/^\/v1\/payments\/([^/]+)\/refund$/);
        if (req.method === "POST" && refundCreateMatch) {
          const payId = refundCreateMatch[1];
          const p = mockPayments.get(payId);
          if (!p) {
            res.statusCode = 404;
            res.end(JSON.stringify({ error: { description: "Payment missing" } }));
            return;
          }
          const rid = `rfnd_test_${refundCounter++}`;
          // Create pending refund so webhook confirms completion realistically
          const refundObj = { id: rid, payment_id: payId, amount: body.amount, currency: "INR", status: "pending" };
          mockRefunds.set(rid, refundObj);
          res.statusCode = 200;
          res.end(JSON.stringify(refundObj));
          return;
        }

        const refundGetMatch = url.match(/^\/v1\/payments\/([^/]+)\/refunds\/([^/]+)$/);
        if (req.method === "GET" && refundGetMatch) {
          const rf = mockRefunds.get(refundGetMatch[2]);
          res.statusCode = rf ? 200 : 404;
          res.end(JSON.stringify(rf || { error: { description: "Not found" } }));
          return;
        }

        if (req.method === "POST" && url === "/v1/transfers") {
          const tid = `trf_test_${transferCounter++}`;
          const trf = {
            id: tid,
            amount: body.amount,
            currency: body.currency || "INR",
            status: "pending",
            recipient_settlement_id: `setl_test_${tid}`,
          };
          mockTransfers.set(tid, trf);
          res.statusCode = 200;
          res.end(JSON.stringify(trf));
          return;
        }

        const transferGetMatch = url.match(/^\/v1\/transfers\/([^/]+)$/);
        if (req.method === "GET" && transferGetMatch) {
          const trf = mockTransfers.get(transferGetMatch[1]);
          res.statusCode = trf ? 200 : 404;
          res.end(JSON.stringify(trf || { error: { description: "Not found" } }));
          return;
        }

        res.statusCode = 404;
        res.end(JSON.stringify({ error: { description: `Unhandled route ${req.method} ${url}` } }));
      });
    });

    await new Promise<void>((resolve) => sandboxServer.listen(SANDBOX_PORT, "127.0.0.1", resolve));

    ownerToken = await getIdTokenForUid(ownerUid, "p8owner@test.com");
    borrowerToken = await getIdTokenForUid(borrowerUid, "p8borrower@test.com");
    adminToken = await getIdTokenForUid(adminUid, "p8admin@test.com", { admin: true, role: "platform_admin" });

    await db.collection("users").doc(ownerUid).set({
      uid: ownerUid,
      fullName: "P8 Owner",
      email: "p8owner@test.com",
      role: "RENTER",
      activeRole: "RENTER",
      status: "ACTIVE",
      isBanned: false,
      kycVerified: true,
      kycStatus: "VERIFIED",
      linkedPayoutAccountId: "acc_test_owner_001",
    });

    await db.collection("users").doc(borrowerUid).set({
      uid: borrowerUid,
      fullName: "P8 Borrower",
      email: "p8borrower@test.com",
      role: "TAKER",
      activeRole: "TAKER",
      status: "ACTIVE",
      isBanned: false,
      kycVerified: true,
      kycStatus: "VERIFIED",
    });

    await db.collection("adminUsers").doc(adminUid).set({
      uid: adminUid,
      email: "p8admin@test.com",
      fullName: "P8 Admin",
      role: "platform_admin",
      permissions: ["ALL_ACCESS"],
      status: "ACTIVE",
    });

    await db.collection("items").doc(itemId).set({
      id: itemId,
      ownerId: ownerUid,
      ownerEmail: "p8owner@test.com",
      title: "Sony A7S III",
      dailyRateInr: 2000,
      securityDepositInr: 5000,
      totalStock: 10,
      reservedStock: 0,
      activeRentalStock: 0,
      underMaintenanceStock: 0,
      damagedUnavailableStock: 0,
      availableStock: 10,
      approvedByAdmin: true,
      moderationStatus: "APPROVED",
      isAvailable: true,
      inventoryStatus: "ACTIVE",
      allowCustomerPickup: true,
      allowVendorDelivery: true,
      allowCashOnDelivery: true,
      vendorDeliveryFeeInr: 0,
    });

    // Booking 1: Online payment verified synchronously via verifyPayment
    const now = Date.now();
    const b1 = await callCallable(
      "createRentalBooking",
      {
        itemId,
        durationMode: "twenty_four_hour_periods",
        requestedStartAt: now + 3600_000,
        requestedEndAt: now + 3 * 86400_000,
        numberOfPeriods: 3,
        deliveryMethod: "CUSTOMER_PICKUP",
        paymentMethod: "ONLINE_ESCROW",
        requirePaymentBeforeApproval: true,
      },
      borrowerToken
    );
    expect(b1.status).to.equal(200);
    bookingOnlineId = b1.body.result.bookingId;

    // Booking 2: COD booking
    const b2 = await callCallable(
      "createRentalBooking",
      {
        itemId,
        durationMode: "twenty_four_hour_periods",
        requestedStartAt: now + 10 * 86400_000,
        requestedEndAt: now + 12 * 86400_000,
        numberOfPeriods: 2,
        deliveryMethod: "CUSTOMER_PICKUP",
        paymentMethod: "CASH_ON_DELIVERY",
      },
      borrowerToken
    );
    expect(b2.status).to.equal(200);
    bookingCodId = b2.body.result.bookingId;

    // Booking 3: Online payment settled via delayed webhook
    const b3 = await callCallable(
      "createRentalBooking",
      {
        itemId,
        durationMode: "twenty_four_hour_periods",
        requestedStartAt: now + 20 * 86400_000,
        requestedEndAt: now + 22 * 86400_000,
        numberOfPeriods: 2,
        deliveryMethod: "CUSTOMER_PICKUP",
        paymentMethod: "ONLINE_ESCROW",
        requirePaymentBeforeApproval: true,
      },
      borrowerToken
    );
    expect(b3.status).to.equal(200);
    bookingWebhookId = b3.body.result.bookingId;
  });

  after(async () => {
    if (sandboxServer) {
      await new Promise<void>((resolve) => sandboxServer.close(() => resolve()));
    }
  });

  it("creates server-computed payment orders (distinguishing COLLECTED_DEPOSIT for UPI and COD lifecycle)", async () => {
    const uRes = await callCallable(
      "createPaymentOrder",
      { bookingId: bookingOnlineId, paymentMethod: "ONLINE_ESCROW", paymentChannel: "UPI" },
      borrowerToken
    );
    expect(uRes.status).to.equal(200);
    expect(uRes.body.result.provider).to.equal("RAZORPAY");
    expect(uRes.body.result.depositMode).to.equal("COLLECTED_DEPOSIT");
    expect(uRes.body.result.gatewayOrderId).to.contain("order_test_");

    const depSnap = (await db.collection("securityDeposits").doc(bookingOnlineId).get()).data()!;
    expect(depSnap.depositMode).to.equal("COLLECTED_DEPOSIT");
    expect(depSnap.isAuthHoldSupported).to.equal(false);

    const codRes = await callCallable(
      "createPaymentOrder",
      { bookingId: bookingCodId, paymentMethod: "CASH_ON_DELIVERY" },
      borrowerToken
    );
    expect(codRes.status).to.equal(200);
    expect(codRes.body.result.depositMode).to.equal("COD");

    const codSnap = (await db.collection("codCollections").doc(bookingCodId).get()).data()!;
    expect(codSnap.status).to.equal("PENDING_COLLECTION");
  });

  it("rejects forged payment signatures and verifies real signature + live provider capture with balanced ledger", async () => {
    const paySnap = await db.collection("payments").where("bookingId", "==", bookingOnlineId).limit(1).get();
    const payment = paySnap.docs[0].data();
    const gatewayOrderId = payment.gatewayOrderId as string;
    const gatewayPaymentId = `pay_gw_${payCounter++}`;

    mockPayments.set(gatewayPaymentId, {
      id: gatewayPaymentId,
      order_id: gatewayOrderId,
      amount: payment.amountPaise,
      currency: "INR",
      method: "upi",
      status: "captured",
      captured: true,
      acquirer_data: { rrn: "123456789012" },
    });

    // Forged signature rejected
    const badSig = await callCallable(
      "verifyPayment",
      {
        paymentId: payment.id,
        gatewayOrderId,
        gatewayPaymentId,
        gatewaySignature: "forged_signature_000",
      },
      borrowerToken
    );
    expect(badSig.status).to.equal(403);

    // Valid signature passes & posts balanced ledger group
    const validSig = hmacHex(TEST_KEY_SECRET, `${gatewayOrderId}|${gatewayPaymentId}`);
    const ok = await callCallable(
      "verifyPayment",
      {
        paymentId: payment.id,
        gatewayOrderId,
        gatewayPaymentId,
        gatewaySignature: validSig,
      },
      borrowerToken
    );
    expect(ok.status).to.equal(200);
    expect(ok.body.result.status).to.equal("CAPTURED");

    const bAfter = (await db.collection("bookings").doc(bookingOnlineId).get()).data()!;
    expect(bAfter.status).to.equal("PENDING_APPROVAL");
    expect(bAfter.paymentStatus).to.equal("CAPTURED");

    // Verify formally balanced debits == credits for ledgerGroupId
    const ledSnap = await db
      .collection("ledgerEntries")
      .where("ledgerGroupId", "==", `ledgrp_cap_${payment.id}`)
      .get();
    let dr = 0;
    let cr = 0;
    ledSnap.forEach((d) => {
      const e = d.data();
      if (e.entrySide === "DEBIT") dr += e.amountPaise;
      if (e.entrySide === "CREDIT") cr += e.amountPaise;
    });
    expect(dr).to.equal(payment.amountPaise);
    expect(cr).to.equal(payment.amountPaise);
  });

  it("rejects invalid webhook signatures, processes valid webhook once, and deduplicates replay", async () => {
    const ordRes = await callCallable(
      "createPaymentOrder",
      { bookingId: bookingWebhookId, paymentMethod: "ONLINE_ESCROW", paymentChannel: "UPI" },
      borrowerToken
    );
    expect(ordRes.status).to.equal(200);
    const { paymentId, gatewayOrderId, amountPaise } = ordRes.body.result;
    const gwPayId = `pay_gw_${payCounter++}`;

    const webhookBody = JSON.stringify({
      event: "payment.captured",
      payload: {
        payment: {
          entity: {
            id: gwPayId,
            order_id: gatewayOrderId,
            amount: amountPaise,
            currency: "INR",
            method: "upi",
            status: "captured",
            acquirer_data: { upi_transaction_id: "UPI9999" },
          },
        },
      },
    });

    // Invalid webhook signature -> HTTP 400
    const badWh = await fetch(`${FUNCTIONS_BASE}/processPaymentWebhook`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "x-razorpay-signature": "bad_sig",
        "x-razorpay-event-id": "evt_unique_1",
      },
      body: webhookBody,
    });
    expect(badWh.status).to.equal(400);

    // Valid webhook -> HTTP 200, duplicate: false
    const goodSig = hmacHex(TEST_WEBHOOK_SECRET, webhookBody);
    const okWh1 = await fetch(`${FUNCTIONS_BASE}/processPaymentWebhook`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "x-razorpay-signature": goodSig,
        "x-razorpay-event-id": "evt_unique_1",
      },
      body: webhookBody,
    });
    expect(okWh1.status).to.equal(200);
    const j1 = (await okWh1.json()) as any;
    expect(j1.duplicate).to.equal(false);

    // Duplicate replay -> HTTP 200, duplicate: true
    const okWh2 = await fetch(`${FUNCTIONS_BASE}/processPaymentWebhook`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "x-razorpay-signature": goodSig,
        "x-razorpay-event-id": "evt_unique_1",
      },
      body: webhookBody,
    });
    expect(okWh2.status).to.equal(200);
    const j2 = (await okWh2.json()) as any;
    expect(j2.duplicate).to.equal(true);

    // Reconcile payment check
    mockPayments.set(gwPayId, {
      id: gwPayId,
      order_id: gatewayOrderId,
      amount: amountPaise,
      currency: "INR",
      method: "upi",
      status: "captured",
      captured: true,
    });
    const rec = await callCallable("reconcilePayment", { paymentId }, adminToken);
    expect(rec.status).to.equal(200);
    expect(rec.body.result.amountMatches).to.equal(true);
  });

  it("initiates refund cleanly without faking instant success, confirms via webhook, and prevents over-refund", async () => {
    const paySnap = await db.collection("payments").where("bookingId", "==", bookingOnlineId).limit(1).get();
    const payment = paySnap.docs[0].data();
    const depositPaise = 5000 * 100;

    // Over-refund rejected
    const overRef = await callCallable(
      "initiateRefund",
      { paymentId: payment.id, amountPaise: payment.amountPaise + 1000 },
      ownerToken
    );
    expect(overRef.status).to.equal(400);

    // Initiate security deposit refund -> stays REFUND_PENDING until webhook
    const refInit = await callCallable(
      "initiateRefund",
      {
        paymentId: payment.id,
        amountPaise: depositPaise,
        reason: "Clean return deposit refund",
        idempotencyKey: "ref_dep_booking1",
      },
      ownerToken
    );
    expect(refInit.status).to.equal(200);
    expect(refInit.body.result.status).to.equal("PENDING");
    const gwRefundId = refInit.body.result.refund.gatewayRefundId;

    // Webhook processes refund -> PARTIALLY_REFUNDED & balanced ledger
    const whPayload = JSON.stringify({
      event: "refund.processed",
      payload: { refund: { entity: { id: gwRefundId, payment_id: payment.gatewayPaymentId, amount: depositPaise } } },
    });
    const whSig = hmacHex(TEST_WEBHOOK_SECRET, whPayload);
    const whRes = await fetch(`${FUNCTIONS_BASE}/processRefundWebhook`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "x-razorpay-signature": whSig,
        "x-razorpay-event-id": "evt_refund_1",
      },
      body: whPayload,
    });
    expect(whRes.status).to.equal(200);

    const updatedPay = (await db.collection("payments").doc(payment.id).get()).data()!;
    expect(updatedPay.status).to.equal("PARTIALLY_REFUNDED");
    expect(updatedPay.refundedAmountPaise).to.equal(depositPaise);
  });

  it("calculates owner earnings accurately, settles to connected account, and confirms via settlement webhook", async () => {
    const earnings = await callCallable("calculateOwnerEarnings", { ownerUid }, ownerToken);
    expect(earnings.status).to.equal(200);
    expect(earnings.body.result.eligibleSettlementPaise).to.be.greaterThan(0);

    const payoutAmount = earnings.body.result.eligibleSettlementPaise;
    // Excessive payout blocked
    const overPayout = await callCallable(
      "initiateOwnerSettlement",
      { ownerUid, amountPaise: payoutAmount + 5000 },
      ownerToken
    );
    expect(overPayout.status).to.equal(400);

    // Valid connected-account settlement starts in PENDING_PROVIDER_CONFIRMATION
    const stlRes = await callCallable(
      "initiateOwnerSettlement",
      { ownerUid, amountPaise: payoutAmount, idempotencyKey: "stl_batch_1" },
      ownerToken
    );
    expect(stlRes.status).to.equal(200);
    expect(stlRes.body.result.status).to.equal("PENDING_PROVIDER_CONFIRMATION");
    const transferId = stlRes.body.result.settlement.providerTransferId;

    // Settlement webhook confirms COMPLETED & debits OWNER_PAYABLE
    const whBody = JSON.stringify({
      event: "transfer.settled",
      payload: { transfer: { entity: { id: transferId, recipient_settlement_id: "utr_settled_001" } } },
    });
    const whSig = hmacHex(TEST_WEBHOOK_SECRET, whBody);
    const whResp = await fetch(`${FUNCTIONS_BASE}/processSettlementWebhook`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "x-razorpay-signature": whSig,
        "x-razorpay-event-id": "evt_stl_1",
      },
      body: whBody,
    });
    expect(whResp.status).to.equal(200);

    const earningsAfter = await callCallable("calculateOwnerEarnings", { ownerUid }, ownerToken);
    expect(earningsAfter.status).to.equal(200);
    expect(earningsAfter.body.result.completedPayoutsPaise).to.equal(payoutAmount);
  });
});
