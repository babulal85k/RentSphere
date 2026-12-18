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
  if (idToken) headers["Authorization"] = `Bearer ${idToken}`;
  const resp = await fetch(`${FUNCTIONS_BASE}/${fnName}`, {
    method: "POST",
    headers,
    body: JSON.stringify({ data }),
  });
  const body = await resp.json();
  return { status: resp.status, body };
}

describe("Admin & Super Admin RBAC Console Backend Security Suite", () => {
  const superAdminUid = "rbac_super_root";
  const supportAgentUid = "rbac_support_agent";
  const financeMgrUid = "rbac_finance_mgr";
  const customerUid = "rbac_customer";

  let superAdminToken = "";
  let supportAgentToken = "";
  let financeMgrToken = "";
  let customerToken = "";

  let invitedUid = "";
  const ticketId = "rbac_ticket_01";

  before(async () => {
    superAdminToken = await getIdTokenForUid(superAdminUid, "rbacsuper@test.com", {
      admin: true,
      superAdmin: true,
      role: "super_admin",
    });
    supportAgentToken = await getIdTokenForUid(supportAgentUid, "rbacsupport@test.com", {
      admin: true,
      superAdmin: false,
      role: "support_agent",
    });
    financeMgrToken = await getIdTokenForUid(financeMgrUid, "rbacfinance@test.com", {
      admin: true,
      superAdmin: false,
      role: "finance_manager",
    });
    customerToken = await getIdTokenForUid(customerUid, "rbaccust@test.com");

    const now = Date.now();
    await Promise.all([
      db.collection("adminUsers").doc(superAdminUid).set({
        uid: superAdminUid,
        email: "rbacsuper@test.com",
        fullName: "RBAC Root Super Admin",
        role: "super_admin",
        department: "Executive",
        permissions: ["ALL_ACCESS"],
        status: "ACTIVE",
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("adminUsers").doc(supportAgentUid).set({
        uid: supportAgentUid,
        email: "rbacsupport@test.com",
        fullName: "RBAC Support Agent",
        role: "support_agent",
        department: "Customer Experience",
        permissions: ["VIEW_DASHBOARD", "SUPPORT_VIEW", "SUPPORT_MANAGE"],
        status: "ACTIVE",
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("adminUsers").doc(financeMgrUid).set({
        uid: financeMgrUid,
        email: "rbacfinance@test.com",
        fullName: "RBAC Finance Manager",
        role: "finance_manager",
        department: "Finance & Accounts",
        permissions: ["VIEW_DASHBOARD", "PAYMENTS_VIEW", "REPORTS_VIEW", "REPORTS_EXPORT"],
        status: "ACTIVE",
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("users").doc(customerUid).set({
        uid: customerUid,
        fullName: "RBAC Customer",
        email: "rbaccust@test.com",
        role: "TAKER",
        status: "ACTIVE",
        createdAt: now,
      }),
      db.collection("support_tickets").doc(ticketId).set({
        id: ticketId,
        authorId: customerUid,
        authorName: "RBAC Customer",
        authorEmail: "rbaccust@test.com",
        category: "Delivery",
        subject: "Delayed courier pickup",
        message: "Need assistance with return pickup slot.",
        status: "OPEN",
        createdAt: now,
        updatedAt: now,
      }),
      db.collection("payments").doc("rbac_pay_01").set({
        id: "rbac_pay_01",
        bookingId: "rbac_bk_01",
        amountPaise: 250000,
        capturedAmountPaise: 250000,
        status: "CAPTURED",
        paymentMethod: "UPI",
        createdAt: now,
        capturedAt: now,
      }),
      db.collection("ledgerEntries").doc("rbac_led_01").set({
        id: "rbac_led_01",
        account: "PLATFORM_FEE_REVENUE",
        direction: "CREDIT",
        amountPaise: 25000,
        createdAt: now,
      }),
    ]);
  });

  it("enforces strict RBAC: support_agent can manage support tickets with internal notes but is blocked from finance, audit logs, and admin management", async () => {
    const ticketRes = await callCallable(
      "updateSupportTicket",
      {
        ticketId,
        status: "IN_PROGRESS",
        resolutionNotes: "Coordinating courier pickup.",
        internalNote: "Private ops note: escalated to hub lead.",
      },
      supportAgentToken
    );
    expect(ticketRes.status).to.equal(200);
    expect(ticketRes.body.result.success).to.equal(true);

    // Verify internal note persisted in admin-only collection
    const notesSnap = await db
      .collection("supportTicketInternalNotes")
      .where("ticketId", "==", ticketId)
      .get();
    expect(notesSnap.empty).to.equal(false);

    // Financial report MUST be denied for support_agent
    const finDenied = await callCallable("getAdminFinancialReport", {}, supportAgentToken);
    expect(finDenied.status).to.equal(403);

    // Audit logs MUST be denied for support_agent
    const auditDenied = await callCallable("getAdminAuditLogs", {}, supportAgentToken);
    expect(auditDenied.status).to.equal(403);

    // Super Admin callables MUST be denied for support_agent
    const inviteDenied = await callCallable(
      "inviteAdmin",
      { email: "rogue@test.com", fullName: "Rogue", role: "platform_admin" },
      supportAgentToken
    );
    expect(inviteDenied.status).to.equal(403);

    const cfgDenied = await callCallable(
      "updatePlatformConfig",
      { platformFeePercent: 2, reason: "Unauthorized attempt" },
      supportAgentToken
    );
    expect(cfgDenied.status).to.equal(403);

    // Verify DENIED security attempt was recorded in immutable adminAuditLogs
    const deniedLogs = await db
      .collection("adminAuditLogs")
      .where("adminId", "==", supportAgentUid)
      .where("result", "==", "DENIED")
      .get();
    expect(deniedLogs.empty).to.equal(false);
  });

  it("allows finance_manager to retrieve date-filtered verified financial reports while blocking config/admin writes", async () => {
    const now = Date.now();
    const finRes = await callCallable(
      "getAdminFinancialReport",
      { startDateMs: now - 3600_000, endDateMs: now + 3600_000 },
      financeMgrToken
    );
    expect(finRes.status).to.equal(200);
    const report = finRes.body.result.report;
    expect(report.totalCapturedPaise).to.be.at.least(250000);
    expect(report.platformRevenuePaise).to.be.at.least(25000);
    expect(report.recentPayments).to.be.an("array");

    const updatePermDenied = await callCallable(
      "updateAdminPermissions",
      { targetUid: supportAgentUid, role: "platform_admin", permissions: ["ALL_ACCESS"] },
      financeMgrToken
    );
    expect(updatePermDenied.status).to.equal(403);
  });

  it("supports Super Admin inviteAdmin, updateAdminPermissions (stripping Super Admin codes), revokeAdminSession, and blocks self-suspension", async () => {
    const inviteRes = await callCallable(
      "inviteAdmin",
      {
        email: "newopsadmin@test.com",
        fullName: "New Ops Admin",
        role: "inventory_manager",
        permissions: ["LISTINGS_VIEW", "LISTINGS_MODERATE", "ALL_ACCESS", "CONFIG_MANAGE"],
        assignedArea: "Bengaluru",
      },
      superAdminToken
    );
    expect(inviteRes.status).to.equal(200);
    expect(inviteRes.body.result.success).to.equal(true);
    invitedUid = inviteRes.body.result.uid;
    expect(invitedUid).to.be.a("string").and.not.be.empty;
    // Super Admin reserved permissions must be stripped for normal admins
    expect(inviteRes.body.result.permissions).to.not.include("ALL_ACCESS");
    expect(inviteRes.body.result.permissions).to.not.include("CONFIG_MANAGE");
    expect(inviteRes.body.result.permissions).to.include("LISTINGS_MODERATE");

    // Update permissions + revoke session
    const updateRes = await callCallable(
      "updateAdminPermissions",
      {
        targetUid: invitedUid,
        role: "vendor_manager",
        permissions: ["OWNERS_VIEW", "OWNERS_VERIFY", "STORES_VIEW", "ADMINS_MANAGE"],
        assignedArea: "Karnataka",
        reason: "Promoted to Karnataka owner verification lead",
        revokeSession: true,
      },
      superAdminToken
    );
    expect(updateRes.status).to.equal(200);
    expect(updateRes.body.result.permissions).to.include("OWNERS_VERIFY");
    expect(updateRes.body.result.permissions).to.not.include("ADMINS_MANAGE");

    // Explicit session revocation
    const revokeRes = await callCallable(
      "revokeAdminSession",
      { targetUid: invitedUid, reason: "Security rotation" },
      superAdminToken
    );
    expect(revokeRes.status).to.equal(200);
    expect(revokeRes.body.result.success).to.equal(true);

    // Protect last active Super Admin / self-suspension
    const selfSuspend = await callCallable(
      "suspendAdmin",
      { targetUid: superAdminUid, suspend: true, reason: "Self test" },
      superAdminToken
    );
    expect(selfSuspend.status).to.equal(400);

    // Regular customer cannot access any admin endpoint
    const custDash = await callCallable("getAdminDashboard", {}, customerToken);
    expect(custDash.status).to.equal(403);
  });

  it("returns verified date-filtered dashboard metrics and saves extended platform config with audit diff", async () => {
    const dashRes = await callCallable(
      "getAdminDashboard",
      { startDateMs: Date.now() - 7 * 24 * 3600_000, endDateMs: Date.now() + 3600_000 },
      superAdminToken
    );
    expect(dashRes.status).to.equal(200);
    expect(dashRes.body.result).to.have.property("grossBookingVolumePaise");
    expect(dashRes.body.result).to.have.property("platformRevenuePaise");
    expect(dashRes.body.result).to.have.property("bookingStatusBreakdown");
    expect(dashRes.body.result).to.have.property("securityAlertsCount");

    const cfgSave = await callCallable(
      "updatePlatformConfig",
      {
        platformFeePercent: 12,
        taxRatePercent: 18,
        codMaxLimitInr: 10000,
        serviceablePinCodes: ["560001", "560034", "invalid"],
        deliveryZones: ["HYPER_LOCAL", "CITY_WIDE"],
        cancellationPolicyText: "Verified cancellation policy.",
        damagePolicyText: "Verified damage policy.",
        reason: "Quarterly commercial policy update",
      },
      superAdminToken
    );
    expect(cfgSave.status).to.equal(200);
    expect(cfgSave.body.result.config.serviceablePinCodes).to.deep.equal(["560001", "560034"]);

    const auditRes = await callCallable("getAdminAuditLogs", { actionFilter: "CONFIG" }, superAdminToken);
    expect(auditRes.status).to.equal(200);
    expect(auditRes.body.result.logs.length).to.be.greaterThan(0);
  });
});
