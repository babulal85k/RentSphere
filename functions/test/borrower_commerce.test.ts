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
const TEST_KEY_SECRET = process.env.RAZORPAY_KEY_SECRET || "rzp_test_sandbox_secret_123";
const SANDBOX_PORT = 5919;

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

describe("Phase 9 — Borrower Cart, Multi-Owner Checkout, Extension & Review Suite", () => {
  const owner1Uid = "p9_owner_1";
  const owner2Uid = "p9_owner_2";
  const borrowerUid = "p9_borrower_1";
  const otherBorrowerUid = "p9_borrower_2";

  let owner1Token = "";
  let owner2Token = "";
  let borrowerToken = "";
  let otherBorrowerToken = "";

  const item1Id = "p9_item_owner1";
  const item2Id = "p9_item_owner2";
  const itemOosId = "p9_item_out_of_stock";

  let sandboxServer: http.Server;
  const mockOrders = new Map<string, any>();
  const mockPayments = new Map<string, any>();
  let seq = 1;

  before(async () => {
    sandboxServer = http.createServer((req, res) => {
      const chunks: Buffer[] = [];
      req.on("data", (c) => chunks.push(c));
      req.on("end", () => {
        const raw = Buffer.concat(chunks).toString("utf8");
        const body = raw ? JSON.parse(raw) : {};
        const url = (req.url || "").replace(/^\/v1/, "");

        if (req.method === "POST" && url === "/orders") {
          const orderId = `order_p9_${seq++}`;
          const orderObj = {
            id: orderId,
            amount: body.amount,
            currency: body.currency || "INR",
            receipt: body.receipt,
            status: "created",
          };
          mockOrders.set(orderId, orderObj);
          res.writeHead(200, { "Content-Type": "application/json" });
          res.end(JSON.stringify(orderObj));
          return;
        }

        const payMatch = url.match(/^\/payments\/([^/]+)$/);
        if (req.method === "GET" && payMatch) {
          const pid = decodeURIComponent(payMatch[1]);
          const pay = mockPayments.get(pid);
          if (!pay) {
            res.writeHead(404, { "Content-Type": "application/json" });
            res.end(JSON.stringify({ error: { description: "Payment not found" } }));
            return;
          }
          res.writeHead(200, { "Content-Type": "application/json" });
          res.end(JSON.stringify(pay));
          return;
        }

        res.writeHead(404, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ error: { description: `Unhandled ${req.method} ${url}` } }));
      });
    });

    await new Promise<void>((resolve) => {
      sandboxServer.listen(SANDBOX_PORT, "127.0.0.1", () => resolve());
    });

    owner1Token = await getIdTokenForUid(owner1Uid, "p9owner1@test.com");
    owner2Token = await getIdTokenForUid(owner2Uid, "p9owner2@test.com");
    borrowerToken = await getIdTokenForUid(borrowerUid, "p9borrower@test.com");
    otherBorrowerToken = await getIdTokenForUid(otherBorrowerUid, "p9other@test.com");

    for (const [uid, name, role] of [
      [owner1Uid, "Owner One", "RENTER"],
      [owner2Uid, "Owner Two", "RENTER"],
      [borrowerUid, "Borrower One", "TAKER"],
      [otherBorrowerUid, "Borrower Two", "TAKER"],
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
        pinCode: "560001",
        city: "Bengaluru",
        district: "Bengaluru Urban",
        state: "Karnataka",
      });
    }

    await db.collection("items").doc(item1Id).set({
      id: item1Id,
      ownerId: owner1Uid,
      ownerName: "Owner One",
      ownerEmail: "p9owner1@test.com",
      title: "Sony FX3 Cinema Camera",
      brand: "Sony",
      model: "FX3",
      category: "Cameras",
      dailyRateInr: 2000,
      dailyRatePaise: 200000,
      securityDepositInr: 5000,
      securityDepositPaise: 500000,
      isAvailable: true,
      approvedByAdmin: true,
      moderationStatus: "APPROVED",
      inventoryStatus: "ACTIVE",
      totalStock: 2,
      reservedStock: 0,
      activeRentalStock: 0,
      underMaintenanceStock: 0,
      damagedUnavailableStock: 0,
      availableStock: 2,
      allowCustomerPickup: true,
      allowVendorDelivery: true,
      allowCashOnDelivery: true,
      serviceablePinCodes: ["560001"],
      rentalSettings: {
        supportedDurationModes: ["twenty_four_hour_periods", "fixed_date_time"],
        minimumPeriods: 1,
        maximumPeriods: 30,
        minimumDurationHours: 24,
        maximumDurationHours: 720,
      },
    });

    await db.collection("items").doc(item2Id).set({
      id: item2Id,
      ownerId: owner2Uid,
      ownerName: "Owner Two",
      ownerEmail: "p9owner2@test.com",
      title: "Sennheiser Wireless Mic Kit",
      brand: "Sennheiser",
      model: "EW-DP",
      category: "Audio & Sound",
      dailyRateInr: 800,
      dailyRatePaise: 80000,
      securityDepositInr: 1500,
      securityDepositPaise: 150000,
      isAvailable: true,
      approvedByAdmin: true,
      moderationStatus: "APPROVED",
      inventoryStatus: "ACTIVE",
      totalStock: 2,
      reservedStock: 0,
      activeRentalStock: 0,
      underMaintenanceStock: 0,
      damagedUnavailableStock: 0,
      availableStock: 2,
      allowCustomerPickup: true,
      allowVendorDelivery: true,
      allowCashOnDelivery: true,
      serviceablePinCodes: ["560001"],
    });

    await db.collection("items").doc(itemOosId).set({
      id: itemOosId,
      ownerId: owner2Uid,
      ownerName: "Owner Two",
      ownerEmail: "p9owner2@test.com",
      title: "Out of Stock Gimbal",
      category: "Cameras",
      dailyRateInr: 600,
      dailyRatePaise: 60000,
      securityDepositInr: 1000,
      securityDepositPaise: 100000,
      isAvailable: true,
      approvedByAdmin: true,
      moderationStatus: "APPROVED",
      inventoryStatus: "ACTIVE",
      totalStock: 1,
      reservedStock: 0,
      activeRentalStock: 0,
      underMaintenanceStock: 1,
      damagedUnavailableStock: 0,
      availableStock: 0,
      allowCustomerPickup: true,
      allowVendorDelivery: true,
      serviceablePinCodes: ["560001"],
    });
  });

  after(async () => {
    await new Promise<void>((resolve) => sandboxServer.close(() => resolve()));
  });

  it("validates cart grouped by owners and rejects partial-failure multi-item checkout atomically", async () => {
    const startAt = Date.now() + 3600_000;
    const endAt = startAt + 2 * 86_400_000;

    // Seed borrower's cart with item1 (valid) and itemOos (out of stock / under maintenance)
    await db.collection("cartItems").doc(`${borrowerUid}_${item1Id}`).set({
      id: `${borrowerUid}_${item1Id}`,
      uid: borrowerUid,
      itemId: item1Id,
      quantity: 1,
      durationMode: "twenty_four_hour_periods",
      numberOfPeriods: 2,
      requestedStartAt: startAt,
      requestedEndAt: endAt,
      deliveryMethod: "VENDOR_DELIVERY",
      returnMethod: "vendor_pickup",
      selectedScope: "CITY_WIDE",
      destinationPinCode: "560001",
    });

    await db.collection("cartItems").doc(`${borrowerUid}_${itemOosId}`).set({
      id: `${borrowerUid}_${itemOosId}`,
      uid: borrowerUid,
      itemId: itemOosId,
      quantity: 1,
      durationMode: "twenty_four_hour_periods",
      numberOfPeriods: 2,
      requestedStartAt: startAt,
      requestedEndAt: endAt,
      deliveryMethod: "VENDOR_DELIVERY",
      returnMethod: "vendor_pickup",
      selectedScope: "CITY_WIDE",
      destinationPinCode: "560001",
    });

    const valRes = await callCallable("validateCart", { destinationPinCode: "560001" }, borrowerToken);
    expect(valRes.status).to.equal(200);
    expect(valRes.body.result.allValid).to.equal(false);
    expect(valRes.body.result.ownerGroups.length).to.equal(2);
    const badLine = valRes.body.result.lines.find((l: any) => l.itemId === itemOosId);
    expect(badLine.isValid).to.equal(false);

    // Attempt checkout while one line is out of stock -> MUST abort atomically with ZERO partial reservations
    try {
      const chkFail = await callCallable(
        "createCheckout",
        { paymentMethod: "ONLINE_ESCROW", destinationPinCode: "560001", idempotencyKey: "chk_abort_test" },
        borrowerToken
      );
      expect(chkFail.status).to.equal(400);
      expect(chkFail.body?.error?.status).to.equal("FAILED_PRECONDITION");

      const item1After = await db.collection("items").doc(item1Id).get();
      expect(item1After.data()!.reservedStock).to.equal(0);
    } finally {
      // Remove out of stock line so cart is clean for next test
      await db.collection("cartItems").doc(`${borrowerUid}_${itemOosId}`).delete();
    }
  });

  it("creates atomic multi-owner checkout, processes unified payment once, keeps owner approvals independent, and expires unpaid checkout", async () => {
    const startAt = Date.now() + 7200_000;
    const endAt = startAt + 2 * 86_400_000;

    await db.collection("cartItems").doc(`${borrowerUid}_${item1Id}`).set({
      id: `${borrowerUid}_${item1Id}`,
      uid: borrowerUid,
      itemId: item1Id,
      quantity: 1,
      durationMode: "twenty_four_hour_periods",
      numberOfPeriods: 2,
      requestedStartAt: startAt,
      requestedEndAt: endAt,
      deliveryMethod: "CUSTOMER_PICKUP",
      returnMethod: "customer_drop_off",
      selectedScope: "HYPER_LOCAL",
      destinationPinCode: "560001",
    });
    await db.collection("cartItems").doc(`${borrowerUid}_${item2Id}`).set({
      id: `${borrowerUid}_${item2Id}`,
      uid: borrowerUid,
      itemId: item2Id,
      quantity: 1,
      durationMode: "twenty_four_hour_periods",
      numberOfPeriods: 2,
      requestedStartAt: startAt,
      requestedEndAt: endAt,
      deliveryMethod: "CUSTOMER_PICKUP",
      returnMethod: "customer_drop_off",
      selectedScope: "HYPER_LOCAL",
      destinationPinCode: "560001",
    });

    const chkRes = await callCallable(
      "createCheckout",
      {
        paymentMethod: "ONLINE_ESCROW",
        requirePaymentBeforeApproval: true,
        destinationPinCode: "560001",
        deliveryAddress: "10 MG Road, Bengaluru",
        idempotencyKey: "chk_multi_owner_1",
      },
      borrowerToken
    );
    expect(chkRes.status).to.equal(200);
    const checkoutId = chkRes.body.result.checkoutId as string;
    const bookingIds: string[] = chkRes.body.result.bookingIds;
    expect(bookingIds.length).to.equal(2);
    expect(chkRes.body.result.checkout.ownerIds.length).to.equal(2);

    // Idempotent replay with same key returns same checkoutId
    const replay = await callCallable(
      "createCheckout",
      {
        paymentMethod: "ONLINE_ESCROW",
        destinationPinCode: "560001",
        idempotencyKey: "chk_multi_owner_1",
      },
      borrowerToken
    );
    expect(replay.body.result.idempotentReplay).to.equal(true);
    expect(replay.body.result.checkoutId).to.equal(checkoutId);

    // Cart items were cleared atomically
    const cartLeft = await db.collection("cartItems").where("uid", "==", borrowerUid).get();
    expect(cartLeft.empty).to.equal(true);

    // Pay once for the parent checkoutId
    const orderRes = await callCallable(
      "createPaymentOrder",
      { checkoutId, paymentMethod: "ONLINE_ESCROW", paymentChannel: "UPI" },
      borrowerToken
    );
    expect(orderRes.status).to.equal(200);
    const paymentId = orderRes.body.result.paymentId as string;
    const gatewayOrderId = orderRes.body.result.gatewayOrderId as string;
    const totalPaise = orderRes.body.result.amountPaise as number;

    const gatewayPaymentId = "pay_p9_captured_001";
    mockPayments.set(gatewayPaymentId, {
      id: gatewayPaymentId,
      order_id: gatewayOrderId,
      amount: totalPaise,
      currency: "INR",
      method: "upi",
      status: "captured",
      captured: true,
    });
    const sig = crypto.createHmac("sha256", TEST_KEY_SECRET).update(`${gatewayOrderId}|${gatewayPaymentId}`).digest("hex");

    const verifyRes = await callCallable(
      "verifyPayment",
      { paymentId, gatewayOrderId, gatewayPaymentId, gatewaySignature: sig },
      borrowerToken
    );
    expect(verifyRes.status).to.equal(200);
    expect(verifyRes.body.result.status).to.equal("CAPTURED");

    // Both bookings move to PENDING_APPROVAL independently
    const b1Doc = await db.collection("bookings").doc(bookingIds[0]).get();
    const b2Doc = await db.collection("bookings").doc(bookingIds[1]).get();
    expect(b1Doc.data()!.status).to.equal("PENDING_APPROVAL");
    expect(b2Doc.data()!.status).to.equal("PENDING_APPROVAL");

    // Owner 1 approves booking 1 ONLY -> booking 2 MUST stay PENDING_APPROVAL
    const appRes = await callCallable("approveRentalBooking", { bookingId: bookingIds[0] }, owner1Token);
    expect(appRes.status).to.equal(200);
    expect((await db.collection("bookings").doc(bookingIds[0]).get()).data()!.status).to.equal("APPROVED_AWAITING_PICKUP");
    expect((await db.collection("bookings").doc(bookingIds[1]).get()).data()!.status).to.equal("PENDING_APPROVAL");

    // Create a second unpaid checkout and test expireCheckout releasing reserved stock cleanly
    const item1BeforeExpire = (await db.collection("items").doc(item1Id).get()).data()!.reservedStock;
    const chkUnpaidRes = await callCallable(
      "createCheckout",
      {
        paymentMethod: "ONLINE_ESCROW",
        requirePaymentBeforeApproval: true,
        destinationPinCode: "560001",
        lines: [
          {
            itemId: item1Id,
            quantity: 1,
            durationMode: "twenty_four_hour_periods",
            numberOfPeriods: 1,
            requestedStartAt: startAt + 10 * 86_400_000,
            requestedEndAt: startAt + 11 * 86_400_000,
            deliveryMethod: "CUSTOMER_PICKUP",
            selectedScope: "HYPER_LOCAL",
          },
        ],
      },
      borrowerToken
    );
    expect(chkUnpaidRes.status).to.equal(200);
    const unpaidCheckoutId = chkUnpaidRes.body.result.checkoutId as string;
    expect((await db.collection("items").doc(item1Id).get()).data()!.reservedStock).to.equal(item1BeforeExpire + 1);

    const expRes = await callCallable(
      "expireCheckout",
      { checkoutId: unpaidCheckoutId, reason: "Borrower cancelled unpaid checkout" },
      borrowerToken
    );
    expect(expRes.status).to.equal(200);
    expect((await db.collection("items").doc(item1Id).get()).data()!.reservedStock).to.equal(item1BeforeExpire);
    expect((await db.collection("checkouts").doc(unpaidCheckoutId).get()).data()!.status).to.equal("EXPIRED");
  });

  it("validates server-side rental extension against overlapping reservations and restricts verified reviews", async () => {
    const now = Date.now();
    const extItemId = "p9_item_ext";
    const activeBookingId = "p9_active_booking_ext";
    const futureOverlapId = "p9_future_booking_conflict";

    await db.collection("items").doc(extItemId).set({
      id: extItemId,
      ownerId: owner2Uid,
      ownerName: "Owner Two",
      ownerEmail: "p9owner2@test.com",
      title: "Extension Audio Recorder",
      dailyRateInr: 800,
      dailyRatePaise: 80000,
      securityDepositInr: 1500,
      securityDepositPaise: 150000,
      isAvailable: true,
      approvedByAdmin: true,
      moderationStatus: "APPROVED",
      inventoryStatus: "ACTIVE",
      totalStock: 1,
      reservedStock: 0,
      activeRentalStock: 1,
      underMaintenanceStock: 0,
      damagedUnavailableStock: 0,
      availableStock: 0,
    });

    await db.collection("bookings").doc(activeBookingId).set({
      id: activeBookingId,
      itemId: extItemId,
      itemTitle: "Extension Audio Recorder",
      quantity: 1,
      takerId: borrowerUid,
      takerName: "Borrower One",
      takerEmail: "p9borrower@test.com",
      ownerId: owner2Uid,
      ownerEmail: "p9owner2@test.com",
      status: "ACTIVE_IN_USE",
      requestedStartAt: now - 86_400_000,
      requestedEndAt: now + 86_400_000,
      rentalStartTimestamp: now - 86_400_000,
      rentalEndTimestamp: now + 86_400_000,
      extendedDays: 0,
      pricingSnapshot: {
        rentalChargePaise: 160000,
        taxesPaise: 28800,
        securityDepositPaise: 150000,
        grandTotalPaise: 338800,
      },
    });

    // Future conflicting booking starts at now + 4 days
    await db.collection("bookings").doc(futureOverlapId).set({
      id: futureOverlapId,
      itemId: extItemId,
      itemTitle: "Extension Audio Recorder",
      quantity: 1,
      takerId: otherBorrowerUid,
      ownerId: owner2Uid,
      status: "APPROVED_AWAITING_PICKUP",
      requestedStartAt: now + 4 * 86_400_000,
      requestedEndAt: now + 6 * 86_400_000,
    });

    // Extending by 2 days (+2d -> end at +3d) succeeds without overlap
    const okExt = await callCallable("extendRental", { bookingId: activeBookingId, extraDays: 2 }, borrowerToken);
    expect(okExt.status).to.equal(200);
    expect(okExt.body.result.extendedDays).to.equal(2);
    expect(okExt.body.result.extraRentalPaise).to.equal(160000);

    // Extending further into +5d collides with futureOverlapId -> rejected!
    const badExt = await callCallable("extendRental", { bookingId: activeBookingId, extraDays: 2 }, borrowerToken);
    expect(badExt.status).to.equal(400);
    expect(badExt.body?.error?.status).to.equal("FAILED_PRECONDITION");

    // Submit review BEFORE completion -> MUST fail
    const earlyRev = await callCallable(
      "submitReview",
      { itemId: extItemId, rating: 5, comment: "Premature review test" },
      borrowerToken
    );
    expect(earlyRev.status).to.equal(400);
    expect(earlyRev.body?.error?.status).to.equal("FAILED_PRECONDITION");

    // Mark booking COMPLETED -> owner self-review MUST still fail; borrower review succeeds ONCE
    await db.collection("bookings").doc(activeBookingId).update({ status: "COMPLETED" });

    const ownerSelfRev = await callCallable(
      "submitReview",
      { itemId: extItemId, rating: 5, comment: "Great item from owner self" },
      owner2Token
    );
    expect(ownerSelfRev.status).to.not.equal(200);

    const validRev = await callCallable(
      "submitReview",
      { itemId: extItemId, rating: 5, comment: "Crystal clear audio and punctual handover!" },
      borrowerToken
    );
    expect(validRev.status).to.equal(200);
    expect(validRev.body.result.reviewCount).to.equal(1);

    // Duplicate review from same borrower MUST be rejected
    const dupRev = await callCallable(
      "submitReview",
      { itemId: extItemId, rating: 4, comment: "Trying to review twice!" },
      borrowerToken
    );
    expect(dupRev.status).to.equal(409);
  });
});
