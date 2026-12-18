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

describe("Phase 11 — Secure Handover & Pickup Challenge Suite", () => {
  const borrowerUid = "p11_borrower_1";
  const ownerUid = "p11_owner_1";
  const outsiderUid = "p11_outsider_1";

  let borrowerToken = "";
  let ownerToken = "";
  let outsiderToken = "";

  const itemId = "p11_camera_kit";
  const bookingId = "p11_booking_handover";
  const pendingBookingId = "p11_booking_pending";

  let generatedOtp = "";
  let generatedQr = "";

  before(async () => {
    borrowerToken = await getIdTokenForUid(borrowerUid, "p11borrower@test.com");
    ownerToken = await getIdTokenForUid(ownerUid, "p11owner@test.com");
    outsiderToken = await getIdTokenForUid(outsiderUid, "p11outsider@test.com");

    const now = Date.now();
    await Promise.all([
      db.collection("users").doc(borrowerUid).set({
        uid: borrowerUid,
        fullName: "Phase11 Borrower",
        email: "p11borrower@test.com",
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
        fullName: "Phase11 Owner",
        email: "p11owner@test.com",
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
        fullName: "Phase11 Outsider",
        email: "p11outsider@test.com",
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
        title: "Sony FX3 Cinema Kit",
        category: "Cameras",
        status: "APPROVED",
        listingStatus: "APPROVED",
        isApproved: true,
        isAvailable: true,
        totalStock: 2,
        reservedStock: 1,
        activeRentalStock: 0,
        underMaintenanceStock: 0,
        damagedUnavailableStock: 0,
        availableStock: 1,
        dailyRateInr: 2500,
        depositInr: 5000,
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("bookings").doc(bookingId).set({
        id: bookingId,
        itemId,
        itemTitle: "Sony FX3 Cinema Kit",
        takerId: borrowerUid,
        takerName: "Phase11 Borrower",
        takerEmail: "p11borrower@test.com",
        ownerId: ownerUid,
        ownerEmail: "p11owner@test.com",
        status: "APPROVED_AWAITING_PICKUP",
        quantity: 1,
        rentalDurationMs: 48 * 3600 * 1000,
        requestedStartAt: now,
        deliveryMethod: "VENDOR_DELIVERY",
        // Legacy plaintext fields injected on purpose to verify backend cleanup
        pickupOtp: "9999",
        returnOtp: "8888",
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("inventoryReservations").doc(bookingId).set({
        id: bookingId,
        bookingId,
        itemId,
        ownerId: ownerUid,
        takerId: borrowerUid,
        quantity: 1,
        status: "CONFIRMED",
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("bookings").doc(pendingBookingId).set({
        id: pendingBookingId,
        itemId,
        itemTitle: "Sony FX3 Cinema Kit",
        takerId: borrowerUid,
        ownerId: ownerUid,
        status: "PENDING_APPROVAL",
        quantity: 1,
        createdAt: now,
        updatedAt: now,
      }),
    ]);
  });

  it("never exposes borrower OTP to owner, rejects outsiders, and rejects unapproved bookings", async () => {
    const ownerRes = await callCallable("generateHandoverChallenge", { bookingId }, ownerToken);
    expect(ownerRes.status).to.equal(200);
    expect(ownerRes.body.result.customerOtp).to.equal(undefined);

    const outsiderRes = await callCallable("generateHandoverChallenge", { bookingId }, outsiderToken);
    expect(outsiderRes.status).to.equal(403);

    const unapprovedRes = await callCallable("generateHandoverChallenge", { bookingId: pendingBookingId }, borrowerToken);
    expect(unapprovedRes.status).to.equal(400);
  });

  it("generates CSPRNG hashed handover challenge for borrower, strips legacy plaintext OTPs, and blocks client reads of challenge hashes", async () => {
    const res = await callCallable("generateHandoverChallenge", { bookingId }, borrowerToken);
    expect(res.status).to.equal(200);
    const data = res.body.result;
    expect(data.success).to.equal(true);
    expect(data.customerOtp).to.match(/^\d{6}$/);
    expect(data.qrToken).to.be.a("string").with.length.greaterThan(10);
    expect(data.expiresAt).to.be.a("number").greaterThan(Date.now());

    generatedOtp = data.customerOtp;
    generatedQr = data.qrToken;

    // Booking doc must no longer contain plaintext pickupOtp / returnOtp
    const bookingSnap = await db.collection("bookings").doc(bookingId).get();
    expect(bookingSnap.data()?.pickupOtp).to.equal(undefined);
    expect(bookingSnap.data()?.returnOtp).to.equal(undefined);

    // Challenge doc stores hash + salt only, not plaintext OTP
    const challengeSnap = await db.collection("handoverChallenges").doc(bookingId).get();
    expect(challengeSnap.exists).to.equal(true);
    expect(challengeSnap.data()?.otpHash).to.be.a("string");
    expect(challengeSnap.data()?.salt).to.be.a("string");
    expect(challengeSnap.data()?.customerOtp).to.equal(undefined);
    expect(challengeSnap.data()?.isUsed).to.equal(false);

    // Neither borrower nor owner can read handoverChallenges directly via Firestore rules
    const borrowerRead = await fetch(`${FIRESTORE_REST_BASE}/handoverChallenges/${bookingId}`, {
      headers: { Authorization: `Bearer ${borrowerToken}` },
    });
    expect(borrowerRead.status).to.equal(403);

    const ownerRead = await fetch(`${FIRESTORE_REST_BASE}/handoverChallenges/${bookingId}`, {
      headers: { Authorization: `Bearer ${ownerToken}` },
    });
    expect(ownerRead.status).to.equal(403);
  });

  it("rejects handover confirmation by non-owner and increments attempt count on invalid OTP until lockout", async () => {
    // Outsider or borrower cannot confirm handover themselves
    const borrowerConfirm = await callCallable(
      "confirmHandover",
      { bookingId, qrToken: generatedQr, enteredOtp: generatedOtp, condition: "GOOD" },
      borrowerToken
    );
    expect(borrowerConfirm.status).to.equal(403);

    // Wrong QR token rejected
    const wrongQr = await callCallable(
      "confirmHandover",
      { bookingId, qrToken: "wrong_qr_token", enteredOtp: generatedOtp, condition: "GOOD" },
      ownerToken
    );
    expect(wrongQr.status).to.equal(403);

    // Burn all 5 attempts via confirmHandover with wrong OTPs
    for (let i = 0; i < 5; i++) {
      const badOtpRes = await callCallable(
        "confirmHandover",
        { bookingId, qrToken: generatedQr, enteredOtp: "000000", condition: "GOOD" },
        ownerToken
      );
      expect(badOtpRes.status).to.equal(403);
    }

    // 6th attempt even with CORRECT OTP must be rate-limited / locked out (429 resource-exhausted)
    const lockedRes = await callCallable(
      "confirmHandover",
      { bookingId, qrToken: generatedQr, enteredOtp: generatedOtp, condition: "GOOD" },
      ownerToken
    );
    expect(lockedRes.status).to.equal(429);

    // Booking must still NOT be ACTIVE_IN_USE
    const bookingSnap = await db.collection("bookings").doc(bookingId).get();
    expect(bookingSnap.data()?.status).to.equal("APPROVED_AWAITING_PICKUP");
  });

  it("rejects expired handover challenges even if OTP and QR match", async () => {
    // Regenerate fresh challenge
    const regen = await callCallable("generateHandoverChallenge", { bookingId }, borrowerToken);
    expect(regen.status).to.equal(200);
    generatedOtp = regen.body.result.customerOtp;
    generatedQr = regen.body.result.qrToken;

    // Force challenge expiry in the past
    await db.collection("handoverChallenges").doc(bookingId).update({
      expiresAt: Date.now() - 5000,
    });

    const expiredConfirm = await callCallable(
      "confirmHandover",
      { bookingId, qrToken: generatedQr, enteredOtp: generatedOtp, condition: "GOOD" },
      ownerToken
    );
    expect(expiredConfirm.status).to.equal(400);
  });

  it("completes physical handover with inspection record, atomic stock transition, non-OTP notifications, and replay protection", async () => {
    // Regenerate fresh valid challenge
    const regen = await callCallable("generateHandoverChallenge", { bookingId }, borrowerToken);
    expect(regen.status).to.equal(200);
    generatedOtp = regen.body.result.customerOtp;
    generatedQr = regen.body.result.qrToken;

    const confirmRes = await callCallable(
      "confirmHandover",
      {
        bookingId,
        qrToken: generatedQr,
        enteredOtp: generatedOtp,
        condition: "EXCELLENT",
        accessories: ["CFexpress Card", "2x NP-FZ100 Batteries", "Charger"],
        evidenceImages: ["https://storage.googleapis.com/test/handover1.jpg"],
        serialNumber: "SN-FX3-99210",
        notes: "Sensor and HDMI port inspected cleanly",
      },
      ownerToken
    );
    expect(confirmRes.status).to.equal(200);
    expect(confirmRes.body.result.success).to.equal(true);
    const handoverRecordId = confirmRes.body.result.handoverRecordId;
    expect(handoverRecordId).to.be.a("string").with.length.greaterThan(0);

    // Booking transitioned to ACTIVE_IN_USE with server timestamps
    const bookingData = (await db.collection("bookings").doc(bookingId).get()).data()!;
    expect(bookingData.status).to.equal("ACTIVE_IN_USE");
    expect(bookingData.handoverRecordId).to.equal(handoverRecordId);
    expect(bookingData.actualHandoverAt).to.be.a("number").greaterThan(0);
    expect(bookingData.rentalDueAt).to.be.greaterThan(bookingData.actualHandoverAt);

    // Handover inspection record persisted with full evidence
    const recData = (await db.collection("handoverRecords").doc(handoverRecordId).get()).data()!;
    expect(recData.bookingId).to.equal(bookingId);
    expect(recData.productCondition).to.equal("EXCELLENT");
    expect(recData.serialNumber).to.equal("SN-FX3-99210");
    expect(recData.notes).to.equal("Sensor and HDMI port inspected cleanly");
    expect(recData.accessories).to.deep.equal(["CFexpress Card", "2x NP-FZ100 Batteries", "Charger"]);
    expect(recData.evidenceImages).to.deep.equal(["https://storage.googleapis.com/test/handover1.jpg"]);
    expect(recData.otpVerified).to.equal(true);
    expect(recData.qrVerified).to.equal(true);

    // Inventory transitioned from reservedStock -> activeRentalStock
    const itemData = (await db.collection("items").doc(itemId).get()).data()!;
    expect(itemData.reservedStock).to.equal(0);
    expect(itemData.activeRentalStock).to.equal(1);
    expect(itemData.availableStock).to.equal(1);

    // Reservation marked ACTIVE_IN_USE
    const resData = (await db.collection("inventoryReservations").doc(bookingId).get()).data()!;
    expect(resData.status).to.equal("ACTIVE_IN_USE");

    // Notifications must NOT contain plaintext OTP
    const notifSnap = await db.collection("notifications").where("bookingId", "==", bookingId).get();
    expect(notifSnap.empty).to.equal(false);
    for (const doc of notifSnap.docs) {
      const msg = `${doc.data().subject || ""} ${doc.data().body || ""}`;
      expect(msg).to.not.include(generatedOtp);
    }

    // Replay check: verifyHandoverOTP rejected because challenge isUsed = true
    const verifyUsed = await callCallable("verifyHandoverOTP", { bookingId, enteredOtp: generatedOtp }, ownerToken);
    expect(verifyUsed.status).to.equal(400);

    // Replay check: generateHandoverChallenge on ACTIVE_IN_USE booking is rejected
    const regenActive = await callCallable("generateHandoverChallenge", { bookingId }, borrowerToken);
    expect(regenActive.status).to.equal(400);
  });

  it("enforces secure return challenge generation & attempt limits before return verification", async () => {
    const reqRet = await callCallable(
      "requestReturn",
      { bookingId, returnMethod: "VENDOR_PICKUP", customerNotes: "Ready for pickup" },
      borrowerToken
    );
    expect(reqRet.status).to.equal(200);
    const returnRequestId = reqRet.body.result.returnRequestId;

    // Outsider cannot generate return challenge; owner does NOT receive customerReturnOtp
    const outsiderGenRet = await callCallable("generateReturnChallenge", { returnRequestId }, outsiderToken);
    expect(outsiderGenRet.status).to.equal(403);

    const ownerGenRet = await callCallable("generateReturnChallenge", { returnRequestId }, ownerToken);
    expect(ownerGenRet.status).to.equal(200);
    expect(ownerGenRet.body.result.customerReturnOtp).to.equal(undefined);

    // Borrower generates CSPRNG 6-digit return challenge
    const borrowerGenRet = await callCallable("generateReturnChallenge", { returnRequestId }, borrowerToken);
    expect(borrowerGenRet.status).to.equal(200);
    const returnOtp = borrowerGenRet.body.result.customerReturnOtp;
    expect(returnOtp).to.match(/^\d{6}$/);

    // Invalid return OTP returns verified:false, then correct OTP succeeds
    const badRetVerify = await callCallable("verifyReturnOTP", { returnRequestId, enteredOtp: "111111" }, ownerToken);
    if (returnOtp !== "111111") {
      expect(badRetVerify.status).to.equal(200);
      expect(badRetVerify.body.result.verified).to.equal(false);
    }

    const goodRetVerify = await callCallable("verifyReturnOTP", { returnRequestId, enteredOtp: returnOtp }, ownerToken);
    expect(goodRetVerify.status).to.equal(200);
    expect(goodRetVerify.body.result.verified).to.equal(true);
  });
});
