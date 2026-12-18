import { expect } from "chai";
import * as admin from "firebase-admin";
import * as fs from "fs";
import * as path from "path";
import { initializeTestEnvironment, assertFails, RulesTestEnvironment } from "@firebase/rules-unit-testing";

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

describe("Phase 5 — Backend KYC Lifecycle, Masking & Account Deletion Suite", () => {
  let testEnv: RulesTestEnvironment;

  const userUid = "p5_user_1";
  const blockedUserUid = "p5_blocked_user_1";
  const adminUid = "p5_admin_1";
  const strangerUid = "p5_stranger_1";

  let userToken = "";
  let blockedToken = "";
  let adminToken = "";
  let strangerToken = "";

  const validKycUrl = `https://firebasestorage.googleapis.com/v0/b/${PROJECT_ID}.firebasestorage.app/o/kyc_documents%2F${userUid}%2Fid_front.jpg?alt=media`;

  before(async () => {
    const rules = fs.readFileSync(path.resolve(__dirname, "../../../firestore.rules"), "utf8");
    testEnv = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: { host: "127.0.0.1", port: 8080, rules },
    });

    userToken = await getIdTokenForUid(userUid, "p5user@test.com");
    blockedToken = await getIdTokenForUid(blockedUserUid, "p5blocked@test.com");
    adminToken = await getIdTokenForUid(adminUid, "p5admin@test.com", { admin: true, role: "platform_admin" });
    strangerToken = await getIdTokenForUid(strangerUid, "p5stranger@test.com");

    await db.collection("users").doc(userUid).set({
      uid: userUid,
      fullName: "Kiran Nair",
      email: "p5user@test.com",
      phoneOrEmail: "p5user@test.com",
      role: "RENTER",
      activeRole: "RENTER",
      status: "ACTIVE",
      isBanned: false,
      kycVerified: false,
      kycStatus: "NOT_SUBMITTED",
    });

    await db.collection("users").doc(blockedUserUid).set({
      uid: blockedUserUid,
      fullName: "Busy Borrower",
      email: "p5blocked@test.com",
      phoneOrEmail: "p5blocked@test.com",
      role: "TAKER",
      activeRole: "TAKER",
      status: "ACTIVE",
      isBanned: false,
    });

    await db.collection("adminUsers").doc(adminUid).set({
      uid: adminUid,
      email: "p5admin@test.com",
      fullName: "Compliance Admin",
      role: "platform_admin",
      permissions: ["APPROVE_KYC", "RE_KYC", "ALL_ACCESS"],
      status: "ACTIVE",
    });

    await db.collection("users").doc(adminUid).set({
      uid: adminUid,
      fullName: "Compliance Admin",
      email: "p5admin@test.com",
      role: "ADMIN",
      status: "ACTIVE",
      isBanned: false,
    });

    await db.collection("users").doc(strangerUid).set({
      uid: strangerUid,
      fullName: "Other Member",
      email: "p5stranger@test.com",
      role: "TAKER",
      status: "ACTIVE",
      isBanned: false,
    });

    // Owner listing & cart item for deletion test
    await db.collection("items").doc("p5_item_1").set({
      id: "p5_item_1",
      ownerId: userUid,
      title: "Godox LED Light",
      approvedByAdmin: true,
      moderationStatus: "APPROVED",
      isAvailable: true,
      inventoryStatus: "ACTIVE",
    });
    await db.collection("cartItems").doc("p5_cart_1").set({
      id: "p5_cart_1",
      userId: userUid,
      itemId: "p5_item_1",
    });

    // Active booking for blocked user
    await db.collection("bookings").doc("p5_active_booking_1").set({
      id: "p5_active_booking_1",
      takerId: blockedUserUid,
      ownerId: strangerUid,
      itemId: "p5_item_1",
      status: "ACTIVE_IN_USE",
    });
  });

  after(async () => {
    if (testEnv) {
      await testEnv.cleanup();
    }
  });

  it("rejects unauthenticated calls to submitKyc, reviewKyc, requestAccountDeletion, and processAccountDeletion", async () => {
    expect((await callCallable("submitKyc", { documentType: "PAN Card" })).status).to.be.greaterThanOrEqual(400);
    expect((await callCallable("reviewKyc", { targetUid: userUid, decision: "APPROVE" })).status).to.be.greaterThanOrEqual(400);
    expect((await callCallable("requestAccountDeletion", { reason: "Bye" })).status).to.be.greaterThanOrEqual(400);
    expect((await callCallable("processAccountDeletion", { targetUid: userUid, action: "PROCESS" })).status).to.be.greaterThanOrEqual(400);
  });

  it("validates KYC document format, photo URL ownership, and blocks Base64 data URIs", async () => {
    const badPan = await callCallable(
      "submitKyc",
      { documentType: "PAN Card", documentNumber: "INVALID", documentImageUrl: validKycUrl },
      userToken
    );
    expect(badPan.status).to.equal(400);

    const base64Attempt = await callCallable(
      "submitKyc",
      { documentType: "PAN Card", documentNumber: "ABCDE1234F", documentImageUrl: "data:image/jpeg;base64,/9j/4AAQ" },
      userToken
    );
    expect(base64Attempt.status).to.equal(400);

    const crossUidStorageUrl = `https://firebasestorage.googleapis.com/v0/b/${PROJECT_ID}.firebasestorage.app/o/kyc_documents%2F${strangerUid}%2Fhack.jpg?alt=media`;
    const stolenUrl = await callCallable(
      "submitKyc",
      { documentType: "PAN Card", documentNumber: "ABCDE1234F", documentImageUrl: crossUidStorageUrl },
      userToken
    );
    expect(stolenUrl.status).to.equal(403);
  });

  it("submits KYC securely, masks raw ID numbers in Firestore, and blocks cross-user reads", async () => {
    const res = await callCallable(
      "submitKyc",
      {
        documentType: "PAN Card",
        documentNumber: "abcde1234f",
        documentImageUrl: validKycUrl,
      },
      userToken
    );
    expect(res.status).to.equal(200);
    expect(res.body.result.kycStatus).to.equal("PENDING");
    expect(res.body.result.maskedDocumentNumber).to.equal("XXXXXX234F");

    const userSnap = await db.collection("users").doc(userUid).get();
    expect(userSnap.data()?.kycStatus).to.equal("PENDING");
    expect(userSnap.data()?.kycVerified).to.equal(false);
    expect(userSnap.data()?.kycDocumentNumber).to.equal("XXXXXX234F");
    expect(userSnap.data()?.kycDocumentNumber).to.not.contain("ABCDE1234F");
    expect(userSnap.data()?.kycDocumentHash).to.be.a("string").with.length(64);

    // Stranger cannot read user's KYC submission
    const strangerDb = testEnv.authenticatedContext(strangerUid).firestore();
    const submissionId = res.body.result.submissionId;
    await assertFails(strangerDb.collection("kycSubmissions").doc(submissionId).get());
  });

  it("blocks non-admin & self-admin reviewKyc; processes REJECT -> resubmit -> APPROVE -> RE_KYC_REQUIRED", async () => {
    const nonAdminAttempt = await callCallable(
      "reviewKyc",
      { targetUid: userUid, decision: "APPROVE" },
      strangerToken
    );
    expect(nonAdminAttempt.status).to.equal(403);

    const selfReview = await callCallable(
      "reviewKyc",
      { targetUid: adminUid, decision: "APPROVE" },
      adminToken
    );
    expect(selfReview.status).to.equal(400);

    const rejectRes = await callCallable(
      "reviewKyc",
      { targetUid: userUid, decision: "REJECT", reason: "Corner of PAN card is cropped" },
      adminToken
    );
    expect(rejectRes.status).to.equal(200);
    expect(rejectRes.body.result.kycStatus).to.equal("REJECTED");
    expect(rejectRes.body.result.kycVerified).to.equal(false);

    // Resubmit Aadhaar
    const resubmitRes = await callCallable(
      "submitKyc",
      { documentType: "Aadhaar", documentNumber: "2345 6789 0123", documentImageUrl: validKycUrl },
      userToken
    );
    expect(resubmitRes.status).to.equal(200);
    expect(resubmitRes.body.result.maskedDocumentNumber).to.equal("XXXXXXXX0123");

    const approveRes = await callCallable(
      "reviewKyc",
      { targetUid: userUid, decision: "APPROVE" },
      adminToken
    );
    expect(approveRes.status).to.equal(200);
    expect(approveRes.body.result.kycVerified).to.equal(true);
    expect(approveRes.body.result.kycStatus).to.equal("VERIFIED");

    const reKycRes = await callCallable(
      "reviewKyc",
      { targetUid: userUid, decision: "RE_KYC_REQUIRED", reason: "Annual verification refresh" },
      adminToken
    );
    expect(reKycRes.status).to.equal(200);
    expect(reKycRes.body.result.kycStatus).to.equal("RE_KYC_REQUIRED");
    expect(reKycRes.body.result.kycVerified).to.equal(false);
  });

  it("supports private UID-scoped storagePath with zero public download URLs and keeps status unchanged on failure before retry", async () => {
    // 1. Failing attempt (cross-UID storagePath) must NOT change kycStatus to PENDING
    const badAttempt = await callCallable(
      "submitKyc",
      {
        documentType: "Driving Licence",
        documentNumber: "KA0120201234567",
        storagePath: `kyc_documents/${strangerUid}/stolen_dl.jpg`,
        mimeType: "image/jpeg",
        fileSizeBytes: 84210,
      },
      userToken
    );
    expect(badAttempt.status).to.equal(403);
    const unchangedSnap = await db.collection("users").doc(userUid).get();
    expect(unchangedSnap.data()?.kycStatus).to.equal("RE_KYC_REQUIRED");

    // 2. Retry with own private UID-scoped storagePath succeeds with zero public download URL
    const privatePath = `kyc_documents/${userUid}/driving_licence_retry_01.pdf`;
    const okAttempt = await callCallable(
      "submitKyc",
      {
        documentType: "Driving Licence",
        documentNumber: "KA0120201234567",
        storagePath: privatePath,
        mimeType: "application/pdf",
        fileSizeBytes: 124000,
      },
      userToken
    );
    expect(okAttempt.status).to.equal(200);
    expect(okAttempt.body.result.kycStatus).to.equal("PENDING");
    expect(okAttempt.body.result.documentType).to.equal("Driving License");
    expect(okAttempt.body.result.maskedDocumentNumber).to.equal("XXXXXXXXXXX4567");

    const updatedUser = (await db.collection("users").doc(userUid).get()).data()!;
    expect(updatedUser.kycDocumentStoragePath).to.equal(privatePath);
    expect(updatedUser.kycDocumentImageUrl).to.equal("");
  });

  it("blocks requestAccountDeletion when active bookings exist and logs BLOCKED_ACTIVE_OBLIGATIONS", async () => {
    const blockedRes = await callCallable(
      "requestAccountDeletion",
      { reason: "Want to close account" },
      blockedToken
    );
    expect(blockedRes.status).to.equal(400);
    expect(blockedRes.body.error.message).to.contain("active/unresolved borrower booking");

    const reqSnap = await db
      .collection("accountDeletionRequests")
      .where("uid", "==", blockedUserUid)
      .get();
    expect(reqSnap.empty).to.equal(false);
    expect(reqSnap.docs[0].data().status).to.equal("BLOCKED_ACTIVE_OBLIGATIONS");
  });

  it("deletes user Auth credentials, unpublishes listings, clears cart, scrubs PII, and retains compliance tombstone", async () => {
    const delRes = await callCallable(
      "requestAccountDeletion",
      { reason: "No longer renting equipment", channel: "IN_APP" },
      userToken
    );
    expect(delRes.status).to.equal(200);
    expect(delRes.body.result.success).to.equal(true);
    expect(delRes.body.result.authDeleted).to.equal(true);
    expect(delRes.body.result.listingsUnpublished).to.equal(1);
    expect(delRes.body.result.retainedForCompliance).to.equal(true);

    // Confirm Firebase Auth user was genuinely deleted
    let authFound = true;
    try {
      await auth.getUser(userUid);
    } catch (e: any) {
      if (e?.code === "auth/user-not-found") {
        authFound = false;
      }
    }
    expect(authFound).to.equal(false);

    // Confirm listing unpublished & cart cleared
    const itemSnap = await db.collection("items").doc("p5_item_1").get();
    expect(itemSnap.data()?.isAvailable).to.equal(false);
    expect(itemSnap.data()?.moderationStatus).to.equal("UNPUBLISHED");

    const cartSnap = await db.collection("cartItems").doc("p5_cart_1").get();
    expect(cartSnap.exists).to.equal(false);

    // Confirm PII scrubbed and deletion status recorded honestly
    const userAfter = (await db.collection("users").doc(userUid).get()).data()!;
    expect(userAfter.status).to.equal("DELETED");
    expect(userAfter.email).to.equal("");
    expect(userAfter.kycDocumentNumber).to.equal("");
    expect(userAfter.kycDocumentImageUrl).to.equal("");
    expect(userAfter.retainedForCompliance).to.equal(true);

    // Confirm deletion request cannot be read by stranger
    const strangerDb = testEnv.authenticatedContext(strangerUid).firestore();
    await assertFails(strangerDb.collection("accountDeletionRequests").doc(delRes.body.result.requestId).get());
  });

  it("supports admin processAccountDeletion (REJECT & PROCESS) on pending users", async () => {
    // Unauthorized non-admin fails
    const nonAdmin = await callCallable(
      "processAccountDeletion",
      { targetUid: blockedUserUid, action: "REJECT", reason: "Unauth" },
      strangerToken
    );
    expect(nonAdmin.status).to.equal(403);

    // Admin cannot process while active booking exists
    const processBlocked = await callCallable(
      "processAccountDeletion",
      { targetUid: blockedUserUid, action: "PROCESS", reason: "External portal request" },
      adminToken
    );
    expect(processBlocked.status).to.equal(400);

    // Complete the booking then process deletion successfully
    await db.collection("bookings").doc("p5_active_booking_1").update({ status: "COMPLETED" });
    const processOk = await callCallable(
      "processAccountDeletion",
      { targetUid: blockedUserUid, action: "PROCESS", reason: "Verified external web portal request" },
      adminToken
    );
    expect(processOk.status).to.equal(200);
    expect(processOk.body.result.authDeleted).to.equal(true);
  });
});
