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

describe("Phase 13 — Admin & Super Admin Server-Enforced Governance Suite", () => {
  const superAdminUid = "p13_super_admin";
  const normalAdminUid = "p13_normal_admin";
  const suspendedAdminUid = "p13_suspended_admin";
  const forgedUserUid = "p13_forged_super_user";
  const regularUserUid = "p13_regular_user";

  let superAdminToken = "";
  let normalAdminToken = "";
  let suspendedAdminToken = "";
  let forgedUserToken = "";
  let regularUserToken = "";

  const bookingId = "p13_booking_override";
  let createdTicketId = "";
  let provisionedAdminUid = "";

  before(async () => {
    superAdminToken = await getIdTokenForUid(superAdminUid, "p13super@test.com", {
      admin: true,
      superAdmin: true,
      role: "super_admin",
    });
    normalAdminToken = await getIdTokenForUid(normalAdminUid, "p13admin@test.com", {
      admin: true,
      superAdmin: false,
      role: "platform_admin",
    });
    // Suspended admin still holding stale custom claim in token -> MUST be blocked via adminUsers.status check
    suspendedAdminToken = await getIdTokenForUid(suspendedAdminUid, "p13suspended@test.com", {
      admin: true,
      superAdmin: false,
      role: "platform_admin",
    });
    // Forged regular user with role="SUPER_ADMIN" in Firestore users doc, NO custom claims & NO adminUsers doc
    forgedUserToken = await getIdTokenForUid(forgedUserUid, "p13forged@test.com");
    regularUserToken = await getIdTokenForUid(regularUserUid, "p13user@test.com");

    const now = Date.now();
    await Promise.all([
      db.collection("adminUsers").doc(superAdminUid).set({
        uid: superAdminUid,
        email: "p13super@test.com",
        fullName: "Phase 13 Root Super Admin",
        role: "super_admin",
        department: "Governance",
        permissions: ["ALL_ACCESS"],
        status: "ACTIVE",
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("adminUsers").doc(normalAdminUid).set({
        uid: normalAdminUid,
        email: "p13admin@test.com",
        fullName: "Phase 13 Operations Admin",
        role: "platform_admin",
        department: "Operations",
        permissions: ["VIEW_DASHBOARD", "BAN_USERS", "RESOLVE_DISPUTES", "MODERATE_ITEMS", "REPORTS_VIEW", "MANAGE_FINANCE"],
        status: "ACTIVE",
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("adminUsers").doc(suspendedAdminUid).set({
        uid: suspendedAdminUid,
        email: "p13suspended@test.com",
        fullName: "Suspended Admin",
        role: "platform_admin",
        department: "Operations",
        permissions: ["VIEW_DASHBOARD", "BAN_USERS", "RESOLVE_DISPUTES"],
        status: "SUSPENDED",
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("users").doc(forgedUserUid).set({
        uid: forgedUserUid,
        fullName: "Forged Super Admin Attacker",
        email: "p13forged@test.com",
        role: "SUPER_ADMIN",
        accountType: "super_admin",
        adminLevel: "MASTER_ROOT",
        isAdmin: true,
        status: "ACTIVE",
        isBanned: false,
        createdAt: now,
      }),
      db.collection("users").doc(regularUserUid).set({
        uid: regularUserUid,
        fullName: "Phase 13 Regular Borrower",
        email: "p13user@test.com",
        role: "TAKER",
        activeRole: "TAKER",
        status: "ACTIVE",
        isBanned: false,
        createdAt: now,
      }),
      db.collection("bookings").doc(bookingId).set({
        id: bookingId,
        itemId: "p13_item_1",
        itemTitle: "Phase 13 Audio Mixer",
        takerId: regularUserUid,
        takerEmail: "p13user@test.com",
        ownerId: "p13_owner_1",
        ownerEmail: "p13owner@test.com",
        status: "PENDING_APPROVAL",
        createdAt: now,
      }),
    ]);
  });

  it("blocks client-forged SUPER_ADMIN profile fields and suspended admins across privileged callables", async () => {
    const forgedDash = await callCallable("getAdminDashboard", {}, forgedUserToken);
    expect(forgedDash.status).to.equal(403);

    const forgedFin = await callCallable("getAdminFinancialReport", {}, forgedUserToken);
    expect(forgedFin.status).to.equal(403);

    const forgedCfg = await callCallable(
      "updatePlatformConfig",
      { platformFeePercent: 1, reason: "Attacker zero-fee tamper" },
      forgedUserToken
    );
    expect(forgedCfg.status).to.equal(403);

    const forgedBan = await callCallable(
      "banPlatformAccount",
      { targetUid: regularUserUid, reason: "Forged ban" },
      forgedUserToken
    );
    expect(forgedBan.status).to.equal(403);

    const suspendedDash = await callCallable("getAdminDashboard", {}, suspendedAdminToken);
    expect(suspendedDash.status).to.equal(403);

    const suspendedFin = await callCallable("getAdminFinancialReport", {}, suspendedAdminToken);
    expect(suspendedFin.status).to.equal(403);
  });

  it("separates Normal Admin capabilities from Super Admin root controls", async () => {
    // Normal Admin CAN view financial report & ban/reactivate regular users
    const finRes = await callCallable("getAdminFinancialReport", {}, normalAdminToken);
    expect(finRes.status).to.equal(200);
    expect(finRes.body.result.success).to.equal(true);
    expect(finRes.body.result.report).to.have.property("totalCapturedPaise");

    const banUserRes = await callCallable(
      "banPlatformAccount",
      { targetUid: regularUserUid, reason: "Policy violation audit test" },
      normalAdminToken
    );
    expect(banUserRes.status).to.equal(200);

    const reactivateRes = await callCallable(
      "reactivatePlatformAccount",
      { targetUid: regularUserUid, reason: "Cleared after review" },
      normalAdminToken
    );
    expect(reactivateRes.status).to.equal(200);

    // Normal Admin CANNOT touch Super Admin controls (createAdmin, updatePlatformConfig, override booking, ban another admin)
    const normalCreateAdmin = await callCallable(
      "createAdmin",
      { email: "rogue@test.com", password: "Password123!", fullName: "Rogue Admin", role: "platform_admin" },
      normalAdminToken
    );
    expect(normalCreateAdmin.status).to.equal(403);

    const normalUpdateCfg = await callCallable(
      "updatePlatformConfig",
      { platformFeePercent: 5, reason: "Unauthorized fee edit" },
      normalAdminToken
    );
    expect(normalUpdateCfg.status).to.equal(403);

    const normalOverrideBooking = await callCallable(
      "adminOverrideBookingStatus",
      { bookingId, targetStatus: "CANCELLED", reason: "Unauthorized override" },
      normalAdminToken
    );
    expect(normalOverrideBooking.status).to.equal(403);

    const normalBanOtherAdmin = await callCallable(
      "banPlatformAccount",
      { targetUid: superAdminUid, reason: "Privilege escalation attempt" },
      normalAdminToken
    );
    expect(normalBanOtherAdmin.status).to.equal(403);
  });

  it("supports end-to-end support ticket lifecycle with immutable adminAuditLogs", async () => {
    const createRes = await callCallable(
      "createSupportTicket",
      {
        category: "Billing",
        subject: "Invoice GST query",
        message: "Please clarify platform fee breakdown for order",
        bookingId,
      },
      regularUserToken
    );
    expect(createRes.status).to.equal(200);
    createdTicketId = createRes.body.result.ticketId as string;
    expect(createdTicketId).to.be.a("string").with.length.greaterThan(0);

    // Regular user cannot update their own support ticket status
    const selfUpdate = await callCallable(
      "updateSupportTicket",
      { ticketId: createdTicketId, status: "RESOLVED", resolutionNotes: "Self close" },
      regularUserToken
    );
    expect(selfUpdate.status).to.equal(403);

    // Active Admin updates ticket & writes audit log
    const adminUpdate = await callCallable(
      "updateSupportTicket",
      { ticketId: createdTicketId, status: "RESOLVED", resolutionNotes: "Explained breakdown & sent receipt." },
      normalAdminToken
    );
    expect(adminUpdate.status).to.equal(200);

    const ticketSnap = await db.collection("support_tickets").doc(createdTicketId).get();
    expect(ticketSnap.data()?.status).to.equal("RESOLVED");
    expect(ticketSnap.data()?.assignedAdminUid).to.equal(normalAdminUid);
  });

  it("executes Super Admin root governance: platform config, booking override, admin provisioning & demotion with audit trail", async () => {
    // 1. Update platform configuration
    const cfgRes = await callCallable(
      "updatePlatformConfig",
      {
        platformFeePercent: 12,
        taxRatePercent: 18,
        codMaxLimitInr: 10000,
        allowedCategories: ["Cameras", "Drones", "Audio & Sound"],
        serviceableCities: ["Bengaluru", "Mumbai", "Pune"],
        maintenanceMode: false,
        reason: "Phase 13 launch commercial configuration",
      },
      superAdminToken
    );
    expect(cfgRes.status).to.equal(200);

    const getCfg = await callCallable("getPlatformConfig", {}, normalAdminToken);
    expect(getCfg.status).to.equal(200);
    expect(getCfg.body.result.config.platformFeePercent).to.equal(12);
    expect(getCfg.body.result.config.codMaxLimitInr).to.equal(10000);

    // 2. Super Admin booking override (audited in adminAuditLogs + bookingEvents)
    const ovRes = await callCallable(
      "adminOverrideBookingStatus",
      { bookingId, targetStatus: "CANCELLED", reason: "Emergency operational cancellation" },
      superAdminToken
    );
    expect(ovRes.status).to.equal(200);
    const bSnap = await db.collection("bookings").doc(bookingId).get();
    expect(bSnap.data()?.status).to.equal("CANCELLED");

    // 3. Provision a sub-admin and then demote them cleanly (revoking claims & deleting adminUsers doc)
    const createAdm = await callCallable(
      "createAdmin",
      {
        email: "p13subadmin@test.com",
        password: "SubAdminPassword123!",
        fullName: "Phase 13 Sub Admin",
        role: "support_manager",
        department: "Customer Experience",
      },
      superAdminToken
    );
    expect(createAdm.status).to.equal(200);
    provisionedAdminUid = createAdm.body.result.admin.uid as string;

    const demoteRes = await callCallable(
      "demoteAdmin",
      { targetUid: provisionedAdminUid, reason: "Rotation completed" },
      superAdminToken
    );
    expect(demoteRes.status).to.equal(200);

    const subAdminDoc = await db.collection("adminUsers").doc(provisionedAdminUid).get();
    expect(subAdminDoc.exists).to.equal(false);
    const subAuthUser = await auth.getUser(provisionedAdminUid);
    expect(subAuthUser.customClaims?.admin).to.equal(false);

    // 4. Verify immutable audit logs captured all governance actions
    const logsRes = await callCallable("getAdminAuditLogs", { limit: 50 }, superAdminToken);
    expect(logsRes.status).to.equal(200);
    const actions: string[] = logsRes.body.result.logs.map((l: any) => l.action);
    expect(actions).to.include("UPDATE_PLATFORM_CONFIG");
    expect(actions).to.include("ROOT_OVERRIDE_BOOKING");
    expect(actions).to.include("CREATE_ADMIN");
    expect(actions).to.include("DEMOTE_ADMIN");
    expect(actions).to.include("UPDATE_SUPPORT_TICKET");
  });
});
