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

describe("Phase 4 — Authentication, Profile & Dual-Role Switcher Suite", () => {
  const dualUid = "p4_dual_user_1";
  const suspendedUid = "p4_suspended_user_1";
  const adminUid = "p4_admin_user_1";
  let dualToken = "";
  let suspendedToken = "";
  let adminToken = "";

  before(async () => {
    dualToken = await getIdTokenForUid(dualUid, "p4dual@test.com");
    suspendedToken = await getIdTokenForUid(suspendedUid, "p4suspended@test.com");
    adminToken = await getIdTokenForUid(adminUid, "p4admin@test.com");

    // Clean any pre-existing docs
    await db.collection("users").doc(dualUid).delete();
    await db.collection("users").doc(suspendedUid).set({
      uid: suspendedUid,
      fullName: "Suspended User",
      email: "p4suspended@test.com",
      role: "TAKER",
      activeRole: "TAKER",
      status: "SUSPENDED",
      isBanned: true,
    });
    await db.collection("users").doc(adminUid).set({
      uid: adminUid,
      fullName: "Platform Admin",
      email: "p4admin@test.com",
      role: "ADMIN",
      status: "ACTIVE",
      isBanned: false,
    });
  });

  it("rejects unauthenticated requests to completeUserProfile, updateUserProfile, and switchActiveRole", async () => {
    const r1 = await callCallable("completeUserProfile", { fullName: "Anon" });
    expect(r1.status).to.be.greaterThanOrEqual(400);

    const r2 = await callCallable("updateUserProfile", { fullName: "Anon" });
    expect(r2.status).to.be.greaterThanOrEqual(400);

    const r3 = await callCallable("switchActiveRole", { targetRole: "RENTER" });
    expect(r3.status).to.be.greaterThanOrEqual(400);
  });

  it("rejects ADMIN or SUPER_ADMIN self-assignment in completeUserProfile", async () => {
    const adminAttempt = await callCallable(
      "completeUserProfile",
      { initialRole: "ADMIN", fullName: "Attacker" },
      dualToken
    );
    expect(adminAttempt.status).to.equal(400);

    const superAttempt = await callCallable(
      "completeUserProfile",
      { initialRole: "SUPER_ADMIN", fullName: "Attacker" },
      dualToken
    );
    expect(superAttempt.status).to.equal(400);
  });

  it("rejects invalid Indian PIN code in completeUserProfile", async () => {
    const badPin = await callCallable(
      "completeUserProfile",
      { initialRole: "TAKER", fullName: "Valid User", pinCode: "012345" },
      dualToken
    );
    expect(badPin.status).to.equal(400);
  });

  it("creates unified dual-role profile on a single UID via completeUserProfile", async () => {
    const res = await callCallable(
      "completeUserProfile",
      {
        initialRole: "TAKER",
        fullName: "Aarav Sharma",
        city: "New Delhi",
        district: "New Delhi",
        state: "Delhi",
        pinCode: "110001",
      },
      dualToken
    );
    expect(res.status).to.equal(200);
    expect(res.body.result.success).to.equal(true);
    const profile = res.body.result.profile;
    expect(profile.uid).to.equal(dualUid);
    expect(profile.role).to.equal("TAKER");
    expect(profile.activeRole).to.equal("TAKER");
    expect(profile.borrowerEnabled).to.equal(true);
    expect(profile.renterEnabled).to.equal(false);
    expect(profile.pinCode).to.equal("110001");
    expect(profile.notificationPreferences).to.deep.equal({
      booked: true,
      approved: true,
      delivered: true,
      rejected: true,
    });
  });

  it("updates profile details and notificationPreferences via updateUserProfile and blocks invalid PIN", async () => {
    const badUpdate = await callCallable(
      "updateUserProfile",
      { fullName: "Aarav Sharma", pinCode: "99" },
      dualToken
    );
    expect(badUpdate.status).to.equal(400);

    const res = await callCallable(
      "updateUserProfile",
      {
        fullName: "Aarav K. Sharma",
        city: "Mumbai",
        district: "Mumbai",
        state: "Maharashtra",
        pinCode: "400001",
        address: "Fort, Mumbai",
        bio: "Photography hobbyist",
        notificationPreferences: {
          booked: true,
          approved: false,
          delivered: true,
          rejected: true,
        },
      },
      dualToken
    );
    expect(res.status).to.equal(200);
    const updated = res.body.result.profile;
    expect(updated.city).to.equal("Mumbai");
    expect(updated.pinCode).to.equal("400001");
    expect(updated.notificationPreferences.approved).to.equal(false);
  });

  it("switches same UID TAKER -> RENTER -> TAKER and persists across Firestore reads", async () => {
    const toRenter = await callCallable(
      "switchActiveRole",
      { targetRole: "RENTER" },
      dualToken
    );
    expect(toRenter.status).to.equal(200);
    expect(toRenter.body.result.activeRole).to.equal("RENTER");
    expect(toRenter.body.result.borrowerEnabled).to.equal(true);
    expect(toRenter.body.result.renterEnabled).to.equal(true);

    const docAfterRenter = await db.collection("users").doc(dualUid).get();
    expect(docAfterRenter.data()?.activeRole).to.equal("RENTER");
    expect(docAfterRenter.data()?.role).to.equal("RENTER");
    expect(docAfterRenter.data()?.accountType).to.equal("vendor");

    const toTaker = await callCallable(
      "switchActiveRole",
      { targetRole: "TAKER" },
      dualToken
    );
    expect(toTaker.status).to.equal(200);
    expect(toTaker.body.result.activeRole).to.equal("TAKER");
    expect(toTaker.body.result.renterEnabled).to.equal(true);

    const docAfterTaker = await db.collection("users").doc(dualUid).get();
    expect(docAfterTaker.data()?.activeRole).to.equal("TAKER");
    expect(docAfterTaker.data()?.role).to.equal("TAKER");
    expect(docAfterTaker.data()?.accountType).to.equal("customer");
  });

  it("blocks ADMIN role target, suspended accounts, and Admin accounts from switchActiveRole", async () => {
    const toAdmin = await callCallable("switchActiveRole", { targetRole: "ADMIN" }, dualToken);
    expect(toAdmin.status).to.equal(400);

    const suspRes = await callCallable("switchActiveRole", { targetRole: "RENTER" }, suspendedToken);
    expect(suspRes.status).to.equal(403);

    const adminSwitch = await callCallable("switchActiveRole", { targetRole: "TAKER" }, adminToken);
    expect(adminSwitch.status).to.equal(400);
  });
});
