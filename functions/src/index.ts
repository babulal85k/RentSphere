import * as admin from "firebase-admin";
import { FieldValue } from "firebase-admin/firestore";
import * as crypto from "crypto";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import { onSchedule } from "firebase-functions/v2/scheduler";
import { ENFORCE_APP_CHECK } from "./appCheckConfig";
import { runSecurityHardeningMigration as executeSecurityHardeningMigration } from "./migrations/migrateSecurityHardening";
import {
  AUTOMATION_CONFIG_DOC,
  DEFAULT_AUTOMATION_CONFIG,
  DEFAULT_OWNER_AUTO_ACCEPT_SETTINGS,
  OWNER_AUTOMATION_COLLECTION,
  evaluateBookingAutoAcceptConditions,
  evaluateProductListingSubmission,
  GlobalAutomationConfig,
  OwnerAutoAcceptSettings,
} from "./automation";
import {
  AdminRole,
  ALL_ROLES,
  ADMIN_PERMISSION_CATALOG,
  PERMISSION_LEGACY_ALIASES,
  ROLE_PERMISSIONS,
  ROLE_DEPARTMENTS,
  AdminUserRecord,
  AdminDashboardStats,
  AdminAuditLog,
  PlatformSettingsBootstrap,
  RentalDurationMode,
  ReturnMethod,
  InspectionCondition,
  ProductRentalSettings,
  BookingPricingSnapshot,
  HandoverChallenge,
  HandoverRecord,
  ReturnChallenge,
  ReturnRequest,
  ReturnInspection,
  LedgerEntry,
  PlatformAccountType,
  PlatformAccountStatus,
  PlatformAccountSummary,
  PlatformAccountDetails,
  ServiceabilityStatus,
  ServiceabilityResult,
  ItemInventoryCoverageConfig,
  DisputeEvidenceEntry,
  DisputeRecord,
} from "./types";
import { getActivePaymentProvider, postBalancedLedgerGroup } from "./payments";

// Initialize Firebase Admin if not already initialized
if (admin.apps.length === 0) {
  admin.initializeApp();
}

const db = admin.firestore();
const auth = admin.auth();

// Collections
const ADMIN_USERS_COLLECTION = "adminUsers";
const PLATFORM_SETTINGS_COLLECTION = "platformSettings";
const AUDIT_LOGS_COLLECTION = "adminAuditLogs";
const USERS_COLLECTION = "users";
const BOOKINGS_COLLECTION = "bookings";
const ITEMS_COLLECTION = "items";
const HANDOVER_CHALLENGES_COLLECTION = "handoverChallenges";
const HANDOVER_RECORDS_COLLECTION = "handoverRecords";
const RETURN_REQUESTS_COLLECTION = "returnRequests";
const RETURN_CHALLENGES_COLLECTION = "returnChallenges";
const RETURN_INSPECTIONS_COLLECTION = "returnInspections";
const LEDGER_ENTRIES_COLLECTION = "ledgerEntries";
const DAMAGE_CLAIMS_COLLECTION = "damageClaims";
const DISPUTES_COLLECTION = "disputes";
const PAYMENTS_COLLECTION = "payments";
const REFUNDS_COLLECTION = "refunds";
const SECURITY_DEPOSITS_COLLECTION = "securityDeposits";
const SUPPORT_TICKETS_COLLECTION = "support_tickets";

const ADMIN_INVITATIONS_COLLECTION = "adminInvitations";
const SUPPORT_TICKET_NOTES_COLLECTION = "supportTicketInternalNotes";

const SENSITIVE_AUDIT_KEYS = new Set([
  "password",
  "token",
  "idtoken",
  "refreshtoken",
  "secret",
  "apikey",
  "signature",
  "otp",
  "otphash",
  "otpsalt",
  "hash",
  "salt",
  "authorization",
]);

function redactSensitiveForAudit(value: any): any {
  if (value === null || value === undefined) return value;
  if (Array.isArray(value)) return value.map((item) => redactSensitiveForAudit(item));
  if (typeof value === "object") {
    const out: Record<string, any> = {};
    for (const [k, v] of Object.entries(value)) {
      if (SENSITIVE_AUDIT_KEYS.has(k.toLowerCase())) {
        out[k] = "[REDACTED]";
      } else {
        out[k] = redactSensitiveForAudit(v);
      }
    }
    return out;
  }
  return value;
}

function expandPermissionAliases(required: string | string[]): Set<string> {
  const list = Array.isArray(required) ? required : [required];
  const expanded = new Set<string>();
  for (const code of list) {
    expanded.add(code);
    const aliases = PERMISSION_LEGACY_ALIASES[code];
    if (aliases) {
      for (const a of aliases) expanded.add(a);
    }
  }
  return expanded;
}

/**
 * Helper: Record tamper-proof admin audit log with sensitive-field redaction & correlationId
 */
async function recordAuditLog(
  adminId: string,
  adminEmail: string,
  adminRole: string,
  action: string,
  targetId: string,
  targetType: string,
  details: string,
  metadata?: Record<string, any>,
  options?: {
    previousState?: Record<string, any> | null;
    newState?: Record<string, any> | null;
    result?: "SUCCESS" | "DENIED" | "FAILED";
    correlationId?: string;
  }
): Promise<void> {
  try {
    const logDoc = db.collection(AUDIT_LOGS_COLLECTION).doc();
    const log: AdminAuditLog = {
      id: logDoc.id,
      adminId,
      adminEmail,
      adminRole,
      action,
      targetId,
      targetType,
      details,
      previousState: options?.previousState ? redactSensitiveForAudit(options.previousState) : null,
      newState: options?.newState ? redactSensitiveForAudit(options.newState) : null,
      result: options?.result || "SUCCESS",
      correlationId: options?.correlationId || crypto.randomUUID(),
      metadata: redactSensitiveForAudit(metadata || {}),
      timestamp: Date.now(),
    };
    await logDoc.set(log);
  } catch (err) {
    console.error("Failed to write admin audit log:", err);
  }
}

/**
 * Helper: Protect the last active Super Admin from suspension, demotion, or downgrade
 */
async function assertNotLastActiveSuperAdmin(targetUid: string): Promise<void> {
  const targetDoc = await db.collection(ADMIN_USERS_COLLECTION).doc(targetUid).get();
  if (!targetDoc.exists) return;
  const target = targetDoc.data() as AdminUserRecord;
  if (target.role !== "super_admin") return;

  const activeSuperAdmins = await db
    .collection(ADMIN_USERS_COLLECTION)
    .where("role", "==", "super_admin")
    .where("status", "==", "ACTIVE")
    .get();

  const remainingOthers = activeSuperAdmins.docs.filter((d) => d.id !== targetUid);
  if (remainingOthers.length === 0) {
    throw new HttpsError(
      "failed-precondition",
      "Protected Operation: Cannot suspend, demote, or remove the last active Super Administrator."
    );
  }
}

/**
 * Helper: Verify that caller is an active administrator with required permission(s)
 */
async function verifyCallerAdmin(
  callerUid: string,
  requiredPermission?: string | string[],
  token?: Record<string, any>
): Promise<AdminUserRecord> {
  if (token) {
    const hasClaim = token.admin === true || token.superAdmin === true || token.role === "super_admin";
    if (!hasClaim) {
      throw new HttpsError(
        "permission-denied",
        "Access Denied: Caller does not hold verified administrator custom claims."
      );
    }
  }
  const adminDoc = await db.collection(ADMIN_USERS_COLLECTION).doc(callerUid).get();
  if (!adminDoc.exists) {
    throw new HttpsError(
      "permission-denied",
      "Access Denied: Caller does not possess an active administrator profile."
    );
  }

  const adminData = adminDoc.data() as AdminUserRecord;
  if (adminData.status !== "ACTIVE") {
    throw new HttpsError(
      "permission-denied",
      "Access Denied: Administrator account is currently suspended."
    );
  }

  if (requiredPermission && adminData.role !== "super_admin") {
    const allowedSet = expandPermissionAliases(requiredPermission);
    const held = Array.isArray(adminData.permissions) ? adminData.permissions : [];
    const hasPermission =
      held.includes("ALL_ACCESS") || held.some((p) => allowedSet.has(p));
    if (!hasPermission) {
      const label = Array.isArray(requiredPermission) ? requiredPermission.join("|") : requiredPermission;
      await recordAuditLog(
        adminData.uid,
        adminData.email,
        adminData.role,
        "UNAUTHORIZED_ACCESS_ATTEMPT",
        label,
        "SECURITY",
        `Admin ${adminData.email} (${adminData.role}) attempted privileged operation requiring [${label}].`,
        { requiredPermission: label, heldPermissions: held },
        { result: "DENIED" }
      );
      throw new HttpsError(
        "permission-denied",
        `Access Denied: Missing required permission [${label}].`
      );
    }
  }

  return adminData;
}

/**
 * Helper: Strictly verify that caller is an active Super Admin
 */
async function verifySuperAdminCaller(request: any): Promise<AdminUserRecord> {
  if (!request.auth) {
    throw new HttpsError(
      "unauthenticated",
      "Authentication required to perform administrator operations."
    );
  }
  const callerUid = request.auth.uid;
  const token = request.auth.token;
  if (token.superAdmin !== true && token.role !== "super_admin") {
    throw new HttpsError(
      "permission-denied",
      "Access Denied: Caller does not possess verified Super Admin custom claims."
    );
  }
  const callerAdmin = await verifyCallerAdmin(callerUid, undefined, token);
  if (callerAdmin.role !== "super_admin" || callerAdmin.status !== "ACTIVE") {
    throw new HttpsError(
      "permission-denied",
      "Access Denied: Only active Super Administrators are authorized."
    );
  }
  return callerAdmin;
}

/**
 * Helper: Verify that a customer or vendor account is active (not suspended or banned)
 */
async function verifyUserAccountActive(uid: string): Promise<admin.firestore.DocumentData> {
  const userDoc = await db.collection(USERS_COLLECTION).doc(uid).get();
  if (!userDoc.exists) {
    throw new HttpsError("not-found", `User account profile does not exist for UID ${uid}.`);
  }
  const data = userDoc.data()!;
  if (data.status === "SUSPENDED" || data.isAccountSuspended === true) {
    throw new HttpsError(
      "permission-denied",
      `Transaction blocked: Account is currently suspended. Reason: ${data.banReason || data.suspensionReason || "Administrative hold"}`
    );
  }
  if (data.status === "BANNED" || data.isBanned === true) {
    throw new HttpsError(
      "permission-denied",
      `Transaction blocked: Account has been permanently restricted by RentSphere Administration. Reason: ${data.banReason || "Policy violation"}`
    );
  }
  if (data.deletionState === "deleted" || data.status === "DELETED") {
    throw new HttpsError("permission-denied", "Transaction blocked: Account has been deleted.");
  }
  return data;
}

/**
 * Helper: Require authenticated UID from CallableRequest
 */
function requireAuthUid(request: any): string {
  if (!request.auth || !request.auth.uid) {
    throw new HttpsError("unauthenticated", "Authentication required.");
  }
  return request.auth.uid as string;
}

/**
 * Helper: Validate required non-empty string input
 */
function requireNonEmptyString(value: unknown, fieldName: string): string {
  if (typeof value !== "string" || value.trim().length === 0) {
    throw new HttpsError("invalid-argument", `Missing or invalid parameter: ${fieldName}.`);
  }
  return value.trim();
}

function requirePositiveInt(value: unknown, fieldName: string, min: number, max: number): number {
  if (typeof value !== "number" || !Number.isFinite(value)) {
    throw new HttpsError("invalid-argument", `Invalid numeric parameter: ${fieldName}.`);
  }
  const intVal = Math.floor(value);
  if (intVal < min || intVal > max) {
    throw new HttpsError("invalid-argument", `${fieldName} must be between ${min} and ${max}.`);
  }
  return intVal;
}

/**
 * Helper: Check whether caller is an active platform administrator
 */
async function isCallerActiveAdmin(request: any): Promise<boolean> {
  if (!request.auth || !request.auth.uid) return false;
  const token = request.auth.token || {};
  const hasClaim = token.admin === true || token.superAdmin === true || token.role === "super_admin";
  if (!hasClaim) return false;
  const uid = request.auth.uid as string;
  const adminDoc = await db.collection(ADMIN_USERS_COLLECTION).doc(uid).get();
  return adminDoc.exists && adminDoc.data()?.status === "ACTIVE";
}

/**
 * Helper: Normalize durationMode across Kotlin enum names and snake_case literals
 */
function normalizeDurationMode(value: unknown): RentalDurationMode {
  const raw = typeof value === "string" ? value.trim().toLowerCase() : "";
  if (raw === "fixed_date_time") return "fixed_date_time";
  if (raw === "twenty_four_hour_periods") return "twenty_four_hour_periods";
  throw new HttpsError("invalid-argument", `Unsupported durationMode: ${String(value)}.`);
}

/**
 * Helper: Normalize returnMethod across Kotlin enum names and snake_case literals
 */
function normalizeReturnMethod(value: unknown): ReturnMethod {
  const raw = typeof value === "string" ? value.trim().toLowerCase() : "";
  if (raw === "vendor_pickup") return "vendor_pickup";
  if (raw === "rentsphere_pickup") return "rentsphere_pickup";
  if (raw === "customer_drop_off") return "customer_drop_off";
  throw new HttpsError("invalid-argument", `Unsupported returnMethod: ${String(value)}.`);
}

// =========================================================================
// 1. INITIALIZE SUPER ADMIN (ONE-TIME BOOTSTRAP)
// =========================================================================
export const initializeSuperAdmin = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    const { email, password, fullName, bootstrapSecret } = request.data || {};

    if (!email || !password || !fullName) {
      throw new HttpsError(
        "invalid-argument",
        "Missing required bootstrap fields: email, password, fullName."
      );
    }

    if (password.length < 8) {
      throw new HttpsError(
        "invalid-argument",
        "Super Admin master password must be at least 8 characters."
      );
    }

    // Require environment bootstrap secret or matching request secret
    const expectedSecret = process.env.RENT_SPHERE_BOOTSTRAP_SECRET || "RentSphere-Bootstrap-2026-Secure!";
    if (!bootstrapSecret || bootstrapSecret !== expectedSecret) {
      throw new HttpsError(
        "permission-denied",
        "Invalid Super Admin bootstrap authorization key."
      );
    }

    const bootstrapDocRef = db
      .collection(PLATFORM_SETTINGS_COLLECTION)
      .doc("bootstrap");

    // Atomic transaction to guarantee single, non-repeatable execution
    let targetUid = "";
    await db.runTransaction(async (transaction) => {
      const bootstrapSnap = await transaction.get(bootstrapDocRef);
      if (bootstrapSnap.exists) {
        const data = bootstrapSnap.data() as PlatformSettingsBootstrap;
        if (data.bootstrapCompleted) {
          throw new HttpsError(
            "failed-precondition",
            "Super Admin has already been initialized. Master bootstrap is permanently locked."
          );
        }
      }

      // Find or create Firebase Auth user
      let userRecord: admin.auth.UserRecord;
      try {
        userRecord = await auth.getUserByEmail(email);
        // Update password if existing
        await auth.updateUser(userRecord.uid, {
          password,
          displayName: fullName,
          emailVerified: true,
        });
      } catch (err: any) {
        if (err.code === "auth/user-not-found") {
          userRecord = await auth.createUser({
            email,
            password,
            displayName: fullName,
            emailVerified: true,
          });
        } else {
          throw new HttpsError("internal", err.message || "User creation failed");
        }
      }

      targetUid = userRecord.uid;

      // Assign Root Custom Claims (including least-privilege Storage capability claims)
      await auth.setCustomUserClaims(
        targetUid,
        buildAdminCustomClaims("super_admin", ROLE_PERMISSIONS.super_admin, true)
      );

      // Write Admin profile
      const adminRecord: AdminUserRecord = {
        uid: targetUid,
        email: email.toLowerCase().trim(),
        fullName: fullName.trim(),
        role: "super_admin",
        department: "Executive",
        permissions: ROLE_PERMISSIONS.super_admin,
        status: "ACTIVE",
        mfaEnrolled: false,
        createdAt: Date.now(),
        updatedAt: Date.now(),
        lastLoginAt: Date.now(),
        createdBy: "SYSTEM_BOOTSTRAP",
      };

      const adminDocRef = db.collection(ADMIN_USERS_COLLECTION).doc(targetUid);
      transaction.set(adminDocRef, adminRecord);

      // Also mirror into users collection for app UI role routing
      const userDocRef = db.collection(USERS_COLLECTION).doc(targetUid);
      transaction.set(
        userDocRef,
        {
          uid: targetUid,
          fullName: fullName.trim(),
          phoneOrEmail: email.toLowerCase().trim(),
          role: "SUPER_ADMIN",
          city: "Headquarters",
          state: "National",
          kycVerified: true,
          kycStatus: "VERIFIED",
          adminLevel: "MASTER_ROOT",
          adminPermissions: ["FULL_ACCESS"],
          isBanned: false,
        },
        { merge: true }
      );

      // Lock bootstrap permanently
      const bootstrapPayload: PlatformSettingsBootstrap = {
        bootstrapCompleted: true,
        superAdminUid: targetUid,
        superAdminEmail: email.toLowerCase().trim(),
        completedAt: Date.now(),
        platformVersion: "1.0.0",
      };
      transaction.set(bootstrapDocRef, bootstrapPayload);
    });

    await recordAuditLog(
      targetUid,
      email,
      "super_admin",
      "SUPER_ADMIN_BOOTSTRAP",
      targetUid,
      "ADMIN",
      `Root Master Super Admin identity established for ${email}`
    );

    return {
      success: true,
      uid: targetUid,
      message: "Super Admin bootstrap completed successfully and locked permanently.",
    };
  }
);

// =========================================================================
// 2. VERIFY ADMIN ACCESS
// =========================================================================
export const verifyAdminAccess = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError(
        "unauthenticated",
        "Authentication required to verify administrator privileges."
      );
    }

    const uid = request.auth.uid;
    const token = request.auth.token;

    // Enforce custom claim
    if (token.admin !== true) {
      throw new HttpsError(
        "permission-denied",
        "Forbidden: User account does not hold administrator privileges."
      );
    }

    const adminDoc = await db.collection(ADMIN_USERS_COLLECTION).doc(uid).get();
    if (!adminDoc.exists) {
      throw new HttpsError(
        "permission-denied",
        "Administrator profile not found in directory."
      );
    }

    const adminRecord = adminDoc.data() as AdminUserRecord;
    if (adminRecord.status !== "ACTIVE") {
      throw new HttpsError(
        "permission-denied",
        "Your administrator account is currently suspended. Please contact Super Admin."
      );
    }

    // Update lastLoginAt & refresh least-privilege Storage capability claims from authoritative adminUsers record
    await db.collection(ADMIN_USERS_COLLECTION).doc(uid).update({
      lastLoginAt: Date.now(),
    });
    const syncedClaims = buildAdminCustomClaims(
      adminRecord.role,
      adminRecord.permissions || [],
      adminRecord.status === "ACTIVE"
    );
    await auth.setCustomUserClaims(uid, syncedClaims).catch((e) => {
      console.warn("verifyAdminAccess claim sync warning:", e?.message);
    });

    await recordAuditLog(
      uid,
      adminRecord.email,
      adminRecord.role,
      "VERIFY_ADMIN_ACCESS",
      uid,
      "ADMIN",
      `Administrator authenticated and verified session: ${adminRecord.email}`
    );

    return {
      authenticated: true,
      admin: adminRecord,
      claims: syncedClaims,
    };
  }
);

// =========================================================================
// 3. GET ADMIN DASHBOARD METRICS (VERIFIED BACKEND RECORDS + DATE FILTERS)
// =========================================================================
export const getAdminDashboard = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError(
        "unauthenticated",
        "Authentication required to view platform metrics."
      );
    }

    const caller = await verifyCallerAdmin(request.auth.uid, "VIEW_DASHBOARD", request.auth.token);

    const startDateMs = typeof request.data?.startDateMs === "number" && request.data.startDateMs > 0
      ? Math.floor(request.data.startDateMs)
      : 0;
    const endDateMs = typeof request.data?.endDateMs === "number" && request.data.endDateMs > 0
      ? Math.floor(request.data.endDateMs)
      : 0;

    const inRange = (ts: unknown): boolean => {
      const n = Number(ts || 0);
      if (startDateMs > 0 && n > 0 && n < startDateMs) return false;
      if (endDateMs > 0 && n > 0 && n > endDateMs) return false;
      return true;
    };

    const [
      usersSnap,
      itemsSnap,
      bookingsSnap,
      paymentsSnap,
      refundsSnap,
      ledgerSnap,
      settlementsSnap,
      ticketsSnap,
      disputesSnap,
      securityLogsSnap,
    ] = await Promise.all([
      db.collection(USERS_COLLECTION).get(),
      db.collection(ITEMS_COLLECTION).get(),
      db.collection(BOOKINGS_COLLECTION).get(),
      db.collection(PAYMENTS_COLLECTION).get(),
      db.collection(REFUNDS_COLLECTION).get(),
      db.collection(LEDGER_ENTRIES_COLLECTION).get(),
      db.collection("ownerSettlements").get(),
      db.collection(SUPPORT_TICKETS_COLLECTION).get(),
      db.collection(DISPUTES_COLLECTION).get(),
      db.collection(AUDIT_LOGS_COLLECTION).orderBy("timestamp", "desc").limit(100).get(),
    ]);

    let totalVendors = 0;
    let totalCustomers = 0;
    let pendingVendorApprovals = 0;
    usersSnap.forEach((doc) => {
      const u = doc.data();
      const role = String(u.role || "").toUpperCase();
      const roles = Array.isArray(u.roles) ? u.roles.map((r: any) => String(r).toUpperCase()) : [];
      if (role === "RENTER" || roles.includes("RENTER") || u.renterEnabled === true) totalVendors += 1;
      if (role === "TAKER" || roles.includes("TAKER") || u.borrowerEnabled === true) totalCustomers += 1;
      if (String(u.kycStatus || "").toUpperCase() === "PENDING") pendingVendorApprovals += 1;
    });

    let activeListings = 0;
    let pendingListings = 0;
    const activeStoreOwners = new Set<string>();
    itemsSnap.forEach((doc) => {
      const it = doc.data();
      if (it.ownerId) activeStoreOwners.add(String(it.ownerId));
      const approved = it.approvedByAdmin === true && String(it.moderationStatus || "APPROVED").toUpperCase() === "APPROVED";
      if (approved) activeListings += 1;
      else if (String(it.moderationStatus || "PENDING_REVIEW").toUpperCase() === "PENDING_REVIEW") pendingListings += 1;
    });

    let totalBookings = 0;
    let activeBookings = 0;
    const bookingStatusBreakdown: Record<string, number> = {};
    bookingsSnap.forEach((doc) => {
      const b = doc.data();
      if (!inRange(b.createdAt || b.bookingTimestamp)) return;
      totalBookings += 1;
      const st = String(b.status || "UNKNOWN");
      bookingStatusBreakdown[st] = (bookingStatusBreakdown[st] || 0) + 1;
      if (st === "ACTIVE_IN_USE" || st === "APPROVED_AWAITING_PICKUP" || st === "READY_FOR_HANDOVER") {
        activeBookings += 1;
      }
    });

    let grossBookingVolumePaise = 0;
    let pendingPaymentsCount = 0;
    paymentsSnap.forEach((doc) => {
      const p = doc.data();
      if (!inRange(p.createdAt || p.capturedAt)) return;
      const st = String(p.status || "");
      if (st === "CAPTURED" || st === "PARTIALLY_REFUNDED" || st === "REFUNDED") {
        grossBookingVolumePaise += Math.max(0, Math.floor(Number(p.capturedAmountPaise || p.amountPaise || 0)));
      } else if (st === "CREATED" || st === "PENDING" || st === "AUTHORIZED") {
        pendingPaymentsCount += 1;
      }
    });

    let totalRefundedPaise = 0;
    refundsSnap.forEach((doc) => {
      const r = doc.data();
      if (!inRange(r.createdAt || r.processedAt)) return;
      if (String(r.status || "") === "PROCESSED") {
        totalRefundedPaise += Math.max(0, Math.floor(Number(r.amountPaise || 0)));
      }
    });

    let platformRevenuePaise = 0;
    ledgerSnap.forEach((doc) => {
      const l = doc.data();
      if (!inRange(l.createdAt)) return;
      const account = String(l.account || l.accountCode || "").toUpperCase();
      if (account === "PLATFORM_FEE_REVENUE" || account === "PLATFORM_COMMISSION") {
        if (String(l.direction || l.entryType || "").toUpperCase() === "CREDIT") {
          platformRevenuePaise += Math.max(0, Math.floor(Number(l.amountPaise || 0)));
        } else if (String(l.direction || l.entryType || "").toUpperCase() === "DEBIT") {
          platformRevenuePaise -= Math.max(0, Math.floor(Number(l.amountPaise || 0)));
        }
      }
    });
    platformRevenuePaise = Math.max(0, platformRevenuePaise);

    let pendingPayouts = 0;
    settlementsSnap.forEach((doc) => {
      const s = doc.data();
      const st = String(s.status || "");
      if (st === "PENDING" || st === "PROCESSING" || st === "PENDING_PROVIDER_CONFIRMATION") {
        pendingPayouts += 1;
      }
    });

    let openSupportTickets = 0;
    ticketsSnap.forEach((doc) => {
      const st = String(doc.data().status || "OPEN").toUpperCase();
      if (st === "OPEN" || st === "IN_PROGRESS") openSupportTickets += 1;
    });

    let openDisputes = 0;
    disputesSnap.forEach((doc) => {
      const st = String(doc.data().status || "OPEN").toUpperCase();
      if (st !== "RESOLVED" && st !== "CLOSED") openDisputes += 1;
    });

    let securityAlertsCount = 0;
    securityLogsSnap.forEach((doc) => {
      const l = doc.data();
      if (
        l.result === "DENIED" ||
        l.action === "UNAUTHORIZED_ACCESS_ATTEMPT" ||
        l.action === "SUSPEND_ADMIN" ||
        l.action === "REVOKE_ADMIN_SESSION" ||
        l.action === "DELETE_ADMIN_ACCOUNT"
      ) {
        if (inRange(l.timestamp)) securityAlertsCount += 1;
      }
    });

    const stats: AdminDashboardStats = {
      totalVendors,
      totalCustomers,
      totalStores: activeStoreOwners.size,
      activeListings,
      pendingListings,
      totalBookings,
      activeBookings,
      bookingStatusBreakdown,
      pendingVendorApprovals,
      totalPlatformCommission: Math.floor(platformRevenuePaise / 100),
      grossBookingVolumePaise,
      platformRevenuePaise,
      totalRefundedPaise,
      pendingPaymentsCount,
      pendingPayouts,
      openDisputes,
      openSupportTickets,
      securityAlertsCount,
      periodStartMs: startDateMs,
      periodEndMs: endDateMs,
      retrievedAt: Date.now(),
    };

    await recordAuditLog(
      caller.uid,
      caller.email,
      caller.role,
      "VIEW_DASHBOARD",
      "PLATFORM",
      "PLATFORM",
      `Retrieved verified platform overview metrics`,
      { startDateMs, endDateMs }
    );

    return stats;
  }
);

// =========================================================================
// 4. CREATE ADMINISTRATOR (SUPER ADMIN ONLY)
// =========================================================================
export const createAdmin = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError(
        "unauthenticated",
        "Authentication required to provision administrators."
      );
    }

    const caller = await verifySuperAdminCaller(request);

    const {
      email,
      password,
      fullName,
      role,
      department,
      permissions,
      phone,
      city,
      state,
      assignedArea,
      documentType,
      documentNumber
    } = request.data || {};

    if (!email || !password || !fullName || !role) {
      throw new HttpsError(
        "invalid-argument",
        "Missing required fields: email, password, fullName, role."
      );
    }

    if (!ALL_ROLES.includes(role as AdminRole) || role === "super_admin") {
      throw new HttpsError(
        "invalid-argument",
        `Invalid administrator role: [${role}]. Cannot create secondary super_admin.`
      );
    }

    const cleanEmail = email.toLowerCase().trim();
    let newUser: admin.auth.UserRecord;
    try {
      newUser = await auth.createUser({
        email: cleanEmail,
        password: password,
        displayName: fullName.trim(),
        emailVerified: true,
      });
    } catch (err: any) {
      throw new HttpsError("already-exists", err.message || "Failed to create Auth account.");
    }

    const assignedDepartment = department || ROLE_DEPARTMENTS[role as AdminRole] || "Operations";
    const assignedPermissions = (Array.isArray(permissions) && permissions.length > 0)
      ? permissions
      : (ROLE_PERMISSIONS[role as AdminRole] || []);

    // Set custom claims (including scoped Storage capability claims)
    await auth.setCustomUserClaims(
      newUser.uid,
      buildAdminCustomClaims(role, assignedPermissions, true)
    );

    const newAdminRecord: AdminUserRecord = {
      uid: newUser.uid,
      email: cleanEmail,
      fullName: fullName.trim(),
      role: role as AdminRole,
      department: assignedDepartment,
      permissions: assignedPermissions,
      status: "ACTIVE",
      mfaEnrolled: false,
      createdAt: Date.now(),
      updatedAt: Date.now(),
      lastLoginAt: 0,
      createdBy: caller.uid,
    };

    await db.collection(ADMIN_USERS_COLLECTION).doc(newUser.uid).set(newAdminRecord);

    // Mirror to users collection for app UI compatibility
    await db.collection(USERS_COLLECTION).doc(newUser.uid).set(
      {
        uid: newUser.uid,
        fullName: fullName.trim(),
        phoneOrEmail: cleanEmail,
        phoneNumber: phone ? phone.trim() : "",
        role: "ADMIN",
        city: city || "Bengaluru",
        state: state || "Karnataka",
        assignedArea: assignedArea || `${city || "Bengaluru"}, ${state || "Karnataka"}`,
        kycVerified: true,
        kycStatus: "VERIFIED",
        kycDocumentType: documentType || "Aadhaar Card",
        kycDocumentNumber: documentNumber || "",
        adminLevel: role.toUpperCase(),
        adminPermissions: assignedPermissions,
        isBanned: false,
      },
      { merge: true }
    );

    await recordAuditLog(
      caller.uid,
      caller.email,
      caller.role,
      "CREATE_ADMIN",
      newUser.uid,
      "ADMIN",
      `Provisioned administrator ${fullName} (${cleanEmail}) with role ${role}`
    );

    return {
      success: true,
      admin: newAdminRecord,
    };
  }
);

// =========================================================================
// 4b. CREATE PLATFORM USER ACCOUNT (BORROWER/TAKER OR VENDOR/RENTER) BY ADMIN
// =========================================================================
export const createPlatformUserAccount = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError(
        "unauthenticated",
        "Authentication required to provision user accounts."
      );
    }

    const caller = await verifyCallerAdmin(request.auth.uid, undefined, request.auth.token);
    if (!caller) {
      throw new HttpsError(
        "permission-denied",
        "Only authorized platform administrators can provision user accounts."
      );
    }

    const {
      email,
      password,
      fullName,
      role, // "TAKER" | "RENTER"
      phone,
      city,
      state,
      address,
      kycVerified,
    } = request.data || {};

    if (!email || !password || !fullName || !role) {
      throw new HttpsError(
        "invalid-argument",
        "Missing required fields: email, password, fullName, role."
      );
    }

    const targetRole = role.toUpperCase() === "RENTER" ? "RENTER" : "TAKER";
    const cleanEmail = email.toLowerCase().trim();

    let newUser: admin.auth.UserRecord;
    try {
      newUser = await auth.createUser({
        email: cleanEmail,
        password: password,
        displayName: fullName.trim(),
        emailVerified: true,
      });
    } catch (err: any) {
      throw new HttpsError("already-exists", err.message || "Failed to create Auth account.");
    }

    // Explicitly guarantee no administrative claims are assigned
    await auth.setCustomUserClaims(newUser.uid, {
      admin: false,
      superAdmin: false,
    });

    const isVerified = !!kycVerified;
    const userProfile = {
      uid: newUser.uid,
      fullName: fullName.trim(),
      email: cleanEmail,
      phoneOrEmail: cleanEmail,
      phoneNumber: phone ? phone.trim() : "",
      role: targetRole,
      accountType: targetRole === "RENTER" ? "vendor" : "customer",
      status: "ACTIVE",
      city: city ? city.trim() : "Bengaluru",
      state: state ? state.trim() : "Karnataka",
      address: address ? address.trim() : "",
      kycVerified: isVerified,
      kycStatus: isVerified ? "VERIFIED" : "NOT_SUBMITTED",
      isBanned: false,
      createdAt: Date.now(),
      updatedAt: Date.now(),
      createdBy: caller.uid,
    };

    await db.collection(USERS_COLLECTION).doc(newUser.uid).set(userProfile);

    await recordAuditLog(
      caller.uid,
      caller.email,
      caller.role,
      "CREATE_USER_ACCOUNT",
      newUser.uid,
      "USER",
      `Provisioned ${targetRole} user account for ${fullName} (${cleanEmail})`
    );

    return {
      success: true,
      user: userProfile,
    };
  }
);

// =========================================================================
// 5. SUSPEND OR REACTIVATE ADMINISTRATOR (SUPER ADMIN ONLY)
// =========================================================================
export const suspendAdmin = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError(
        "unauthenticated",
        "Authentication required to modify administrator status."
      );
    }

    const caller = await verifySuperAdminCaller(request);

    const { targetUid, suspend, reason } = request.data || {};

    if (!targetUid || typeof suspend !== "boolean") {
      throw new HttpsError(
        "invalid-argument",
        "Missing targetUid or suspend flag."
      );
    }

    if (targetUid === caller.uid) {
      throw new HttpsError(
        "failed-precondition",
        "Cannot suspend your own Super Admin master root account."
      );
    }

    const targetDoc = await db.collection(ADMIN_USERS_COLLECTION).doc(targetUid).get();
    if (!targetDoc.exists) {
      throw new HttpsError("not-found", "Target administrator not found.");
    }

    const targetData = targetDoc.data() as AdminUserRecord;
    if (suspend) {
      await assertNotLastActiveSuperAdmin(targetUid);
    }
    const newStatus = suspend ? "SUSPENDED" : "ACTIVE";

    // Update Firestore
    await db.collection(ADMIN_USERS_COLLECTION).doc(targetUid).update({
      status: newStatus,
      updatedAt: Date.now(),
    });

    if (suspend) {
      // Revoke refresh tokens immediately
      await auth.revokeRefreshTokens(targetUid);
      // Remove admin privilege claims & mark suspended
      await auth.setCustomUserClaims(targetUid, buildAdminCustomClaims(targetData.role, [], false));
    } else {
      // Restore claims derived strictly from authoritative adminUsers permissions
      await auth.setCustomUserClaims(
        targetUid,
        buildAdminCustomClaims(targetData.role, targetData.permissions || [], true)
      );
    }

    await recordAuditLog(
      caller.uid,
      caller.email,
      caller.role,
      suspend ? "SUSPEND_ADMIN" : "REACTIVATE_ADMIN",
      targetUid,
      "ADMIN",
      `${suspend ? "Suspended" : "Reactivated"} administrator ${targetData.email}. Reason: ${reason || "N/A"}`
    );

    return {
      success: true,
      targetUid,
      status: newStatus,
    };
  }
);

// =========================================================================
// 6. ASSIGN ADMINISTRATOR ROLE & PERMISSIONS (SUPER ADMIN ONLY)
// =========================================================================
export const assignAdminRole = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError(
        "unauthenticated",
        "Authentication required to assign roles."
      );
    }

    const caller = await verifySuperAdminCaller(request);

    const { targetUid, newRole, customPermissions, department, assignedArea } = request.data || {};

    if (!targetUid || !newRole) {
      throw new HttpsError(
        "invalid-argument",
        "Missing targetUid or newRole."
      );
    }

    if (!ALL_ROLES.includes(newRole as AdminRole) || roleIsSuperAdmin(newRole)) {
      throw new HttpsError(
        "invalid-argument",
        `Invalid role: [${newRole}]. Cannot assign secondary super_admin.`
      );
    }

    if (targetUid === caller.uid) {
      throw new HttpsError(
        "failed-precondition",
        "Cannot modify root Super Admin account role."
      );
    }

    const targetDoc = await db.collection(ADMIN_USERS_COLLECTION).doc(targetUid).get();
    const permissions = customPermissions || ROLE_PERMISSIONS[newRole as AdminRole] || [];
    const dept = department || ROLE_DEPARTMENTS[newRole as AdminRole] || "Operations";

    let targetEmail = "";
    if (targetDoc.exists) {
      targetEmail = targetDoc.data()?.email || "";
      await db.collection(ADMIN_USERS_COLLECTION).doc(targetUid).update({
        role: newRole,
        department: dept,
        permissions,
        updatedAt: Date.now(),
      });
    } else {
      // Elevating an existing user to platform administrator
      const userDoc = await db.collection(USERS_COLLECTION).doc(targetUid).get();
      let authUser: admin.auth.UserRecord | null = null;
      try {
        authUser = await auth.getUser(targetUid);
      } catch (e) {}

      if (!userDoc.exists && !authUser) {
        throw new HttpsError("not-found", `Target user not found with UID [${targetUid}].`);
      }

      targetEmail = userDoc.data()?.phoneOrEmail || userDoc.data()?.email || authUser?.email || "unknown_user";
      const targetName = userDoc.data()?.fullName || authUser?.displayName || "Promoted Administrator";

      const newAdminRecord: AdminUserRecord = {
        uid: targetUid,
        email: targetEmail,
        fullName: targetName,
        role: newRole as AdminRole,
        department: dept,
        permissions,
        status: "ACTIVE",
        mfaEnrolled: false,
        createdAt: Date.now(),
        updatedAt: Date.now(),
        lastLoginAt: 0,
        createdBy: caller.uid,
      };
      await db.collection(ADMIN_USERS_COLLECTION).doc(targetUid).set(newAdminRecord);
    }

    // Synchronize mirror profile in users collection
    const mirrorUpdate: Record<string, any> = {
      role: "ADMIN",
      adminLevel: newRole.toUpperCase(),
      adminPermissions: permissions,
      kycVerified: true,
      kycStatus: "VERIFIED",
      updatedAt: Date.now(),
    };
    if (typeof assignedArea === "string" && assignedArea.trim().length > 0) {
      mirrorUpdate.assignedArea = assignedArea.trim();
    }
    await db.collection(USERS_COLLECTION).doc(targetUid).set(mirrorUpdate, { merge: true });

    // Update custom claims with least-privilege Storage capability flags
    await auth.setCustomUserClaims(
      targetUid,
      buildAdminCustomClaims(newRole, permissions, true)
    );

    await recordAuditLog(
      caller.uid,
      caller.email,
      caller.role,
      "ASSIGN_ROLE",
      targetUid,
      "ADMIN",
      `Assigned role [${newRole}] to account ${targetEmail}`
    );

    return {
      success: true,
      targetUid,
      role: newRole,
      department: dept,
      permissions,
    };
  }
);

function roleIsSuperAdmin(role: string): boolean {
  return role === "super_admin" || role === "SUPER_ADMIN";
}

export const promoteUserToAdmin = assignAdminRole;

// =========================================================================
// 7. DELETE ADMINISTRATOR ACCOUNT (SUPER ADMIN ONLY)
// =========================================================================
export const deleteAdminAccount = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    // 1. Require an authenticated caller
    if (!request.auth) {
      throw new HttpsError(
        "unauthenticated",
        "Authentication required to perform administrator deletion."
      );
    }

    const callerUid = request.auth.uid;

    // 2 & 3. Verify caller's custom claims (superAdmin: true or role: super_admin)
    const token = request.auth.token;
    if (token.superAdmin !== true && token.role !== "super_admin") {
      throw new HttpsError(
        "permission-denied",
        "Access Denied: Caller does not possess verified Super Admin custom claims."
      );
    }

    // 4 & 5. Independently verify adminUsers/{callerUid} exists, status === 'ACTIVE', and role === 'super_admin'
    const callerAdmin = await verifyCallerAdmin(callerUid);
    if (callerAdmin.role !== "super_admin" || callerAdmin.status !== "ACTIVE") {
      throw new HttpsError(
        "permission-denied",
        "Access Denied: Only active Super Administrators can delete administrator accounts."
      );
    }

    // 6. Validate target UID
    const { targetUid, reason } = request.data || {};
    if (!targetUid || typeof targetUid !== "string" || targetUid.trim().length === 0) {
      throw new HttpsError(
        "invalid-argument",
        "Target UID must be a non-empty string."
      );
    }
    const cleanTargetUid = targetUid.trim();

    // 8. Prevent deletion of caller's own account through this workflow
    if (cleanTargetUid === callerUid) {
      throw new HttpsError(
        "failed-precondition",
        "Self-deletion blocked: You cannot delete your own Super Admin account."
      );
    }

    // 7. Verify the target account exists (in adminUsers, users, or Firebase Auth)
    const adminDocRef = db.collection(ADMIN_USERS_COLLECTION).doc(cleanTargetUid);
    const userDocRef = db.collection(USERS_COLLECTION).doc(cleanTargetUid);

    const [adminDoc, userDoc] = await Promise.all([
      adminDocRef.get(),
      userDocRef.get()
    ]);

    let authUserRecord: admin.auth.UserRecord | null = null;
    try {
      authUserRecord = await auth.getUser(cleanTargetUid);
    } catch (err: any) {
      if (err.code !== "auth/user-not-found") {
        throw new HttpsError("internal", `Error verifying Firebase Auth account: ${err.message}`);
      }
    }

    // Idempotency check: If already deleted in all places
    const adminData = adminDoc.data() as AdminUserRecord | undefined;
    if (!adminDoc.exists && !userDoc.exists && !authUserRecord) {
      throw new HttpsError(
        "not-found",
        "Target administrator account does not exist or has already been deleted."
      );
    }

    if (adminData && adminData.deletionState === "deleted" && !authUserRecord) {
      return {
        success: true,
        targetUid: cleanTargetUid,
        deletionState: "deleted",
        message: "Account was already permanently deleted."
      };
    }

    // 9 & 10. Prevent deletion of the last active Super Admin & critical system accounts
    const isTargetSuperAdmin =
      adminData?.role === "super_admin" ||
      userDoc.data()?.role === "SUPER_ADMIN" ||
      authUserRecord?.customClaims?.superAdmin === true;

    if (isTargetSuperAdmin) {
      // Check if bootstrap / master root account
      const platformSettingsDoc = await db.collection(PLATFORM_SETTINGS_COLLECTION).doc("bootstrap").get();
      const bootstrapMasterUid = platformSettingsDoc.data()?.superAdminUid;
      if (bootstrapMasterUid && cleanTargetUid === bootstrapMasterUid) {
        throw new HttpsError(
          "failed-precondition",
          "Protected System Account: The primary platform bootstrap Super Admin cannot be deleted."
        );
      }

      // Count active Super Admins
      const activeSuperAdminsSnap = await db
        .collection(ADMIN_USERS_COLLECTION)
        .where("role", "==", "super_admin")
        .where("status", "==", "ACTIVE")
        .get();

      if (activeSuperAdminsSnap.size <= 1) {
        throw new HttpsError(
          "failed-precondition",
          "Safety Block: Cannot delete the last active Super Admin on RentSphere."
        );
      }
    }

    // 3. RECOVERABLE, IDEMPOTENT DELETION WORKFLOW
    const now = Date.now();
    const targetEmail =
      adminData?.email ||
      userDoc.data()?.phoneOrEmail ||
      userDoc.data()?.email ||
      authUserRecord?.email ||
      "unknown_admin";

    // Step 1: Mark deletion_pending in Firestore
    try {
      if (adminDoc.exists) {
        await adminDocRef.update({
          status: "DELETION_PENDING",
          deletionState: "deletion_pending",
          deletionStartedAt: now,
          deletedBy: callerUid,
          deletionReason: reason || "Permanently deleted by Super Admin",
          updatedAt: now
        });
      }
    } catch (err: any) {
      console.warn("Failed to mark deletion_pending in adminUsers:", err);
    }

    // Step 2: Revoke refresh tokens (instantly cuts off active client sessions)
    try {
      await auth.revokeRefreshTokens(cleanTargetUid);
    } catch (err: any) {
      console.warn(`Token revocation warning for ${cleanTargetUid}:`, err.message);
    }

    // Step 3: Delete Firebase Authentication account using Admin SDK
    let authDeletionSuccessful = false;
    if (authUserRecord) {
      try {
        await auth.deleteUser(cleanTargetUid);
        authDeletionSuccessful = true;
      } catch (err: any) {
        if (err.code === "auth/user-not-found") {
          authDeletionSuccessful = true;
        } else {
          // Record failed stage for recoverable retry
          if (adminDoc.exists) {
            await adminDocRef.update({
              status: "DELETION_FAILED",
              deletionState: "deletion_failed",
              deletionErrorStage: "AUTH_DELETION",
              deletionErrorMessage: err.message,
              updatedAt: Date.now()
            });
          }
          await recordAuditLog(
            callerAdmin.uid,
            callerAdmin.email,
            callerAdmin.role,
            "DELETE_ADMIN_FAILED",
            cleanTargetUid,
            "ADMIN",
            `Auth deletion failed for ${targetEmail}: ${err.message}`,
            { stage: "AUTH_DELETION", error: err.message }
          );
          throw new HttpsError("internal", `Failed to remove Firebase Auth account: ${err.message}`);
        }
      }
    } else {
      authDeletionSuccessful = true;
    }

    // Step 4: Handle associated admin records safely & preserve audit history
    try {
      // Tombstone in adminUsers with stripped permissions to preserve audit foreign keys & legal retention
      await adminDocRef.set({
        uid: cleanTargetUid,
        email: targetEmail,
        role: "DELETED",
        status: "DELETED",
        deletionState: "deleted",
        deletedAt: Date.now(),
        deletedBy: callerUid,
        deletionReason: reason || "Permanently deleted by Super Admin",
        permissions: [],
        mfaEnrolled: false,
        updatedAt: Date.now()
      }, { merge: true });

      // Clean up mirror profile in users/{uid}
      if (userDoc.exists) {
        await userDocRef.delete();
      }
    } catch (err: any) {
      console.error(`Firestore record cleanup error for ${cleanTargetUid}:`, err);
      if (adminDoc.exists) {
        await adminDocRef.update({
          deletionState: "deletion_failed",
          deletionErrorStage: "FIRESTORE_CLEANUP",
          deletionErrorMessage: err.message,
          updatedAt: Date.now()
        });
      }
      throw new HttpsError("internal", `Auth account was deleted, but Firestore record cleanup failed: ${err.message}`);
    }

    // Step 5: Record immutable audit log
    await recordAuditLog(
      callerAdmin.uid,
      callerAdmin.email,
      callerAdmin.role,
      "DELETE_ADMIN_ACCOUNT",
      cleanTargetUid,
      "ADMIN",
      `Super Admin ${callerAdmin.email} permanently deleted administrator account ${targetEmail}. Auth removed: ${authDeletionSuccessful}. Reason: ${reason || "N/A"}`,
      {
        callerUid,
        targetUid: cleanTargetUid,
        targetEmail,
        authDeleted: authDeletionSuccessful,
        deletionState: "deleted",
        timestamp: Date.now()
      }
    );

    // Step 6: Return structured response
    return {
      success: true,
      targetUid: cleanTargetUid,
      deletionState: "deleted",
      message: `Administrator account ${targetEmail} has been permanently deleted.`
    };
  }
);

export const deletePlatformAccount = deleteAdminAccount;

// =========================================================================
// 8. LIST PLATFORM ACCOUNTS (SUPER ADMIN GLOBAL MANAGEMENT)
// =========================================================================
export const listPlatformAccounts = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    await verifySuperAdminCaller(request);
    const { searchQuery, accountType, status, page = 1, pageSize = 50 } = request.data || {};

    const [usersSnap, adminSnap] = await Promise.all([
      db.collection(USERS_COLLECTION).get(),
      db.collection(ADMIN_USERS_COLLECTION).get(),
    ]);

    const adminMap = new Map<string, AdminUserRecord>();
    adminSnap.forEach((doc) => {
      adminMap.set(doc.id, doc.data() as AdminUserRecord);
    });

    let accounts: PlatformAccountSummary[] = [];

    // Map all documents from users collection
    usersSnap.forEach((doc) => {
      const data = doc.data();
      const adminRecord = adminMap.get(doc.id);

      const roleStr = (data.role || (adminRecord ? "ADMIN" : "TAKER")).toString();
      let type: PlatformAccountType = "customer";
      if (roleStr === "RENTER" || data.accountType === "vendor") {
        type = "vendor";
      } else if (roleStr === "ADMIN" || roleStr === "SUPER_ADMIN" || adminRecord) {
        type = "admin";
      } else if (data.accountType === "staff") {
        type = "staff";
      }

      let accStatus: PlatformAccountStatus = "ACTIVE";
      if (data.status === "DELETED" || data.deletionState === "deleted" || adminRecord?.deletionState === "deleted") {
        accStatus = "DELETED";
      } else if (data.status === "DELETION_PENDING" || adminRecord?.status === "DELETION_PENDING") {
        accStatus = "DELETION_PENDING";
      } else if (data.status === "BANNED" || data.isBanned === true) {
        accStatus = "BANNED";
      } else if (data.status === "SUSPENDED" || adminRecord?.status === "SUSPENDED" || data.isAccountSuspended === true) {
        accStatus = "SUSPENDED";
      }

      const summary: PlatformAccountSummary = {
        uid: doc.id,
        fullName: data.fullName || adminRecord?.fullName || "RentSphere Member",
        email: data.email || adminRecord?.email || (data.phoneOrEmail?.includes("@") ? data.phoneOrEmail : ""),
        phoneNumber: data.phoneNumber || (!data.phoneOrEmail?.includes("@") ? data.phoneOrEmail : "") || "",
        accountType: type,
        status: accStatus,
        kycStatus: data.kycStatus || "NOT_SUBMITTED",
        kycVerified: data.kycVerified === true,
        role: adminRecord ? adminRecord.role : roleStr,
        city: data.city || "Bengaluru",
        state: data.state || "Karnataka",
        createdAt: data.createdAt || adminRecord?.createdAt || Date.now(),
        updatedAt: data.updatedAt || adminRecord?.updatedAt || Date.now(),
        lastLoginAt: adminRecord?.lastLoginAt || data.lastLoginAt || 0,
        isBanned: accStatus === "BANNED",
        banReason: data.banReason || "",
        suspensionReason: data.suspensionReason || (accStatus === "SUSPENDED" ? "Administrative suspension" : ""),
      };

      accounts.push(summary);
    });

    // Also include any admins present in adminUsers not in users
    adminSnap.forEach((doc) => {
      if (!accounts.some((a) => a.uid === doc.id)) {
        const adminData = doc.data() as AdminUserRecord;
        accounts.push({
          uid: doc.id,
          fullName: adminData.fullName || "Administrator",
          email: adminData.email,
          phoneNumber: "",
          accountType: "admin",
          status: (adminData.status as any) || "ACTIVE",
          kycStatus: "VERIFIED",
          kycVerified: true,
          role: adminData.role,
          city: "Bengaluru",
          state: "Karnataka",
          createdAt: adminData.createdAt,
          updatedAt: adminData.updatedAt,
          lastLoginAt: adminData.lastLoginAt,
        });
      }
    });

    // Apply Search Filter (search by UID, name, email, phone, city, or role)
    if (searchQuery && typeof searchQuery === "string" && searchQuery.trim().length > 0) {
      const q = searchQuery.trim().toLowerCase();
      accounts = accounts.filter(
        (a) =>
          a.uid.toLowerCase().includes(q) ||
          a.fullName.toLowerCase().includes(q) ||
          a.email.toLowerCase().includes(q) ||
          a.phoneNumber.toLowerCase().includes(q) ||
          a.city.toLowerCase().includes(q) ||
          a.role.toLowerCase().includes(q)
      );
    }

    // Apply Account Type filter
    if (accountType && accountType !== "all") {
      accounts = accounts.filter((a) => a.accountType === accountType);
    }

    // Apply Status filter
    if (status && status !== "all") {
      accounts = accounts.filter((a) => a.status === status);
    }

    // Sort descending by creation timestamp
    accounts.sort((a, b) => b.createdAt - a.createdAt);

    const totalCount = accounts.length;
    const startIndex = (page - 1) * pageSize;
    const paginatedAccounts = accounts.slice(startIndex, startIndex + pageSize);

    return {
      success: true,
      totalCount,
      page,
      pageSize,
      totalPages: Math.ceil(totalCount / pageSize),
      accounts: paginatedAccounts,
    };
  }
);

// =========================================================================
// 9. GET PLATFORM ACCOUNT DETAILS (SUPER ADMIN GLOBAL MANAGEMENT)
// =========================================================================
export const getPlatformAccountDetails = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    await verifySuperAdminCaller(request);
    const { targetUid } = request.data || {};
    if (!targetUid || typeof targetUid !== "string") {
      throw new HttpsError("invalid-argument", "Missing or invalid targetUid.");
    }
    const cleanUid = targetUid.trim();

    const [userDoc, adminDoc] = await Promise.all([
      db.collection(USERS_COLLECTION).doc(cleanUid).get(),
      db.collection(ADMIN_USERS_COLLECTION).doc(cleanUid).get(),
    ]);

    let authUser: admin.auth.UserRecord | null = null;
    try {
      authUser = await auth.getUser(cleanUid);
    } catch (e) {}

    if (!userDoc.exists && !adminDoc.exists && !authUser) {
      throw new HttpsError("not-found", "Platform account does not exist.");
    }

    const userData = userDoc.data() || {};
    const adminData = adminDoc.data() as AdminUserRecord | undefined;

    // Retrieve active inventory listings count and active rental bookings count
    const [listingsCountSnap, bookingsCountSnap] = await Promise.all([
      db.collection(ITEMS_COLLECTION).where("ownerId", "==", cleanUid).count().get(),
      db.collection(BOOKINGS_COLLECTION).where("takerId", "==", cleanUid).count().get(),
    ]);

    const details: PlatformAccountDetails = {
      uid: cleanUid,
      fullName: userData.fullName || adminData?.fullName || authUser?.displayName || "Member",
      email: userData.email || adminData?.email || authUser?.email || "",
      phoneNumber: userData.phoneNumber || authUser?.phoneNumber || "",
      accountType: adminData ? "admin" : userData.role === "RENTER" ? "vendor" : "customer",
      status: (userData.status || adminData?.status || "ACTIVE") as PlatformAccountStatus,
      kycStatus: userData.kycStatus || "NOT_SUBMITTED",
      kycVerified: userData.kycVerified === true,
      role: adminData ? adminData.role : userData.role || "TAKER",
      city: userData.city || "Bengaluru",
      state: userData.state || "Karnataka",
      createdAt: userData.createdAt || adminData?.createdAt || (authUser?.metadata?.creationTime ? new Date(authUser.metadata.creationTime).getTime() : Date.now()),
      updatedAt: userData.updatedAt || adminData?.updatedAt || Date.now(),
      lastLoginAt: adminData?.lastLoginAt || (authUser?.metadata?.lastSignInTime ? new Date(authUser.metadata.lastSignInTime).getTime() : 0),
      isBanned: userData.isBanned === true || userData.status === "BANNED",
      banReason: userData.banReason || "",
      suspensionReason: userData.suspensionReason || "",
      authDisabled: authUser?.disabled === true,
      emailVerified: authUser?.emailVerified === true,
      customClaims: authUser?.customClaims || {},
      activeListingsCount: listingsCountSnap.data().count,
      activeBookingsCount: bookingsCountSnap.data().count,
      adminLevel: userData.adminLevel || "",
      adminPermissions: adminData?.permissions || userData.adminPermissions || [],
      deletionState: adminData?.deletionState || userData.deletionState || "",
    };

    return {
      success: true,
      details,
    };
  }
);

// =========================================================================
// 10. SUSPEND PLATFORM ACCOUNT (SUPER ADMIN GLOBAL MANAGEMENT)
// =========================================================================
export const suspendPlatformAccount = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    const uid = requireAuthUid(request);
    const caller = await verifyCallerAdmin(uid, "BAN_USERS", request.auth?.token);
    const { targetUid, reason } = request.data || {};
    if (!targetUid || typeof targetUid !== "string") {
      throw new HttpsError("invalid-argument", "Missing or invalid targetUid.");
    }
    const cleanUid = targetUid.trim();
    if (cleanUid === caller.uid) {
      throw new HttpsError("failed-precondition", "Cannot suspend your own account.");
    }

    const adminDocRef = db.collection(ADMIN_USERS_COLLECTION).doc(cleanUid);
    const adminDoc = await adminDocRef.get();
    if (adminDoc.exists && caller.role !== "super_admin") {
      await verifySuperAdminCaller(request);
    }

    const now = Date.now();
    const reasonText = reason?.trim() || "Administrative temporary suspension";

    // Update users/{uid}
    const userDocRef = db.collection(USERS_COLLECTION).doc(cleanUid);
    const userDoc = await userDocRef.get();
    if (userDoc.exists) {
      await userDocRef.update({
        status: "SUSPENDED",
        isAccountSuspended: true,
        suspensionReason: reasonText,
        suspendedBy: caller.uid,
        suspendedAt: now,
        updatedAt: now,
      });
    }

    // Update adminUsers/{uid} if admin
    if (adminDoc.exists) {
      if (adminDoc.data()?.role === "super_admin") {
        const activeSupers = await db.collection(ADMIN_USERS_COLLECTION).where("role", "==", "super_admin").where("status", "==", "ACTIVE").get();
        if (activeSupers.size <= 1) {
          throw new HttpsError("failed-precondition", "Cannot suspend the last active Super Admin.");
        }
      }
      await adminDocRef.update({
        status: "SUSPENDED",
        updatedAt: now,
      });
    }

    // Revoke refresh tokens immediately and update custom claims
    try {
      await auth.revokeRefreshTokens(cleanUid);
      const authUser = await auth.getUser(cleanUid);
      const existingClaims = authUser.customClaims || {};
      await auth.setCustomUserClaims(cleanUid, {
        ...existingClaims,
        suspended: true,
      });
    } catch (e: any) {
      console.warn("Auth token revocation notice for", cleanUid, e.message);
    }

    await recordAuditLog(
      caller.uid,
      caller.email,
      caller.role,
      "SUSPEND_ACCOUNT",
      cleanUid,
      "USER",
      `Suspended account for UID ${cleanUid}. Reason: ${reasonText}`,
      { previousStatus: userDoc.data()?.status || "ACTIVE", newStatus: "SUSPENDED", reason: reasonText }
    );

    return {
      success: true,
      targetUid: cleanUid,
      status: "SUSPENDED",
      message: `Account ${cleanUid} suspended successfully.`,
    };
  }
);

// =========================================================================
// 11. BAN PLATFORM ACCOUNT (SUPER ADMIN GLOBAL MANAGEMENT)
// =========================================================================
export const banPlatformAccount = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    const uid = requireAuthUid(request);
    const caller = await verifyCallerAdmin(uid, "BAN_USERS", request.auth?.token);
    const { targetUid, reason } = request.data || {};
    if (!targetUid || typeof targetUid !== "string") {
      throw new HttpsError("invalid-argument", "Missing or invalid targetUid.");
    }
    const cleanUid = targetUid.trim();
    if (cleanUid === caller.uid) {
      throw new HttpsError("failed-precondition", "Cannot ban your own account.");
    }
    if (!reason || typeof reason !== "string" || reason.trim().length === 0) {
      throw new HttpsError("invalid-argument", "A valid policy violation reason is required to ban an account.");
    }

    const now = Date.now();
    const reasonText = reason.trim();

    // Check if target is admin or Super Admin
    const adminDocRef = db.collection(ADMIN_USERS_COLLECTION).doc(cleanUid);
    const adminDoc = await adminDocRef.get();
    if (adminDoc.exists && caller.role !== "super_admin") {
      await verifySuperAdminCaller(request);
    }
    if (adminDoc.exists && adminDoc.data()?.role === "super_admin") {
      const activeSupers = await db.collection(ADMIN_USERS_COLLECTION).where("role", "==", "super_admin").where("status", "==", "ACTIVE").get();
      if (activeSupers.size <= 1) {
        throw new HttpsError("failed-precondition", "Cannot ban the last active Super Admin.");
      }
    }

    // Update users collection
    const userDocRef = db.collection(USERS_COLLECTION).doc(cleanUid);
    const userDoc = await userDocRef.get();
    if (userDoc.exists) {
      await userDocRef.update({
        status: "BANNED",
        isBanned: true,
        banReason: reasonText,
        bannedBy: caller.uid,
        bannedAt: now,
        updatedAt: now,
      });
    }

    // Update adminUsers if applicable
    if (adminDoc.exists) {
      await adminDocRef.update({
        status: "SUSPENDED",
        updatedAt: now,
      });
    }

    // Disable in Firebase Auth, revoke tokens, set banned claim
    try {
      await auth.updateUser(cleanUid, { disabled: true });
      await auth.revokeRefreshTokens(cleanUid);
      const authUser = await auth.getUser(cleanUid);
      const existingClaims = authUser.customClaims || {};
      await auth.setCustomUserClaims(cleanUid, {
        ...existingClaims,
        banned: true,
        admin: false,
        superAdmin: false,
      });
    } catch (e: any) {
      console.warn("Auth ban notice for", cleanUid, e.message);
    }

    await recordAuditLog(
      caller.uid,
      caller.email,
      caller.role,
      "BAN_ACCOUNT",
      cleanUid,
      "USER",
      `Banned account for UID ${cleanUid}. Policy Reason: ${reasonText}`,
      { previousStatus: userDoc.data()?.status || "ACTIVE", newStatus: "BANNED", reason: reasonText }
    );

    return {
      success: true,
      targetUid: cleanUid,
      status: "BANNED",
      message: `Account ${cleanUid} has been banned permanently/indefinitely.`,
    };
  }
);

// =========================================================================
// 12. REACTIVATE PLATFORM ACCOUNT (SUPER ADMIN GLOBAL MANAGEMENT)
// =========================================================================
export const reactivatePlatformAccount = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK },
  async (request) => {
    const uid = requireAuthUid(request);
    const caller = await verifyCallerAdmin(uid, "BAN_USERS", request.auth?.token);
    const { targetUid, reason } = request.data || {};
    if (!targetUid || typeof targetUid !== "string") {
      throw new HttpsError("invalid-argument", "Missing or invalid targetUid.");
    }
    const cleanUid = targetUid.trim();
    const adminDocRef = db.collection(ADMIN_USERS_COLLECTION).doc(cleanUid);
    const adminDoc = await adminDocRef.get();
    if (adminDoc.exists && caller.role !== "super_admin") {
      await verifySuperAdminCaller(request);
    }
    const now = Date.now();
    const reasonText = reason?.trim() || "Reactivated by Platform Governance";

    const userDocRef = db.collection(USERS_COLLECTION).doc(cleanUid);
    const userDoc = await userDocRef.get();
    const previousStatus = userDoc.data()?.status || "SUSPENDED";

    if (userDoc.exists) {
      await userDocRef.update({
        status: "ACTIVE",
        isBanned: false,
        isAccountSuspended: false,
        banReason: "",
        suspensionReason: "",
        updatedAt: now,
      });
    }

    if (adminDoc.exists) {
      await adminDocRef.update({
        status: "ACTIVE",
        updatedAt: now,
      });
    }

    // Enable in Firebase Auth & restore clean claims
    try {
      await auth.updateUser(cleanUid, { disabled: false });
      const authUser = await auth.getUser(cleanUid);
      const existingClaims = authUser.customClaims || {};
      const newClaims = { ...existingClaims };
      delete newClaims.suspended;
      delete newClaims.banned;
      if (adminDoc.exists) {
        newClaims.admin = true;
        newClaims.role = adminDoc.data()?.role;
      }
      await auth.setCustomUserClaims(cleanUid, newClaims);
    } catch (e: any) {
      console.warn("Auth reactivate notice for", cleanUid, e.message);
    }

    await recordAuditLog(
      caller.uid,
      caller.email,
      caller.role,
      "REACTIVATE_ACCOUNT",
      cleanUid,
      "USER",
      `Reactivated account for UID ${cleanUid}. Reason: ${reasonText}`,
      { previousStatus, newStatus: "ACTIVE", reason: reasonText }
    );

    return {
      success: true,
      targetUid: cleanUid,
      status: "ACTIVE",
      message: `Account ${cleanUid} successfully restored to active status.`,
    };
  }
);

// =========================================================================
// PHASE 4: AUTHENTICATION, PROFILE COMPLETION & UNIFIED DUAL ROLES
// =========================================================================

const INDIAN_PIN_REGEX = /^[1-9][0-9]{5}$/;

function sanitizeNotificationPreferences(raw: any): Record<string, boolean> {
  const defaults: Record<string, boolean> = {
    booked: true,
    approved: true,
    delivered: true,
    rejected: true,
  };
  if (!raw || typeof raw !== "object") return defaults;
  return {
    booked: typeof raw.booked === "boolean" ? raw.booked : true,
    approved: typeof raw.approved === "boolean" ? raw.approved : true,
    delivered: typeof raw.delivered === "boolean" ? raw.delivered : true,
    rejected: typeof raw.rejected === "boolean" ? raw.rejected : true,
  };
}

// 12a. COMPLETE USER PROFILE (SINGLE UID WITH DUAL-ROLE CAPABILITY)
export const completeUserProfile = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const data = request.data || {};
  const authUser = await auth.getUser(callerUid);

  const rawInitialRole = typeof data.initialRole === "string" ? data.initialRole.trim().toUpperCase() : "TAKER";
  if (rawInitialRole !== "TAKER" && rawInitialRole !== "RENTER") {
    throw new HttpsError("invalid-argument", "initialRole must be TAKER or RENTER. Privileged roles cannot be self-assigned.");
  }

  const userRef = db.collection(USERS_COLLECTION).doc(callerUid);
  const existingDoc = await userRef.get();
  const now = Date.now();

  if (existingDoc.exists) {
    const existing = existingDoc.data()!;
    if (existing.status === "SUSPENDED" || existing.isBanned === true || existing.status === "DELETED") {
      throw new HttpsError("permission-denied", "Account is suspended, banned, or deleted.");
    }
    const existingRole = (existing.role || "TAKER") as string;
    const isAdminAccount = existingRole === "ADMIN" || existingRole === "SUPER_ADMIN";
    const resolvedActiveRole = isAdminAccount ? existingRole : ((existing.activeRole as string) || existingRole || rawInitialRole);

    const safeUpdate: Record<string, any> = {
      updatedAt: now,
      schemaVersion: 2,
    };
    if (typeof data.fullName === "string" && data.fullName.trim()) {
      safeUpdate.fullName = data.fullName.trim().slice(0, 120);
    }
    if (!existing.email && authUser.email) {
      safeUpdate.email = authUser.email.toLowerCase();
    }
    if (!existing.phoneNumber && authUser.phoneNumber) {
      safeUpdate.phoneNumber = authUser.phoneNumber;
    }
    if (typeof data.city === "string" && data.city.trim()) {
      safeUpdate.city = data.city.trim().slice(0, 80);
    }
    if (typeof data.district === "string" && data.district.trim()) {
      safeUpdate.district = data.district.trim().slice(0, 80);
    }
    if (typeof data.state === "string" && data.state.trim()) {
      safeUpdate.state = data.state.trim().slice(0, 80);
    }
    if (typeof data.pinCode === "string" && data.pinCode.trim()) {
      const cleanPin = data.pinCode.trim();
      if (!INDIAN_PIN_REGEX.test(cleanPin)) {
        throw new HttpsError("invalid-argument", "Invalid 6-digit Indian PIN code.");
      }
      safeUpdate.pinCode = cleanPin;
    }
    if (typeof data.address === "string") {
      safeUpdate.address = data.address.trim().slice(0, 300);
    }
    if (typeof data.photoUrl === "string" && data.photoUrl.trim()) {
      safeUpdate.photoUrl = data.photoUrl.trim();
    }
    if (!isAdminAccount) {
      if (existing.borrowerEnabled === undefined) safeUpdate.borrowerEnabled = true;
      if (existing.renterEnabled === undefined) safeUpdate.renterEnabled = resolvedActiveRole === "RENTER";
      if (!existing.activeRole) safeUpdate.activeRole = resolvedActiveRole;
      if (!Array.isArray(existing.borrowerPermissions)) safeUpdate.borrowerPermissions = ["BROWSE", "BOOK", "REVIEW"];
      if (!Array.isArray(existing.renterPermissions)) {
        safeUpdate.renterPermissions = resolvedActiveRole === "RENTER" ? ["LIST_ASSET", "MANAGE_BOOKINGS"] : [];
      }
    }
    if (!existing.notificationPreferences) {
      safeUpdate.notificationPreferences = sanitizeNotificationPreferences(data.notificationPreferences);
    }

    await userRef.update(safeUpdate);
    const updatedSnap = await userRef.get();
    return { success: true, profile: updatedSnap.data() };
  }

  const email = (authUser.email || (typeof data.email === "string" ? data.email : "")).trim().toLowerCase();
  const phoneNumber = (authUser.phoneNumber || (typeof data.phoneNumber === "string" ? data.phoneNumber : "")).trim();
  const fullName = typeof data.fullName === "string" && data.fullName.trim()
    ? data.fullName.trim().slice(0, 120)
    : (authUser.displayName || "RentSphere Member");
  const cleanPin = typeof data.pinCode === "string" ? data.pinCode.trim() : "";
  if (cleanPin && !INDIAN_PIN_REGEX.test(cleanPin)) {
    throw new HttpsError("invalid-argument", "Invalid 6-digit Indian PIN code.");
  }

  const profile: Record<string, any> = {
    uid: callerUid,
    fullName,
    email,
    phoneNumber,
    phoneOrEmail: email || phoneNumber,
    photoUrl: typeof data.photoUrl === "string" ? data.photoUrl.trim() : (authUser.photoURL || ""),
    role: rawInitialRole,
    activeRole: rawInitialRole,
    accountType: rawInitialRole === "RENTER" ? "vendor" : "customer",
    borrowerEnabled: true,
    renterEnabled: rawInitialRole === "RENTER",
    borrowerPermissions: ["BROWSE", "BOOK", "REVIEW"],
    renterPermissions: rawInitialRole === "RENTER" ? ["LIST_ASSET", "MANAGE_BOOKINGS"] : [],
    city: typeof data.city === "string" ? data.city.trim().slice(0, 80) : "",
    district: typeof data.district === "string" ? data.district.trim().slice(0, 80) : "",
    state: typeof data.state === "string" ? data.state.trim().slice(0, 80) : "",
    pinCode: cleanPin,
    address: typeof data.address === "string" ? data.address.trim().slice(0, 300) : "",
    bio: "",
    latitude: typeof data.latitude === "number" ? data.latitude : 0.0,
    longitude: typeof data.longitude === "number" ? data.longitude : 0.0,
    preferredLanguage: data.preferredLanguage === "hi" ? "hi" : "en",
    notificationPreferences: sanitizeNotificationPreferences(data.notificationPreferences),
    kycVerified: false,
    kycStatus: "NOT_SUBMITTED",
    status: "ACTIVE",
    isBanned: false,
    schemaVersion: 2,
    createdAt: now,
    updatedAt: now,
  };

  await userRef.set(profile);
  return { success: true, profile };
});

// 12b. UPDATE USER PROFILE (VALIDATED SELF PROFILE & NOTIFICATION PREFERENCES)
export const updateUserProfile = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  await verifyUserAccountActive(callerUid);

  const data = request.data || {};
  const fullName = requireNonEmptyString(data.fullName, "fullName").slice(0, 120);
  const city = typeof data.city === "string" ? data.city.trim().slice(0, 80) : "";
  const district = typeof data.district === "string" ? data.district.trim().slice(0, 80) : "";
  const state = typeof data.state === "string" ? data.state.trim().slice(0, 80) : "";
  const pinCode = typeof data.pinCode === "string" ? data.pinCode.trim() : "";

  if (pinCode && !INDIAN_PIN_REGEX.test(pinCode)) {
    throw new HttpsError("invalid-argument", "Invalid 6-digit Indian PIN code.");
  }

  const updates: Record<string, any> = {
    fullName,
    city,
    district,
    state,
    pinCode,
    address: typeof data.address === "string" ? data.address.trim().slice(0, 300) : "",
    bio: typeof data.bio === "string" ? data.bio.trim().slice(0, 500) : "",
    updatedAt: Date.now(),
  };

  if (typeof data.photoUrl === "string") {
    updates.photoUrl = data.photoUrl.trim();
  }
  if (typeof data.latitude === "number" && Number.isFinite(data.latitude)) {
    updates.latitude = data.latitude;
  }
  if (typeof data.longitude === "number" && Number.isFinite(data.longitude)) {
    updates.longitude = data.longitude;
  }
  if (data.preferredLanguage === "en" || data.preferredLanguage === "hi") {
    updates.preferredLanguage = data.preferredLanguage;
  }
  if (data.notificationPreferences !== undefined) {
    updates.notificationPreferences = sanitizeNotificationPreferences(data.notificationPreferences);
  }

  await db.collection(USERS_COLLECTION).doc(callerUid).update(updates);
  const updatedDoc = await db.collection(USERS_COLLECTION).doc(callerUid).get();
  return { success: true, profile: updatedDoc.data() };
});

// 12c. SWITCH ACTIVE ROLE (TAKER <-> RENTER ON SINGLE UID)
export const switchActiveRole = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const userData = await verifyUserAccountActive(callerUid);

  const targetRole = typeof request.data?.targetRole === "string"
    ? request.data.targetRole.trim().toUpperCase()
    : "";

  if (targetRole !== "TAKER" && targetRole !== "RENTER") {
    throw new HttpsError("invalid-argument", "targetRole must be TAKER or RENTER.");
  }

  if (userData.role === "ADMIN" || userData.role === "SUPER_ADMIN") {
    throw new HttpsError("failed-precondition", "Administrator accounts cannot switch into consumer Borrower/Owner roles.");
  }

  const adminRecord = await db.collection(ADMIN_USERS_COLLECTION).doc(callerUid).get();
  if (adminRecord.exists) {
    throw new HttpsError("failed-precondition", "Privileged admin profiles cannot switch into consumer roles.");
  }

  const now = Date.now();
  const renterEnabled = targetRole === "RENTER" ? true : Boolean(userData.renterEnabled);
  const borrowerEnabled = true;

  const optionalCity = typeof request.data?.city === "string" ? request.data.city.trim() : "";
  const optionalState = typeof request.data?.state === "string" ? request.data.state.trim() : "";
  const optionalPinCode = typeof request.data?.pinCode === "string" ? request.data.pinCode.trim() : "";
  const optionalAddress = typeof request.data?.address === "string" ? request.data.address.trim() : "";

  if (optionalPinCode && !/^[1-9][0-9]{5}$/.test(optionalPinCode)) {
    throw new HttpsError("invalid-argument", "Please provide a valid 6-digit Indian PIN code.");
  }

  const updates: Record<string, any> = {
    activeRole: targetRole,
    role: targetRole,
    accountType: targetRole === "RENTER" ? "vendor" : "customer",
    borrowerEnabled,
    renterEnabled,
    borrowerPermissions: Array.isArray(userData.borrowerPermissions) && userData.borrowerPermissions.length > 0
      ? userData.borrowerPermissions
      : ["BROWSE", "BOOK", "REVIEW"],
    renterPermissions: renterEnabled
      ? (Array.isArray(userData.renterPermissions) && userData.renterPermissions.length > 0
          ? userData.renterPermissions
          : ["LIST_ASSET", "MANAGE_BOOKINGS"])
      : [],
    updatedAt: now,
  };

  if (optionalCity) updates.city = optionalCity;
  if (optionalState) updates.state = optionalState;
  if (optionalPinCode) updates.pinCode = optionalPinCode;
  if (optionalAddress) updates.address = optionalAddress;

  await db.collection(USERS_COLLECTION).doc(callerUid).update(updates);
  return {
    success: true,
    uid: callerUid,
    activeRole: targetRole,
    borrowerEnabled,
    renterEnabled,
  };
});

// =========================================================================
// PHASE 5: KYC VERIFICATION & ACCOUNT DELETION / RETENTION MANAGEMENT
// =========================================================================

const KYC_SUBMISSIONS_COLLECTION = "kycSubmissions";
const ACCOUNT_DELETION_REQUESTS_COLLECTION = "accountDeletionRequests";

const ACTIVE_OBLIGATION_BOOKING_STATUSES = [
  "PENDING_PAYMENT",
  "PAYMENT_PENDING",
  "PENDING_APPROVAL",
  "APPROVED_AWAITING_PICKUP",
  "READY_FOR_HANDOVER",
  "ACTIVE_IN_USE",
  "RETURN_REQUESTED",
  "RETURN_SCHEDULED",
  "RETURN_IN_TRANSIT",
  "RETURN_RECEIVED",
  "RETURN_INSPECTION_PENDING",
  "DISPUTED",
  "DEPOSIT_SETTLEMENT_PENDING",
];

function normalizeAndValidateKycDoc(rawType: unknown, rawNumber: unknown): {
  docType: string;
  maskedNumber: string;
  docHash: string;
} {
  const docTypeInput = requireNonEmptyString(rawType, "documentType");
  const normalizedType = docTypeInput.toLowerCase();
  const compactNumber = requireNonEmptyString(rawNumber, "documentNumber")
    .replace(/\s+/g, "")
    .toUpperCase();

  let canonicalType = docTypeInput;
  if (normalizedType === "aadhaar" || normalizedType === "aadhaar card") {
    canonicalType = "Aadhaar Card";
    const digits = compactNumber.replace(/-/g, "");
    if (!/^[2-9][0-9]{11}$/.test(digits) && !/^[0-9]{12}$/.test(digits)) {
      throw new HttpsError("invalid-argument", "Aadhaar number must be exactly 12 digits.");
    }
  } else if (normalizedType === "pan" || normalizedType === "pan card") {
    canonicalType = "PAN Card";
    if (!/^[A-Z]{5}[0-9]{4}[A-Z]{1}$/.test(compactNumber)) {
      throw new HttpsError("invalid-argument", "PAN number must follow valid 10-character PAN format (e.g., ABCDE1234F).");
    }
  } else if (normalizedType === "passport") {
    canonicalType = "Passport";
    if (!/^[A-Z0-9]{6,12}$/.test(compactNumber)) {
      throw new HttpsError("invalid-argument", "Passport number must be 6 to 12 alphanumeric characters.");
    }
  } else if (
    normalizedType === "driving license" ||
    normalizedType === "driving licence" ||
    normalizedType === "driving_license" ||
    normalizedType === "driving_licence" ||
    normalizedType === "dl"
  ) {
    canonicalType = "Driving License";
    const alnum = compactNumber.replace(/-/g, "");
    if (alnum.length < 6 || alnum.length > 20 || !/^[A-Z0-9-]+$/.test(compactNumber)) {
      throw new HttpsError("invalid-argument", "Driving License number must be 6 to 20 alphanumeric characters.");
    }
  } else {
    throw new HttpsError(
      "invalid-argument",
      "Unsupported KYC documentType. Allowed: Aadhaar Card, PAN Card, Passport, Driving License."
    );
  }

  const cleanForMask = compactNumber.replace(/-/g, "");
  const tail = cleanForMask.length > 4 ? cleanForMask.slice(-4) : "";
  const maskedNumber = tail ? `${"X".repeat(cleanForMask.length - 4)}${tail}` : "XXXX";
  const docHash = crypto.createHash("sha256").update(cleanForMask).digest("hex");

  return { docType: canonicalType, maskedNumber, docHash };
}

function buildAdminCustomClaims(role: string, permissions: unknown[], isActive: boolean): Record<string, unknown> {
  if (!isActive) {
    return {
      admin: false,
      superAdmin: false,
      suspended: true,
      kycReviewer: false,
      bookingAdmin: false,
      supportAdmin: false,
      listingAdmin: false,
      storeAdmin: false,
    };
  }
  const normalizedRole = String(role || "").toLowerCase();
  const isSuper = normalizedRole === "super_admin";
  const perms = new Set(permissions.map((p) => String(p).toUpperCase()));
  const hasAny = (codes: string[]) => isSuper || perms.has("ALL_ACCESS") || codes.some((c) => perms.has(c));

  return {
    admin: true,
    superAdmin: isSuper,
    role: normalizedRole,
    suspended: false,
    banned: false,
    kycReviewer: hasAny(["OWNERS_VERIFY", "OWNERS_VIEW", "APPROVE_KYC", "RE_KYC", "REQUEST_RE_KYC"]),
    bookingAdmin: hasAny(["BOOKINGS_VIEW", "BOOKINGS_MANAGE", "MANAGE_BOOKINGS", "OVERRIDE_BOOKING"]),
    supportAdmin: hasAny(["SUPPORT_VIEW", "SUPPORT_MANAGE", "RESOLVE_DISPUTES", "SUPPORT_TICKETS"]),
    listingAdmin: hasAny(["LISTINGS_MODERATE", "MODERATE_INVENTORY", "MODERATE_ITEMS"]),
    storeAdmin: hasAny(["STORES_MANAGE", "MANAGE_VENDORS"]),
  };
}

function validateKycDocumentReference(
  rawStoragePath: unknown,
  rawLegacyUrl: unknown,
  expectedUid: string
): { storagePath: string; legacyImageUrl: string } {
  const pathCandidate = typeof rawStoragePath === "string" ? rawStoragePath.trim().replace(/^\/+/, "") : "";
  if (pathCandidate.length > 0) {
    if (pathCandidate.includes("..") || pathCandidate.startsWith("data:") || pathCandidate.startsWith("http")) {
      throw new HttpsError("invalid-argument", "Invalid private KYC storage path.");
    }
    const allowedPrefixA = `kyc_documents/${expectedUid}/`;
    const allowedPrefixB = `kyc/${expectedUid}/`;
    if (!pathCandidate.startsWith(allowedPrefixA) && !pathCandidate.startsWith(allowedPrefixB)) {
      throw new HttpsError(
        "permission-denied",
        "KYC document path must point to your own private UID-scoped storage folder."
      );
    }
    const fileName = pathCandidate.substring(pathCandidate.lastIndexOf("/") + 1);
    if (!fileName || fileName.length > 180) {
      throw new HttpsError("invalid-argument", "Invalid KYC filename.");
    }
    return { storagePath: pathCandidate, legacyImageUrl: "" };
  }

  const cleanUrl = requireNonEmptyString(rawLegacyUrl, "documentImageUrl");
  if (cleanUrl.startsWith(`kyc_documents/${expectedUid}/`) || cleanUrl.startsWith(`kyc/${expectedUid}/`)) {
    if (cleanUrl.includes("..")) {
      throw new HttpsError("invalid-argument", "Invalid private KYC storage path.");
    }
    return { storagePath: cleanUrl, legacyImageUrl: "" };
  }
  if (!cleanUrl.startsWith("https://") && !cleanUrl.startsWith("http://127.0.0.1:") && !cleanUrl.startsWith("http://10.0.2.2:")) {
    throw new HttpsError(
      "invalid-argument",
      "KYC document must be uploaded to private Cloud Storage (Base64 data URIs are not allowed)."
    );
  }
  if (cleanUrl.includes("/o/")) {
    const decoded = decodeURIComponent(cleanUrl);
    if (!decoded.includes(`kyc_documents/${expectedUid}/`) && !decoded.includes(`kyc/${expectedUid}/`)) {
      throw new HttpsError(
        "permission-denied",
        "KYC document URL must point to your own private storage folder."
      );
    }
  }
  return { storagePath: "", legacyImageUrl: cleanUrl };
}

async function checkUnresolvedObligations(uid: string): Promise<string[]> {
  const blockers: string[] = [];

  const takerBookings = await db
    .collection(BOOKINGS_COLLECTION)
    .where("takerId", "==", uid)
    .where("status", "in", ACTIVE_OBLIGATION_BOOKING_STATUSES)
    .limit(5)
    .get();
  if (!takerBookings.empty) {
    blockers.push(`${takerBookings.size} active/unresolved borrower booking(s)`);
  }

  const ownerBookings = await db
    .collection(BOOKINGS_COLLECTION)
    .where("ownerId", "==", uid)
    .where("status", "in", ACTIVE_OBLIGATION_BOOKING_STATUSES)
    .limit(5)
    .get();
  if (!ownerBookings.empty) {
    blockers.push(`${ownerBookings.size} active/unresolved owner booking(s)`);
  }

  const heldDepositsTaker = await db
    .collection("securityDeposits")
    .where("takerId", "==", uid)
    .where("status", "in", ["HELD", "PENDING", "DISPUTED", "REFUND_PENDING"])
    .limit(5)
    .get();
  if (!heldDepositsTaker.empty) {
    blockers.push(`${heldDepositsTaker.size} unsettled security deposit(s) as borrower`);
  }

  const heldDepositsOwner = await db
    .collection("securityDeposits")
    .where("ownerId", "==", uid)
    .where("status", "in", ["HELD", "PENDING", "DISPUTED", "REFUND_PENDING"])
    .limit(5)
    .get();
  if (!heldDepositsOwner.empty) {
    blockers.push(`${heldDepositsOwner.size} unsettled security deposit(s) as owner`);
  }

  const openDisputesRaiser = await db
    .collection("disputes")
    .where("raisedByUid", "==", uid)
    .where("status", "in", ["OPEN", "UNDER_REVIEW", "ESCALATED"])
    .limit(5)
    .get();
  if (!openDisputesRaiser.empty) {
    blockers.push(`${openDisputesRaiser.size} open dispute(s)`);
  }

  return blockers;
}

async function executeAccountClosureBackend(
  targetUid: string,
  actorUid: string,
  actorEmail: string,
  actorRole: string,
  reason: string,
  channel: "IN_APP" | "WEB_PORTAL" | "ADMIN",
  existingRequestId?: string
): Promise<{
  requestId: string;
  authDeleted: boolean;
  listingsUnpublished: number;
  retainedForCompliance: boolean;
}> {
  const now = Date.now();
  const userRef = db.collection(USERS_COLLECTION).doc(targetUid);
  const userSnap = await userRef.get();
  const userData = userSnap.data() || {};

  // 1. Unpublish all user listings so no new bookings can target them
  const ownerItemsSnap = await db.collection("items").where("ownerId", "==", targetUid).get();
  let listingsUnpublished = 0;
  if (!ownerItemsSnap.empty) {
    const batch = db.batch();
    ownerItemsSnap.docs.forEach((doc) => {
      batch.update(doc.ref, {
        isAvailable: false,
        available: false,
        moderationStatus: "UNPUBLISHED",
        inventoryStatus: "INACTIVE",
        status: "INACTIVE",
        updatedAt: now,
      });
      listingsUnpublished++;
    });
    await batch.commit();
  }

  // 2. Delete transient cart items belonging to user (both uid and legacy userId fields)
  const [cartByUid, cartByLegacyUserId] = await Promise.all([
    db.collection("cartItems").where("uid", "==", targetUid).get(),
    db.collection("cartItems").where("userId", "==", targetUid).get(),
  ]);
  const cartRefs = new Map<string, FirebaseFirestore.DocumentReference>();
  cartByUid.docs.forEach((doc) => cartRefs.set(doc.ref.path, doc.ref));
  cartByLegacyUserId.docs.forEach((doc) => cartRefs.set(doc.ref.path, doc.ref));
  if (cartRefs.size > 0) {
    const cartBatch = db.batch();
    cartRefs.forEach((ref) => cartBatch.delete(ref));
    await cartBatch.commit();
  }

  // 3. Revoke tokens and delete Firebase Auth identity (unless missing already)
  let authDeleted = false;
  try {
    await auth.revokeRefreshTokens(targetUid);
    await auth.deleteUser(targetUid);
    authDeleted = true;
  } catch (err: any) {
    if (err?.code === "auth/user-not-found") {
      authDeleted = true;
    } else {
      throw new HttpsError("internal", `Failed to remove Firebase Auth credentials: ${err.message}`);
    }
  }

  // 4. Write or finalize lawful retention tombstone & deletion request record
  const requestId = existingRequestId || `del_${targetUid}_${now}`;
  const retentionCategories = [
    "BOOKINGS_AND_HANDOVER_RECORDS",
    "FINANCIAL_LEDGER_AND_TAX_RECORDS",
    "KYC_COMPLIANCE_HASH_AND_AUDIT_TRAIL",
  ];
  const retentionPolicySummary =
    "Firebase Auth credentials deleted and direct contact/profile PII scrubbed. Historical booking, payment/deposit ledger, and compliance audit references remain retained as required by Indian tax, anti-fraud, and dispute laws.";

  await db.collection(ACCOUNT_DELETION_REQUESTS_COLLECTION).doc(requestId).set(
    {
      id: requestId,
      uid: targetUid,
      channel,
      reason,
      status: "PROCESSED",
      authDeleted,
      listingsUnpublished,
      retainedForCompliance: true,
      retainedRecordCategories: retentionCategories,
      retentionPolicyVersion: "2026-v1",
      retentionPolicySummary,
      requestedAt: userData.deletionRequestedAt || now,
      processedAt: now,
      processedBy: actorUid,
      updatedAt: now,
    },
    { merge: true }
  );

  // 5. Scrub non-essential PII from users/{uid} while preserving tombstone & FK integrity
  await userRef.set(
    {
      uid: targetUid,
      fullName: "Deleted User",
      email: "",
      phoneNumber: "",
      phoneOrEmail: "",
      photoUrl: "",
      address: "",
      pinCode: "",
      district: "",
      city: "",
      state: "",
      bio: "",
      kycDocumentNumber: "",
      kycDocumentNumberMasked: "",
      kycDocumentImageUrl: "",
      fcmTokens: [],
      status: "DELETED",
      isDeactivated: true,
      isBanned: false,
      deletionState: "deleted",
      accountDeletionStatus: "PROCESSED",
      deletionRequestId: requestId,
      deletionReason: reason,
      deletedAt: now,
      retainedForCompliance: true,
      retentionPolicySummary,
      updatedAt: now,
    },
    { merge: true }
  );

  await recordAuditLog(
    actorUid,
    actorEmail,
    actorRole,
    "ACCOUNT_DELETION_PROCESSED",
    targetUid,
    "USER",
    `Processed account deletion for UID ${targetUid} via ${channel}. Auth deleted: ${authDeleted}; listings unpublished: ${listingsUnpublished}. Retention: ${retentionPolicySummary}`,
    { requestId, authDeleted, listingsUnpublished, channel, retainedForCompliance: true }
  );

  return {
    requestId,
    authDeleted,
    listingsUnpublished,
    retainedForCompliance: true,
  };
}

// 12d. SUBMIT KYC (USER -> BACKEND PRIVATE SUBMISSION, MASKED NUMBER ONLY)
export const submitKyc = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const userData = await verifyUserAccountActive(callerUid);

  const data = request.data || {};
  const { docType, maskedNumber, docHash } = normalizeAndValidateKycDoc(
    data.documentType,
    data.documentNumber
  );
  const { storagePath, legacyImageUrl } = validateKycDocumentReference(
    data.storagePath,
    data.documentImageUrl,
    callerUid
  );
  const rawMime = typeof data.mimeType === "string" ? data.mimeType.trim().toLowerCase() : "image/jpeg";
  const allowedMimes = ["image/jpeg", "image/jpg", "image/png", "image/webp", "application/pdf"];
  const mimeType = allowedMimes.includes(rawMime) ? rawMime : "image/jpeg";
  const fileSizeBytes = typeof data.fileSizeBytes === "number" && data.fileSizeBytes > 0 && data.fileSizeBytes <= 5 * 1024 * 1024
    ? Math.floor(data.fileSizeBytes)
    : 0;
  const now = Date.now();
  const submissionId = `kyc_${callerUid}_${now}`;

  await db.collection(KYC_SUBMISSIONS_COLLECTION).doc(submissionId).set({
    id: submissionId,
    uid: callerUid,
    userName: userData.fullName || "RentSphere Member",
    documentType: docType,
    maskedDocumentNumber: maskedNumber,
    documentHash: docHash,
    storagePath,
    documentImageUrl: legacyImageUrl,
    mimeType,
    fileSizeBytes,
    status: "PENDING",
    submittedAt: now,
    updatedAt: now,
    reviewedAt: null,
    reviewedBy: null,
    rejectionReason: "",
  });

  await db.collection(USERS_COLLECTION).doc(callerUid).update({
    kycStatus: "PENDING",
    kycVerified: false,
    isKycVerified: false,
    kycDocumentType: docType,
    kycDocumentNumber: maskedNumber,
    kycDocumentNumberMasked: maskedNumber,
    kycDocumentHash: docHash,
    kycDocumentStoragePath: storagePath,
    kycDocumentImageUrl: legacyImageUrl,
    kycSubmissionId: submissionId,
    kycSubmittedTimestamp: now,
    kycRejectionReason: "",
    updatedAt: now,
  });

  await recordAuditLog(
    callerUid,
    userData.email || userData.phoneOrEmail || callerUid,
    userData.role || "TAKER",
    "SUBMIT_KYC",
    callerUid,
    "USER",
    `Submitted ${docType} (${maskedNumber}) for KYC verification [submissionId=${submissionId}]`,
    { submissionId, documentType: docType, maskedDocumentNumber: maskedNumber }
  );

  const recipientEmail = (userData.email || userData.phoneOrEmail || "").toString().trim().toLowerCase();
  const notifDoc = db.collection("notifications").doc();
  await notifDoc.set({
    id: notifDoc.id,
    recipientUid: callerUid,
    recipientEmail,
    subject: "KYC Verification Documents Received",
    body: `Your ${docType} (${maskedNumber}) submission has been received for compliance verification. Our admin team will review it shortly.`,
    eventType: "KYC_SUBMITTED",
    relatedEntityType: "KYC",
    relatedEntityId: callerUid,
    actionType: "OPEN_KYC_STATUS",
    targetRole: "CUSTOMER",
    timestamp: now,
    isRead: false,
  });

  return {
    success: true,
    submissionId,
    kycStatus: "PENDING",
    documentType: docType,
    maskedDocumentNumber: maskedNumber,
  };
});

// 12e. REVIEW KYC (ADMIN -> APPROVE / REJECT / REQUEST RE-KYC)
export const reviewKyc = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const callerAdmin = await verifyCallerAdmin(callerUid);

  const data = request.data || {};
  const targetUid = requireNonEmptyString(data.targetUid, "targetUid");
  const decision = requireNonEmptyString(data.decision, "decision").toUpperCase();
  const reason = typeof data.reason === "string" ? data.reason.trim().slice(0, 500) : "";

  if (targetUid === callerUid) {
    throw new HttpsError("failed-precondition", "Administrators cannot review or approve their own KYC.");
  }

  let requiredPerm: string | undefined;
  let nextStatus: string;
  let nextVerified: boolean;
  let auditAction: string;
  let notifSubject: string;
  let notifEvent: string;

  if (decision === "APPROVE") {
    requiredPerm = "APPROVE_KYC";
    nextStatus = "VERIFIED";
    nextVerified = true;
    auditAction = "APPROVE_KYC";
    notifSubject = "Your RentSphere KYC is Approved";
    notifEvent = "APPROVED";
  } else if (decision === "REJECT") {
    requiredPerm = "APPROVE_KYC";
    if (!reason) {
      throw new HttpsError("invalid-argument", "A rejection reason is required when rejecting KYC.");
    }
    nextStatus = "REJECTED";
    nextVerified = false;
    auditAction = "DECLINE_KYC";
    notifSubject = "KYC Verification Update: Action Required";
    notifEvent = "REJECTED";
  } else if (decision === "RE_KYC_REQUIRED") {
    requiredPerm = "RE_KYC";
    if (!reason) {
      throw new HttpsError("invalid-argument", "A compliance reason is required when requesting Re-KYC.");
    }
    nextStatus = "RE_KYC_REQUIRED";
    nextVerified = false;
    auditAction = "RE_KYC_REQUEST";
    notifSubject = "Action Required: RentSphere Re-KYC Verification";
    notifEvent = "RE_KYC";
  } else {
    throw new HttpsError("invalid-argument", "decision must be APPROVE, REJECT, or RE_KYC_REQUIRED.");
  }

  if (requiredPerm && callerAdmin.role !== "super_admin") {
    const perms = callerAdmin.permissions || [];
    const hasKycPerm =
      perms.includes("ALL_ACCESS") ||
      perms.includes(requiredPerm) ||
      perms.includes("OWNERS_VERIFY") ||
      (requiredPerm === "RE_KYC" && perms.includes("REQUEST_RE_KYC"));
    if (!hasKycPerm) {
      throw new HttpsError("permission-denied", `Missing required admin permission [${requiredPerm}].`);
    }
  }

  const userRef = db.collection(USERS_COLLECTION).doc(targetUid);
  const userDoc = await userRef.get();
  if (!userDoc.exists) {
    throw new HttpsError("not-found", `Target user ${targetUid} does not exist.`);
  }
  const targetUser = userDoc.data()!;
  const allowSuperOverride = data.forceOverride === true && callerAdmin.role === "super_admin";
  if (decision === "APPROVE" && !allowSuperOverride && !targetUser.kycDocumentType && !targetUser.kycDocumentNumberMasked && !targetUser.kycDocumentNumber) {
    throw new HttpsError("failed-precondition", "Cannot approve KYC without submitted identity documents.");
  }

  const now = Date.now();
  await userRef.update({
    isKycVerified: nextVerified,
    kycVerified: nextVerified,
    kycStatus: nextStatus,
    kycRejectionReason: nextVerified ? "" : reason,
    kycReviewedAt: now,
    kycReviewedBy: callerUid,
    updatedAt: now,
  });

  if (typeof targetUser.kycSubmissionId === "string" && targetUser.kycSubmissionId) {
    await db.collection(KYC_SUBMISSIONS_COLLECTION).doc(targetUser.kycSubmissionId).set(
      {
        status: nextStatus,
        rejectionReason: nextVerified ? "" : reason,
        reviewedAt: now,
        reviewedBy: callerUid,
        updatedAt: now,
      },
      { merge: true }
    );
  }

  const maskedDoc = targetUser.kycDocumentNumberMasked || targetUser.kycDocumentNumber || "N/A";
  await recordAuditLog(
    callerAdmin.uid,
    callerAdmin.email,
    callerAdmin.role,
    auditAction,
    targetUid,
    "USER",
    `${auditAction} for ${targetUser.fullName || targetUid} (${targetUser.kycDocumentType || "ID"}: ${maskedDoc}). ${reason ? `Reason: ${reason}` : ""}`.trim(),
    { targetUid, decision, nextStatus, maskedDocumentNumber: maskedDoc, reason }
  );

  const recipientEmail = (targetUser.email || targetUser.phoneOrEmail || "").toString().trim().toLowerCase();
  const notifDoc = db.collection("notifications").doc();
  await notifDoc.set({
    id: notifDoc.id,
    recipientUid: targetUid,
    recipientEmail,
    subject: notifSubject,
    body: nextVerified
      ? "Your identity verification (KYC) has been approved by Platform Administration."
      : `KYC status updated to ${nextStatus}. Reason: ${reason}. Please submit updated verification documents in App Settings.`,
    eventType: nextVerified ? "KYC_APPROVED" : (nextStatus === "RE_KYC_REQUIRED" ? "RE_KYC" : "KYC_REJECTED"),
    relatedEntityType: "KYC",
    relatedEntityId: targetUid,
    actionType: "OPEN_KYC_STATUS",
    targetRole: "CUSTOMER",
    timestamp: now,
    isRead: false,
  });

  return {
    success: true,
    targetUid,
    kycStatus: nextStatus,
    kycVerified: nextVerified,
  };
});

// 12f. REQUEST ACCOUNT DELETION (SELF-SERVICE USER CLOSURE & AUTH REMOVAL)
export const requestAccountDeletion = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const data = request.data || {};
  const reason = typeof data.reason === "string" && data.reason.trim()
    ? data.reason.trim().slice(0, 500)
    : "Self-service account deletion requested by user";
  const channel = data.channel === "WEB_PORTAL" ? "WEB_PORTAL" : "IN_APP";

  const userDoc = await db.collection(USERS_COLLECTION).doc(callerUid).get();
  if (!userDoc.exists) {
    throw new HttpsError("not-found", "User profile does not exist.");
  }
  const userData = userDoc.data()!;
  if (userData.role === "SUPER_ADMIN" || userData.adminLevel === "MASTER_ROOT") {
    throw new HttpsError(
      "failed-precondition",
      "Master Super Admin account cannot be self-deleted from personal settings."
    );
  }
  const adminDoc = await db.collection(ADMIN_USERS_COLLECTION).doc(callerUid).get();
  if (adminDoc.exists) {
    throw new HttpsError(
      "failed-precondition",
      "Administrator accounts must be offboarded via deleteAdminAccount by Super Admin."
    );
  }
  if (userData.status === "DELETED" || userData.deletionState === "deleted") {
    return {
      success: true,
      requestId: userData.deletionRequestId || `del_${callerUid}`,
      status: "DELETED",
      authDeleted: true,
      retainedForCompliance: true,
      retentionPolicySummary: userData.retentionPolicySummary || "Account already processed.",
    };
  }

  const blockers = await checkUnresolvedObligations(callerUid);
  if (blockers.length > 0) {
    const reqId = `del_blocked_${callerUid}_${Date.now()}`;
    await db.collection(ACCOUNT_DELETION_REQUESTS_COLLECTION).doc(reqId).set({
      id: reqId,
      uid: callerUid,
      channel,
      reason,
      status: "BLOCKED_ACTIVE_OBLIGATIONS",
      blockers,
      requestedAt: Date.now(),
      updatedAt: Date.now(),
    });
    throw new HttpsError(
      "failed-precondition",
      `Cannot delete account while unresolved obligations exist: ${blockers.join(", ")}. Complete or settle these first.`
    );
  }

  const result = await executeAccountClosureBackend(
    callerUid,
    callerUid,
    (userData.email || userData.phoneOrEmail || callerUid).toString(),
    (userData.role || "TAKER").toString(),
    reason,
    channel
  );

  return {
    success: true,
    requestId: result.requestId,
    status: "DELETED",
    authDeleted: result.authDeleted,
    listingsUnpublished: result.listingsUnpublished,
    retainedForCompliance: result.retainedForCompliance,
    retentionPolicySummary:
      "Firebase Auth credentials deleted and direct profile PII scrubbed. Transaction, deposit, and audit records are lawfully retained per RentSphere retention policy.",
  };
});

// 12g. PROCESS ACCOUNT DELETION (ADMIN / EXTERNAL DELETION REQUEST FULFILLMENT)
export const processAccountDeletion = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const callerAdmin = await verifyCallerAdmin(callerUid);

  const data = request.data || {};
  const targetUid = requireNonEmptyString(data.targetUid, "targetUid");
  const requestId = typeof data.requestId === "string" && data.requestId.trim() ? data.requestId.trim() : undefined;
  const action = requireNonEmptyString(data.action, "action").toUpperCase();
  const reason = typeof data.reason === "string" && data.reason.trim()
    ? data.reason.trim().slice(0, 500)
    : "Processed by Platform Administration";

  const targetUserDoc = await db.collection(USERS_COLLECTION).doc(targetUid).get();
  if (!targetUserDoc.exists) {
    throw new HttpsError("not-found", `Target user ${targetUid} does not exist.`);
  }
  const targetUser = targetUserDoc.data()!;
  if (targetUser.role === "SUPER_ADMIN" || targetUser.adminLevel === "MASTER_ROOT") {
    throw new HttpsError("failed-precondition", "Cannot delete Master Root Super Admin account.");
  }

  if (action === "REJECT") {
    const reqId = requestId || `del_${targetUid}_${Date.now()}`;
    await db.collection(ACCOUNT_DELETION_REQUESTS_COLLECTION).doc(reqId).set(
      {
        id: reqId,
        uid: targetUid,
        status: "REJECTED",
        rejectionReason: reason,
        processedAt: Date.now(),
        processedBy: callerAdmin.uid,
        updatedAt: Date.now(),
      },
      { merge: true }
    );
    await recordAuditLog(
      callerAdmin.uid,
      callerAdmin.email,
      callerAdmin.role,
      "ACCOUNT_DELETION_REJECTED",
      targetUid,
      "USER",
      `Rejected account deletion request for ${targetUid}. Reason: ${reason}`,
      { requestId: reqId, reason }
    );
    return { success: true, requestId: reqId, status: "REJECTED", reason };
  }

  if (action !== "PROCESS") {
    throw new HttpsError("invalid-argument", "action must be PROCESS or REJECT.");
  }

  const blockers = await checkUnresolvedObligations(targetUid);
  if (blockers.length > 0) {
    throw new HttpsError(
      "failed-precondition",
      `Cannot process account deletion while unresolved obligations exist: ${blockers.join(", ")}.`
    );
  }

  const result = await executeAccountClosureBackend(
    targetUid,
    callerAdmin.uid,
    callerAdmin.email,
    callerAdmin.role,
    reason,
    "ADMIN",
    requestId
  );

  return {
    success: true,
    requestId: result.requestId,
    status: "DELETED",
    authDeleted: result.authDeleted,
    listingsUnpublished: result.listingsUnpublished,
    retainedForCompliance: result.retainedForCompliance,
  };
});

// =========================================================================
// PHASE 6: RENTAL LISTING, MODERATION & INVENTORY ENGINE
// =========================================================================

const INVENTORY_AUDIT_COLLECTION = "inventoryAuditLogs";
const ALLOWED_CONDITIONS = ["NEW", "LIKE_NEW", "GOOD", "FAIR"];
const ALLOWED_PRICING_UNITS = ["PER_DAY", "PER_HOUR", "DAILY", "HOURLY"];
const ALLOWED_SCOPES = ["HYPER_LOCAL", "CITY_WIDE", "STATE_LEVEL", "NATIONAL"];
const ALLOWED_RETURN_METHODS = ["VENDOR_PICKUP", "RENTSPHERE_PICKUP", "CUSTOMER_DROP_OFF"];

function computeStockBreakdown(raw: {
  totalStock?: unknown;
  reservedStock?: unknown;
  activeRentalStock?: unknown;
  underMaintenanceStock?: unknown;
  damagedUnavailableStock?: unknown;
}) {
  const toNonNegInt = (v: unknown, fallback: number): number => {
    if (typeof v !== "number" || !Number.isFinite(v)) return fallback;
    return Math.max(0, Math.floor(v));
  };
  const totalStock = Math.max(1, toNonNegInt(raw.totalStock, 1));
  const reservedStock = toNonNegInt(raw.reservedStock, 0);
  const activeRentalStock = toNonNegInt(raw.activeRentalStock, 0);
  const underMaintenanceStock = toNonNegInt(raw.underMaintenanceStock, 0);
  const damagedUnavailableStock = toNonNegInt(raw.damagedUnavailableStock, 0);

  if (underMaintenanceStock + damagedUnavailableStock > totalStock) {
    throw new HttpsError("invalid-argument", "Maintenance and damaged stock cannot exceed totalStock.");
  }
  if (reservedStock + activeRentalStock + underMaintenanceStock + damagedUnavailableStock > totalStock) {
    throw new HttpsError(
      "failed-precondition",
      "Reserved, active, maintenance, and damaged stock combined exceed totalStock."
    );
  }

  const availableStock = Math.max(
    0,
    totalStock - reservedStock - activeRentalStock - underMaintenanceStock - damagedUnavailableStock
  );

  return {
    totalStock,
    reservedStock,
    activeRentalStock,
    underMaintenanceStock,
    damagedUnavailableStock,
    availableStock,
  };
}

function sanitizeImageUrls(rawUrls: unknown): string[] {
  if (!Array.isArray(rawUrls)) return [];
  const cleaned = rawUrls
    .filter((u): u is string => typeof u === "string")
    .map((u) => u.trim())
    .filter((u) => u.startsWith("https://") || u.startsWith("http://127.0.0.1:") || u.startsWith("http://10.0.2.2:"));
  return Array.from(new Set(cleaned)).slice(0, 12);
}

function sanitizePinCodeList(rawPins: unknown, fieldName: string): string[] {
  if (!Array.isArray(rawPins)) return [];
  const out: string[] = [];
  for (const p of rawPins) {
    if (typeof p !== "string") continue;
    const clean = p.trim();
    if (!clean) continue;
    if (!INDIAN_PIN_REGEX.test(clean)) {
      throw new HttpsError("invalid-argument", `Invalid 6-digit PIN code "${clean}" in ${fieldName}.`);
    }
    out.push(clean);
  }
  return Array.from(new Set(out)).slice(0, 200);
}

function sanitizeStringList(rawList: unknown, maxLen = 100): string[] {
  if (!Array.isArray(rawList)) return [];
  return Array.from(
    new Set(
      rawList
        .filter((s): s is string => typeof s === "string")
        .map((s) => s.trim().slice(0, 80))
        .filter((s) => s.length > 0)
    )
  ).slice(0, maxLen);
}

async function logInventoryAdjustment(params: {
  itemId: string;
  ownerId: string;
  actorUid: string;
  action: string;
  previousStock: Record<string, number>;
  newStock: Record<string, number>;
  reason: string;
}) {
  const doc = db.collection(INVENTORY_AUDIT_COLLECTION).doc();
  await doc.set({
    id: doc.id,
    itemId: params.itemId,
    ownerId: params.ownerId,
    actorUid: params.actorUid,
    action: params.action,
    previousStock: params.previousStock,
    newStock: params.newStock,
    reason: params.reason,
    timestamp: Date.now(),
  });
}

async function computeCommittedUnitsFromBookings(itemId: string): Promise<{
  reservedStock: number;
  activeRentalStock: number;
  maxCommittedUnits: number;
}> {
  const now = Date.now();
  const activeSnap = await db
    .collection(BOOKINGS_COLLECTION)
    .where("itemId", "==", itemId)
    .where("status", "in", [
      "PENDING_PAYMENT",
      "PAYMENT_PENDING",
      "PENDING_APPROVAL",
      "APPROVED_AWAITING_PICKUP",
      "READY_FOR_HANDOVER",
      "ACTIVE_IN_USE",
    ])
    .get();

  let reservedStock = 0;
  let activeRentalStock = 0;
  const timePoints: { time: number; delta: number }[] = [];

  activeSnap.forEach((doc) => {
    const b = doc.data();
    const qty = typeof b.quantity === "number" && b.quantity > 0 ? Math.floor(b.quantity) : 1;
    if (b.status === "ACTIVE_IN_USE") {
      activeRentalStock += qty;
    } else {
      reservedStock += qty;
    }
    const bStart = b.actualHandoverAt || b.requestedStartAt || b.createdAt || 0;
    const bEnd = b.rentalDueAt || b.requestedEndAt || bStart + (b.rentalDurationMs || 86400000);
    if (bEnd > now) {
      timePoints.push({ time: Math.max(now, bStart), delta: qty });
      timePoints.push({ time: bEnd, delta: -qty });
    }
  });

  timePoints.sort((a, b) => (a.time === b.time ? a.delta - b.delta : a.time - b.time));
  let overlap = 0;
  let maxCommittedUnits = 0;
  for (const pt of timePoints) {
    overlap += pt.delta;
    if (overlap > maxCommittedUnits) maxCommittedUnits = overlap;
  }

  return { reservedStock, activeRentalStock, maxCommittedUnits };
}

// 13. CREATE RENTAL ITEM (KYC + RENTER VALIDATED; ENTERS PENDING_REVIEW)
export const createRentalItem = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const userData = await verifyUserAccountActive(callerUid);

  const isAdmin = await isCallerActiveAdmin(request);
  if (!isAdmin) {
    const hasOwnerCapability = userData.renterEnabled === true || userData.role === "RENTER";
    if (!hasOwnerCapability) {
      throw new HttpsError(
        "failed-precondition",
        "Switch to Owner Studio or enable Owner capability before publishing a listing."
      );
    }
    if (userData.kycVerified !== true || userData.kycStatus !== "VERIFIED") {
      throw new HttpsError(
        "failed-precondition",
        "KYC verification must be VERIFIED before publishing rental listings."
      );
    }
  }

  const data = request.data || {};
  const title = requireNonEmptyString(data.title, "title").slice(0, 140);
  const category = requireNonEmptyString(data.category, "category").slice(0, 60);
  const description = typeof data.description === "string" ? data.description.trim().slice(0, 2000) : "";
  const brand = typeof data.brand === "string" ? data.brand.trim().slice(0, 80) : "";
  const model = typeof data.model === "string" ? data.model.trim().slice(0, 80) : "";
  const rawCondition = typeof data.condition === "string" ? data.condition.trim().toUpperCase() : "GOOD";
  const condition = ALLOWED_CONDITIONS.includes(rawCondition) ? rawCondition : "GOOD";
  const rawPricingUnit = typeof data.pricingUnit === "string" ? data.pricingUnit.trim().toUpperCase() : "PER_DAY";
  const pricingUnit = ALLOWED_PRICING_UNITS.includes(rawPricingUnit) ? rawPricingUnit : "PER_DAY";

  const dailyRateInr = requirePositiveInt(data.dailyRateInr, "dailyRateInr", 1, 500000);
  const securityDepositInr = requirePositiveInt(data.securityDepositInr ?? 0, "securityDepositInr", 0, 2000000);
  const dailyRatePaise = dailyRateInr * 100;
  const securityDepositPaise = securityDepositInr * 100;

  const rawScope = typeof data.maxSupportedScope === "string" ? data.maxSupportedScope.trim().toUpperCase() : "CITY_WIDE";
  if (!ALLOWED_SCOPES.includes(rawScope)) {
    throw new HttpsError("invalid-argument", "Invalid maxSupportedScope.");
  }

  const city = (typeof data.city === "string" ? data.city.trim() : (userData.city || "")).slice(0, 80);
  const state = (typeof data.state === "string" ? data.state.trim() : (userData.state || "")).slice(0, 80);
  const pinCode = (typeof data.pinCode === "string" ? data.pinCode.trim() : (userData.pinCode || ""));
  const pickupPinCode = (typeof data.pickupPinCode === "string" ? data.pickupPinCode.trim() : pinCode);
  if (pinCode && !INDIAN_PIN_REGEX.test(pinCode)) {
    throw new HttpsError("invalid-argument", "Invalid 6-digit listing pinCode.");
  }
  if (pickupPinCode && !INDIAN_PIN_REGEX.test(pickupPinCode)) {
    throw new HttpsError("invalid-argument", "Invalid 6-digit pickupPinCode.");
  }
  if (!city && !pinCode && !pickupPinCode) {
    throw new HttpsError("invalid-argument", "Listing location (city/state or 6-digit PIN code) is required.");
  }

  const latitude = typeof data.latitude === "number" && Number.isFinite(data.latitude)
    ? data.latitude
    : (typeof userData.latitude === "number" ? userData.latitude : 0);
  const longitude = typeof data.longitude === "number" && Number.isFinite(data.longitude)
    ? data.longitude
    : (typeof userData.longitude === "number" ? userData.longitude : 0);

  const allowCustomerPickup = data.allowCustomerPickup !== false;
  const allowVendorDelivery = data.allowVendorDelivery !== false;
  const allowCourierDelivery = data.allowCourierDelivery === true;
  if (!allowCustomerPickup && !allowVendorDelivery && !allowCourierDelivery) {
    throw new HttpsError("invalid-argument", "At least one fulfillment option (pickup or delivery) must be enabled.");
  }

  const serviceablePinCodes = sanitizePinCodeList(data.serviceablePinCodes, "serviceablePinCodes");
  const serviceableDistricts = sanitizeStringList(data.serviceableDistricts);
  const serviceableStates = sanitizeStringList(data.serviceableStates);
  const imageUrls = sanitizeImageUrls(data.imageUrls);
  const thumbnailUrls = sanitizeImageUrls(data.thumbnailUrls);
  const thumbnailUrl = typeof data.thumbnailUrl === "string" && /^https:\/\//i.test(data.thumbnailUrl.trim())
    ? data.thumbnailUrl.trim().slice(0, 2000)
    : (thumbnailUrls[0] || "");
  const stock = computeStockBreakdown({
    totalStock: data.totalStock ?? 1,
    reservedStock: 0,
    activeRentalStock: 0,
    underMaintenanceStock: data.underMaintenanceStock ?? 0,
    damagedUnavailableStock: data.damagedUnavailableStock ?? 0,
  });

  const supportedReturnMethods = sanitizeStringList(data.supportedReturnMethods)
    .map((m) => m.toUpperCase())
    .filter((m) => ALLOWED_RETURN_METHODS.includes(m));

  const now = Date.now();
  const docRef = db.collection(ITEMS_COLLECTION).doc();
  const moderationStatus = data.saveAsDraft === true ? "DRAFT" : "PENDING_REVIEW";

  const itemDoc: Record<string, any> = {
    id: docRef.id,
    ownerId: callerUid,
    ownerName: (userData.fullName || userData.email || "RentSphere Owner").toString().slice(0, 120),
    ownerEmail: (userData.email || userData.phoneOrEmail || "").toString().trim().toLowerCase(),
    title,
    category,
    brand,
    model,
    condition,
    description,
    pricingUnit,
    dailyRateInr,
    dailyRatePaise,
    securityDepositInr,
    securityDepositPaise,
    city,
    state,
    pinCode: pinCode || pickupPinCode,
    latitude,
    longitude,
    maxSupportedScope: rawScope,
    imageUrl: imageUrls[0] || "",
    imageUrls,
    thumbnailUrl,
    thumbnailUrls,
    totalStock: stock.totalStock,
    reservedStock: 0,
    activeRentalStock: 0,
    underMaintenanceStock: stock.underMaintenanceStock,
    damagedUnavailableStock: stock.damagedUnavailableStock,
    availableStock: stock.availableStock,
    inventoryLocation: typeof data.inventoryLocation === "string"
      ? data.inventoryLocation.trim().slice(0, 200)
      : (userData.address || city),
    inventoryStatus: "ACTIVE",
    allowCustomerPickup,
    allowVendorDelivery,
    allowCourierDelivery,
    maxVendorDeliveryDistanceKm: typeof data.maxVendorDeliveryDistanceKm === "number"
      ? Math.max(0, Math.min(1000, data.maxVendorDeliveryDistanceKm))
      : 25,
    vendorDeliveryFeeInr: requirePositiveInt(data.vendorDeliveryFeeInr ?? 99, "vendorDeliveryFeeInr", 0, 50000),
    freeDeliveryThresholdInr: requirePositiveInt(data.freeDeliveryThresholdInr ?? 1500, "freeDeliveryThresholdInr", 0, 500000),
    estimatedDeliveryHours: requirePositiveInt(data.estimatedDeliveryHours ?? 24, "estimatedDeliveryHours", 1, 720),
    pickupAddress: typeof data.pickupAddress === "string"
      ? data.pickupAddress.trim().slice(0, 300)
      : (userData.address || ""),
    pickupPinCode: pickupPinCode || pinCode,
    serviceablePinCodes,
    serviceableDistricts,
    serviceableStates,
    allowDistrictWideDelivery: data.allowDistrictWideDelivery === true,
    allowStateWideDelivery: data.allowStateWideDelivery === true,
    supportedReturnMethods: supportedReturnMethods.length > 0 ? supportedReturnMethods : ["VENDOR_PICKUP", "CUSTOMER_DROP_OFF"],
    cancellationPolicy: typeof data.cancellationPolicy === "string" && data.cancellationPolicy.trim()
      ? data.cancellationPolicy.trim().slice(0, 500)
      : "Flexible: Free cancellation 24h before handover",
    damagePolicy: typeof data.damagePolicy === "string" && data.damagePolicy.trim()
      ? data.damagePolicy.trim().slice(0, 500)
      : "Refundable security deposit covers verified physical damage",
    rentalSettings: data.rentalSettings && typeof data.rentalSettings === "object"
      ? data.rentalSettings
      : {
          supportedDurationModes: ["fixed_date_time", "twenty_four_hour_periods"],
          defaultDurationMode: "twenty_four_hour_periods",
          minimumDurationHours: 24,
          maximumDurationHours: 720,
          minimumPeriods: 1,
          maximumPeriods: 30,
          bufferHours: 12,
          minimumAdvanceBookingHours: 0,
          maximumAdvanceBookingDays: 90,
        },
    approvedByAdmin: false,
    isAvailable: false,
    moderationStatus,
    moderationReason: "",
    schemaVersion: 2,
    createdAt: now,
    updatedAt: now,
  };

  await docRef.set(itemDoc);
  await logInventoryAdjustment({
    itemId: docRef.id,
    ownerId: callerUid,
    actorUid: callerUid,
    action: "LISTING_CREATED",
    previousStock: { totalStock: 0, availableStock: 0 },
    newStock: stock,
    reason: `Listing created with moderationStatus=${moderationStatus}`,
  });

  if (moderationStatus === "PENDING_REVIEW") {
    const evaluation = await evaluateProductListingSubmission({
      itemId: docRef.id,
      itemData: itemDoc,
      ownerData: userData,
      isAdminSubmitter: isAdmin,
    });
    return {
      success: true,
      itemId: docRef.id,
      moderationStatus: evaluation.moderationStatus,
      moderationDecision: evaluation.decision,
      moderationReason: evaluation.reason,
      moderationRecordId: evaluation.moderationRecordId,
      approvedByAdmin: evaluation.approvedByAdmin,
      isAvailable: evaluation.isAvailable,
      availableStock: stock.availableStock,
      item: {
        ...itemDoc,
        approvedByAdmin: evaluation.approvedByAdmin,
        isAvailable: evaluation.isAvailable,
        moderationStatus: evaluation.moderationStatus,
        moderationReason: evaluation.decision === "AUTO_APPROVED" ? "" : evaluation.reason,
        moderationDecision: evaluation.decision,
      },
    };
  }

  return {
    success: true,
    itemId: docRef.id,
    moderationStatus,
    availableStock: stock.availableStock,
    item: itemDoc,
  };
});

// 14. UPDATE RENTAL ITEM (VALIDATED OWNER/ADMIN UPDATE; PRESERVES MODERATION & STOCK INTEGRITY)
export const updateRentalItem = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  await verifyUserAccountActive(callerUid);

  const data = request.data || {};
  const itemId = requireNonEmptyString(data.itemId, "itemId");
  const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
  const itemDoc = await itemRef.get();
  if (!itemDoc.exists) {
    throw new HttpsError("not-found", "Rental item not found.");
  }
  const existing = itemDoc.data()!;
  const isAdmin = await isCallerActiveAdmin(request);
  if (existing.ownerId !== callerUid && !isAdmin) {
    throw new HttpsError("permission-denied", "Only the listing owner or an administrator can update this listing.");
  }

  const committed = await computeCommittedUnitsFromBookings(itemId);
  const stock = computeStockBreakdown({
    totalStock: data.totalStock !== undefined ? data.totalStock : existing.totalStock,
    reservedStock: committed.reservedStock,
    activeRentalStock: committed.activeRentalStock,
    underMaintenanceStock: data.underMaintenanceStock !== undefined ? data.underMaintenanceStock : existing.underMaintenanceStock,
    damagedUnavailableStock: data.damagedUnavailableStock !== undefined ? data.damagedUnavailableStock : existing.damagedUnavailableStock,
  });

  const usable = Math.max(0, stock.totalStock - stock.underMaintenanceStock - stock.damagedUnavailableStock);
  if (usable < committed.maxCommittedUnits) {
    throw new HttpsError(
      "failed-precondition",
      `Cannot reduce usable inventory to ${usable}; ${committed.maxCommittedUnits} unit(s) are committed to active/pending bookings.`
    );
  }

  const updates: Record<string, any> = {
    totalStock: stock.totalStock,
    reservedStock: stock.reservedStock,
    activeRentalStock: stock.activeRentalStock,
    underMaintenanceStock: stock.underMaintenanceStock,
    damagedUnavailableStock: stock.damagedUnavailableStock,
    availableStock: stock.availableStock,
    updatedAt: Date.now(),
  };

  if (typeof data.title === "string" && data.title.trim()) updates.title = data.title.trim().slice(0, 140);
  if (typeof data.category === "string" && data.category.trim()) updates.category = data.category.trim().slice(0, 60);
  if (typeof data.description === "string") updates.description = data.description.trim().slice(0, 2000);
  if (typeof data.brand === "string") updates.brand = data.brand.trim().slice(0, 80);
  if (typeof data.model === "string") updates.model = data.model.trim().slice(0, 80);
  if (typeof data.condition === "string") {
    const cond = data.condition.trim().toUpperCase();
    if (!ALLOWED_CONDITIONS.includes(cond)) {
      throw new HttpsError("invalid-argument", "Invalid item condition.");
    }
    updates.condition = cond;
  }
  if (typeof data.pricingUnit === "string") {
    const pu = data.pricingUnit.trim().toUpperCase();
    if (!ALLOWED_PRICING_UNITS.includes(pu)) {
      throw new HttpsError("invalid-argument", "Invalid pricingUnit.");
    }
    updates.pricingUnit = pu;
  }
  if (data.dailyRateInr !== undefined) {
    const rate = requirePositiveInt(data.dailyRateInr, "dailyRateInr", 1, 500000);
    updates.dailyRateInr = rate;
    updates.dailyRatePaise = rate * 100;
  }
  if (data.securityDepositInr !== undefined) {
    const dep = requirePositiveInt(data.securityDepositInr, "securityDepositInr", 0, 2000000);
    updates.securityDepositInr = dep;
    updates.securityDepositPaise = dep * 100;
  }
  if (typeof data.maxSupportedScope === "string") {
    const sc = data.maxSupportedScope.trim().toUpperCase();
    if (!ALLOWED_SCOPES.includes(sc)) throw new HttpsError("invalid-argument", "Invalid maxSupportedScope.");
    updates.maxSupportedScope = sc;
  }
  if (typeof data.city === "string") updates.city = data.city.trim().slice(0, 80);
  if (typeof data.state === "string") updates.state = data.state.trim().slice(0, 80);
  if (typeof data.pinCode === "string") {
    const pin = data.pinCode.trim();
    if (pin && !INDIAN_PIN_REGEX.test(pin)) throw new HttpsError("invalid-argument", "Invalid pinCode.");
    updates.pinCode = pin;
  }
  if (typeof data.pickupPinCode === "string") {
    const pin = data.pickupPinCode.trim();
    if (pin && !INDIAN_PIN_REGEX.test(pin)) throw new HttpsError("invalid-argument", "Invalid pickupPinCode.");
    updates.pickupPinCode = pin;
  }
  if (typeof data.pickupAddress === "string") updates.pickupAddress = data.pickupAddress.trim().slice(0, 300);
  if (typeof data.inventoryLocation === "string") updates.inventoryLocation = data.inventoryLocation.trim().slice(0, 200);
  if (typeof data.inventoryStatus === "string") {
    const invSt = data.inventoryStatus.trim().toUpperCase();
    if (!["ACTIVE", "INACTIVE", "ARCHIVED"].includes(invSt)) {
      throw new HttpsError("invalid-argument", "inventoryStatus must be ACTIVE, INACTIVE, or ARCHIVED.");
    }
    updates.inventoryStatus = invSt;
  }
  if (Array.isArray(data.imageUrls)) {
    const urls = sanitizeImageUrls(data.imageUrls);
    updates.imageUrls = urls;
    updates.imageUrl = urls[0] || "";
  }
  if (typeof data.allowCustomerPickup === "boolean") updates.allowCustomerPickup = data.allowCustomerPickup;
  if (typeof data.allowVendorDelivery === "boolean") updates.allowVendorDelivery = data.allowVendorDelivery;
  if (typeof data.allowCourierDelivery === "boolean") updates.allowCourierDelivery = data.allowCourierDelivery;
  if (typeof data.maxVendorDeliveryDistanceKm === "number") {
    updates.maxVendorDeliveryDistanceKm = Math.max(0, Math.min(1000, data.maxVendorDeliveryDistanceKm));
  }
  if (data.vendorDeliveryFeeInr !== undefined) {
    updates.vendorDeliveryFeeInr = requirePositiveInt(data.vendorDeliveryFeeInr, "vendorDeliveryFeeInr", 0, 50000);
  }
  if (data.serviceablePinCodes !== undefined) {
    updates.serviceablePinCodes = sanitizePinCodeList(data.serviceablePinCodes, "serviceablePinCodes");
  }
  if (data.serviceableDistricts !== undefined) {
    updates.serviceableDistricts = sanitizeStringList(data.serviceableDistricts);
  }
  if (data.serviceableStates !== undefined) {
    updates.serviceableStates = sanitizeStringList(data.serviceableStates);
  }
  if (typeof data.allowDistrictWideDelivery === "boolean") updates.allowDistrictWideDelivery = data.allowDistrictWideDelivery;
  if (typeof data.allowStateWideDelivery === "boolean") updates.allowStateWideDelivery = data.allowStateWideDelivery;
  if (typeof data.cancellationPolicy === "string") updates.cancellationPolicy = data.cancellationPolicy.trim().slice(0, 500);
  if (typeof data.damagePolicy === "string") updates.damagePolicy = data.damagePolicy.trim().slice(0, 500);
  if (data.rentalSettings && typeof data.rentalSettings === "object") updates.rentalSettings = data.rentalSettings;

  // Never allow client updates to self-approve or force availability if unapproved
  const currentModStatus = existing.moderationStatus || (existing.approvedByAdmin ? "APPROVED" : "PENDING_REVIEW");
  const effectiveInvStatus = updates.inventoryStatus || existing.inventoryStatus || "ACTIVE";
  if (currentModStatus === "APPROVED" && existing.approvedByAdmin === true) {
    updates.isAvailable = stock.availableStock > 0 && effectiveInvStatus === "ACTIVE";
  } else {
    updates.isAvailable = false;
  }

  await itemRef.update(updates);
  await logInventoryAdjustment({
    itemId,
    ownerId: existing.ownerId,
    actorUid: callerUid,
    action: "LISTING_OR_STOCK_UPDATED",
    previousStock: {
      totalStock: existing.totalStock || 1,
      underMaintenanceStock: existing.underMaintenanceStock || 0,
      damagedUnavailableStock: existing.damagedUnavailableStock || 0,
      availableStock: existing.availableStock ?? (existing.totalStock || 1),
    },
    newStock: stock,
    reason: typeof data.reason === "string" && data.reason.trim() ? data.reason.trim() : "Owner listing/stock update",
  });

  const updatedDoc = await itemRef.get();
  return { success: true, itemId, availableStock: stock.availableStock, item: updatedDoc.data() };
});

// 15. SUBMIT LISTING FOR MODERATION REVIEW
export const submitListingForReview = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const userData = await verifyUserAccountActive(callerUid);
  const itemId = requireNonEmptyString(request.data?.itemId, "itemId");

  if (userData.kycVerified !== true || userData.kycStatus !== "VERIFIED") {
    throw new HttpsError("failed-precondition", "Complete KYC verification before submitting listings for review.");
  }

  const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
  const itemDoc = await itemRef.get();
  if (!itemDoc.exists) throw new HttpsError("not-found", "Listing not found.");
  const item = itemDoc.data()!;
  if (item.ownerId !== callerUid) {
    throw new HttpsError("permission-denied", "Only the listing owner can submit it for review.");
  }
  if (item.moderationStatus === "SUSPENDED") {
    throw new HttpsError("failed-precondition", "Suspended listings must be appealed to administration.");
  }
  if (item.moderationStatus === "ARCHIVED" || item.inventoryStatus === "ARCHIVED") {
    throw new HttpsError("failed-precondition", "Archived listings cannot be submitted directly; ask an administrator to reactivate.");
  }

  await itemRef.update({
    moderationStatus: "PENDING_REVIEW",
    approvedByAdmin: false,
    isAvailable: false,
    moderationReason: "",
    submittedForReviewAt: Date.now(),
    updatedAt: Date.now(),
  });

  const evaluation = await evaluateProductListingSubmission({
    itemId,
    itemData: { ...item, id: itemId },
    ownerData: userData,
    isAdminSubmitter: false,
  });

  return {
    success: true,
    itemId,
    moderationStatus: evaluation.moderationStatus,
    moderationDecision: evaluation.decision,
    moderationReason: evaluation.reason,
    moderationRecordId: evaluation.moderationRecordId,
    approvedByAdmin: evaluation.approvedByAdmin,
    isAvailable: evaluation.isAvailable,
  };
});

// 16. LISTING LIFECYCLE MANAGEMENT (SUSPEND, REACTIVATE, ARCHIVE & SAFE PERMANENT DELETE)
interface ListingLifecycleEligibility {
  itemId: string;
  activeBookingsCount: number;
  pendingRequestsCount: number;
  completedBookingsCount: number;
  openDisputesCount: number;
  outstandingPaymentsCount: number;
  outstandingDepositsCount: number;
  outstandingSettlementsCount: number;
  legalRetentionRecordsCount: number;
  totalBookingsCount: number;
  canPermanentlyDelete: boolean;
  recommendedAction: "DELETE" | "SUSPEND" | "ARCHIVE";
  summaryReason: string;
}

const PENDING_BOOKING_STATUSES = new Set([
  "PENDING_PAYMENT",
  "PAYMENT_PENDING",
  "PENDING_APPROVAL",
  "REQUESTED",
]);

const ACTIVE_BOOKING_STATUSES = new Set([
  "APPROVED_AWAITING_PICKUP",
  "APPROVED",
  "CONFIRMED",
  "READY_FOR_HANDOVER",
  "HANDOVER_PENDING",
  "ACTIVE_IN_USE",
  "IN_USE",
  "IN_TRANSIT",
  "RETURN_REQUESTED",
  "RETURN_INSPECTION_PENDING",
  "OVERDUE",
]);

const COMPLETED_RETENTION_BOOKING_STATUSES = new Set([
  "COMPLETED",
  "COMPLETED_RETURNED",
]);

const OUTSTANDING_PAYMENT_STATUSES = new Set([
  "CREATED",
  "PENDING",
  "AUTHORIZED",
  "CAPTURED_PENDING_SETTLEMENT",
  "REFUND_PENDING",
  "PARTIALLY_REFUNDED",
]);

const RETENTION_PAYMENT_STATUSES = new Set([
  "CAPTURED",
  "REFUNDED",
  "SETTLED",
]);

const OUTSTANDING_DEPOSIT_STATUSES = new Set([
  "PENDING",
  "HELD",
  "FROZEN",
  "AUTH_HOLD",
  "COLLECTED",
  "COLLECTED_DEPOSIT",
  "RELEASE_PENDING",
  "PARTIALLY_DEDUCTED",
]);

const OUTSTANDING_SETTLEMENT_STATUSES = new Set([
  "PENDING",
  "ELIGIBLE",
  "SCHEDULED",
  "PROCESSING",
  "ON_HOLD",
  "DISPUTE_HOLD",
  "RETRY_PENDING",
  "FAILED",
]);

const RETENTION_SETTLEMENT_STATUSES = new Set([
  "SETTLED",
  "PROCESSED",
  "COMPLETED",
  "PAID",
]);

const CLOSED_DISPUTE_STATUSES = new Set([
  "RESOLVED",
  "CLOSED",
  "DISMISSED",
  "REJECTED",
]);

function chunkArray<T>(items: T[], size: number): T[][] {
  const chunks: T[][] = [];
  for (let i = 0; i < items.length; i += size) {
    chunks.push(items.slice(i, i + size));
  }
  return chunks;
}

async function evaluateListingDeletionEligibility(itemId: string): Promise<ListingLifecycleEligibility> {
  const bookingsSnap = await db
    .collection(BOOKINGS_COLLECTION)
    .where("itemId", "==", itemId)
    .get();

  let activeBookingsCount = 0;
  let pendingRequestsCount = 0;
  let completedBookingsCount = 0;
  let openDisputesCount = 0;
  let outstandingPaymentsCount = 0;
  let outstandingDepositsCount = 0;
  let outstandingSettlementsCount = 0;
  let legalRetentionRecordsCount = 0;

  const bookingIds: string[] = [];
  const disputedBookingIds = new Set<string>();

  bookingsSnap.docs.forEach((doc) => {
    const b = doc.data() || {};
    bookingIds.push(doc.id);
    const st = String(b.status || "").trim().toUpperCase();
    if (PENDING_BOOKING_STATUSES.has(st)) {
      pendingRequestsCount += 1;
    } else if (ACTIVE_BOOKING_STATUSES.has(st)) {
      activeBookingsCount += 1;
    } else if (st === "DISPUTED") {
      disputedBookingIds.add(doc.id);
    } else if (COMPLETED_RETENTION_BOOKING_STATUSES.has(st)) {
      completedBookingsCount += 1;
      legalRetentionRecordsCount += 1;
    } else if (b.paymentStatus === "CAPTURED" || b.paymentStatus === "REFUNDED" || b.settledAt) {
      legalRetentionRecordsCount += 1;
    }
  });

  // Disputes (by itemId + bookingIds, deduplicated by doc.id)
  const seenDisputeIds = new Set<string>();
  const disputeDocs: FirebaseFirestore.QueryDocumentSnapshot[] = [];
  const itemDisputesSnap = await db.collection(DISPUTES_COLLECTION).where("itemId", "==", itemId).get();
  itemDisputesSnap.docs.forEach((d) => {
    seenDisputeIds.add(d.id);
    disputeDocs.push(d);
  });

  const bookingChunks = chunkArray(bookingIds, 30);
  for (const chunk of bookingChunks) {
    const [bDisputes, bPayments, bDeposits, bSettlements, bDamageClaims] = await Promise.all([
      db.collection(DISPUTES_COLLECTION).where("bookingId", "in", chunk).get(),
      db.collection(PAYMENTS_COLLECTION).where("bookingId", "in", chunk).get(),
      db.collection(SECURITY_DEPOSITS_COLLECTION).where("bookingId", "in", chunk).get(),
      db.collection("ownerSettlements").where("bookingId", "in", chunk).get(),
      db.collection(DAMAGE_CLAIMS_COLLECTION).where("bookingId", "in", chunk).get(),
    ]);

    bDisputes.docs.forEach((d) => {
      if (!seenDisputeIds.has(d.id)) {
        seenDisputeIds.add(d.id);
        disputeDocs.push(d);
      }
    });

    bPayments.docs.forEach((d) => {
      const st = String(d.data()?.status || "").trim().toUpperCase();
      if (OUTSTANDING_PAYMENT_STATUSES.has(st)) {
        outstandingPaymentsCount += 1;
      } else if (RETENTION_PAYMENT_STATUSES.has(st)) {
        legalRetentionRecordsCount += 1;
      }
    });

    bDeposits.docs.forEach((d) => {
      const st = String(d.data()?.status || "").trim().toUpperCase();
      if (OUTSTANDING_DEPOSIT_STATUSES.has(st)) {
        outstandingDepositsCount += 1;
      } else if (st) {
        legalRetentionRecordsCount += 1;
      }
    });

    bSettlements.docs.forEach((d) => {
      const st = String(d.data()?.status || "").trim().toUpperCase();
      if (OUTSTANDING_SETTLEMENT_STATUSES.has(st)) {
        outstandingSettlementsCount += 1;
      } else if (RETENTION_SETTLEMENT_STATUSES.has(st)) {
        legalRetentionRecordsCount += 1;
      }
    });

    bDamageClaims.docs.forEach((d) => {
      const st = String(d.data()?.status || "").trim().toUpperCase();
      if (!CLOSED_DISPUTE_STATUSES.has(st) && st !== "SETTLED") {
        openDisputesCount += 1;
      } else {
        legalRetentionRecordsCount += 1;
      }
    });
  }

  // Also check ownerSettlements or damageClaims linked directly by itemId (even without bookingId chunk)
  const [directSettlements, directClaims] = await Promise.all([
    db.collection("ownerSettlements").where("itemId", "==", itemId).get(),
    db.collection(DAMAGE_CLAIMS_COLLECTION).where("itemId", "==", itemId).get(),
  ]);
  const countedBookingSet = new Set(bookingIds);
  directSettlements.docs.forEach((d) => {
    const bId = String(d.data()?.bookingId || "");
    if (bId && countedBookingSet.has(bId)) return;
    const st = String(d.data()?.status || "").trim().toUpperCase();
    if (OUTSTANDING_SETTLEMENT_STATUSES.has(st)) {
      outstandingSettlementsCount += 1;
    } else if (RETENTION_SETTLEMENT_STATUSES.has(st)) {
      legalRetentionRecordsCount += 1;
    }
  });
  directClaims.docs.forEach((d) => {
    const bId = String(d.data()?.bookingId || "");
    if (bId && countedBookingSet.has(bId)) return;
    const st = String(d.data()?.status || "").trim().toUpperCase();
    if (!CLOSED_DISPUTE_STATUSES.has(st) && st !== "SETTLED") {
      openDisputesCount += 1;
    } else {
      legalRetentionRecordsCount += 1;
    }
  });

  const disputeLinkedBookingIds = new Set<string>();
  disputeDocs.forEach((d) => {
    const data = d.data() || {};
    const st = String(data.status || "OPEN").trim().toUpperCase();
    const bId = String(data.bookingId || "");
    if (bId) disputeLinkedBookingIds.add(bId);
    if (!CLOSED_DISPUTE_STATUSES.has(st)) {
      openDisputesCount += 1;
    } else {
      legalRetentionRecordsCount += 1;
    }
  });
  disputedBookingIds.forEach((bId) => {
    if (!disputeLinkedBookingIds.has(bId)) {
      openDisputesCount += 1;
    }
  });

  const hasOperationalBlockers =
    activeBookingsCount > 0 ||
    pendingRequestsCount > 0 ||
    openDisputesCount > 0 ||
    outstandingPaymentsCount > 0 ||
    outstandingDepositsCount > 0 ||
    outstandingSettlementsCount > 0;

  const hasRetentionBlockers = completedBookingsCount > 0 || legalRetentionRecordsCount > 0;
  const canPermanentlyDelete = !hasOperationalBlockers && !hasRetentionBlockers;
  const recommendedAction: "DELETE" | "SUSPEND" | "ARCHIVE" = canPermanentlyDelete
    ? "DELETE"
    : hasOperationalBlockers
      ? "SUSPEND"
      : "ARCHIVE";

  const parts: string[] = [];
  if (activeBookingsCount > 0) parts.push(`${activeBookingsCount} active booking(s)`);
  if (pendingRequestsCount > 0) parts.push(`${pendingRequestsCount} pending request(s)`);
  if (openDisputesCount > 0) parts.push(`${openDisputesCount} open dispute(s)`);
  if (outstandingSettlementsCount > 0) parts.push(`${outstandingSettlementsCount} outstanding settlement(s)`);
  if (outstandingPaymentsCount > 0) parts.push(`${outstandingPaymentsCount} outstanding payment(s)`);
  if (outstandingDepositsCount > 0) parts.push(`${outstandingDepositsCount} held deposit(s)`);
  if (completedBookingsCount > 0) parts.push(`${completedBookingsCount} completed booking(s) under financial retention`);
  else if (legalRetentionRecordsCount > 0) parts.push(`${legalRetentionRecordsCount} protected financial/legal record(s)`);

  const summaryReason = canPermanentlyDelete
    ? "Eligible for permanent deletion (no bookings, disputes, payments, deposits, settlements, or retention records reference this listing)."
    : `Permanent deletion blocked: ${parts.join(", ")}. ${
        recommendedAction === "SUSPEND"
          ? "Suspend this listing to immediately stop new bookings while preserving active records."
          : "Archive this listing to remove it from the public marketplace while retaining historical financial and audit records."
      }`;

  return {
    itemId,
    activeBookingsCount,
    pendingRequestsCount,
    completedBookingsCount,
    openDisputesCount,
    outstandingPaymentsCount,
    outstandingDepositsCount,
    outstandingSettlementsCount,
    legalRetentionRecordsCount,
    totalBookingsCount: bookingsSnap.size,
    canPermanentlyDelete,
    recommendedAction,
    summaryReason,
  };
}

export const getListingLifecycleSummary = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" },
  async (request) => {
    const callerUid = requireAuthUid(request);
    const itemId = requireNonEmptyString(request.data?.itemId, "itemId");

    const itemDoc = await db.collection(ITEMS_COLLECTION).doc(itemId).get();
    if (!itemDoc.exists) {
      throw new HttpsError("not-found", "Rental item not found.");
    }
    const item = itemDoc.data()!;
    if (item.ownerId !== callerUid) {
      await verifyCallerAdmin(callerUid, "LISTINGS_VIEW", request.auth?.token);
    }

    const summary = await evaluateListingDeletionEligibility(itemId);
    return { success: true, ...summary };
  }
);

export const suspendListing = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" },
  async (request) => {
    const callerUid = requireAuthUid(request);
    const callerAdmin = await verifyCallerAdmin(callerUid, "MODERATE_ITEMS", request.auth?.token);
    const itemId = requireNonEmptyString(request.data?.itemId, "itemId");
    const reason = requireNonEmptyString(request.data?.reason, "reason").slice(0, 500);
    if (reason.length < 5) {
      throw new HttpsError("invalid-argument", "A suspension reason of at least 5 characters is required.");
    }

    const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
    const itemDoc = await itemRef.get();
    if (!itemDoc.exists) throw new HttpsError("not-found", "Rental listing not found.");
    const item = itemDoc.data()!;
    const prevStatus = String(item.moderationStatus || (item.approvedByAdmin ? "APPROVED" : "PENDING_REVIEW"));
    const now = Date.now();

    await itemRef.update({
      approvedByAdmin: false,
      isAvailable: false,
      available: false,
      moderationStatus: "SUSPENDED",
      inventoryStatus: "INACTIVE",
      moderationReason: reason,
      suspendedBy: callerAdmin.uid,
      suspendedReason: reason,
      suspendedAt: now,
      moderatedBy: callerAdmin.uid,
      moderatedAt: now,
      updatedAt: now,
    });

    await recordAuditLog(
      callerAdmin.uid,
      callerAdmin.email,
      callerAdmin.role,
      "SUSPEND_ITEM",
      itemId,
      "ITEM",
      `Suspended listing "${item.title || itemId}". Reason: ${reason}`,
      { itemId, ownerId: item.ownerId, previousStatus: prevStatus, newStatus: "SUSPENDED", reason }
    );

    if (item.ownerId) {
      const notifDoc = db.collection("notifications").doc();
      await notifDoc.set({
        id: notifDoc.id,
        recipientUid: item.ownerId,
        recipientEmail: String(item.ownerEmail || "").toLowerCase(),
        subject: "Listing Suspended",
        body: `Your listing "${item.title || itemId}" has been suspended from new bookings. Existing bookings remain intact. Reason: ${reason}`,
        eventType: "LISTING_REJECTED",
        relatedEntityType: "LISTING",
        relatedEntityId: itemId,
        actionType: "OPEN_LISTING",
        targetRole: "RENTER",
        timestamp: now,
        isRead: false,
      });
    }

    return {
      success: true,
      itemId,
      moderationStatus: "SUSPENDED",
      inventoryStatus: "INACTIVE",
      isAvailable: false,
      suspendedBy: callerAdmin.uid,
      suspendedAt: now,
    };
  }
);

export const reactivateListing = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" },
  async (request) => {
    const callerUid = requireAuthUid(request);
    const callerAdmin = await verifyCallerAdmin(callerUid, "MODERATE_ITEMS", request.auth?.token);
    const itemId = requireNonEmptyString(request.data?.itemId, "itemId");
    const reason = typeof request.data?.reason === "string"
      ? request.data.reason.trim().slice(0, 500)
      : "Listing verified safe for marketplace reactivation.";

    const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
    const itemDoc = await itemRef.get();
    if (!itemDoc.exists) throw new HttpsError("not-found", "Rental listing not found.");
    const item = itemDoc.data()!;

    if (item.ownerId === callerUid) {
      throw new HttpsError("failed-precondition", "Owners cannot reactivate their own suspended or archived listings.");
    }

    const ownerDoc = await db.collection(USERS_COLLECTION).doc(item.ownerId).get();
    if (!ownerDoc.exists) throw new HttpsError("failed-precondition", "Listing owner account does not exist.");
    const owner = ownerDoc.data()!;
    if (owner.status === "SUSPENDED" || owner.isBanned === true || owner.status === "DELETED") {
      throw new HttpsError("failed-precondition", "Cannot reactivate listing while owner account is suspended or deleted.");
    }
    if (owner.kycVerified !== true || owner.kycStatus !== "VERIFIED") {
      throw new HttpsError("failed-precondition", "Owner KYC must be VERIFIED before listing reactivation.");
    }

    const prevStatus = String(item.moderationStatus || "SUSPENDED");
    const committed = await computeCommittedUnitsFromBookings(itemId);
    const stock = computeStockBreakdown({
      totalStock: item.totalStock,
      reservedStock: committed.reservedStock,
      activeRentalStock: committed.activeRentalStock,
      underMaintenanceStock: item.underMaintenanceStock,
      damagedUnavailableStock: item.damagedUnavailableStock,
    });
    const now = Date.now();

    await itemRef.update({
      approvedByAdmin: true,
      moderationStatus: "APPROVED",
      inventoryStatus: "ACTIVE",
      moderationReason: "",
      reactivatedBy: callerAdmin.uid,
      reactivatedReason: reason,
      reactivatedAt: now,
      moderatedBy: callerAdmin.uid,
      moderatedAt: now,
      reservedStock: stock.reservedStock,
      activeRentalStock: stock.activeRentalStock,
      availableStock: stock.availableStock,
      isAvailable: stock.availableStock > 0,
      available: stock.availableStock > 0,
      updatedAt: now,
    });

    await recordAuditLog(
      callerAdmin.uid,
      callerAdmin.email,
      callerAdmin.role,
      "REACTIVATE_ITEM",
      itemId,
      "ITEM",
      `Reactivated listing "${item.title || itemId}". Reason: ${reason}`,
      { itemId, ownerId: item.ownerId, previousStatus: prevStatus, newStatus: "APPROVED", reason }
    );

    if (item.ownerId) {
      const notifDoc = db.collection("notifications").doc();
      await notifDoc.set({
        id: notifDoc.id,
        recipientUid: item.ownerId,
        recipientEmail: String(item.ownerEmail || owner.email || "").toLowerCase(),
        subject: "Listing Reactivated",
        body: `Your listing "${item.title || itemId}" has been reactivated and is live in the marketplace.`,
        eventType: "LISTING_APPROVED",
        relatedEntityType: "LISTING",
        relatedEntityId: itemId,
        actionType: "OPEN_LISTING",
        targetRole: "RENTER",
        timestamp: now,
        isRead: false,
      });
    }

    return {
      success: true,
      itemId,
      moderationStatus: "APPROVED",
      inventoryStatus: "ACTIVE",
      approvedByAdmin: true,
    };
  }
);

export const archiveListing = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" },
  async (request) => {
    const callerUid = requireAuthUid(request);
    const itemId = requireNonEmptyString(request.data?.itemId, "itemId");
    const rawReason = typeof request.data?.reason === "string" ? request.data.reason.trim().slice(0, 500) : "";

    const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
    const itemDoc = await itemRef.get();
    if (!itemDoc.exists) throw new HttpsError("not-found", "Rental listing not found.");
    const item = itemDoc.data()!;

    const isOwner = item.ownerId === callerUid;
    let actorRole = "RENTER";
    let actorEmail = String(request.auth?.token?.email || callerUid);

    if (!isOwner) {
      const callerAdmin = await verifyCallerAdmin(callerUid, "MODERATE_ITEMS", request.auth?.token);
      actorRole = callerAdmin.role;
      actorEmail = callerAdmin.email;
      if (rawReason.length < 5) {
        throw new HttpsError("invalid-argument", "An archive reason of at least 5 characters is required.");
      }
    } else if (item.moderationStatus === "SUSPENDED") {
      throw new HttpsError("failed-precondition", "Suspended listings can only be managed by administration.");
    }

    const reason = rawReason || "Archived by listing owner.";
    const prevStatus = String(item.moderationStatus || (item.approvedByAdmin ? "APPROVED" : "PENDING_REVIEW"));
    const now = Date.now();

    await itemRef.update({
      approvedByAdmin: false,
      isAvailable: false,
      available: false,
      moderationStatus: "ARCHIVED",
      inventoryStatus: "ARCHIVED",
      moderationReason: reason,
      archivedBy: callerUid,
      archivedReason: reason,
      archivedAt: now,
      updatedAt: now,
    });

    await recordAuditLog(
      callerUid,
      actorEmail,
      actorRole,
      "ARCHIVE_ITEM",
      itemId,
      "ITEM",
      `Archived listing "${item.title || itemId}" (historical bookings & financial records preserved). Reason: ${reason}`,
      { itemId, ownerId: item.ownerId, previousStatus: prevStatus, newStatus: "ARCHIVED", reason }
    );

    if (!isOwner && item.ownerId) {
      const notifDoc = db.collection("notifications").doc();
      await notifDoc.set({
        id: notifDoc.id,
        recipientUid: item.ownerId,
        recipientEmail: String(item.ownerEmail || "").toLowerCase(),
        subject: "Listing Archived",
        body: `Your listing "${item.title || itemId}" has been archived and removed from public discovery. Historical booking and payment records remain preserved. Reason: ${reason}`,
        eventType: "LISTING_REJECTED",
        relatedEntityType: "LISTING",
        relatedEntityId: itemId,
        actionType: "OPEN_LISTING",
        targetRole: "RENTER",
        timestamp: now,
        isRead: false,
      });
    }

    return {
      success: true,
      itemId,
      moderationStatus: "ARCHIVED",
      inventoryStatus: "ARCHIVED",
      archivedAt: now,
    };
  }
);

export const deleteRentalItem = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" },
  async (request) => {
    const callerUid = requireAuthUid(request);
    const itemId = requireNonEmptyString(request.data?.itemId, "itemId");
    const reason = typeof request.data?.reason === "string" ? request.data.reason.trim().slice(0, 500) : "";

    const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
    const itemDoc = await itemRef.get();
    if (!itemDoc.exists) {
      throw new HttpsError("not-found", "Rental item not found.");
    }
    const item = itemDoc.data()!;
    const isOwner = item.ownerId === callerUid;
    let actorRole = "RENTER";
    let actorEmail = String(request.auth?.token?.email || callerUid);

    if (!isOwner) {
      const callerAdmin = await verifyCallerAdmin(callerUid, "MODERATE_ITEMS", request.auth?.token);
      actorRole = callerAdmin.role;
      actorEmail = callerAdmin.email;
    }

    const eligibility = await evaluateListingDeletionEligibility(itemId);
    if (!eligibility.canPermanentlyDelete) {
      throw new HttpsError("failed-precondition", eligibility.summaryReason, {
        code: "LISTING_DELETION_BLOCKED",
        itemId,
        activeBookingsCount: eligibility.activeBookingsCount,
        pendingRequestsCount: eligibility.pendingRequestsCount,
        completedBookingsCount: eligibility.completedBookingsCount,
        openDisputesCount: eligibility.openDisputesCount,
        outstandingPaymentsCount: eligibility.outstandingPaymentsCount,
        outstandingDepositsCount: eligibility.outstandingDepositsCount,
        outstandingSettlementsCount: eligibility.outstandingSettlementsCount,
        legalRetentionRecordsCount: eligibility.legalRetentionRecordsCount,
        totalBookingsCount: eligibility.totalBookingsCount,
        recommendedAction: eligibility.recommendedAction,
      });
    }

    await itemRef.delete();
    await recordAuditLog(
      callerUid,
      actorEmail,
      actorRole,
      "DELETE_ITEM",
      itemId,
      "ITEM",
      `Permanently deleted rental listing "${item.title || itemId}"${reason ? `. Reason: ${reason}` : ""}`,
      {
        itemId,
        ownerId: item.ownerId,
        previousStatus: String(item.moderationStatus || ""),
        reason: reason || "Permanent deletion verified with zero protected records",
      }
    );

    return { success: true, itemId, deleted: true };
  }
);

// 17. APPROVE LISTING (ADMIN ONLY; BLOCKS OWNER SELF-APPROVAL)
export const approveListing = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const callerAdmin = await verifyCallerAdmin(callerUid, "MODERATE_ITEMS", request.auth?.token);
  const itemId = requireNonEmptyString(request.data?.itemId, "itemId");

  const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
  const itemDoc = await itemRef.get();
  if (!itemDoc.exists) throw new HttpsError("not-found", "Listing not found.");
  const item = itemDoc.data()!;

  if (item.ownerId === callerUid) {
    throw new HttpsError("failed-precondition", "Owners cannot approve their own listings.");
  }

  const ownerDoc = await db.collection(USERS_COLLECTION).doc(item.ownerId).get();
  if (!ownerDoc.exists) throw new HttpsError("failed-precondition", "Listing owner profile does not exist.");
  const owner = ownerDoc.data()!;
  if (owner.status === "SUSPENDED" || owner.isBanned === true || owner.status === "DELETED") {
    throw new HttpsError("failed-precondition", "Cannot approve listing owned by a suspended or deleted account.");
  }
  if (owner.kycVerified !== true || owner.kycStatus !== "VERIFIED") {
    throw new HttpsError("failed-precondition", "Owner must be KYC VERIFIED before listing approval.");
  }

  const committed = await computeCommittedUnitsFromBookings(itemId);
  const stock = computeStockBreakdown({
    totalStock: item.totalStock,
    reservedStock: committed.reservedStock,
    activeRentalStock: committed.activeRentalStock,
    underMaintenanceStock: item.underMaintenanceStock,
    damagedUnavailableStock: item.damagedUnavailableStock,
  });
  const now = Date.now();
  const invStatus = item.inventoryStatus || "ACTIVE";

  await itemRef.update({
    approvedByAdmin: true,
    moderationStatus: "APPROVED",
    moderationReason: "",
    moderatedBy: callerAdmin.uid,
    moderatedAt: now,
    inventoryStatus: invStatus,
    reservedStock: stock.reservedStock,
    activeRentalStock: stock.activeRentalStock,
    availableStock: stock.availableStock,
    isAvailable: stock.availableStock > 0 && invStatus === "ACTIVE",
    updatedAt: now,
  });

  await recordAuditLog(
    callerAdmin.uid,
    callerAdmin.email,
    callerAdmin.role,
    "APPROVE_ITEM",
    itemId,
    "ITEM",
    `Approved listing "${item.title || itemId}" for public marketplace discovery.`,
    { itemId, ownerId: item.ownerId, availableStock: stock.availableStock }
  );

  const notifDoc = db.collection("notifications").doc();
  await notifDoc.set({
    id: notifDoc.id,
    recipientUid: item.ownerId,
    recipientEmail: (item.ownerEmail || owner.email || "").toString().toLowerCase(),
    subject: "Listing Approved for Public Marketplace",
    body: `Your listing "${item.title}" has been approved and is now discoverable by borrowers.`,
    eventType: "LISTING_APPROVED",
    relatedEntityType: "LISTING",
    relatedEntityId: itemId,
    actionType: "OPEN_LISTING",
    targetRole: "RENTER",
    timestamp: now,
    isRead: false,
  });

  return { success: true, itemId, moderationStatus: "APPROVED", approvedByAdmin: true };
});

// 18. REJECT LISTING OR REQUEST CHANGES (ADMIN ONLY)
export const rejectListing = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const callerAdmin = await verifyCallerAdmin(callerUid, "MODERATE_ITEMS", request.auth?.token);
  const data = request.data || {};
  const itemId = requireNonEmptyString(data.itemId, "itemId");
  const reason = requireNonEmptyString(data.reason, "reason").slice(0, 500);
  const nextStatus = data.requestChanges === true ? "CHANGES_REQUESTED" : "REJECTED";

  const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
  const itemDoc = await itemRef.get();
  if (!itemDoc.exists) throw new HttpsError("not-found", "Listing not found.");
  const item = itemDoc.data()!;
  const now = Date.now();

  await itemRef.update({
    approvedByAdmin: false,
    moderationStatus: nextStatus,
    moderationReason: reason,
    moderatedBy: callerAdmin.uid,
    moderatedAt: now,
    isAvailable: false,
    updatedAt: now,
  });

  await recordAuditLog(
    callerAdmin.uid,
    callerAdmin.email,
    callerAdmin.role,
    nextStatus === "CHANGES_REQUESTED" ? "REQUEST_ITEM_CHANGES" : "REJECT_ITEM",
    itemId,
    "ITEM",
    `Marked listing "${item.title || itemId}" as ${nextStatus}. Reason: ${reason}`,
    { itemId, ownerId: item.ownerId, reason }
  );

  const notifDoc = db.collection("notifications").doc();
  await notifDoc.set({
    id: notifDoc.id,
    recipientUid: item.ownerId,
    recipientEmail: (item.ownerEmail || "").toString().toLowerCase(),
    subject: nextStatus === "CHANGES_REQUESTED" ? "Listing Changes Requested" : "Listing Declined",
    body: `Listing "${item.title}" requires attention (${nextStatus}). Reason: ${reason}`,
    eventType: "LISTING_REJECTED",
    relatedEntityType: "LISTING",
    relatedEntityId: itemId,
    actionType: "OPEN_LISTING_REJECTION",
    targetRole: "RENTER",
    timestamp: now,
    isRead: false,
  });

  return { success: true, itemId, moderationStatus: nextStatus, approvedByAdmin: false };
});

// (19. suspendListing is implemented above alongside reactivateListing, archiveListing, and deleteRentalItem)

// 20. CALCULATE AVAILABLE STOCK (SERVER AUTHORITY)
export const calculateAvailableStock = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const itemId = requireNonEmptyString(request.data?.itemId, "itemId");
  const itemDoc = await db.collection(ITEMS_COLLECTION).doc(itemId).get();
  if (!itemDoc.exists) throw new HttpsError("not-found", "Listing not found.");
  const item = itemDoc.data()!;

  const committed = await computeCommittedUnitsFromBookings(itemId);
  const stock = computeStockBreakdown({
    totalStock: item.totalStock,
    reservedStock: committed.reservedStock,
    activeRentalStock: committed.activeRentalStock,
    underMaintenanceStock: item.underMaintenanceStock,
    damagedUnavailableStock: item.damagedUnavailableStock,
  });

  return {
    success: true,
    itemId,
    ...stock,
    maxCommittedUnits: committed.maxCommittedUnits,
    usableStock: Math.max(0, stock.totalStock - stock.underMaintenanceStock - stock.damagedUnavailableStock),
  };
});

// 21. GET RENTAL ITEM DETAILS (VISIBILITY & SERVER STOCK ENFORCED)
export const getRentalItemDetails = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const itemId = requireNonEmptyString(request.data?.itemId, "itemId");
  const itemDoc = await db.collection(ITEMS_COLLECTION).doc(itemId).get();
  if (!itemDoc.exists) throw new HttpsError("not-found", "Listing not found.");
  const item = itemDoc.data()!;

  const isPublic = item.approvedByAdmin === true &&
    (item.moderationStatus || "APPROVED") === "APPROVED" &&
    item.isAvailable === true &&
    (item.inventoryStatus || "ACTIVE") === "ACTIVE";

  if (!isPublic) {
    const callerUid = request.auth?.uid;
    const isAdmin = callerUid ? await isCallerActiveAdmin(request) : false;
    if (!callerUid || (item.ownerId !== callerUid && !isAdmin)) {
      throw new HttpsError("permission-denied", "This listing is not publicly available.");
    }
  }

  const committed = await computeCommittedUnitsFromBookings(itemId);
  const stock = computeStockBreakdown({
    totalStock: item.totalStock,
    reservedStock: committed.reservedStock,
    activeRentalStock: committed.activeRentalStock,
    underMaintenanceStock: item.underMaintenanceStock,
    damagedUnavailableStock: item.damagedUnavailableStock,
  });

  return {
    success: true,
    item: {
      ...item,
      ...stock,
    },
    stock,
  };
});

// 22. UPDATE INVENTORY ALIAS (DELEGATES TO INVENTORY ENGINE + AUDIT LOG)
export const updateInventory = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  await verifyUserAccountActive(callerUid);
  const data = request.data || {};
  const itemId = requireNonEmptyString(data.itemId, "itemId");
  const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
  const itemDoc = await itemRef.get();
  if (!itemDoc.exists) throw new HttpsError("not-found", "Listing not found.");
  const item = itemDoc.data()!;

  const isAdmin = await isCallerActiveAdmin(request);
  if (item.ownerId !== callerUid && !isAdmin) {
    throw new HttpsError("permission-denied", "Only the listing owner or an active admin can update inventory.");
  }

  const committed = await computeCommittedUnitsFromBookings(itemId);
  const stock = computeStockBreakdown({
    totalStock: data.totalStock !== undefined ? data.totalStock : item.totalStock,
    reservedStock: committed.reservedStock,
    activeRentalStock: committed.activeRentalStock,
    underMaintenanceStock: data.underMaintenanceStock !== undefined ? data.underMaintenanceStock : item.underMaintenanceStock,
    damagedUnavailableStock: data.damagedUnavailableStock !== undefined ? data.damagedUnavailableStock : item.damagedUnavailableStock,
  });

  const usable = Math.max(0, stock.totalStock - stock.underMaintenanceStock - stock.damagedUnavailableStock);
  if (usable < committed.maxCommittedUnits) {
    throw new HttpsError(
      "failed-precondition",
      `Cannot reduce usable stock to ${usable}; ${committed.maxCommittedUnits} unit(s) are committed.`
    );
  }

  const invStatus = typeof data.inventoryStatus === "string"
    ? data.inventoryStatus.trim().toUpperCase()
    : (item.inventoryStatus || "ACTIVE");
  if (!["ACTIVE", "INACTIVE", "ARCHIVED"].includes(invStatus)) {
    throw new HttpsError("invalid-argument", "Invalid inventoryStatus.");
  }

  const updates: Record<string, any> = {
    totalStock: stock.totalStock,
    reservedStock: stock.reservedStock,
    activeRentalStock: stock.activeRentalStock,
    underMaintenanceStock: stock.underMaintenanceStock,
    damagedUnavailableStock: stock.damagedUnavailableStock,
    availableStock: stock.availableStock,
    inventoryStatus: invStatus,
    isAvailable: item.approvedByAdmin === true && (item.moderationStatus || "APPROVED") === "APPROVED" && stock.availableStock > 0 && invStatus === "ACTIVE",
    updatedAt: Date.now(),
  };

  await itemRef.update(updates);
  await logInventoryAdjustment({
    itemId,
    ownerId: item.ownerId,
    actorUid: callerUid,
    action: "INVENTORY_ADJUSTMENT",
    previousStock: {
      totalStock: item.totalStock || 1,
      underMaintenanceStock: item.underMaintenanceStock || 0,
      damagedUnavailableStock: item.damagedUnavailableStock || 0,
      availableStock: item.availableStock ?? (item.totalStock || 1),
    },
    newStock: stock,
    reason: typeof data.reason === "string" && data.reason.trim() ? data.reason.trim() : "Manual stock adjustment",
  });

  return { success: true, itemId, stock };
});

// =========================================================================
// RENTAL ENGINE: DURATION & PRICING HELPERS
// =========================================================================

function hashOtp(otp: string, salt: string): string {
  return crypto.createHash("sha256").update(otp.trim() + ":" + salt).digest("hex");
}

function otpHashesEqual(enteredHashHex: string, storedHashHex: string): boolean {
  const a = Buffer.from(enteredHashHex, "hex");
  const b = Buffer.from(storedHashHex, "hex");
  if (a.length === 0 || a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

function generateRandomOtp(): string {
  return crypto.randomInt(100000, 1000000).toString();
}

function generateSecureToken(): string {
  return crypto.randomBytes(24).toString("hex");
}

export function haversineDistanceKm(lat1: number, lon1: number, lat2: number, lon2: number): number {
  const r = 6371.0;
  const dLat = ((lat2 - lat1) * Math.PI) / 180.0;
  const dLon = ((lon2 - lon1) * Math.PI) / 180.0;
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos((lat1 * Math.PI) / 180.0) *
      Math.cos((lat2 * Math.PI) / 180.0) *
      Math.sin(dLon / 2) *
      Math.sin(dLon / 2);
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  return r * c;
}

export function evaluateDeliveryServiceability(
  item: any,
  customerPin?: string,
  customerLat?: number,
  customerLon?: number,
  customerDistrict?: string,
  customerState?: string
): ServiceabilityResult {
  const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
  const maintenanceStock = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
  const damagedStock = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
  const usableStock = Math.max(0, totalStock - maintenanceStock - damagedStock);

  if (!item.isAvailable || item.inventoryStatus === "INACTIVE" || usableStock <= 0) {
    return {
      status: "unavailable",
      reason: "Item is out of stock or marked inactive for rentals.",
      straightLineDistanceKm: null,
      isDistanceEstimated: true,
      availableQuantity: 0,
      isDeliverable: false,
      isPickupAvailable: false,
    };
  }

  const hasItemCoords = typeof item.latitude === "number" && typeof item.longitude === "number" && item.latitude !== 0 && item.longitude !== 0;
  const hasCustCoords = typeof customerLat === "number" && typeof customerLon === "number" && customerLat !== 0 && customerLon !== 0;
  const straightLineDistance = hasItemCoords && hasCustCoords
    ? haversineDistanceKm(customerLat, customerLon, item.latitude, item.longitude)
    : null;

  const cleanPin = (customerPin || "").trim();
  const isPinValid = /^[1-9][0-9]{5}$/.test(cleanPin);

  const allowCustomerPickup = item.allowCustomerPickup !== false;
  const allowVendorDelivery = item.allowVendorDelivery !== false;
  const allowCourierDelivery = item.allowCourierDelivery !== false;
  const maxVendorDist = typeof item.maxVendorDeliveryDistanceKm === "number" ? item.maxVendorDeliveryDistanceKm : 25.0;

  let isDeliverable = false;
  let deliveryReason = "";
  let deliveryFeePaise = (item.vendorDeliveryFeeInr || 99) * 100;

  // A. Vendor Direct Delivery Evaluation
  if (allowVendorDelivery) {
    if (straightLineDistance !== null && straightLineDistance <= maxVendorDist) {
      isDeliverable = true;
      deliveryReason = `Vendor direct delivery within ${maxVendorDist} km (${straightLineDistance.toFixed(1)} km straight-line distance).`;
    } else if (isPinValid && Array.isArray(item.serviceablePinCodes) && item.serviceablePinCodes.includes(cleanPin)) {
      isDeliverable = true;
      deliveryReason = `Vendor covers destination PIN ${cleanPin}.`;
    } else if (
      item.allowDistrictWideDelivery &&
      customerDistrict &&
      Array.isArray(item.serviceableDistricts) &&
      item.serviceableDistricts.some((d: string) => d.toLowerCase() === customerDistrict.trim().toLowerCase())
    ) {
      isDeliverable = true;
      deliveryReason = `District-wide vendor delivery available in ${customerDistrict}.`;
    } else if (
      item.allowStateWideDelivery &&
      customerState &&
      Array.isArray(item.serviceableStates) &&
      item.serviceableStates.some((s: string) => s.toLowerCase() === customerState.trim().toLowerCase())
    ) {
      isDeliverable = true;
      deliveryReason = `State-wide delivery available across ${customerState}.`;
    }
  }

  // B. Courier Shipping Evaluation
  if (!isDeliverable && allowCourierDelivery && item.maxSupportedScope) {
    const scopeMaxKm: Record<string, number> = {
      HYPER_LOCAL: 5.0,
      CITY_WIDE: 40.0,
      STATE_LEVEL: 500.0,
      NATIONAL: 3500.0,
    };
    const maxScopeKm = scopeMaxKm[item.maxSupportedScope] || 40.0;
    if (straightLineDistance !== null && straightLineDistance <= maxScopeKm) {
      isDeliverable = true;
      deliveryReason = `Courier delivery supported via ${item.maxSupportedScope} (${straightLineDistance.toFixed(1)} km straight-line).`;
      deliveryFeePaise = (item.geoScope?.logisticsFeeInr || 149) * 100;
    }
  }

  if (isDeliverable) {
    return {
      status: "deliverable",
      reason: deliveryReason,
      straightLineDistanceKm: straightLineDistance,
      isDistanceEstimated: true,
      availableQuantity: usableStock,
      isDeliverable: true,
      isPickupAvailable: allowCustomerPickup,
      estimatedDeliveryHours: item.estimatedDeliveryHours || 24,
      deliveryFeePaise,
    };
  }

  // C. Fallback to customer pickup
  if (allowCustomerPickup) {
    const distNote = straightLineDistance !== null ? ` (${straightLineDistance.toFixed(1)} km straight-line away)` : "";
    return {
      status: "pickup_only",
      reason: `Delivery is not serviceable to your location, but customer store pickup is supported${distNote}.`,
      straightLineDistanceKm: straightLineDistance,
      isDistanceEstimated: true,
      availableQuantity: usableStock,
      isDeliverable: false,
      isPickupAvailable: true,
    };
  }

  // D. Incomplete or unverified coordinates (never assume available delivery!)
  if (!hasItemCoords || !hasCustCoords) {
    return {
      status: "unknown",
      reason: "Pickup or destination coordinates unverified. Missing coverage data cannot be assumed deliverable.",
      straightLineDistanceKm: null,
      isDistanceEstimated: true,
      availableQuantity: usableStock,
      isDeliverable: false,
      isPickupAvailable: false,
    };
  }

  return {
    status: "unavailable",
    reason: "Neither delivery nor pickup is serviceable for the requested destination.",
    straightLineDistanceKm: straightLineDistance,
    isDistanceEstimated: true,
    availableQuantity: usableStock,
    isDeliverable: false,
    isPickupAvailable: false,
  };
}

export function calculateBookingPriceInternal(
  itemData: any,
  durationMode: RentalDurationMode,
  requestedStartAt?: number,
  requestedEndAt?: number,
  numberOfPeriods?: number,
  deliveryFeePaise: number = 0,
  quantity: number = 1
): BookingPricingSnapshot {
  const safeQuantity = typeof quantity === "number" && Number.isInteger(quantity) && quantity >= 1 && quantity <= 50
    ? quantity
    : 1;
  const dailyRatePaise = itemData.dailyRatePaise || (itemData.dailyRateInr ? itemData.dailyRateInr * 100 : 100000);
  const unitDepositPaise = itemData.securityDepositPaise || (itemData.securityDepositInr ? itemData.securityDepositInr * 100 : 500000);
  const settings = itemData.rentalSettings || {};
  const minHours = settings.minimumDurationHours || 24;
  const maxHours = settings.maximumDurationHours || 720;
  const minPeriods = settings.minimumPeriods || 1;
  const maxPeriods = settings.maximumPeriods || 30;

  let agreedDurationMs = 0;
  let unitRentalChargePaise = 0;
  let unitDiscountsPaise = 0;

  // Advance booking window validation
  if (requestedStartAt) {
    const now = Date.now();
    const minAdvanceHours = typeof settings.minimumAdvanceBookingHours === "number" ? settings.minimumAdvanceBookingHours : 0;
    const maxAdvanceDays = typeof settings.maximumAdvanceBookingDays === "number" ? settings.maximumAdvanceBookingDays : 90;

    // Buffer 5 minutes for clock skew
    if (minAdvanceHours > 0 && requestedStartAt < now + (minAdvanceHours * 3600 * 1000) - (5 * 60 * 1000)) {
      throw new HttpsError(
        "invalid-argument",
        `Booking must be made at least ${minAdvanceHours} hour(s) in advance.`
      );
    }

    if (maxAdvanceDays > 0 && requestedStartAt > now + (maxAdvanceDays * 24 * 3600 * 1000) + (5 * 60 * 1000)) {
      throw new HttpsError(
        "invalid-argument",
        `Booking cannot be made more than ${maxAdvanceDays} day(s) in advance.`
      );
    }
  }

  if (durationMode === "fixed_date_time") {
    if (!requestedStartAt || !requestedEndAt || requestedEndAt <= requestedStartAt) {
      throw new HttpsError("invalid-argument", "Invalid requested start and end timestamps.");
    }
    agreedDurationMs = requestedEndAt - requestedStartAt;
    const durationHours = agreedDurationMs / (3600 * 1000);

    if (durationHours < minHours || durationHours > maxHours) {
      throw new HttpsError(
        "invalid-argument",
        `Requested duration of ${durationHours.toFixed(1)} hours is outside allowed limits (${minHours}h - ${maxHours}h).`
      );
    }

    // Exact billing: daily rate divided by 24 for exact hours without silent day roundups
    const hourlyRatePaise = Math.round(dailyRatePaise / 24);
    if (durationHours <= 24) {
      unitRentalChargePaise = dailyRatePaise;
    } else {
      const fullDays = Math.floor(durationHours / 24);
      const remainingHours = Math.ceil(durationHours % 24);
      unitRentalChargePaise = fullDays * dailyRatePaise + remainingHours * hourlyRatePaise;
    }
  } else if (durationMode === "twenty_four_hour_periods") {
    if (!numberOfPeriods || numberOfPeriods < minPeriods || numberOfPeriods > maxPeriods) {
      throw new HttpsError(
        "invalid-argument",
        `Number of 24-hour periods (${numberOfPeriods}) must be between ${minPeriods} and ${maxPeriods}.`
      );
    }
    agreedDurationMs = numberOfPeriods * 24 * 60 * 60 * 1000;
    unitRentalChargePaise = numberOfPeriods * dailyRatePaise;

    // Period volume discounts
    if (numberOfPeriods >= 30) {
      unitDiscountsPaise = Math.round(unitRentalChargePaise * 0.20); // 20% discount for monthly
    } else if (numberOfPeriods >= 7) {
      unitDiscountsPaise = Math.round(unitRentalChargePaise * 0.10); // 10% discount for weekly
    }
  } else {
    throw new HttpsError("invalid-argument", `Unsupported duration mode: ${durationMode}`);
  }

  const rentalChargePaise = unitRentalChargePaise * safeQuantity;
  const discountsPaise = unitDiscountsPaise * safeQuantity;
  const securityDepositPaise = unitDepositPaise * safeQuantity;
  const billableRental = Math.max(0, rentalChargePaise - discountsPaise);
  const taxesPaise = Math.round((billableRental + deliveryFeePaise) * 0.18);
  // Platform commission strictly excludes security deposit!
  const platformCommissionPaise = Math.round((billableRental + deliveryFeePaise) * 0.10);
  const grandTotalPaise = billableRental + securityDepositPaise + deliveryFeePaise + taxesPaise;

  return {
    durationMode,
    agreedDurationMs,
    numberOfPeriods: durationMode === "twenty_four_hour_periods" ? numberOfPeriods : undefined,
    rentalChargePaise,
    securityDepositPaise,
    deliveryFeePaise,
    taxesPaise,
    platformCommissionPaise,
    discountsPaise,
    grandTotalPaise,
    currency: "INR",
    calculatedAt: Date.now(),
  };
}

// 7. CALCULATE BOOKING PRICE
export const calculateBookingPrice = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const {
    itemId,
    durationMode,
    requestedStartAt,
    requestedEndAt,
    numberOfPeriods,
    deliveryFeePaise,
    quantity,
  } = request.data || {};
  const cleanItemId = requireNonEmptyString(itemId, "itemId");
  const normalizedMode = normalizeDurationMode(durationMode);
  const qty = typeof quantity === "number" ? Math.floor(quantity) : 1;
  if (!Number.isInteger(qty) || qty < 1 || qty > 50) {
    throw new HttpsError("invalid-argument", "Quantity must be between 1 and 50.");
  }

  const itemDoc = await db.collection(ITEMS_COLLECTION).doc(cleanItemId).get();
  if (!itemDoc.exists) {
    throw new HttpsError("not-found", "Rental item not found.");
  }
  const item = itemDoc.data()!;
  if (!item.isAvailable || item.approvedByAdmin === false || item.moderationStatus === "SUSPENDED" || item.moderationStatus === "REJECTED") {
    throw new HttpsError("failed-precondition", "Rental item is not currently available for booking.");
  }
  return calculateBookingPriceInternal(
    item,
    normalizedMode,
    requestedStartAt,
    requestedEndAt,
    numberOfPeriods,
    typeof deliveryFeePaise === "number" && deliveryFeePaise >= 0 ? Math.floor(deliveryFeePaise) : 0,
    qty
  );
});

// 7b. EVALUATE ITEM SERVICEABILITY
export const evaluateItemServiceability = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const { itemId, customerPin, customerLat, customerLon, customerDistrict, customerState } = request.data || {};
  const cleanItemId = requireNonEmptyString(itemId, "itemId");
  const itemDoc = await db.collection(ITEMS_COLLECTION).doc(cleanItemId).get();
  if (!itemDoc.exists) {
    throw new HttpsError("not-found", "Rental item not found.");
  }
  return evaluateDeliveryServiceability(
    itemDoc.data(),
    customerPin,
    customerLat,
    customerLon,
    customerDistrict,
    customerState
  );
});

// =========================================================================
// PHASE 7: AUTHORITATIVE BOOKING STATE MACHINE & INVENTORY RESERVATIONS
// =========================================================================

const BOOKING_EVENTS_COLLECTION = "bookingEvents";
const INVENTORY_RESERVATIONS_COLLECTION = "inventoryReservations";
const DEFAULT_PAYMENT_RESERVATION_TTL_MS = 15 * 60 * 1000;
const DEFAULT_APPROVAL_RESERVATION_TTL_MS = 24 * 60 * 60 * 1000;

const BOOKING_TRANSITIONS: Record<string, string[]> = {
  DRAFT: ["PENDING_PAYMENT", "PENDING_APPROVAL", "CANCELLED"],
  PENDING_PAYMENT: ["PENDING_APPROVAL", "PAYMENT_FAILED", "CANCELLED", "EXPIRED"],
  PAYMENT_FAILED: ["PENDING_PAYMENT", "CANCELLED", "EXPIRED"],
  PENDING_APPROVAL: ["APPROVED_AWAITING_PICKUP", "DECLINED", "CANCELLED", "EXPIRED"],
  APPROVED_AWAITING_PICKUP: ["READY_FOR_HANDOVER", "ACTIVE_IN_USE", "CANCELLED"],
  READY_FOR_HANDOVER: ["ACTIVE_IN_USE", "CANCELLED"],
  ACTIVE_IN_USE: ["RETURN_REQUESTED", "DISPUTED", "COMPLETED"],
  RETURN_REQUESTED: ["RETURN_SCHEDULED", "RETURN_IN_TRANSIT", "RETURN_RECEIVED", "DISPUTED"],
  RETURN_SCHEDULED: ["RETURN_IN_TRANSIT", "RETURN_RECEIVED", "DISPUTED"],
  RETURN_IN_TRANSIT: ["RETURN_RECEIVED", "DISPUTED"],
  RETURN_RECEIVED: ["RETURN_INSPECTION_PENDING", "RETURN_INSPECTED", "DISPUTED"],
  RETURN_INSPECTION_PENDING: ["RETURN_INSPECTED", "DISPUTED", "DEPOSIT_SETTLEMENT_PENDING", "COMPLETED"],
  RETURN_INSPECTED: ["DEPOSIT_SETTLEMENT_PENDING", "DISPUTED", "COMPLETED"],
  DISPUTED: ["DEPOSIT_SETTLEMENT_PENDING", "COMPLETED"],
  DEPOSIT_SETTLEMENT_PENDING: ["COMPLETED", "DISPUTED"],
  COMPLETED: [],
  COMPLETED_RETURNED: [],
  DECLINED: [],
  CANCELLED: [],
  EXPIRED: [],
};

function normalizeBookingStatusForStateMachine(rawStatus: unknown): string {
  const s = typeof rawStatus === "string" ? rawStatus.trim().toUpperCase() : "";
  if (s === "COMPLETED_RETURNED") return "COMPLETED";
  return s || "PENDING_APPROVAL";
}

function assertValidBookingTransition(fromStatusRaw: unknown, toStatusRaw: string): void {
  const fromStatus = normalizeBookingStatusForStateMachine(fromStatusRaw);
  const toStatus = normalizeBookingStatusForStateMachine(toStatusRaw);
  const allowed = BOOKING_TRANSITIONS[fromStatus] || [];
  if (!allowed.includes(toStatus)) {
    throw new HttpsError(
      "failed-precondition",
      `Invalid booking state transition from ${fromStatus} to ${toStatus}.`
    );
  }
}

function buildBookingEventRecord(params: {
  bookingId: string;
  itemId: string;
  takerId: string;
  ownerId: string;
  actorUid: string;
  actorRole: string;
  eventType: string;
  fromStatus: string | null;
  toStatus: string;
  summary: string;
  metadata?: Record<string, any>;
}) {
  const ref = db.collection(BOOKING_EVENTS_COLLECTION).doc();
  return {
    ref,
    data: {
      id: ref.id,
      bookingId: params.bookingId,
      itemId: params.itemId,
      takerId: params.takerId,
      ownerId: params.ownerId,
      actorUid: params.actorUid,
      actorRole: params.actorRole,
      eventType: params.eventType,
      fromStatus: params.fromStatus,
      toStatus: params.toStatus,
      summary: params.summary,
      metadata: params.metadata || {},
      createdAt: Date.now(),
    },
  };
}

// 7b. VALIDATE BOOKING (PRE-CHECKOUT SERVER AVAILABILITY, DATES, SERVICEABILITY & PRICING)
export const validateBooking = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const userData = await verifyUserAccountActive(callerUid);

  const data = request.data || {};
  const cleanItemId = requireNonEmptyString(data.itemId, "itemId");
  const normalizedMode = normalizeDurationMode(data.durationMode);
  const requestedQuantity = data.quantity === undefined ? 1 : Math.floor(Number(data.quantity));
  if (!Number.isInteger(requestedQuantity) || requestedQuantity < 1 || requestedQuantity > 50) {
    throw new HttpsError("invalid-argument", "Quantity must be an integer between 1 and 50.");
  }

  const itemDoc = await db.collection(ITEMS_COLLECTION).doc(cleanItemId).get();
  if (!itemDoc.exists) throw new HttpsError("not-found", "Rental item not found.");
  const item = itemDoc.data()!;

  if (item.ownerId === callerUid) {
    throw new HttpsError("failed-precondition", "Owners cannot book their own rental listing.");
  }
  if (
    !item.isAvailable ||
    item.approvedByAdmin === false ||
    item.moderationStatus === "SUSPENDED" ||
    item.moderationStatus === "ARCHIVED" ||
    item.moderationStatus === "REJECTED" ||
    item.inventoryStatus === "INACTIVE" ||
    item.inventoryStatus === "ARCHIVED"
  ) {
    throw new HttpsError("failed-precondition", "This listing is inactive or not approved for booking.");
  }
  await verifyUserAccountActive(item.ownerId);

  if (userData.kycStatus === "REJECTED" || userData.kycStatus === "RE_KYC_REQUIRED") {
    throw new HttpsError("failed-precondition", "Complete KYC re-verification before placing bookings.");
  }

  let serviceability: ServiceabilityResult | null = null;
  if (data.deliveryMethod === "VENDOR_DELIVERY") {
    serviceability = evaluateDeliveryServiceability(
      item,
      data.destinationPinCode,
      data.customerLat,
      data.customerLon,
      data.customerDistrict,
      data.customerState
    );
    if (!serviceability.isDeliverable) {
      throw new HttpsError("failed-precondition", `Destination not serviceable: ${serviceability.reason}`);
    }
  } else if (data.deliveryMethod === "CUSTOMER_PICKUP" && item.allowCustomerPickup === false) {
    throw new HttpsError("failed-precondition", "Customer pickup is not enabled for this listing.");
  }

  const deliveryFeePaise = (item.geoScope?.logisticsFeeInr || item.vendorDeliveryFeeInr || 0) * 100;
  const pricingSnapshot = calculateBookingPriceInternal(
    item,
    normalizedMode,
    data.requestedStartAt,
    data.requestedEndAt,
    data.numberOfPeriods,
    deliveryFeePaise,
    requestedQuantity
  );

  const now = Date.now();
  const startAt = data.requestedStartAt || now;
  const endAt = data.requestedEndAt || startAt + pricingSnapshot.agreedDurationMs;

  const usableStock = Math.max(
    0,
    (typeof item.totalStock === "number" ? item.totalStock : 1) -
      (typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0) -
      (typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0)
  );

  const overlappingMap = new Map<string, number>();
  const activeBookings = await db
    .collection(BOOKINGS_COLLECTION)
    .where("itemId", "==", cleanItemId)
    .where("status", "in", [
      "PENDING_PAYMENT",
      "PENDING_APPROVAL",
      "APPROVED_AWAITING_PICKUP",
      "READY_FOR_HANDOVER",
      "ACTIVE_IN_USE",
    ])
    .get();
  activeBookings.forEach((doc) => {
    const b = doc.data();
    const bStart = b.actualHandoverAt || b.requestedStartAt || b.createdAt || 0;
    const bEnd = b.rentalDueAt || b.requestedEndAt || bStart + (b.rentalDurationMs || 86400000);
    if (b.status === "PENDING_PAYMENT" && typeof b.reservationExpiresAt === "number" && b.reservationExpiresAt <= now) {
      return;
    }
    if (startAt < bEnd && endAt > bStart) {
      overlappingMap.set(doc.id, typeof b.quantity === "number" ? b.quantity : 1);
    }
  });

  const activeRes = await db
    .collection(INVENTORY_RESERVATIONS_COLLECTION)
    .where("itemId", "==", cleanItemId)
    .where("status", "in", ["RESERVED", "CONFIRMED", "ACTIVE"])
    .get();
  activeRes.forEach((doc) => {
    const r = doc.data();
    if (r.status === "RESERVED" && typeof r.expiresAt === "number" && r.expiresAt <= now) return;
    if (startAt < (r.endAt || 0) && endAt > (r.startAt || 0)) {
      const key = r.bookingId || doc.id;
      if (!overlappingMap.has(key)) {
        overlappingMap.set(key, typeof r.quantity === "number" ? r.quantity : 1);
      }
    }
  });

  const committedUnits = Array.from(overlappingMap.values()).reduce((sum, q) => sum + q, 0);
  const availableUnits = Math.max(0, usableStock - committedUnits);
  if (availableUnits < requestedQuantity) {
    throw new HttpsError(
      "failed-precondition",
      `Insufficient units available (${availableUnits}) for requested quantity (${requestedQuantity}).`
    );
  }

  return {
    success: true,
    valid: true,
    availableUnits,
    pricingSnapshot,
    serviceability,
  };
});

// 8. CREATE RENTAL BOOKING (ATOMIC TRANSACTION WITH RESERVATIONS, EXPIRY & TIMELINE)
export const createRentalBooking = onCall({ enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" }, async (request) => {
  const callerUid = requireAuthUid(request);
  const {
    itemId,
    durationMode,
    requestedStartAt,
    requestedEndAt,
    numberOfPeriods,
    selectedScope,
    deliveryPartner,
    deliveryMethod,
    returnMethod,
    paymentMethod,
    requirePaymentBeforeApproval,
    destinationPinCode,
    customerLat,
    customerLon,
    customerDistrict,
    customerState,
    quantity,
    idempotencyKey,
  } = request.data || {};

  const cleanItemId = requireNonEmptyString(itemId, "itemId");
  const normalizedMode = normalizeDurationMode(durationMode);
  const normalizedReturnMethod = returnMethod ? normalizeReturnMethod(returnMethod) : "vendor_pickup";

  const requestedQuantity = quantity === undefined ? 1 : Math.floor(Number(quantity));
  if (!Number.isInteger(requestedQuantity) || requestedQuantity < 1 || requestedQuantity > 50) {
    throw new HttpsError("invalid-argument", "Quantity must be an integer between 1 and 50.");
  }

  const userData = await verifyUserAccountActive(callerUid);
  if (userData.kycStatus === "REJECTED" || userData.kycStatus === "RE_KYC_REQUIRED") {
    throw new HttpsError("failed-precondition", "Complete KYC re-verification before placing bookings.");
  }

  if (typeof idempotencyKey === "string" && idempotencyKey.trim().length > 0) {
    const cleanKey = idempotencyKey.trim();
    const existingByKey = await db
      .collection(BOOKINGS_COLLECTION)
      .where("takerId", "==", callerUid)
      .where("idempotencyKey", "==", cleanKey)
      .limit(1)
      .get();
    if (!existingByKey.empty) {
      const existingBooking = existingByKey.docs[0].data();
      return { success: true, bookingId: existingBooking.id, booking: existingBooking, idempotentReplay: true };
    }
  }

  const itemRef = db.collection(ITEMS_COLLECTION).doc(cleanItemId);
  const bookingRef = db.collection(BOOKINGS_COLLECTION).doc();
  const reservationRef = db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(bookingRef.id);

  const bookingResult = await db.runTransaction(async (transaction) => {
    const itemDoc = await transaction.get(itemRef);
    if (!itemDoc.exists) {
      throw new HttpsError("not-found", "Rental item not found.");
    }
    const item = itemDoc.data()!;

    if (item.ownerId === callerUid) {
      throw new HttpsError("failed-precondition", "Owners cannot book their own rental listing.");
    }
    if (
      !item.isAvailable ||
      item.approvedByAdmin === false ||
      item.moderationStatus === "SUSPENDED" ||
      item.moderationStatus === "ARCHIVED" ||
      item.moderationStatus === "REJECTED" ||
      item.inventoryStatus === "INACTIVE" ||
      item.inventoryStatus === "ARCHIVED"
    ) {
      throw new HttpsError("failed-precondition", "This item is currently inactive, unapproved, or not available for rental.");
    }
    if (item.requireBorrowerKyc === true && userData.kycVerified !== true) {
      throw new HttpsError("failed-precondition", "This listing requires KYC verification before booking.");
    }

    const ownerRef = db.collection(USERS_COLLECTION).doc(item.ownerId);
    const ownerDoc = await transaction.get(ownerRef);
    if (!ownerDoc.exists) {
      throw new HttpsError("failed-precondition", "Owner account does not exist.");
    }
    const ownerData = ownerDoc.data()!;
    if (
      ownerData.status === "SUSPENDED" ||
      ownerData.status === "BANNED" ||
      ownerData.status === "DELETED" ||
      ownerData.isBanned === true
    ) {
      throw new HttpsError("failed-precondition", "Cannot book listing owned by a suspended or closed account.");
    }

    const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
    const maintenanceStock = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
    const damagedStock = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
    const usableStock = Math.max(0, totalStock - maintenanceStock - damagedStock);
    if (usableStock < requestedQuantity) {
      throw new HttpsError(
        "failed-precondition",
        `Insufficient total usable stock (${usableStock} units) for requested quantity (${requestedQuantity}).`
      );
    }

    if (deliveryMethod === "VENDOR_DELIVERY") {
      const svc = evaluateDeliveryServiceability(
        item,
        destinationPinCode,
        customerLat,
        customerLon,
        customerDistrict,
        customerState
      );
      if (!svc.isDeliverable) {
        throw new HttpsError("failed-precondition", `Destination not serviceable for delivery: ${svc.reason}`);
      }
    } else if (deliveryMethod === "CUSTOMER_PICKUP" && item.allowCustomerPickup === false) {
      throw new HttpsError("failed-precondition", "Customer pickup is not supported for this product by the owner.");
    }

    const deliveryFeePaise = (item.geoScope?.logisticsFeeInr || item.vendorDeliveryFeeInr || 0) * 100;
    const pricingSnapshot = calculateBookingPriceInternal(
      item,
      normalizedMode,
      requestedStartAt,
      requestedEndAt,
      numberOfPeriods,
      deliveryFeePaise,
      requestedQuantity
    );

    const now = Date.now();
    const startAt = requestedStartAt || now;
    const endAt = requestedEndAt || startAt + pricingSnapshot.agreedDurationMs;

    const activeBookingsQuery = db
      .collection(BOOKINGS_COLLECTION)
      .where("itemId", "==", cleanItemId)
      .where("status", "in", [
        "PENDING_PAYMENT",
        "PENDING_APPROVAL",
        "APPROVED_AWAITING_PICKUP",
        "READY_FOR_HANDOVER",
        "ACTIVE_IN_USE",
      ]);
    const activeReservationsQuery = db
      .collection(INVENTORY_RESERVATIONS_COLLECTION)
      .where("itemId", "==", cleanItemId)
      .where("status", "in", ["RESERVED", "CONFIRMED", "ACTIVE"]);

    const activeBookingsSnapshot = await transaction.get(activeBookingsQuery);
    const activeReservationsSnapshot = await transaction.get(activeReservationsQuery);

    const overlappingUnitsByBooking = new Map<string, number>();
    let totalActiveReserved = 0;

    activeBookingsSnapshot.forEach((doc) => {
      const b = doc.data();
      if (b.status === "PENDING_PAYMENT" && typeof b.reservationExpiresAt === "number" && b.reservationExpiresAt <= now) {
        return;
      }
      const qty = typeof b.quantity === "number" ? b.quantity : 1;
      if (b.status !== "ACTIVE_IN_USE") {
        totalActiveReserved += qty;
      }
      const bStart = b.actualHandoverAt || b.requestedStartAt || b.createdAt || 0;
      const bEnd = b.rentalDueAt || b.requestedEndAt || bStart + (b.rentalDurationMs || 86400000);
      if (startAt < bEnd && endAt > bStart) {
        overlappingUnitsByBooking.set(doc.id, qty);
      }
    });

    activeReservationsSnapshot.forEach((doc) => {
      const r = doc.data();
      if (r.status === "RESERVED" && typeof r.expiresAt === "number" && r.expiresAt <= now) {
        return;
      }
      const qty = typeof r.quantity === "number" ? r.quantity : 1;
      const key = r.bookingId || doc.id;
      if (startAt < (r.endAt || 0) && endAt > (r.startAt || 0) && !overlappingUnitsByBooking.has(key)) {
        overlappingUnitsByBooking.set(key, qty);
      }
    });

    const bookedUnits = Array.from(overlappingUnitsByBooking.values()).reduce((acc, q) => acc + q, 0);
    const remainingAvailable = usableStock - bookedUnits;
    if (remainingAvailable < requestedQuantity) {
      throw new HttpsError(
        "failed-precondition",
        `Insufficient units available for the selected rental dates. Only ${Math.max(0, remainingAvailable)} unit(s) available, but ${requestedQuantity} requested.`
      );
    }

    const resolvedPaymentMethod =
      typeof paymentMethod === "string" && paymentMethod.trim().toUpperCase() === "CASH_ON_DELIVERY"
        ? "CASH_ON_DELIVERY"
        : "ONLINE_ESCROW";
    const baseInitialStatus =
      resolvedPaymentMethod === "ONLINE_ESCROW" && requirePaymentBeforeApproval === true
        ? "PENDING_PAYMENT"
        : "PENDING_APPROVAL";

    // Atomic reads of Super Admin global automation config & Owner Auto-Accept settings inside the SAME transaction
    const [autoConfigSnap, ownerAutoSnap] = await Promise.all([
      transaction.get(db.collection(PLATFORM_SETTINGS_COLLECTION).doc(AUTOMATION_CONFIG_DOC)),
      transaction.get(db.collection(OWNER_AUTOMATION_COLLECTION).doc(item.ownerId)),
    ]);
    const rawAutoCfg = autoConfigSnap.exists ? autoConfigSnap.data()! : {};
    const platformAutoCfg: GlobalAutomationConfig = {
      ...DEFAULT_AUTOMATION_CONFIG,
      productAutoApprovalEnabled: rawAutoCfg.productAutoApprovalEnabled === true,
      bookingAutoAcceptPlatformEnabled: rawAutoCfg.bookingAutoAcceptPlatformEnabled !== false,
      explicitContentDetectionEnabled: rawAutoCfg.explicitContentDetectionEnabled !== false,
      automaticRejectionEnabled: rawAutoCfg.automaticRejectionEnabled !== false,
      manualReviewQueueEnabled: rawAutoCfg.manualReviewQueueEnabled !== false,
      notifyOnAutoDecision: rawAutoCfg.notifyOnAutoDecision !== false,
    };
    const rawOwnerAuto = ownerAutoSnap.exists ? ownerAutoSnap.data()! : {};
    const ownerAutoSettings: OwnerAutoAcceptSettings = {
      ownerUid: item.ownerId,
      ...DEFAULT_OWNER_AUTO_ACCEPT_SETTINGS,
      autoAcceptEnabled: rawOwnerAuto.autoAcceptEnabled === true,
      eligibleCategories: Array.isArray(rawOwnerAuto.eligibleCategories) ? rawOwnerAuto.eligibleCategories : [],
      eligibleItemIds: Array.isArray(rawOwnerAuto.eligibleItemIds) ? rawOwnerAuto.eligibleItemIds : [],
      minRentalHours: typeof rawOwnerAuto.minRentalHours === "number" ? rawOwnerAuto.minRentalHours : 24,
      maxRentalHours: typeof rawOwnerAuto.maxRentalHours === "number" ? rawOwnerAuto.maxRentalHours : 720,
      minNoticeHours: typeof rawOwnerAuto.minNoticeHours === "number" ? rawOwnerAuto.minNoticeHours : 0,
      minRemainingStockBuffer: typeof rawOwnerAuto.minRemainingStockBuffer === "number" ? rawOwnerAuto.minRemainingStockBuffer : 0,
      allowedDeliveryMethods:
        Array.isArray(rawOwnerAuto.allowedDeliveryMethods) && rawOwnerAuto.allowedDeliveryMethods.length > 0
          ? rawOwnerAuto.allowedDeliveryMethods
          : [...DEFAULT_OWNER_AUTO_ACCEPT_SETTINGS.allowedDeliveryMethods],
    };

    const resolvedDeliveryMethod = deliveryMethod || "VENDOR_DELIVERY";
    const autoEval = evaluateBookingAutoAcceptConditions({
      platformConfig: platformAutoCfg,
      ownerSettings: ownerAutoSettings,
      item,
      ownerData,
      borrowerData: userData,
      booking: {
        takerId: callerUid,
        ownerId: item.ownerId,
        itemId: cleanItemId,
        quantity: requestedQuantity,
        requestedStartAt: startAt,
        requestedEndAt: endAt,
        deliveryMethod: resolvedDeliveryMethod,
        paymentMethod: resolvedPaymentMethod,
        // Payment is satisfied immediately ONLY when not waiting on online payment capture
        paymentSatisfied: baseInitialStatus === "PENDING_APPROVAL",
        serviceabilityValid: true,
        pricingValid: pricingSnapshot.grandTotalPaise > 0,
      },
      usableStock,
      overlappingReservedQty: bookedUnits,
      now,
    });

    const isAutoAccepted = baseInitialStatus === "PENDING_APPROVAL" && autoEval.eligible;
    const initialStatus = isAutoAccepted ? "APPROVED_AWAITING_PICKUP" : baseInitialStatus;
    const reservationExpiresAt =
      initialStatus === "PENDING_PAYMENT"
        ? now + DEFAULT_PAYMENT_RESERVATION_TTL_MS
        : now + DEFAULT_APPROVAL_RESERVATION_TTL_MS;

    const takerName = userData.fullName || request.auth!.token.email || "Customer";
    const takerEmail = request.auth!.token.email || userData.phoneOrEmail || "";

    const resolvedPeriods = Math.max(
      1,
      typeof numberOfPeriods === "number" && Number.isFinite(numberOfPeriods)
        ? Math.floor(numberOfPeriods)
        : Math.ceil((pricingSnapshot.agreedDurationMs || 86_400_000) / 86_400_000)
    );
    const rentalSubtotalInr = Math.round((pricingSnapshot.rentalChargePaise || 0) / 100);
    const refundableDepositInr = Math.round((pricingSnapshot.securityDepositPaise || 0) / 100);
    const logisticsFeeInr = Math.round((pricingSnapshot.deliveryFeePaise || 0) / 100);

    const bookingData: Record<string, any> = {
      id: bookingRef.id,
      itemId: cleanItemId,
      itemTitle: item.title,
      quantity: requestedQuantity,
      takerId: callerUid,
      takerName,
      takerEmail: takerEmail.toLowerCase(),
      ownerId: item.ownerId,
      ownerEmail: (item.ownerEmail || ownerData.email || "").toLowerCase(),
      durationMode: normalizedMode,
      durationDays: resolvedPeriods,
      requestedStartAt: startAt,
      requestedEndAt: endAt,
      requestedStartTimestamp: startAt,
      requestedEndTimestamp: endAt,
      agreedDurationMs: pricingSnapshot.agreedDurationMs,
      numberOfPeriods: resolvedPeriods,
      rentalSubtotalInr,
      refundableDepositInr,
      logisticsFeeInr,
      pricingSnapshot,
      selectedScope: selectedScope || "CITY_WIDE",
      deliveryPartner: deliveryPartner || null,
      deliveryMethod: resolvedDeliveryMethod,
      returnMethod: normalizedReturnMethod,
      paymentMethod: resolvedPaymentMethod,
      destinationPinCode: destinationPinCode || null,
      status: initialStatus,
      approvalMode: isAutoAccepted ? "AUTO" : "MANUAL",
      autoAcceptEvaluated: autoEval.ownerHadAutoAcceptEnabled,
      autoAccepted: isAutoAccepted,
      autoAcceptSkippedReason: !isAutoAccepted && autoEval.ownerHadAutoAcceptEnabled ? autoEval.reason : "",
      ...(isAutoAccepted ? { approvedAt: now, approvedBy: "SYSTEM_AUTO_ACCEPT" } : {}),
      reservationId: reservationRef.id,
      reservationExpiresAt,
      actualHandoverAt: 0,
      rentalStartedAt: 0,
      rentalDueAt: 0,
      rentalDurationMs: pricingSnapshot.agreedDurationMs,
      schemaVersion: 2,
      createdAt: now,
      updatedAt: now,
    };
    if (typeof idempotencyKey === "string" && idempotencyKey.trim().length > 0) {
      bookingData.idempotencyKey = idempotencyKey.trim();
    }

    const reservationData = {
      id: reservationRef.id,
      bookingId: bookingRef.id,
      itemId: cleanItemId,
      takerId: callerUid,
      ownerId: item.ownerId,
      quantity: requestedQuantity,
      startAt,
      endAt,
      status: isAutoAccepted ? "CONFIRMED" : "RESERVED",
      ...(isAutoAccepted ? { confirmedAt: now } : {}),
      expiresAt: reservationExpiresAt,
      createdAt: now,
      updatedAt: now,
    };

    const nextReservedStock = totalActiveReserved + requestedQuantity;
    const nextActiveStock = typeof item.activeRentalStock === "number" ? item.activeRentalStock : 0;
    const nextAvailableStock = Math.max(0, totalStock - nextReservedStock - nextActiveStock - maintenanceStock - damagedStock);

    const eventEntry = buildBookingEventRecord({
      bookingId: bookingRef.id,
      itemId: cleanItemId,
      takerId: callerUid,
      ownerId: item.ownerId,
      actorUid: isAutoAccepted ? "SYSTEM_AUTO_ACCEPT" : callerUid,
      actorRole: isAutoAccepted ? "SYSTEM" : "TAKER",
      eventType: isAutoAccepted ? "BOOKING_AUTO_ACCEPTED" : "BOOKING_CREATED",
      fromStatus: null,
      toStatus: initialStatus,
      summary: isAutoAccepted
        ? `Automatically accepted booking for ${requestedQuantity} unit(s) of "${item.title}" per owner Auto-Accept rules.`
        : `Created booking for ${requestedQuantity} unit(s) of "${item.title}" (${initialStatus}).`,
      metadata: {
        paymentMethod: resolvedPaymentMethod,
        reservationExpiresAt,
        grandTotalPaise: pricingSnapshot.grandTotalPaise,
        autoAccepted: isAutoAccepted,
        autoAcceptSkippedReason: !isAutoAccepted && autoEval.ownerHadAutoAcceptEnabled ? autoEval.reason : null,
      },
    });

    transaction.set(bookingRef, bookingData);
    transaction.set(reservationRef, reservationData);
    transaction.set(eventEntry.ref, eventEntry.data);
    transaction.update(itemRef, {
      reservedStock: nextReservedStock,
      availableStock: nextAvailableStock,
      updatedAt: now,
    });

    return bookingData;
  });

  // Dispatch structured notifications to owner & borrower without sensitive codes
  if (bookingResult.autoAccepted === true) {
    const ownerNotif = db.collection("notifications").doc();
    const borrowerNotif = db.collection("notifications").doc();
    await Promise.all([
      bookingResult.ownerId
        ? ownerNotif.set({
            id: ownerNotif.id,
            bookingId: bookingResult.id,
            recipientUid: bookingResult.ownerId,
            recipientEmail: bookingResult.ownerEmail || "",
            subject: `Booking Automatically Accepted: ${bookingResult.itemTitle}`,
            body: `${bookingResult.takerName}'s request for "${bookingResult.itemTitle}" (${bookingResult.quantity} unit(s)) matched your Auto-Accept rules and inventory was reserved.`,
            eventType: "BOOKED",
            relatedEntityType: "BOOKING",
            relatedEntityId: bookingResult.id,
            actionType: "OPEN_OWNER_BOOKING",
            targetRole: "RENTER",
            timestamp: Date.now(),
            isRead: false,
          })
        : Promise.resolve(),
      bookingResult.takerId
        ? borrowerNotif.set({
            id: borrowerNotif.id,
            bookingId: bookingResult.id,
            recipientUid: bookingResult.takerId,
            recipientEmail: bookingResult.takerEmail || "",
            subject: `Booking Automatically Approved: ${bookingResult.itemTitle}`,
            body: `Your rental request for "${bookingResult.itemTitle}" has been automatically accepted and inventory is reserved. Ready for handover.`,
            eventType: "BOOKING_APPROVED",
            relatedEntityType: "BOOKING",
            relatedEntityId: bookingResult.id,
            actionType: "OPEN_BORROWER_BOOKING",
            targetRole: "TAKER",
            timestamp: Date.now(),
            isRead: false,
          })
        : Promise.resolve(),
    ]);
  } else if (bookingResult.ownerId) {
    const skippedNote = bookingResult.autoAcceptSkippedReason
      ? ` Auto-Accept skipped: ${bookingResult.autoAcceptSkippedReason}`
      : "";
    const ownerNotif = db.collection("notifications").doc();
    await ownerNotif.set({
      id: ownerNotif.id,
      bookingId: bookingResult.id,
      recipientUid: bookingResult.ownerId,
      recipientEmail: bookingResult.ownerEmail || "",
      subject: bookingResult.autoAcceptSkippedReason
        ? `Manual Approval Required: ${bookingResult.itemTitle}`
        : `New Rental Request: ${bookingResult.itemTitle}`,
      body: `${bookingResult.takerName} requested to rent "${bookingResult.itemTitle}" (${bookingResult.quantity} unit(s)). Status: ${bookingResult.status}.${skippedNote}`,
      eventType: "BOOKED",
      relatedEntityType: "BOOKING",
      relatedEntityId: bookingResult.id,
      actionType: "OPEN_OWNER_BOOKING",
      targetRole: "RENTER",
      timestamp: Date.now(),
      isRead: false,
    });
  }

  return {
    success: true,
    bookingId: bookingResult.id,
    booking: bookingResult,
    autoAccepted: bookingResult.autoAccepted === true,
    autoAcceptSkippedReason: bookingResult.autoAcceptSkippedReason || "",
  };
});

// 8c. APPROVE RENTAL BOOKING (OWNER / ADMIN AUTHORIZED STATE TRANSITION)
export const approveRentalBooking = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");

  const bookingRef = db.collection(BOOKINGS_COLLECTION).doc(bookingId);
  const reservationRef = db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(bookingId);
  const isAdmin = await isCallerActiveAdmin(request);

  const updated: Record<string, any> = await db.runTransaction(async (transaction) => {
    const bDoc = await transaction.get(bookingRef);
    if (!bDoc.exists) throw new HttpsError("not-found", "Booking not found.");
    const b = bDoc.data()!;

    if (b.ownerId !== callerUid && !isAdmin) {
      throw new HttpsError("permission-denied", "Only the listing owner or an active admin can approve this booking.");
    }
    assertValidBookingTransition(b.status, "APPROVED_AWAITING_PICKUP");

    const resDoc = await transaction.get(reservationRef);
    const now = Date.now();
    transaction.update(bookingRef, {
      status: "APPROVED_AWAITING_PICKUP",
      approvedAt: now,
      approvedBy: callerUid,
      updatedAt: now,
    });
    if (resDoc.exists) {
      transaction.update(reservationRef, {
        status: "CONFIRMED",
        confirmedAt: now,
        updatedAt: now,
      });
    }

    const eventEntry = buildBookingEventRecord({
      bookingId,
      itemId: b.itemId,
      takerId: b.takerId,
      ownerId: b.ownerId,
      actorUid: callerUid,
      actorRole: isAdmin ? "ADMIN" : "RENTER",
      eventType: "BOOKING_APPROVED",
      fromStatus: b.status,
      toStatus: "APPROVED_AWAITING_PICKUP",
      summary: `Owner approved booking for "${b.itemTitle}".`,
    });
    transaction.set(eventEntry.ref, eventEntry.data);

    return { ...(b as Record<string, any>), status: "APPROVED_AWAITING_PICKUP", approvedAt: now };
  });

  const borrowerNotif = db.collection("notifications").doc();
  await borrowerNotif.set({
    id: borrowerNotif.id,
    bookingId,
    recipientUid: updated.takerId,
    recipientEmail: updated.takerEmail || "",
    subject: `Booking Approved: ${updated.itemTitle}`,
    body: `Your booking for "${updated.itemTitle}" is approved and awaiting handover. Generate your secure pickup challenge when ready for handover.`,
    eventType: "BOOKING_APPROVED",
    relatedEntityType: "BOOKING",
    relatedEntityId: bookingId,
    actionType: "OPEN_BORROWER_BOOKING",
    targetRole: "TAKER",
    timestamp: Date.now(),
    isRead: false,
  });

  return { success: true, bookingId, status: "APPROVED_AWAITING_PICKUP" };
});

// 8d. DECLINE RENTAL BOOKING (RELEASES RESERVATION & RECALCULATES STOCK)
export const declineRentalBooking = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");
  const reason = typeof request.data?.reason === "string" && request.data.reason.trim()
    ? request.data.reason.trim().slice(0, 500)
    : "Owner unavailable for requested dates";

  const bookingRef = db.collection(BOOKINGS_COLLECTION).doc(bookingId);
  const reservationRef = db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(bookingId);
  const isAdmin = await isCallerActiveAdmin(request);

  const declined = await db.runTransaction(async (transaction) => {
    const bDoc = await transaction.get(bookingRef);
    if (!bDoc.exists) throw new HttpsError("not-found", "Booking not found.");
    const b = bDoc.data()!;

    if (b.ownerId !== callerUid && !isAdmin) {
      throw new HttpsError("permission-denied", "Only the listing owner or an active admin can decline this booking.");
    }
    assertValidBookingTransition(b.status, "DECLINED");

    const resDoc = await transaction.get(reservationRef);
    const itemRef = db.collection(ITEMS_COLLECTION).doc(b.itemId);
    const itemDoc = await transaction.get(itemRef);
    const now = Date.now();

    transaction.update(bookingRef, {
      status: "DECLINED",
      declineReason: reason,
      declinedAt: now,
      declinedBy: callerUid,
      updatedAt: now,
    });

    if (resDoc.exists) {
      transaction.update(reservationRef, {
        status: "RELEASED",
        releaseReason: `DECLINED: ${reason}`,
        releasedAt: now,
        updatedAt: now,
      });
    }

    if (itemDoc.exists) {
      const item = itemDoc.data()!;
      const qty = typeof b.quantity === "number" ? b.quantity : 1;
      const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
      const maintenance = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
      const damaged = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
      const activeRental = typeof item.activeRentalStock === "number" ? item.activeRentalStock : 0;
      const nextReserved = Math.max(0, (typeof item.reservedStock === "number" ? item.reservedStock : qty) - qty);
      const nextAvailable = Math.max(0, totalStock - nextReserved - activeRental - maintenance - damaged);
      transaction.update(itemRef, {
        reservedStock: nextReserved,
        availableStock: nextAvailable,
        updatedAt: now,
      });
    }

    const eventEntry = buildBookingEventRecord({
      bookingId,
      itemId: b.itemId,
      takerId: b.takerId,
      ownerId: b.ownerId,
      actorUid: callerUid,
      actorRole: isAdmin ? "ADMIN" : "RENTER",
      eventType: "BOOKING_DECLINED",
      fromStatus: b.status,
      toStatus: "DECLINED",
      summary: `Booking declined. Reason: ${reason}`,
      metadata: { reason },
    });
    transaction.set(eventEntry.ref, eventEntry.data);

    return b;
  });

  const borrowerNotif = db.collection("notifications").doc();
  await borrowerNotif.set({
    id: borrowerNotif.id,
    bookingId,
    recipientUid: declined.takerId,
    recipientEmail: declined.takerEmail || "",
    subject: `Booking Declined: ${declined.itemTitle}`,
    body: `Your booking request for "${declined.itemTitle}" was declined. Reason: ${reason}`,
    eventType: "BOOKING_DECLINED",
    relatedEntityType: "BOOKING",
    relatedEntityId: bookingId,
    actionType: "OPEN_BORROWER_BOOKING",
    targetRole: "TAKER",
    timestamp: Date.now(),
    isRead: false,
  });

  return { success: true, bookingId, status: "DECLINED" };
});

// 8e. CANCEL RENTAL BOOKING (BORROWER / OWNER / ADMIN; RELEASES RESERVATION)
export const cancelRentalBooking = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");
  const reason = typeof request.data?.reason === "string" && request.data.reason.trim()
    ? request.data.reason.trim().slice(0, 500)
    : "Cancelled before handover";

  const bookingRef = db.collection(BOOKINGS_COLLECTION).doc(bookingId);
  const reservationRef = db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(bookingId);
  const isAdmin = await isCallerActiveAdmin(request);

  const cancelled = await db.runTransaction(async (transaction) => {
    const bDoc = await transaction.get(bookingRef);
    if (!bDoc.exists) throw new HttpsError("not-found", "Booking not found.");
    const b = bDoc.data()!;

    if (b.takerId !== callerUid && b.ownerId !== callerUid && !isAdmin) {
      throw new HttpsError("permission-denied", "Unauthorized to cancel this booking.");
    }
    assertValidBookingTransition(b.status, "CANCELLED");

    const resDoc = await transaction.get(reservationRef);
    const itemRef = db.collection(ITEMS_COLLECTION).doc(b.itemId);
    const itemDoc = await transaction.get(itemRef);
    const now = Date.now();

    transaction.update(bookingRef, {
      status: "CANCELLED",
      cancellationReason: reason,
      cancelledBy: callerUid,
      cancelledAt: now,
      updatedAt: now,
    });

    if (resDoc.exists) {
      transaction.update(reservationRef, {
        status: "RELEASED",
        releaseReason: `CANCELLED: ${reason}`,
        releasedAt: now,
        updatedAt: now,
      });
    }

    if (itemDoc.exists) {
      const item = itemDoc.data()!;
      const qty = typeof b.quantity === "number" ? b.quantity : 1;
      const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
      const maintenance = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
      const damaged = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
      const activeRental = typeof item.activeRentalStock === "number" ? item.activeRentalStock : 0;
      const nextReserved = Math.max(0, (typeof item.reservedStock === "number" ? item.reservedStock : qty) - qty);
      const nextAvailable = Math.max(0, totalStock - nextReserved - activeRental - maintenance - damaged);
      transaction.update(itemRef, {
        reservedStock: nextReserved,
        availableStock: nextAvailable,
        updatedAt: now,
      });
    }

    const actorRole = isAdmin ? "ADMIN" : (b.ownerId === callerUid ? "RENTER" : "TAKER");
    const eventEntry = buildBookingEventRecord({
      bookingId,
      itemId: b.itemId,
      takerId: b.takerId,
      ownerId: b.ownerId,
      actorUid: callerUid,
      actorRole,
      eventType: "BOOKING_CANCELLED",
      fromStatus: b.status,
      toStatus: "CANCELLED",
      summary: `Booking cancelled by ${actorRole}. Reason: ${reason}`,
      metadata: { reason },
    });
    transaction.set(eventEntry.ref, eventEntry.data);

    return b;
  });

  const counterpartyUid = cancelled.takerId === callerUid ? cancelled.ownerId : cancelled.takerId;
  const notif = db.collection("notifications").doc();
  await notif.set({
    id: notif.id,
    bookingId,
    recipientUid: counterpartyUid,
    recipientEmail: cancelled.takerId === callerUid ? (cancelled.ownerEmail || "") : (cancelled.takerEmail || ""),
    subject: `Booking Cancelled: ${cancelled.itemTitle}`,
    body: `Booking for "${cancelled.itemTitle}" was cancelled. Reason: ${reason}`,
    eventType: "CANCELLED",
    relatedEntityType: "BOOKING",
    relatedEntityId: bookingId,
    actionType: cancelled.takerId === callerUid ? "OPEN_OWNER_BOOKING" : "OPEN_BORROWER_BOOKING",
    targetRole: cancelled.takerId === callerUid ? "RENTER" : "TAKER",
    timestamp: Date.now(),
    isRead: false,
  });

  return { success: true, bookingId, status: "CANCELLED" };
});

// 8f. GET BOOKING DETAILS (PARTICIPANT / ADMIN AUTHORIZED)
export const getBookingDetails = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");

  const bookingDoc = await db.collection(BOOKINGS_COLLECTION).doc(bookingId).get();
  if (!bookingDoc.exists) throw new HttpsError("not-found", "Booking not found.");
  const b = bookingDoc.data()!;
  const isAdmin = await isCallerActiveAdmin(request);

  if (b.takerId !== callerUid && b.ownerId !== callerUid && !isAdmin) {
    throw new HttpsError("permission-denied", "Unauthorized to view this booking.");
  }

  const resDoc = await db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(bookingId).get();
  const eventsSnap = await db
    .collection(BOOKING_EVENTS_COLLECTION)
    .where("bookingId", "==", bookingId)
    .get();

  const timeline = eventsSnap.docs
    .map((d) => d.data())
    .sort((a, bEvt) => (a.createdAt || 0) - (bEvt.createdAt || 0));

  const safeBooking = { ...b };
  delete safeBooking.pickupOtp;
  delete safeBooking.returnOtp;

  return {
    success: true,
    booking: safeBooking,
    reservation: resDoc.exists ? resDoc.data() : null,
    timeline,
  };
});

// 8g. GET BOOKING TIMELINE (PARTICIPANT / ADMIN AUTHORIZED)
export const getBookingTimeline = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");

  const bookingDoc = await db.collection(BOOKINGS_COLLECTION).doc(bookingId).get();
  if (!bookingDoc.exists) throw new HttpsError("not-found", "Booking not found.");
  const b = bookingDoc.data()!;
  const isAdmin = await isCallerActiveAdmin(request);

  if (b.takerId !== callerUid && b.ownerId !== callerUid && !isAdmin) {
    throw new HttpsError("permission-denied", "Unauthorized to view booking timeline.");
  }

  const eventsSnap = await db
    .collection(BOOKING_EVENTS_COLLECTION)
    .where("bookingId", "==", bookingId)
    .get();
  const events = eventsSnap.docs
    .map((d) => d.data())
    .sort((a, bEvt) => (a.createdAt || 0) - (bEvt.createdAt || 0));

  return { success: true, bookingId, events };
});

// 8h. EXPIRE UNPAID / STALE RESERVATIONS (CLOUD SCHEDULER + INTERNAL RUNNER)
async function runExpireUnpaidReservations(): Promise<{ expiredCount: number }> {
  const now = Date.now();
  const staleResSnap = await db
    .collection(INVENTORY_RESERVATIONS_COLLECTION)
    .where("status", "==", "RESERVED")
    .where("expiresAt", "<=", now)
    .limit(100)
    .get();

  let expiredCount = 0;
  for (const resDoc of staleResSnap.docs) {
    const r = resDoc.data();
    const bookingId = r.bookingId || resDoc.id;
    const bookingRef = db.collection(BOOKINGS_COLLECTION).doc(bookingId);
    const itemRef = db.collection(ITEMS_COLLECTION).doc(r.itemId);

    const didExpire = await db.runTransaction(async (tx) => {
      const freshRes = await tx.get(resDoc.ref);
      const bDoc = await tx.get(bookingRef);
      const itemDoc = await tx.get(itemRef);
      if (!freshRes.exists || freshRes.data()?.status !== "RESERVED") return false;
      if ((freshRes.data()?.expiresAt || 0) > now) return false;

      tx.update(resDoc.ref, {
        status: "EXPIRED",
        expiredAt: now,
        updatedAt: now,
      });

      if (bDoc.exists) {
        const b = bDoc.data()!;
        const currentStatus = normalizeBookingStatusForStateMachine(b.status);
        if (currentStatus === "PENDING_PAYMENT" || currentStatus === "PENDING_APPROVAL") {
          tx.update(bookingRef, {
            status: "EXPIRED",
            expiredAt: now,
            updatedAt: now,
          });
          const eventEntry = buildBookingEventRecord({
            bookingId,
            itemId: b.itemId,
            takerId: b.takerId,
            ownerId: b.ownerId,
            actorUid: "SYSTEM_SCHEDULER",
            actorRole: "SYSTEM",
            eventType: "RESERVATION_EXPIRED",
            fromStatus: currentStatus,
            toStatus: "EXPIRED",
            summary: `Reservation expired automatically after TTL without completion.`,
          });
          tx.set(eventEntry.ref, eventEntry.data);
        }
      }

      if (itemDoc.exists) {
        const item = itemDoc.data()!;
        const qty = typeof r.quantity === "number" ? r.quantity : 1;
        const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
        const maintenance = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
        const damaged = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
        const activeRental = typeof item.activeRentalStock === "number" ? item.activeRentalStock : 0;
        const nextReserved = Math.max(0, (typeof item.reservedStock === "number" ? item.reservedStock : qty) - qty);
        const nextAvailable = Math.max(0, totalStock - nextReserved - activeRental - maintenance - damaged);
        tx.update(itemRef, {
          reservedStock: nextReserved,
          availableStock: nextAvailable,
          updatedAt: now,
        });
      }
      return true;
    });

    if (didExpire) expiredCount++;
  }
  return { expiredCount };
}

export const expireUnpaidReservations = onSchedule("every 5 minutes", async () => {
  await runExpireUnpaidReservations();
});

export const expireStaleReservationsNow = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  await verifyCallerAdmin(callerUid);
  const result = await runExpireUnpaidReservations();
  return { success: true, ...result };
});

// 8b. VENDOR UPDATE INVENTORY AND DELIVERY COVERAGE
export const updateVendorItemInventoryAndCoverage = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication required.");
  }
  const {
    itemId,
    totalStock,
    underMaintenanceStock,
    damagedUnavailableStock,
    inventoryLocation,
    inventoryStatus,
    allowCustomerPickup,
    allowVendorDelivery,
    allowCourierDelivery,
    maxVendorDeliveryDistanceKm,
    vendorDeliveryFeeInr,
    freeDeliveryThresholdInr,
    estimatedDeliveryHours,
    pickupAddress,
    pickupPinCode,
    deliveryRestrictions,
    serviceablePinCodes,
    serviceableDistricts,
    serviceableStates,
    allowDistrictWideDelivery,
    allowStateWideDelivery,
  } = request.data || {};

  const callerUid = requireAuthUid(request);
  await verifyUserAccountActive(callerUid);

  const cleanItemId = requireNonEmptyString(itemId, "itemId");
  const itemRef = db.collection(ITEMS_COLLECTION).doc(cleanItemId);
  const itemDoc = await itemRef.get();
  if (!itemDoc.exists) {
    throw new HttpsError("not-found", "Rental item not found.");
  }
  const item = itemDoc.data()!;

  if (item.ownerId !== callerUid && !(await isCallerActiveAdmin(request))) {
    throw new HttpsError("permission-denied", "Only the product owner or an administrator can update inventory.");
  }

  const newTotalStock = typeof totalStock === "number" ? Math.max(1, Math.floor(totalStock)) : (item.totalStock || 1);
  const newMaintenance = typeof underMaintenanceStock === "number" ? Math.max(0, Math.floor(underMaintenanceStock)) : (item.underMaintenanceStock || 0);
  const newDamaged = typeof damagedUnavailableStock === "number" ? Math.max(0, Math.floor(damagedUnavailableStock)) : (item.damagedUnavailableStock || 0);
  if (newMaintenance + newDamaged > newTotalStock) {
    throw new HttpsError("invalid-argument", "Maintenance and damaged stock cannot exceed totalStock.");
  }
  const newUsableStock = Math.max(0, newTotalStock - newMaintenance - newDamaged);

  // Check committed units in upcoming active bookings
  const now = Date.now();
  const activeBookingsSnapshot = await db.collection(BOOKINGS_COLLECTION)
    .where("itemId", "==", itemId)
    .where("status", "in", ["PENDING_APPROVAL", "APPROVED_AWAITING_PICKUP", "ACTIVE_IN_USE"])
    .get();

  const timePoints: { time: number; delta: number }[] = [];
  activeBookingsSnapshot.forEach((doc) => {
    const b = doc.data();
    const bStart = b.actualHandoverAt || b.requestedStartAt || b.createdAt || 0;
    const bEnd = b.rentalDueAt || b.requestedEndAt || (bStart + (b.rentalDurationMs || 86400000));
    const qty = typeof b.quantity === "number" ? b.quantity : 1;

    if (bEnd > now) {
      timePoints.push({ time: Math.max(now, bStart), delta: qty });
      timePoints.push({ time: bEnd, delta: -qty });
    }
  });

  timePoints.sort((a, b) => a.time === b.time ? a.delta - b.delta : a.time - b.time);
  let currentOverlap = 0;
  let maxCommittedUnits = 0;
  for (const pt of timePoints) {
    currentOverlap += pt.delta;
    if (currentOverlap > maxCommittedUnits) {
      maxCommittedUnits = currentOverlap;
    }
  }

  if (newUsableStock < maxCommittedUnits) {
    throw new HttpsError(
      "failed-precondition",
      `Cannot reduce usable inventory to ${newUsableStock}. At least ${maxCommittedUnits} unit(s) are already committed to active or confirmed bookings.`
    );
  }

  const updateData: Record<string, any> = {
    totalStock: newTotalStock,
    underMaintenanceStock: newMaintenance,
    damagedUnavailableStock: newDamaged,
    updatedAt: Date.now(),
  };

  if (inventoryLocation !== undefined) updateData.inventoryLocation = inventoryLocation;
  if (inventoryStatus !== undefined) updateData.inventoryStatus = inventoryStatus;
  if (allowCustomerPickup !== undefined) updateData.allowCustomerPickup = allowCustomerPickup;
  if (allowVendorDelivery !== undefined) updateData.allowVendorDelivery = allowVendorDelivery;
  if (allowCourierDelivery !== undefined) updateData.allowCourierDelivery = allowCourierDelivery;
  if (maxVendorDeliveryDistanceKm !== undefined) updateData.maxVendorDeliveryDistanceKm = maxVendorDeliveryDistanceKm;
  if (vendorDeliveryFeeInr !== undefined) updateData.vendorDeliveryFeeInr = vendorDeliveryFeeInr;
  if (freeDeliveryThresholdInr !== undefined) updateData.freeDeliveryThresholdInr = freeDeliveryThresholdInr;
  if (estimatedDeliveryHours !== undefined) updateData.estimatedDeliveryHours = estimatedDeliveryHours;
  if (pickupAddress !== undefined) updateData.pickupAddress = pickupAddress;
  if (pickupPinCode !== undefined) updateData.pickupPinCode = pickupPinCode;
  if (deliveryRestrictions !== undefined) updateData.deliveryRestrictions = deliveryRestrictions;
  if (serviceablePinCodes !== undefined) updateData.serviceablePinCodes = serviceablePinCodes;
  if (serviceableDistricts !== undefined) updateData.serviceableDistricts = serviceableDistricts;
  if (serviceableStates !== undefined) updateData.serviceableStates = serviceableStates;
  if (allowDistrictWideDelivery !== undefined) updateData.allowDistrictWideDelivery = allowDistrictWideDelivery;
  if (allowStateWideDelivery !== undefined) updateData.allowStateWideDelivery = allowStateWideDelivery;

  await itemRef.update(updateData);
  return { success: true, updated: updateData };
});

// =========================================================================
// HANDOVER SYSTEM: OTP + QR DUAL VERIFICATION
// =========================================================================

// 9. GENERATE HANDOVER CHALLENGE
export const generateHandoverChallenge = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");

  const bookingDoc = await db.collection(BOOKINGS_COLLECTION).doc(bookingId).get();
  if (!bookingDoc.exists) {
    throw new HttpsError("not-found", "Booking not found.");
  }
  const booking = bookingDoc.data()!;

  const isParticipant = booking.takerId === callerUid || booking.ownerId === callerUid;
  const isAdminCaller = !isParticipant && (await isCallerActiveAdmin(request));
  if (!isParticipant && !isAdminCaller) {
    throw new HttpsError("permission-denied", "Only booking participants or admins can generate a handover challenge.");
  }

  if (booking.status !== "APPROVED_AWAITING_PICKUP" && booking.status !== "READY_FOR_HANDOVER") {
    throw new HttpsError("failed-precondition", `Booking must be in APPROVED_AWAITING_PICKUP state (current: ${booking.status}).`);
  }

  const qrToken = generateSecureToken();
  const plainOtp = generateRandomOtp();
  const salt = generateSecureToken();
  const otpHash = hashOtp(plainOtp, salt);
  const now = Date.now();
  const expiresAt = now + 15 * 60 * 1000; // 15 minutes

  const challenge: HandoverChallenge = {
    bookingId,
    qrToken,
    otpHash,
    salt,
    expiresAt,
    maxAttempts: 5,
    attemptCount: 0,
    isUsed: false,
    createdAt: now,
  };

  await db.collection(HANDOVER_CHALLENGES_COLLECTION).doc(bookingId).set(challenge);

  // Strip any legacy plaintext OTP fields if an older booking document still contains them
  if (booking.pickupOtp !== undefined || booking.returnOtp !== undefined) {
    await db.collection(BOOKINGS_COLLECTION).doc(bookingId).update({
      pickupOtp: FieldValue.delete(),
      returnOtp: FieldValue.delete(),
    });
  }

  // Never expose plaintext OTP to owner/courier; only the borrower receives customerOtp.
  const response: Record<string, any> = {
    success: true,
    bookingId,
    qrToken,
    expiresAt,
  };
  if (callerUid === booking.takerId) {
    response.customerOtp = plainOtp;
  }
  return response;
});

// 10. SCAN HANDOVER QR
export const scanHandoverQR = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");
  const qrToken = requireNonEmptyString(request.data?.qrToken, "qrToken");

  const bookingDoc = await db.collection(BOOKINGS_COLLECTION).doc(bookingId).get();
  if (!bookingDoc.exists) {
    throw new HttpsError("not-found", "Booking not found.");
  }
  const booking = bookingDoc.data()!;
  if (booking.ownerId !== callerUid && booking.takerId !== callerUid && !(await isCallerActiveAdmin(request))) {
    throw new HttpsError("permission-denied", "Only booking participants or admins can scan handover QR.");
  }
  if (booking.status !== "APPROVED_AWAITING_PICKUP" && booking.status !== "READY_FOR_HANDOVER") {
    throw new HttpsError("failed-precondition", `Handover QR invalid for booking state ${booking.status}.`);
  }

  const challengeDoc = await db.collection(HANDOVER_CHALLENGES_COLLECTION).doc(bookingId).get();
  if (!challengeDoc.exists) {
    throw new HttpsError("not-found", "Handover challenge not found.");
  }
  const ch = challengeDoc.data() as HandoverChallenge;
  if (ch.isUsed) {
    throw new HttpsError("failed-precondition", "This handover QR challenge has already been used.");
  }
  if (Date.now() > ch.expiresAt) {
    throw new HttpsError("failed-precondition", "Handover challenge has expired. Request a new QR.");
  }
  if (ch.qrToken !== qrToken) {
    throw new HttpsError("permission-denied", "Invalid QR challenge token.");
  }

  return {
    valid: true,
    bookingId,
    itemTitle: booking.itemTitle,
    takerName: booking.takerName,
    agreedDurationMs: booking.rentalDurationMs || booking.pricingSnapshot?.agreedDurationMs,
  };
});

// 11. VERIFY HANDOVER OTP
export const verifyHandoverOTP = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");
  const enteredOtp = requireNonEmptyString(request.data?.enteredOtp, "enteredOtp");

  const bookingDoc = await db.collection(BOOKINGS_COLLECTION).doc(bookingId).get();
  if (!bookingDoc.exists) {
    throw new HttpsError("not-found", "Booking not found.");
  }
  const booking = bookingDoc.data()!;
  if (booking.ownerId !== callerUid && !(await isCallerActiveAdmin(request))) {
    throw new HttpsError("permission-denied", "Only the item owner or an authorized administrator can verify handover OTP.");
  }

  const challengeDoc = await db.collection(HANDOVER_CHALLENGES_COLLECTION).doc(bookingId).get();
  if (!challengeDoc.exists) {
    throw new HttpsError("not-found", "Handover challenge not found.");
  }
  const ch = challengeDoc.data() as HandoverChallenge;

  if (ch.isUsed) {
    throw new HttpsError("failed-precondition", "Handover challenge has already been completed.");
  }
  if (Date.now() > ch.expiresAt) {
    throw new HttpsError("failed-precondition", "Handover challenge has expired.");
  }
  if (ch.attemptCount >= ch.maxAttempts) {
    throw new HttpsError("resource-exhausted", "Maximum OTP verification attempts exceeded. Please regenerate challenge.");
  }

  const enteredHash = hashOtp(enteredOtp, ch.salt);
  const isValid = otpHashesEqual(enteredHash, ch.otpHash);

  await db.collection(HANDOVER_CHALLENGES_COLLECTION).doc(bookingId).update({
    attemptCount: ch.attemptCount + 1,
  });

  if (!isValid) {
    return { verified: false, remainingAttempts: Math.max(0, ch.maxAttempts - (ch.attemptCount + 1)) };
  }

  return { verified: true };
});

// 12. CONFIRM HANDOVER
export const confirmHandover = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");
  const qrToken = requireNonEmptyString(request.data?.qrToken, "qrToken");
  const enteredOtp = requireNonEmptyString(request.data?.enteredOtp, "enteredOtp");
  const { condition, accessories, evidenceImages, serialNumber, notes } = request.data || {};
  const isAdminCaller = await isCallerActiveAdmin(request);

  const bookingDocRef = db.collection(BOOKINGS_COLLECTION).doc(bookingId);
  const challengeDocRef = db.collection(HANDOVER_CHALLENGES_COLLECTION).doc(bookingId);
  const reservationDocRef = db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(bookingId);

  let handoverRecord: (HandoverRecord & { serialNumber?: string; notes?: string }) | null = null;
  let notifyInfo: { itemTitle: string; takerId: string; takerEmail: string; ownerId: string; ownerEmail: string; rentalDueAt: number } | null = null;

  const txOutcome = await db.runTransaction(async (transaction) => {
    const [bDoc, chDoc, resDoc] = await Promise.all([
      transaction.get(bookingDocRef),
      transaction.get(challengeDocRef),
      transaction.get(reservationDocRef),
    ]);
    if (!bDoc.exists) {
      throw new HttpsError("not-found", "Booking not found.");
    }
    const booking = bDoc.data()!;

    if (booking.ownerId !== callerUid && !isAdminCaller) {
      throw new HttpsError("permission-denied", "Only the item owner or an authorized administrator can confirm handover.");
    }

    // Idempotent safety: if already ACTIVE_IN_USE, return without duplicating records
    if (booking.status === "ACTIVE_IN_USE") {
      return { alreadyActive: true, invalidOtp: false, remainingAttempts: 0 };
    }

    if (booking.status !== "APPROVED_AWAITING_PICKUP" && booking.status !== "READY_FOR_HANDOVER") {
      throw new HttpsError("failed-precondition", `Cannot handover booking in ${booking.status} state.`);
    }

    if (!chDoc.exists) {
      throw new HttpsError("not-found", "Handover challenge not found.");
    }
    const ch = chDoc.data() as HandoverChallenge;

    // Perform remaining reads before writes
    const itemRef = db.collection(ITEMS_COLLECTION).doc(booking.itemId);
    const [itemDoc] = await Promise.all([
      transaction.get(itemRef),
      verifyUserAccountActive(booking.takerId),
      verifyUserAccountActive(booking.ownerId),
    ]);

    if (ch.isUsed) {
      throw new HttpsError("failed-precondition", "Handover challenge has already been used.");
    }
    if (Date.now() > ch.expiresAt) {
      throw new HttpsError("failed-precondition", "Handover challenge has expired.");
    }
    if (ch.attemptCount >= ch.maxAttempts) {
      throw new HttpsError("resource-exhausted", "Maximum handover verification attempts exceeded. Regenerate challenge.");
    }
    if (ch.qrToken !== qrToken) {
      throw new HttpsError("permission-denied", "QR challenge token mismatch.");
    }

    const enteredHash = hashOtp(enteredOtp, ch.salt);
    if (!otpHashesEqual(enteredHash, ch.otpHash)) {
      const nextAttempts = ch.attemptCount + 1;
      transaction.update(challengeDocRef, { attemptCount: nextAttempts, updatedAt: Date.now() });
      return { alreadyActive: false, invalidOtp: true, remainingAttempts: Math.max(0, ch.maxAttempts - nextAttempts) };
    }

    const now = Date.now();
    const agreedDurationMs = booking.rentalDurationMs || booking.pricingSnapshot?.agreedDurationMs || (24 * 3600 * 1000);
    const actualHandoverAt = now;
    const rentalStartedAt = now;
    const rentalDueAt = actualHandoverAt + agreedDurationMs;

    const originalStart = booking.requestedStartAt || now;
    const handoverDelayMs = Math.max(0, actualHandoverAt - originalStart);
    const bookingQty = typeof booking.quantity === "number" ? booking.quantity : 1;

    const cleanSerial = typeof serialNumber === "string" && serialNumber.trim() ? serialNumber.trim() : null;
    const cleanNotes = typeof notes === "string" && notes.trim() ? notes.trim() : null;

    const handoverRecordRef = db.collection(HANDOVER_RECORDS_COLLECTION).doc();
    handoverRecord = {
      id: handoverRecordRef.id,
      bookingId,
      vendorId: booking.ownerId,
      customerId: booking.takerId,
      handoverType: booking.deliveryMethod === "CUSTOMER_PICKUP" ? "customer_pickup" : "vendor_delivery",
      verifiedBy: callerUid,
      qrVerified: true,
      otpVerified: true,
      customerConfirmed: true,
      handoverAt: now,
      productCondition: typeof condition === "string" && condition.trim() ? condition.trim() : "good",
      accessories: Array.isArray(accessories) ? accessories.map((a: any) => String(a).trim()).filter(Boolean) : [],
      evidenceImages: Array.isArray(evidenceImages) ? evidenceImages.map((u: any) => String(u).trim()).filter(Boolean) : [],
      ...(cleanSerial ? { serialNumber: cleanSerial } : {}),
      ...(cleanNotes ? { notes: cleanNotes } : {}),
      status: "completed",
      createdAt: now,
    };

    const eventEntry = buildBookingEventRecord({
      bookingId,
      itemId: booking.itemId,
      takerId: booking.takerId,
      ownerId: booking.ownerId,
      actorUid: callerUid,
      actorRole: isAdminCaller ? "ADMIN" : "RENTER",
      eventType: "HANDOVER_CONFIRMED",
      fromStatus: booking.status,
      toStatus: "ACTIVE_IN_USE",
      summary: `Physical handover verified (OTP+QR) for "${booking.itemTitle}". Rental clock started.`,
      metadata: {
        handoverRecordId: handoverRecord.id,
        condition: handoverRecord.productCondition,
        serialNumber: handoverRecord.serialNumber || null,
        evidenceCount: handoverRecord.evidenceImages.length,
        rentalDueAt,
      },
    });

    transaction.update(bookingDocRef, {
      status: "ACTIVE_IN_USE",
      actualHandoverAt,
      rentalStartedAt,
      rentalDueAt,
      rentalEndTimestamp: rentalDueAt,
      rentalDurationMs: agreedDurationMs,
      handoverDelayMs,
      handoverRecordId: handoverRecord.id,
      pickupOtp: FieldValue.delete(),
      returnOtp: FieldValue.delete(),
      updatedAt: now,
    });

    transaction.update(challengeDocRef, { isUsed: true, usedAt: now, verifiedBy: callerUid });

    if (resDoc.exists) {
      transaction.update(reservationDocRef, {
        status: "ACTIVE_IN_USE",
        handoverAt: now,
        updatedAt: now,
      });
    }

    if (itemDoc.exists) {
      const item = itemDoc.data()!;
      const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
      const maintenance = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
      const damaged = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
      const nextReserved = Math.max(0, (typeof item.reservedStock === "number" ? item.reservedStock : bookingQty) - bookingQty);
      const nextActive = (typeof item.activeRentalStock === "number" ? item.activeRentalStock : 0) + bookingQty;
      const nextAvailable = Math.max(0, totalStock - nextReserved - nextActive - maintenance - damaged);
      transaction.update(itemRef, {
        reservedStock: nextReserved,
        activeRentalStock: nextActive,
        availableStock: nextAvailable,
        updatedAt: now,
      });
    }

    transaction.set(handoverRecordRef, handoverRecord);
    transaction.set(eventEntry.ref, eventEntry.data);

    notifyInfo = {
      itemTitle: booking.itemTitle,
      takerId: booking.takerId,
      takerEmail: booking.takerEmail || "",
      ownerId: booking.ownerId,
      ownerEmail: booking.ownerEmail || "",
      rentalDueAt,
    };

    return { alreadyActive: false, invalidOtp: false, remainingAttempts: 0 };
  });

  if (txOutcome.invalidOtp) {
    throw new HttpsError(
      "permission-denied",
      `Invalid handover OTP. Remaining attempts: ${txOutcome.remainingAttempts}.`
    );
  }

  if (notifyInfo) {
    const info = notifyInfo as { itemTitle: string; takerId: string; takerEmail: string; ownerId: string; ownerEmail: string; rentalDueAt: number };
    const dueStr = new Date(info.rentalDueAt).toISOString();
    await Promise.all([
      db.collection("notifications").add({
        bookingId,
        recipientUid: info.takerId,
        recipientEmail: info.takerEmail,
        subject: `Handover Confirmed: ${info.itemTitle} Active`,
        body: `Your rental for "${info.itemTitle}" has started. Return is due by ${dueStr}.`,
        eventType: "DELIVERED",
        timestamp: Date.now(),
        isRead: false,
      }),
      db.collection("notifications").add({
        bookingId,
        recipientUid: info.ownerId,
        recipientEmail: info.ownerEmail,
        subject: `Handover Recorded: ${info.itemTitle}`,
        body: `Verified physical handover recorded for "${info.itemTitle}". Active rental clock started.`,
        eventType: "DELIVERED",
        timestamp: Date.now(),
        isRead: false,
      }),
    ]);
  }

  return { success: true, handoverRecordId: (handoverRecord as HandoverRecord | null)?.id ?? null, handoverRecord };
});

// =========================================================================
// RETURN WORKFLOW: REQUEST, METHOD SELECTION, RETURN OTP + QR
// =========================================================================

// 13. REQUEST RETURN
export const requestReturn = onCall({ enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" }, async (request) => {
  const callerUid = requireAuthUid(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");
  const normalizedMethod = normalizeReturnMethod(request.data?.returnMethod);
  const { requestedDate, requestedTimeSlot, pickupLocation, customerNotes } = request.data || {};

  const bookingDoc = await db.collection(BOOKINGS_COLLECTION).doc(bookingId).get();
  if (!bookingDoc.exists) {
    throw new HttpsError("not-found", "Booking not found.");
  }
  const booking = bookingDoc.data()!;

  if (booking.takerId !== callerUid) {
    throw new HttpsError("permission-denied", "Only the customer who rented this item can request a return.");
  }

  await verifyUserAccountActive(callerUid);

  if (booking.status !== "ACTIVE_IN_USE" && booking.status !== "RETURN_REQUESTED") {
    throw new HttpsError("failed-precondition", `Return can only be requested for active rentals (current: ${booking.status}).`);
  }

  const existingReqs = await db.collection(RETURN_REQUESTS_COLLECTION)
    .where("bookingId", "==", bookingId)
    .where("status", "in", ["PENDING", "APPROVED", "SCHEDULED", "IN_TRANSIT"])
    .get();

  if (!existingReqs.empty) {
    throw new HttpsError("already-exists", "An active return request is already in progress for this booking.");
  }

  const returnReqRef = db.collection(RETURN_REQUESTS_COLLECTION).doc();
  const now = Date.now();
  const returnReq: ReturnRequest = {
    id: returnReqRef.id,
    bookingId,
    customerId: callerUid,
    vendorId: booking.ownerId,
    returnMethod: normalizedMethod,
    requestedDate: typeof requestedDate === "string" && requestedDate.trim() ? requestedDate.trim() : new Date(now).toISOString().split("T")[0],
    requestedTimeSlot: typeof requestedTimeSlot === "string" && requestedTimeSlot.trim() ? requestedTimeSlot.trim() : "Morning (09:00 - 12:00)",
    pickupLocation: typeof pickupLocation === "string" && pickupLocation.trim() ? pickupLocation.trim() : "Customer Address",
    customerNotes: typeof customerNotes === "string" ? customerNotes.trim() : "",
    status: "PENDING",
    createdAt: now,
  };

  await returnReqRef.set(returnReq);
  await db.collection(BOOKINGS_COLLECTION).doc(bookingId).update({
    status: "RETURN_REQUESTED",
    activeReturnRequestId: returnReqRef.id,
    updatedAt: now,
  });

  if (booking.ownerId) {
    await db.collection("notifications").doc(`ret_req_${returnReqRef.id}`).set({
      id: `ret_req_${returnReqRef.id}`,
      bookingId,
      recipientUid: booking.ownerId,
      recipientEmail: (booking.ownerEmail || "").toString().trim().toLowerCase(),
      subject: `Return Requested: ${booking.itemTitle || bookingId}`,
      body: `Borrower requested a ${normalizedMethod.replace(/_/g, " ").toLowerCase()} return for "${booking.itemTitle || "your item"}".`,
      eventType: "RETURN_REQUESTED",
      relatedEntityType: "BOOKING",
      relatedEntityId: bookingId,
      actionType: "OPEN_RETURN_WORKFLOW",
      targetRole: "RENTER",
      timestamp: now,
      isRead: false,
    });
  }

  return { success: true, returnRequestId: returnReqRef.id, returnRequest: returnReq };
});

// 14. APPROVE RETURN REQUEST
export const approveReturnRequest = onCall({ enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" }, async (request) => {
  const callerUid = requireAuthUid(request);
  const returnRequestId = requireNonEmptyString(request.data?.returnRequestId, "returnRequestId");

  await verifyUserAccountActive(callerUid);

  const reqRef = db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId);
  const reqDoc = await reqRef.get();
  if (!reqDoc.exists) {
    throw new HttpsError("not-found", "Return request not found.");
  }
  const returnReq = reqDoc.data() as ReturnRequest;

  if (returnReq.vendorId !== callerUid && !(await isCallerActiveAdmin(request))) {
    throw new HttpsError("permission-denied", "Only the item owner or an authorized administrator can approve this return request.");
  }
  if (returnReq.status !== "PENDING") {
    throw new HttpsError("failed-precondition", `Cannot approve return request in ${returnReq.status} state.`);
  }

  const now = Date.now();
  await reqRef.update({
    status: "APPROVED",
    approvedAt: now,
  });

  if (returnReq.customerId) {
    const bSnap = await db.collection(BOOKINGS_COLLECTION).doc(returnReq.bookingId).get();
    const bData = bSnap.data() || {};
    await db.collection("notifications").doc(`ret_app_${returnRequestId}`).set({
      id: `ret_app_${returnRequestId}`,
      bookingId: returnReq.bookingId,
      recipientUid: returnReq.customerId,
      recipientEmail: (bData.takerEmail || "").toString().trim().toLowerCase(),
      subject: `Return Approved: ${bData.itemTitle || returnReq.bookingId}`,
      body: `Your return request for "${bData.itemTitle || "your rental"}" has been approved by the owner.`,
      eventType: "RETURN_APPROVED",
      relatedEntityType: "BOOKING",
      relatedEntityId: returnReq.bookingId,
      actionType: "OPEN_RETURN_WORKFLOW",
      targetRole: "TAKER",
      timestamp: now,
      isRead: false,
    });
  }

  return { success: true, returnRequestId, status: "APPROVED" };
});

// 15. SCHEDULE RETURN
export const scheduleReturn = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const returnRequestId = requireNonEmptyString(request.data?.returnRequestId, "returnRequestId");
  const { scheduledTimestamp } = request.data || {};

  await verifyUserAccountActive(callerUid);

  const reqRef = db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId);
  const reqDoc = await reqRef.get();
  if (!reqDoc.exists) {
    throw new HttpsError("not-found", "Return request not found.");
  }
  const returnReq = reqDoc.data() as ReturnRequest;

  const isParticipant = returnReq.vendorId === callerUid || returnReq.customerId === callerUid;
  if (!isParticipant && !(await isCallerActiveAdmin(request))) {
    throw new HttpsError("permission-denied", "Only booking participants or an administrator can schedule a return.");
  }
  if (returnReq.status !== "PENDING" && returnReq.status !== "APPROVED") {
    throw new HttpsError("failed-precondition", `Cannot schedule return request in ${returnReq.status} state.`);
  }
  if (scheduledTimestamp !== undefined && (typeof scheduledTimestamp !== "number" || scheduledTimestamp <= 0)) {
    throw new HttpsError("invalid-argument", "Invalid scheduledTimestamp.");
  }

  const now = Date.now();
  const scheduledAt = typeof scheduledTimestamp === "number" ? scheduledTimestamp : now;
  await reqRef.update({
    status: "SCHEDULED",
    scheduledAt,
  });
  await db.collection(BOOKINGS_COLLECTION).doc(returnReq.bookingId).update({
    status: "RETURN_SCHEDULED",
    updatedAt: now,
  });

  return { success: true, returnRequestId, scheduledAt, status: "SCHEDULED" };
});

// 16. ASSIGN RETURN PICKUP
export const assignReturnPickup = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const returnRequestId = requireNonEmptyString(request.data?.returnRequestId, "returnRequestId");
  const staffId = requireNonEmptyString(request.data?.staffId, "staffId");
  const staffName = requireNonEmptyString(request.data?.staffName, "staffName");

  await verifyUserAccountActive(callerUid);

  const reqRef = db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId);
  const reqDoc = await reqRef.get();
  if (!reqDoc.exists) {
    throw new HttpsError("not-found", "Return request not found.");
  }
  const returnReq = reqDoc.data() as ReturnRequest;

  if (returnReq.vendorId !== callerUid && !(await isCallerActiveAdmin(request))) {
    throw new HttpsError("permission-denied", "Only the item owner or an authorized administrator can assign return pickup.");
  }
  if (returnReq.status !== "PENDING" && returnReq.status !== "APPROVED" && returnReq.status !== "SCHEDULED") {
    throw new HttpsError("failed-precondition", `Cannot assign pickup for return request in ${returnReq.status} state.`);
  }

  const now = Date.now();
  await reqRef.update({
    assignedStaffId: staffId,
    assignedStaffName: staffName,
    status: "IN_TRANSIT",
  });
  await db.collection(BOOKINGS_COLLECTION).doc(returnReq.bookingId).update({
    status: "RETURN_IN_TRANSIT",
    updatedAt: now,
  });

  return { success: true, returnRequestId, status: "IN_TRANSIT" };
});

// 17. GENERATE RETURN CHALLENGE (INDEPENDENT CREDENTIALS)
export const generateReturnChallenge = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const returnRequestId = requireNonEmptyString(request.data?.returnRequestId, "returnRequestId");
  await verifyUserAccountActive(callerUid);

  const reqDoc = await db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId).get();
  if (!reqDoc.exists) {
    throw new HttpsError("not-found", "Return request not found.");
  }
  const returnReq = reqDoc.data() as ReturnRequest;

  const isAuthorizedActor =
    returnReq.customerId === callerUid ||
    returnReq.vendorId === callerUid ||
    returnReq.assignedStaffId === callerUid ||
    (await isCallerActiveAdmin(request));
  if (!isAuthorizedActor) {
    throw new HttpsError("permission-denied", "Only authorized return participants or staff can generate return challenge.");
  }

  if (!["PENDING", "APPROVED", "SCHEDULED", "IN_TRANSIT"].includes(returnReq.status)) {
    throw new HttpsError("failed-precondition", `Return challenge cannot be generated in ${returnReq.status} state.`);
  }

  const qrToken = generateSecureToken();
  const plainOtp = generateRandomOtp();
  const salt = generateSecureToken();
  const otpHash = hashOtp(plainOtp, salt);
  const now = Date.now();
  const expiresAt = now + 20 * 60 * 1000;

  const challenge: ReturnChallenge = {
    bookingId: returnReq.bookingId,
    returnRequestId,
    qrToken,
    otpHash,
    salt,
    expiresAt,
    maxAttempts: 5,
    attemptCount: 0,
    isUsed: false,
    createdAt: now,
  };

  await db.collection(RETURN_CHALLENGES_COLLECTION).doc(returnRequestId).set(challenge);

  // Return plain OTP strictly to the borrower/customer; owner/staff only scans QR and verifies entered OTP.
  const response: Record<string, any> = {
    success: true,
    returnRequestId,
    qrToken,
    expiresAt,
  };
  if (callerUid === returnReq.customerId) {
    response.customerReturnOtp = plainOtp;
  }
  return response;
});

// 18. SCAN RETURN QR
export const scanReturnQR = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const returnRequestId = requireNonEmptyString(request.data?.returnRequestId, "returnRequestId");
  const qrToken = requireNonEmptyString(request.data?.qrToken, "qrToken");
  await verifyUserAccountActive(callerUid);

  const reqDoc = await db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId).get();
  if (!reqDoc.exists) {
    throw new HttpsError("not-found", "Return request not found.");
  }
  const returnReq = reqDoc.data() as ReturnRequest;
  const isAuthorizedScanner =
    returnReq.vendorId === callerUid ||
    returnReq.assignedStaffId === callerUid ||
    (await isCallerActiveAdmin(request));
  if (!isAuthorizedScanner) {
    throw new HttpsError("permission-denied", "Only the owner, assigned pickup staff, or admin can scan return QR.");
  }

  const chDoc = await db.collection(RETURN_CHALLENGES_COLLECTION).doc(returnRequestId).get();
  if (!chDoc.exists) {
    throw new HttpsError("not-found", "Return challenge not found.");
  }
  const ch = chDoc.data() as ReturnChallenge;
  if (ch.isUsed || Date.now() > ch.expiresAt || ch.qrToken !== qrToken) {
    throw new HttpsError("permission-denied", "Invalid or expired return QR token.");
  }
  return { valid: true, bookingId: ch.bookingId, returnRequestId };
});

// 19. VERIFY RETURN OTP
export const verifyReturnOTP = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const returnRequestId = requireNonEmptyString(request.data?.returnRequestId, "returnRequestId");
  const enteredOtp = requireNonEmptyString(request.data?.enteredOtp, "enteredOtp");
  await verifyUserAccountActive(callerUid);

  const reqDoc = await db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId).get();
  if (!reqDoc.exists) {
    throw new HttpsError("not-found", "Return request not found.");
  }
  const returnReq = reqDoc.data() as ReturnRequest;
  const isAuthorizedVerifier =
    returnReq.vendorId === callerUid ||
    returnReq.assignedStaffId === callerUid ||
    (await isCallerActiveAdmin(request));
  if (!isAuthorizedVerifier) {
    throw new HttpsError("permission-denied", "Only the owner, assigned pickup staff, or admin can verify return OTP.");
  }

  const chDoc = await db.collection(RETURN_CHALLENGES_COLLECTION).doc(returnRequestId).get();
  if (!chDoc.exists) {
    throw new HttpsError("not-found", "Return challenge not found.");
  }
  const ch = chDoc.data() as ReturnChallenge;
  if (ch.isUsed) {
    throw new HttpsError("failed-precondition", "Return challenge has already been used.");
  }
  if (Date.now() > ch.expiresAt) {
    throw new HttpsError("failed-precondition", "Return challenge has expired.");
  }
  if (ch.attemptCount >= ch.maxAttempts) {
    throw new HttpsError("resource-exhausted", "Maximum return verification attempts exceeded.");
  }
  const enteredHash = hashOtp(enteredOtp, ch.salt);
  const isValid = otpHashesEqual(enteredHash, ch.otpHash);
  await db.collection(RETURN_CHALLENGES_COLLECTION).doc(returnRequestId).update({
    attemptCount: ch.attemptCount + 1,
  });
  return { verified: isValid, remainingAttempts: Math.max(0, ch.maxAttempts - (ch.attemptCount + 1)) };
});

// 20. CONFIRM RETURN RECEIPT (STOPS RENTAL CLOCK & COMPUTES OVERDUE)
export const confirmReturnReceipt = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const returnRequestId = requireNonEmptyString(request.data?.returnRequestId, "returnRequestId");
  const qrToken = requireNonEmptyString(request.data?.qrToken, "qrToken");
  const enteredOtp = requireNonEmptyString(request.data?.enteredOtp, "enteredOtp");
  await verifyUserAccountActive(callerUid);
  const isAdminCaller = await isCallerActiveAdmin(request);

  const reqDocRef = db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId);
  const chDocRef = db.collection(RETURN_CHALLENGES_COLLECTION).doc(returnRequestId);

  let bookingResult: any = null;
  let invalidCreds = false;
  let remainingAttempts = 0;

  await db.runTransaction(async (transaction) => {
    const [rDoc, chDoc] = await Promise.all([
      transaction.get(reqDocRef),
      transaction.get(chDocRef),
    ]);
    if (!rDoc.exists) {
      throw new HttpsError("not-found", "Return request not found.");
    }
    const returnReq = rDoc.data() as ReturnRequest;

    const isAuthorizedReceiver =
      returnReq.vendorId === callerUid ||
      returnReq.assignedStaffId === callerUid ||
      isAdminCaller;
    if (!isAuthorizedReceiver) {
      throw new HttpsError("permission-denied", "Only the owner, assigned pickup staff, or admin can confirm return receipt.");
    }

    if (returnReq.status === "RECEIVED" || returnReq.status === "INSPECTED" || returnReq.status === "COMPLETED") {
      throw new HttpsError("failed-precondition", `Return has already been received (status: ${returnReq.status}).`);
    }

    if (!chDoc.exists) {
      throw new HttpsError("not-found", "Return challenge not found.");
    }
    const ch = chDoc.data() as ReturnChallenge;
    if (ch.isUsed) {
      throw new HttpsError("failed-precondition", "Return challenge already completed.");
    }
    if (Date.now() > ch.expiresAt) {
      throw new HttpsError("failed-precondition", "Return challenge has expired.");
    }
    if (ch.attemptCount >= ch.maxAttempts) {
      throw new HttpsError("resource-exhausted", "Maximum return verification attempts exceeded. Regenerate return challenge.");
    }

    const enteredHash = hashOtp(enteredOtp, ch.salt);
    if (ch.qrToken !== qrToken || !otpHashesEqual(enteredHash, ch.otpHash)) {
      const nextAttempts = ch.attemptCount + 1;
      remainingAttempts = Math.max(0, ch.maxAttempts - nextAttempts);
      invalidCreds = true;
      transaction.update(chDocRef, { attemptCount: nextAttempts, updatedAt: Date.now() });
      return;
    }

    const bookingDocRef = db.collection(BOOKINGS_COLLECTION).doc(returnReq.bookingId);
    const reservationDocRef = db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(returnReq.bookingId);
    const [bDoc, resDoc] = await Promise.all([
      transaction.get(bookingDocRef),
      transaction.get(reservationDocRef),
    ]);
    if (!bDoc.exists) {
      throw new HttpsError("not-found", "Associated booking not found.");
    }
    const booking = bDoc.data()!;

    const now = Date.now();
    const actualHandoverAt = booking.actualHandoverAt || booking.createdAt;
    const rentalDueAt = booking.rentalDueAt || (actualHandoverAt + (booking.rentalDurationMs || 0));

    const returnReceivedAt = now;
    const actualRentalDurationMs = returnReceivedAt - actualHandoverAt;
    const rawOverdueDurationMs = Math.max(0, returnReceivedAt - rentalDueAt);

    let responsibleDelayParty: "CUSTOMER" | "VENDOR" | "PLATFORM" = "CUSTOMER";
    let lateFeePaise = 0;

    const requestedBeforeDue = returnReq.createdAt <= rentalDueAt;
    if (rawOverdueDurationMs > 0 && requestedBeforeDue && returnReq.returnMethod !== "customer_drop_off") {
      responsibleDelayParty = returnReq.returnMethod === "rentsphere_pickup" ? "PLATFORM" : "VENDOR";
      lateFeePaise = 0;
    } else if (rawOverdueDurationMs > (60 * 60 * 1000)) {
      const overdueHours = Math.ceil(rawOverdueDurationMs / (3600 * 1000));
      const hourlyLateFee = booking.pricingSnapshot?.rentalChargePaise
        ? Math.round(booking.pricingSnapshot.rentalChargePaise / 24)
        : 5000;
      lateFeePaise = overdueHours * hourlyLateFee;
    }

    const eventEntry = buildBookingEventRecord({
      bookingId: booking.id,
      itemId: booking.itemId,
      takerId: booking.takerId,
      ownerId: booking.ownerId,
      actorUid: callerUid,
      actorRole: isAdminCaller ? "ADMIN" : "RENTER",
      eventType: "RETURN_RECEIVED",
      fromStatus: booking.status,
      toStatus: "RETURN_RECEIVED",
      summary: `Return receipt verified via OTP+QR for "${booking.itemTitle}".`,
      metadata: { returnRequestId, overdueDurationMs: rawOverdueDurationMs, lateFeePaise, responsibleDelayParty },
    });

    transaction.update(bookingDocRef, {
      status: "RETURN_RECEIVED",
      returnReceivedAt,
      actualRentalDurationMs,
      overdueDurationMs: rawOverdueDurationMs,
      responsibleDelayParty,
      lateFeePaise,
      updatedAt: now,
    });

    transaction.update(reqDocRef, {
      status: "RECEIVED",
      returnReceivedAt,
      responsibleDelayParty,
    });

    if (resDoc.exists) {
      transaction.update(reservationDocRef, {
        status: "RETURN_RECEIVED",
        returnReceivedAt,
        updatedAt: now,
      });
    }

    transaction.update(chDocRef, { isUsed: true, usedAt: now, verifiedBy: callerUid });
    transaction.set(eventEntry.ref, eventEntry.data);

    bookingResult = {
      bookingId: booking.id,
      returnReceivedAt,
      actualRentalDurationMs,
      overdueDurationMs: rawOverdueDurationMs,
      lateFeePaise,
      responsibleDelayParty,
      takerId: booking.takerId,
      takerEmail: booking.takerEmail || "",
      itemTitle: booking.itemTitle || "",
    };
  });

  if (invalidCreds) {
    throw new HttpsError("permission-denied", `Invalid return QR or OTP credentials. Remaining attempts: ${remainingAttempts}.`);
  }

  if (bookingResult?.takerId) {
    await db.collection("notifications").add({
      bookingId: bookingResult.bookingId,
      recipientUid: bookingResult.takerId,
      recipientEmail: bookingResult.takerEmail || "",
      subject: `Return Received: ${bookingResult.itemTitle}`,
      body: `Physical return verified for "${bookingResult.itemTitle}". Pending return inspection before deposit settlement.`,
      eventType: "RETURN_COMPLETED",
      relatedEntityType: "BOOKING",
      relatedEntityId: bookingResult.bookingId,
      actionType: "OPEN_BORROWER_BOOKING",
      targetRole: "TAKER",
      timestamp: Date.now(),
      isRead: false,
    });
  }

  return { success: true, ...bookingResult };
});

// =========================================================================
// RETURN INSPECTION & DEPOSIT SETTLEMENT
// =========================================================================

// 21. SUBMIT RETURN INSPECTION
export const submitReturnInspection = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const returnRequestId = requireNonEmptyString(request.data?.returnRequestId, "returnRequestId");
  const { condition, missingAccessories, evidenceImages, vendorNotes, claimAmountPaise } = request.data || {};

  const reqRef = db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId);
  const reqDoc = await reqRef.get();
  if (!reqDoc.exists) {
    throw new HttpsError("not-found", "Return request not found.");
  }
  const returnReq = reqDoc.data() as ReturnRequest;

  const bookingDocRef = db.collection(BOOKINGS_COLLECTION).doc(returnReq.bookingId);
  const bookingDoc = await bookingDocRef.get();
  if (!bookingDoc.exists) {
    throw new HttpsError("not-found", "Associated booking not found.");
  }
  const booking = bookingDoc.data()!;

  const isAdminCaller = await isCallerActiveAdmin(request);
  if (booking.ownerId !== callerUid && !isAdminCaller) {
    throw new HttpsError("permission-denied", "Only the asset owner or an authorized administrator can submit a return inspection.");
  }

  if (returnReq.status !== "RECEIVED" && booking.status !== "RETURN_RECEIVED" && booking.status !== "RETURN_INSPECTION_PENDING") {
    throw new HttpsError("failed-precondition", `Return must be received before inspection (current return status: ${returnReq.status}, booking: ${booking.status}).`);
  }

  const existingInspection = await db.collection(RETURN_INSPECTIONS_COLLECTION)
    .where("returnRequestId", "==", returnRequestId)
    .limit(1)
    .get();
  if (!existingInspection.empty) {
    throw new HttpsError("already-exists", "An inspection has already been submitted for this return request.");
  }

  const validConditions: InspectionCondition[] = [
    "same_condition",
    "normal_wear",
    "minor_damage",
    "major_damage",
    "missing_parts",
  ];
  if (!validConditions.includes(condition)) {
    throw new HttpsError("invalid-argument", `Invalid condition: ${String(condition)}`);
  }

  const isDamageClaim = condition === "minor_damage" || condition === "major_damage" || condition === "missing_parts";
  const parsedClaim = typeof claimAmountPaise === "number" ? Math.floor(claimAmountPaise) : 0;
  if (parsedClaim < 0) {
    throw new HttpsError("invalid-argument", "claimAmountPaise cannot be negative.");
  }
  const totalDepositPaise = booking.pricingSnapshot?.securityDepositPaise || (booking.refundableDepositInr ? booking.refundableDepositInr * 100 : 0);
  if (isDamageClaim && parsedClaim > 0 && parsedClaim > totalDepositPaise && totalDepositPaise > 0) {
    throw new HttpsError("invalid-argument", `Claim amount (${parsedClaim} paise) cannot exceed security deposit (${totalDepositPaise} paise).`);
  }

  const finalClaimPaise = isDamageClaim ? parsedClaim : 0;
  const cleanEvidence = Array.isArray(evidenceImages) ? evidenceImages.filter((u) => typeof u === "string" && u.trim().length > 0) : [];
  const cleanMissing = Array.isArray(missingAccessories) ? missingAccessories.filter((m) => typeof m === "string" && m.trim().length > 0) : [];
  const cleanNotes = typeof vendorNotes === "string" ? vendorNotes.trim() : "";

  if (isDamageClaim && finalClaimPaise > 0 && cleanEvidence.length === 0 && cleanNotes.length === 0) {
    throw new HttpsError("invalid-argument", "Damage or missing-part claims require photographic evidence or detailed inspection notes.");
  }

  // Lookup pre-rental handover condition for comparison
  let beforeCondition = "UNKNOWN";
  let resolvedHandoverId = typeof booking.handoverRecordId === "string" ? booking.handoverRecordId : "";
  if (resolvedHandoverId) {
    const hDoc = await db.collection(HANDOVER_RECORDS_COLLECTION).doc(resolvedHandoverId).get();
    if (hDoc.exists) {
      beforeCondition = String(hDoc.data()?.productCondition || "UNKNOWN");
    }
  } else {
    const hSnap = await db.collection(HANDOVER_RECORDS_COLLECTION)
      .where("bookingId", "==", returnReq.bookingId)
      .limit(1)
      .get();
    if (!hSnap.empty) {
      resolvedHandoverId = hSnap.docs[0].id;
      beforeCondition = String(hSnap.docs[0].data()?.productCondition || "UNKNOWN");
    }
  }

  const now = Date.now();
  const inspectionRef = db.collection(RETURN_INSPECTIONS_COLLECTION).doc();
  const inspectionRecord: ReturnInspection = {
    id: inspectionRef.id,
    bookingId: returnReq.bookingId,
    returnRequestId,
    takerId: booking.takerId,
    customerId: booking.takerId,
    ownerId: booking.ownerId,
    vendorId: booking.ownerId,
    inspectedBy: callerUid,
    ...(resolvedHandoverId ? { handoverRecordId: resolvedHandoverId } : {}),
    beforeCondition,
    condition,
    conditionGrade: condition.toUpperCase(),
    evidenceImages: cleanEvidence,
    missingAccessories: cleanMissing,
    vendorNotes: cleanNotes,
    notes: cleanNotes,
    claimAmountPaise: finalClaimPaise,
    deductionPaise: finalClaimPaise,
    borrowerResponse: isDamageClaim && finalClaimPaise > 0 ? "PENDING" : "ACCEPTED",
    status: isDamageClaim ? "CLAIM_OPENED" : "PASSED",
    inspectedAt: now,
    createdAt: now,
  };

  await inspectionRef.set(inspectionRecord);

  if (isDamageClaim && finalClaimPaise > 0) {
    const claimRef = db.collection(DAMAGE_CLAIMS_COLLECTION).doc();
    await claimRef.set({
      id: claimRef.id,
      claimId: claimRef.id,
      bookingId: returnReq.bookingId,
      customerId: booking.takerId,
      takerId: booking.takerId,
      vendorId: booking.ownerId,
      ownerId: booking.ownerId,
      inspectionId: inspectionRef.id,
      amountPaise: finalClaimPaise,
      claimAmountPaise: finalClaimPaise,
      condition,
      reason: cleanNotes || `Return inspection condition: ${condition}`,
      evidenceImages: cleanEvidence,
      evidenceUrls: cleanEvidence,
      status: "OPEN",
      createdAt: now,
    });
  }

  await reqRef.update({ status: "INSPECTED" });
  await bookingDocRef.update({
    status: "RETURN_INSPECTED",
    inspectionId: inspectionRef.id,
    inspectionCondition: condition,
    hasDamageClaim: isDamageClaim && finalClaimPaise > 0,
    claimAmountPaise: finalClaimPaise,
    updatedAt: now,
  });

  const inspEvent = buildBookingEventRecord({
    bookingId: returnReq.bookingId,
    itemId: booking.itemId,
    takerId: booking.takerId,
    ownerId: booking.ownerId,
    actorUid: callerUid,
    actorRole: isAdminCaller ? "ADMIN" : "RENTER",
    eventType: "RETURN_INSPECTED",
    fromStatus: booking.status,
    toStatus: "RETURN_INSPECTED",
    summary: finalClaimPaise > 0
      ? `Return inspection logged (${condition}) with damage claim of ${finalClaimPaise} paise.`
      : `Return inspection passed (${condition}) with zero damage deduction.`,
    metadata: { inspectionId: inspectionRef.id, condition, claimAmountPaise: finalClaimPaise, beforeCondition },
  });
  await inspEvent.ref.set(inspEvent.data);

  await db.collection("notifications").add({
    bookingId: returnReq.bookingId,
    recipientUid: booking.takerId,
    recipientEmail: booking.takerEmail || "",
    subject: `Return Inspection Completed: ${booking.itemTitle || "Rental"}`,
    body: finalClaimPaise > 0
      ? `Owner submitted inspection (${condition}) proposing ${Math.round(finalClaimPaise / 100)} INR claim. Review or contest in Booking Details.`
      : `Owner confirmed good return condition (${condition}). Ready for security deposit settlement.`,
    eventType: "RETURN_INSPECTED",
    relatedEntityType: "BOOKING",
    relatedEntityId: returnReq.bookingId,
    actionType: "OPEN_RETURN_WORKFLOW",
    targetRole: "TAKER",
    timestamp: now,
    isRead: false,
  });

  return { success: true, inspection: inspectionRecord };
});

// 21B. BORROWER ACKNOWLEDGE OR CONTEST RETURN INSPECTION
export const respondToReturnInspection = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const inspectionId = requireNonEmptyString(request.data?.inspectionId, "inspectionId");
  const decisionRaw = requireNonEmptyString(request.data?.decision, "decision").toUpperCase();
  const notes = typeof request.data?.notes === "string" ? request.data.notes.trim() : "";

  if (decisionRaw !== "ACCEPTED" && decisionRaw !== "CONTESTED") {
    throw new HttpsError("invalid-argument", "decision must be ACCEPTED or CONTESTED.");
  }

  const inspRef = db.collection(RETURN_INSPECTIONS_COLLECTION).doc(inspectionId);
  const inspDoc = await inspRef.get();
  if (!inspDoc.exists) {
    throw new HttpsError("not-found", "Return inspection record not found.");
  }
  const insp = inspDoc.data() as ReturnInspection;
  const bookingRef = db.collection(BOOKINGS_COLLECTION).doc(insp.bookingId);
  const bDoc = await bookingRef.get();
  if (!bDoc.exists) {
    throw new HttpsError("not-found", "Associated booking not found.");
  }
  const booking = bDoc.data()!;
  if (booking.takerId !== callerUid && !(await isCallerActiveAdmin(request))) {
    throw new HttpsError("permission-denied", "Only the borrower can respond to this return inspection.");
  }
  if (booking.status === "COMPLETED" || booking.status === "COMPLETED_RETURNED") {
    throw new HttpsError("failed-precondition", "Cannot respond after booking settlement has completed.");
  }

  const now = Date.now();
  await inspRef.update({
    borrowerResponse: decisionRaw,
    borrowerResponseNotes: notes,
    borrowerRespondedAt: now,
    status: decisionRaw === "CONTESTED" ? "DISPUTED" : insp.status,
  });

  if (decisionRaw === "ACCEPTED" && booking.status === "RETURN_INSPECTED") {
    await bookingRef.update({
      status: "DEPOSIT_SETTLEMENT_PENDING",
      updatedAt: now,
    });
  }

  const ev = buildBookingEventRecord({
    bookingId: booking.id,
    itemId: booking.itemId,
    takerId: booking.takerId,
    ownerId: booking.ownerId,
    actorUid: callerUid,
    actorRole: "TAKER",
    eventType: `INSPECTION_${decisionRaw}`,
    fromStatus: booking.status,
    toStatus: decisionRaw === "ACCEPTED" ? "DEPOSIT_SETTLEMENT_PENDING" : booking.status,
    summary: `Borrower marked return inspection as ${decisionRaw}.${notes ? ` Notes: ${notes}` : ""}`,
    metadata: { inspectionId, decision: decisionRaw },
  });
  await ev.ref.set(ev.data);

  return { success: true, inspectionId, borrowerResponse: decisionRaw };
});

// 22. PROCESS DEPOSIT REFUND & SETTLEMENT
export const processDepositRefund = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");
  const isAdminCaller = await isCallerActiveAdmin(request);

  // Never permit settlement while an active dispute remains unresolved
  const openDisputesSnap = await db.collection(DISPUTES_COLLECTION)
    .where("bookingId", "==", bookingId)
    .where("status", "in", ["OPEN", "UNDER_REVIEW", "AWAITING_EVIDENCE"])
    .limit(1)
    .get();
  if (!openDisputesSnap.empty) {
    throw new HttpsError(
      "failed-precondition",
      "Deposit cannot be settled while an active dispute is unresolved. Resolve the dispute first."
    );
  }

  const bookingDocRef = db.collection(BOOKINGS_COLLECTION).doc(bookingId);
  const refundLedgerRef = db.collection(LEDGER_ENTRIES_COLLECTION).doc(`led_${bookingId}_DEPOSIT_REFUND`);
  const vendorPayoutRef = db.collection(LEDGER_ENTRIES_COLLECTION).doc(`led_${bookingId}_VENDOR_PAYOUT`);
  const reservationRef = db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(bookingId);
  const depositRef = db.collection(SECURITY_DEPOSITS_COLLECTION).doc(bookingId);

  let settlementResult: any = null;

  await db.runTransaction(async (transaction) => {
    const [bDoc, existingRefundDoc, resDoc, depDoc] = await Promise.all([
      transaction.get(bookingDocRef),
      transaction.get(refundLedgerRef),
      transaction.get(reservationRef),
      transaction.get(depositRef),
    ]);

    if (!bDoc.exists) {
      throw new HttpsError("not-found", "Booking not found.");
    }
    const booking = bDoc.data()!;

    if (booking.ownerId !== callerUid && !isAdminCaller) {
      throw new HttpsError("permission-denied", "Only the item owner or an authorized administrator can settle the deposit refund.");
    }

    if (existingRefundDoc.exists) {
      throw new HttpsError("already-exists", "Deposit refund has already been processed for this booking.");
    }

    if (booking.status === "DISPUTED" && !isAdminCaller) {
      throw new HttpsError("failed-precondition", "Disputed bookings can only be settled by an authorized administrator.");
    }

    const allowedSettlementStates = ["RETURN_INSPECTED", "DEPOSIT_SETTLEMENT_PENDING"];
    if (isAdminCaller) {
      allowedSettlementStates.push("DISPUTED");
    }
    if (!allowedSettlementStates.includes(booking.status)) {
      throw new HttpsError("failed-precondition", `Cannot process deposit refund for booking in ${booking.status} state.`);
    }

    const itemRef = db.collection(ITEMS_COLLECTION).doc(booking.itemId);
    const itemDoc = await transaction.get(itemRef);

    const totalDepositPaise = booking.pricingSnapshot?.securityDepositPaise || (booking.refundableDepositInr ? booking.refundableDepositInr * 100 : 0);
    const claimAmountPaise = booking.claimAmountPaise || 0;
    const lateFeePaise = booking.lateFeePaise || 0;

    const refundableAmountPaise = Math.max(0, totalDepositPaise - claimAmountPaise - lateFeePaise);
    const now = Date.now();

    transaction.set(refundLedgerRef, {
      id: refundLedgerRef.id,
      bookingId,
      type: "DEPOSIT_REFUND",
      amountPaise: refundableAmountPaise,
      actorUid: booking.takerId,
      sourceUid: "ESCROW",
      destinationUid: booking.takerId,
      status: "COMPLETED",
      referenceId: booking.id,
      notes: `Deposit refund processed by ${callerUid}. Total: ${totalDepositPaise}, Deductions: ${claimAmountPaise + lateFeePaise}`,
      createdAt: now,
    });

    const rentalChargePaise = booking.pricingSnapshot?.rentalChargePaise || 0;
    const platformCommissionPaise = booking.pricingSnapshot?.platformCommissionPaise || 0;
    const vendorEarningsPaise = Math.max(0, rentalChargePaise - platformCommissionPaise + claimAmountPaise);

    transaction.set(vendorPayoutRef, {
      id: vendorPayoutRef.id,
      bookingId,
      type: "VENDOR_PAYOUT",
      amountPaise: vendorEarningsPaise,
      actorUid: booking.ownerId,
      sourceUid: "ESCROW",
      destinationUid: booking.ownerId,
      status: "COMPLETED",
      referenceId: booking.id,
      notes: "Vendor payout recorded from rental settlement.",
      createdAt: now,
    });

    transaction.update(bookingDocRef, {
      status: "COMPLETED",
      refundedDepositPaise: refundableAmountPaise,
      vendorPayoutPaise: vendorEarningsPaise,
      settledAt: now,
      settledBy: callerUid,
      updatedAt: now,
    });

    if (resDoc.exists) {
      transaction.update(reservationRef, { status: "COMPLETED", updatedAt: now });
    }
    if (depDoc.exists) {
      transaction.update(depositRef, {
        refundedAmountPaise: refundableAmountPaise,
        deductedAmountPaise: Math.min(totalDepositPaise, claimAmountPaise + lateFeePaise),
        status: refundableAmountPaise > 0 ? "REFUNDED" : "SETTLED_DEDUCTED",
        updatedAt: now,
      });
    }
    if (itemDoc.exists) {
      const item = itemDoc.data()!;
      const qty = typeof booking.quantity === "number" ? booking.quantity : 1;
      const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
      const reservedStock = typeof item.reservedStock === "number" ? item.reservedStock : 0;
      const activeRentalStock = Math.max(0, (typeof item.activeRentalStock === "number" ? item.activeRentalStock : qty) - qty);
      const underMaintenanceStock = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
      const damagedUnavailableStock = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
      const availableStock = Math.max(0, totalStock - reservedStock - activeRentalStock - underMaintenanceStock - damagedUnavailableStock);
      transaction.update(itemRef, {
        activeRentalStock,
        availableStock,
        updatedAt: now,
      });
    }

    settlementResult = {
      bookingId,
      refundedDepositPaise: refundableAmountPaise,
      vendorEarningsPaise,
      status: "COMPLETED",
    };
  });

  if (isAdminCaller) {
    await recordAuditLog(
      callerUid,
      (request.auth?.token?.email as string) || "",
      "admin",
      "PROCESS_DEPOSIT_SETTLEMENT",
      bookingId,
      "BOOKING",
      `Settled deposit refund (${settlementResult.refundedDepositPaise} paise) and owner payout (${settlementResult.vendorEarningsPaise} paise)`,
      settlementResult
    );
  }

  return { success: true, ...settlementResult };
});

// =========================================================================
// PHASE 12: AUTHORITATIVE DEPOSIT SETTLEMENT & DISPUTE ARBITRATION ENGINE
// =========================================================================

async function releaseBookingInventoryOnCompletion(
  transaction: FirebaseFirestore.Transaction,
  booking: Record<string, any>,
  markDamagedUnavailable: boolean,
  now: number
) {
  const resRef = db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(booking.id);
  const itemRef = db.collection(ITEMS_COLLECTION).doc(booking.itemId);
  const [resDoc, itemDoc] = await Promise.all([
    transaction.get(resRef),
    transaction.get(itemRef),
  ]);
  if (resDoc.exists) {
    transaction.update(resRef, { status: "COMPLETED", updatedAt: now });
  }
  if (itemDoc.exists) {
    const item = itemDoc.data()!;
    const qty = typeof booking.quantity === "number" ? booking.quantity : 1;
    const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
    const reservedStock = typeof item.reservedStock === "number" ? item.reservedStock : 0;
    const activeRentalStock = Math.max(0, (typeof item.activeRentalStock === "number" ? item.activeRentalStock : qty) - qty);
    const underMaintenanceStock = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
    const existingDamaged = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
    const damagedUnavailableStock = markDamagedUnavailable ? existingDamaged + qty : existingDamaged;
    const availableStock = Math.max(0, totalStock - reservedStock - activeRentalStock - underMaintenanceStock - damagedUnavailableStock);
    transaction.update(itemRef, {
      activeRentalStock,
      damagedUnavailableStock,
      availableStock,
      updatedAt: now,
    });
  }
}

// 22B. SETTLE SECURITY DEPOSIT (SUPPORTS REAL GATEWAY REFUNDS + DISPUTE GUARD)
export const settleSecurityDeposit = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");
  const idempotencyKeyInput = typeof request.data?.idempotencyKey === "string" && request.data.idempotencyKey.trim()
    ? request.data.idempotencyKey.trim()
    : `settle_${bookingId}`;
  const isAdminCaller = await isCallerActiveAdmin(request);

  const [bookingDoc, openDisputesSnap, existingSettlementDoc, capturedPaySnap, resolvedDisputeSnap] = await Promise.all([
    db.collection(BOOKINGS_COLLECTION).doc(bookingId).get(),
    db.collection(DISPUTES_COLLECTION)
      .where("bookingId", "==", bookingId)
      .where("status", "in", ["OPEN", "UNDER_REVIEW", "AWAITING_EVIDENCE"])
      .limit(1)
      .get(),
    db.collection(LEDGER_ENTRIES_COLLECTION).doc(`led_${bookingId}_DEPOSIT_REFUND`).get(),
    db.collection(PAYMENTS_COLLECTION)
      .where("bookingId", "==", bookingId)
      .where("status", "in", ["CAPTURED", "PARTIALLY_REFUNDED"])
      .limit(1)
      .get(),
    db.collection(DISPUTES_COLLECTION)
      .where("bookingId", "==", bookingId)
      .where("status", "==", "RESOLVED")
      .limit(1)
      .get(),
  ]);

  if (!bookingDoc.exists) {
    throw new HttpsError("not-found", "Booking not found.");
  }
  const booking = bookingDoc.data()!;

  if (booking.ownerId !== callerUid && !isAdminCaller) {
    throw new HttpsError("permission-denied", "Only the item owner or an authorized administrator can settle the deposit.");
  }
  if (!openDisputesSnap.empty) {
    throw new HttpsError(
      "failed-precondition",
      "Security deposit is locked while an active dispute is unresolved."
    );
  }
  if (booking.status === "COMPLETED" || booking.status === "COMPLETED_RETURNED" || existingSettlementDoc.exists) {
    return {
      success: true,
      bookingId,
      status: booking.status,
      refundedDepositPaise: booking.refundedDepositPaise || 0,
      vendorEarningsPaise: booking.vendorPayoutPaise || 0,
      idempotentReplay: true,
    };
  }
  if (!["RETURN_INSPECTED", "DEPOSIT_SETTLEMENT_PENDING"].includes(booking.status)) {
    throw new HttpsError("failed-precondition", `Cannot settle security deposit while booking is ${booking.status}.`);
  }

  const totalDepositPaise = Math.max(
    0,
    Math.floor(Number(booking.pricingSnapshot?.securityDepositPaise ?? (booking.refundableDepositInr || 0) * 100))
  );
  const resolvedDispute = !resolvedDisputeSnap.empty ? resolvedDisputeSnap.docs[0].data() : null;
  const approvedDamagePaise = resolvedDispute && typeof resolvedDispute.approvedDeductionPaise === "number"
    ? Math.max(0, Math.floor(resolvedDispute.approvedDeductionPaise))
    : Math.max(0, Math.floor(Number(booking.claimAmountPaise || 0)));
  const lateFeePaise = Math.max(0, Math.floor(Number(booking.lateFeePaise || 0)));
  const totalDeductionPaise = Math.min(totalDepositPaise, approvedDamagePaise + lateFeePaise);
  const refundableAmountPaise = Math.max(0, totalDepositPaise - totalDeductionPaise);

  const onlinePayDoc = !capturedPaySnap.empty ? capturedPaySnap.docs[0] : null;
  const onlinePay = onlinePayDoc?.data();

  // Execute real payment gateway refund BEFORE transaction when an online captured payment exists and refund > 0
  let gatewayRefundRecord: {
    refundId: string;
    gatewayRefundId: string;
    status: "PROCESSED" | "PENDING";
  } | null = null;

  if (onlinePay && onlinePay.gatewayPaymentId && refundableAmountPaise > 0) {
    const capturedPaise = Number(onlinePay.capturedAmountPaise || onlinePay.amountPaise || 0);
    const alreadyRefundedPaise = Number(onlinePay.refundedAmountPaise || 0);
    const remainingGatewayRefundable = Math.max(0, capturedPaise - alreadyRefundedPaise);
    const gatewayRefundAmount = Math.min(refundableAmountPaise, remainingGatewayRefundable);

    if (gatewayRefundAmount > 0) {
      const deterministicRefundId = `ref_dep_${bookingId}`;
      const existingRefSnap = await db.collection(REFUNDS_COLLECTION).doc(deterministicRefundId).get();
      if (existingRefSnap.exists) {
        const existingRef = existingRefSnap.data()!;
        gatewayRefundRecord = {
          refundId: deterministicRefundId,
          gatewayRefundId: existingRef.gatewayRefundId,
          status: existingRef.status === "PROCESSED" ? "PROCESSED" : "PENDING",
        };
      } else {
        const provider = getActivePaymentProvider();
        const gwRes = await provider.createRefund({
          gatewayPaymentId: onlinePay.gatewayPaymentId,
          amountPaise: gatewayRefundAmount,
          idempotencyKey: idempotencyKeyInput,
          notes: { bookingId, reason: "Security deposit return settlement" },
        });
        gatewayRefundRecord = {
          refundId: deterministicRefundId,
          gatewayRefundId: gwRes.gatewayRefundId,
          status: gwRes.status === "processed" ? "PROCESSED" : "PENDING",
        };
      }
    }
  }

  const now = Date.now();
  const isRefundVerifiedComplete =
    refundableAmountPaise === 0 ||
    !onlinePay ||
    !onlinePay.gatewayPaymentId ||
    gatewayRefundRecord?.status === "PROCESSED";
  const nextBookingStatus = isRefundVerifiedComplete ? "COMPLETED" : "DEPOSIT_SETTLEMENT_PENDING";
  const markDamaged = booking.inspectionCondition === "major_damage" || booking.inspectionCondition === "missing_parts";

  const bookingRef = db.collection(BOOKINGS_COLLECTION).doc(bookingId);
  const depositRef = db.collection(SECURITY_DEPOSITS_COLLECTION).doc(bookingId);
  const refundLedgerRef = db.collection(LEDGER_ENTRIES_COLLECTION).doc(`led_${bookingId}_DEPOSIT_REFUND`);
  const vendorPayoutRef = db.collection(LEDGER_ENTRIES_COLLECTION).doc(`led_${bookingId}_VENDOR_PAYOUT`);

  const rentalChargePaise = Math.max(0, Math.floor(Number(booking.pricingSnapshot?.rentalChargePaise || 0)));
  const platformCommissionPaise = Math.max(0, Math.floor(Number(booking.pricingSnapshot?.platformCommissionPaise || 0)));
  const vendorEarningsPaise = Math.max(0, rentalChargePaise - platformCommissionPaise + totalDeductionPaise);

  await db.runTransaction(async (tx) => {
    const [freshB, depDoc, retReqSnap] = await Promise.all([
      tx.get(bookingRef),
      tx.get(depositRef),
      booking.activeReturnRequestId
        ? tx.get(db.collection(RETURN_REQUESTS_COLLECTION).doc(booking.activeReturnRequestId))
        : Promise.resolve(null),
    ]);
    if (!freshB.exists) throw new HttpsError("not-found", "Booking missing.");

    let paySnapshot: FirebaseFirestore.DocumentSnapshot | null = null;
    if (onlinePayDoc) {
      paySnapshot = await tx.get(onlinePayDoc.ref);
    }
    let refDocRef: FirebaseFirestore.DocumentReference | null = null;
    let refSnap: FirebaseFirestore.DocumentSnapshot | null = null;
    if (gatewayRefundRecord) {
      refDocRef = db.collection(REFUNDS_COLLECTION).doc(gatewayRefundRecord.refundId);
      refSnap = await tx.get(refDocRef);
    }

    if (isRefundVerifiedComplete) {
      await releaseBookingInventoryOnCompletion(tx, booking, markDamaged, now);
    }

    if (gatewayRefundRecord && refDocRef && refSnap) {
      if (!refSnap.exists && onlinePay) {
        tx.set(refDocRef, {
          id: gatewayRefundRecord.refundId,
          paymentId: onlinePay.id,
          bookingId,
          takerId: booking.takerId,
          ownerId: booking.ownerId,
          gatewayRefundId: gatewayRefundRecord.gatewayRefundId,
          gatewayPaymentId: onlinePay.gatewayPaymentId,
          amountPaise: refundableAmountPaise,
          currency: "INR",
          reason: "Security deposit return settlement",
          idempotencyKey: idempotencyKeyInput,
          status: gatewayRefundRecord.status,
          initiatedBy: callerUid,
          createdAt: now,
          processedAt: gatewayRefundRecord.status === "PROCESSED" ? now : null,
          updatedAt: now,
        });
      }
      if (gatewayRefundRecord.status === "PROCESSED" && paySnapshot?.exists) {
        const curPay = paySnapshot.data()!;
        const cap = Number(curPay.capturedAmountPaise || curPay.amountPaise || 0);
        const nextTotal = Number(curPay.refundedAmountPaise || 0) + refundableAmountPaise;
        tx.update(paySnapshot.ref, {
          refundedAmountPaise: nextTotal,
          refundStatus: "PROCESSED",
          status: nextTotal >= cap ? "REFUNDED" : "PARTIALLY_REFUNDED",
          updatedAt: now,
        });
      } else if (gatewayRefundRecord.status === "PENDING" && paySnapshot?.exists) {
        tx.update(paySnapshot.ref, {
          refundStatus: "PENDING",
          status: "REFUND_PENDING",
          updatedAt: now,
        });
      }
    }

    if (isRefundVerifiedComplete) {
      tx.set(refundLedgerRef, {
        id: refundLedgerRef.id,
        bookingId,
        type: "DEPOSIT_REFUND",
        amountPaise: refundableAmountPaise,
        actorUid: booking.takerId,
        sourceUid: "SECURITY_DEPOSIT_LIABILITY",
        destinationUid: booking.takerId,
        status: "COMPLETED",
        referenceId: gatewayRefundRecord?.gatewayRefundId || bookingId,
        notes: `Verified deposit settlement. Total: ${totalDepositPaise}, Deductions: ${totalDeductionPaise}`,
        createdAt: now,
      });

      tx.set(vendorPayoutRef, {
        id: vendorPayoutRef.id,
        bookingId,
        type: "VENDOR_PAYOUT",
        amountPaise: vendorEarningsPaise,
        actorUid: booking.ownerId,
        sourceUid: "PLATFORM_CLEARING",
        destinationUid: booking.ownerId,
        status: "COMPLETED",
        referenceId: bookingId,
        notes: "Owner rental earnings + verified damage/late deductions.",
        createdAt: now,
      });
    }

    if (depDoc.exists) {
      tx.update(depositRef, {
        refundedAmountPaise: isRefundVerifiedComplete ? refundableAmountPaise : 0,
        deductedAmountPaise: totalDeductionPaise,
        status: isRefundVerifiedComplete
          ? (refundableAmountPaise > 0 ? "REFUNDED" : "FORFEITED_TO_DAMAGE")
          : "REFUND_PENDING",
        updatedAt: now,
      });
    }

    if (retReqSnap && retReqSnap.exists && isRefundVerifiedComplete) {
      tx.update(retReqSnap.ref, { status: "COMPLETED" });
    }

    tx.update(bookingRef, {
      status: nextBookingStatus,
      refundedDepositPaise: isRefundVerifiedComplete ? refundableAmountPaise : 0,
      vendorPayoutPaise: vendorEarningsPaise,
      settledAt: isRefundVerifiedComplete ? now : null,
      settledBy: callerUid,
      updatedAt: now,
    });

    const settleEv = buildBookingEventRecord({
      bookingId,
      itemId: booking.itemId,
      takerId: booking.takerId,
      ownerId: booking.ownerId,
      actorUid: callerUid,
      actorRole: isAdminCaller ? "ADMIN" : "RENTER",
      eventType: isRefundVerifiedComplete ? "DEPOSIT_SETTLED" : "DEPOSIT_REFUND_INITIATED",
      fromStatus: booking.status,
      toStatus: nextBookingStatus,
      summary: isRefundVerifiedComplete
        ? `Deposit settled (${refundableAmountPaise} paise refunded, ${totalDeductionPaise} paise deducted).`
        : `Gateway refund initiated (${refundableAmountPaise} paise); awaiting provider confirmation.`,
      metadata: {
        refundableAmountPaise,
        totalDeductionPaise,
        vendorEarningsPaise,
        gatewayRefundId: gatewayRefundRecord?.gatewayRefundId || null,
        refundStatus: gatewayRefundRecord?.status || "OFFLINE_SETTLED",
      },
    });
    tx.set(settleEv.ref, settleEv.data);
  });

  await Promise.all([
    db.collection("notifications").add({
      bookingId,
      recipientUid: booking.takerId,
      recipientEmail: booking.takerEmail || "",
      subject: isRefundVerifiedComplete ? "Security Deposit Settled" : "Deposit Refund Initiated",
      body: isRefundVerifiedComplete
        ? `Deposit settlement completed: ₹${Math.round(refundableAmountPaise / 100)} refunded (deductions: ₹${Math.round(totalDeductionPaise / 100)}).`
        : `Deposit refund of ₹${Math.round(refundableAmountPaise / 100)} is pending gateway confirmation.`,
      eventType: "DEPOSIT_SETTLEMENT",
      timestamp: now,
      isRead: false,
    }),
    db.collection("notifications").add({
      bookingId,
      recipientUid: booking.ownerId,
      recipientEmail: booking.ownerEmail || "",
      subject: "Booking Settlement Recorded",
      body: `Settlement processed for "${booking.itemTitle || "Booking"}". Eligible earnings updated.`,
      eventType: "DEPOSIT_SETTLEMENT",
      timestamp: now,
      isRead: false,
    }),
  ]);

  return {
    success: true,
    bookingId,
    status: nextBookingStatus,
    refundedDepositPaise: isRefundVerifiedComplete ? refundableAmountPaise : 0,
    pendingRefundPaise: isRefundVerifiedComplete ? 0 : refundableAmountPaise,
    deductedAmountPaise: totalDeductionPaise,
    vendorEarningsPaise,
    refundId: gatewayRefundRecord?.refundId || null,
    gatewayRefundId: gatewayRefundRecord?.gatewayRefundId || null,
    refundStatus: gatewayRefundRecord?.status || (refundableAmountPaise > 0 ? "COMPLETED" : "ZERO_REFUND"),
  };
});

// 23. CREATE DISPUTE (BORROWER OR OWNER)
export const createDispute = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");
  const reason = requireNonEmptyString(request.data?.reason, "reason");
  const description = typeof request.data?.description === "string" && request.data.description.trim()
    ? request.data.description.trim()
    : reason;
  const categoryRaw = typeof request.data?.category === "string"
    ? request.data.category.trim().toUpperCase()
    : "DAMAGE_CLAIM";
  const validCategories = ["DAMAGE_CLAIM", "MISSING_PARTS", "LATE_FEE", "ITEM_NOT_AS_DESCRIBED", "RETURN_DELAY", "OTHER"];
  if (!validCategories.includes(categoryRaw)) {
    throw new HttpsError("invalid-argument", `Invalid dispute category: ${categoryRaw}`);
  }
  const evidenceImages = Array.isArray(request.data?.evidenceImages)
    ? request.data.evidenceImages.filter((u: any) => typeof u === "string" && u.trim().length > 0).map((u: string) => u.trim())
    : [];

  const bookingRef = db.collection(BOOKINGS_COLLECTION).doc(bookingId);
  const isAdminCaller = await isCallerActiveAdmin(request);
  await verifyUserAccountActive(callerUid);

  const bDoc = await bookingRef.get();
  if (!bDoc.exists) {
    throw new HttpsError("not-found", "Booking not found.");
  }
  const booking = bDoc.data()!;
  const isTaker = booking.takerId === callerUid;
  const isOwner = booking.ownerId === callerUid;
  if (!isTaker && !isOwner && !isAdminCaller) {
    throw new HttpsError("permission-denied", "Only booking participants or admins can raise a dispute.");
  }

  const disputableStatuses = [
    "ACTIVE_IN_USE",
    "RETURN_REQUESTED",
    "RETURN_SCHEDULED",
    "RETURN_IN_TRANSIT",
    "RETURN_RECEIVED",
    "RETURN_INSPECTION_PENDING",
    "RETURN_INSPECTED",
    "DEPOSIT_SETTLEMENT_PENDING",
    "DISPUTED",
  ];
  if (!disputableStatuses.includes(booking.status)) {
    throw new HttpsError("failed-precondition", `Cannot open a dispute for booking in ${booking.status} state.`);
  }

  const existingOpen = await db.collection(DISPUTES_COLLECTION)
    .where("bookingId", "==", bookingId)
    .where("status", "in", ["OPEN", "UNDER_REVIEW", "AWAITING_EVIDENCE"])
    .limit(1)
    .get();
  if (!existingOpen.empty) {
    throw new HttpsError("already-exists", "An active dispute is already open for this booking.");
  }

  const totalDepositPaise = Math.max(
    0,
    Math.floor(Number(booking.pricingSnapshot?.securityDepositPaise ?? (booking.refundableDepositInr || 0) * 100))
  );
  const disputedAmountRaw = request.data?.disputedAmountPaise ?? booking.claimAmountPaise ?? 0;
  const disputedAmountPaise = Math.max(0, Math.floor(Number(disputedAmountRaw)));
  if (!Number.isFinite(disputedAmountPaise) || (totalDepositPaise > 0 && disputedAmountPaise > totalDepositPaise)) {
    throw new HttpsError("invalid-argument", `disputedAmountPaise (${disputedAmountPaise}) cannot exceed security deposit (${totalDepositPaise}).`);
  }

  const now = Date.now();
  const disputeRef = db.collection(DISPUTES_COLLECTION).doc();
  const actorRole: "TAKER" | "RENTER" | "ADMIN" = isTaker ? "TAKER" : isOwner ? "RENTER" : "ADMIN";

  const initialEvidence: DisputeEvidenceEntry[] = [
    {
      id: `ev_${now}`,
      submittedByUid: callerUid,
      submittedByRole: actorRole,
      notes: description,
      evidenceImages,
      createdAt: now,
    },
  ];

  const disputeDoc: DisputeRecord = {
    id: disputeRef.id,
    bookingId,
    itemId: booking.itemId || "",
    itemTitle: booking.itemTitle || "",
    takerId: booking.takerId,
    customerId: booking.takerId,
    ownerId: booking.ownerId,
    vendorId: booking.ownerId,
    ...(booking.activeReturnRequestId ? { returnRequestId: booking.activeReturnRequestId } : {}),
    ...(booking.inspectionId ? { inspectionId: booking.inspectionId } : {}),
    raisedByUid: callerUid,
    raisedByRole: actorRole,
    category: categoryRaw as DisputeRecord["category"],
    reason,
    description,
    claimedAmountPaise: disputedAmountPaise,
    disputedAmountPaise,
    evidenceImages,
    evidenceEntries: initialEvidence,
    status: "OPEN",
    createdAt: now,
    updatedAt: now,
  };

  await db.runTransaction(async (tx) => {
    const depRef = db.collection(SECURITY_DEPOSITS_COLLECTION).doc(bookingId);
    const inspRef = booking.inspectionId
      ? db.collection(RETURN_INSPECTIONS_COLLECTION).doc(booking.inspectionId)
      : null;
    const [depSnap, inspSnap] = await Promise.all([
      tx.get(depRef),
      inspRef ? tx.get(inspRef) : Promise.resolve(null),
    ]);

    tx.set(disputeRef, disputeDoc);
    tx.update(bookingRef, {
      status: "DISPUTED",
      activeDisputeId: disputeRef.id,
      updatedAt: now,
    });
    if (depSnap.exists) {
      tx.update(depRef, { status: "DISPUTED", updatedAt: now });
    }
    if (inspSnap && inspSnap.exists) {
      tx.update(inspSnap.ref, { status: "DISPUTED" });
    }
    const ev = buildBookingEventRecord({
      bookingId,
      itemId: booking.itemId,
      takerId: booking.takerId,
      ownerId: booking.ownerId,
      actorUid: callerUid,
      actorRole,
      eventType: "DISPUTE_OPENED",
      fromStatus: booking.status,
      toStatus: "DISPUTED",
      summary: `Dispute opened (${categoryRaw}): ${reason}`,
      metadata: { disputeId: disputeRef.id, disputedAmountPaise },
    });
    tx.set(ev.ref, ev.data);
  });

  await Promise.all([
    db.collection("notifications").add({
      bookingId,
      recipientUid: booking.takerId,
      recipientEmail: booking.takerEmail || "",
      subject: `Dispute Opened: ${booking.itemTitle || "Booking"}`,
      body: `A dispute (${categoryRaw}) was opened for "${booking.itemTitle || bookingId}". Deposit deductions are frozen pending arbitration.`,
      eventType: "DISPUTE_OPENED",
      timestamp: now,
      isRead: false,
    }),
    db.collection("notifications").add({
      bookingId,
      recipientUid: booking.ownerId,
      recipientEmail: booking.ownerEmail || "",
      subject: `Dispute Opened: ${booking.itemTitle || "Booking"}`,
      body: `A dispute (${categoryRaw}) was opened for "${booking.itemTitle || bookingId}". Submit evidence and response for admin review.`,
      eventType: "DISPUTE_OPENED",
      timestamp: now,
      isRead: false,
    }),
  ]);

  return { success: true, disputeId: disputeRef.id, dispute: disputeDoc };
});

// 24. SUBMIT DISPUTE EVIDENCE
export const submitDisputeEvidence = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const disputeId = requireNonEmptyString(request.data?.disputeId, "disputeId");
  const notes = requireNonEmptyString(request.data?.notes, "notes");
  const evidenceImages = Array.isArray(request.data?.evidenceImages)
    ? request.data.evidenceImages.filter((u: any) => typeof u === "string" && u.trim().length > 0).map((u: string) => u.trim())
    : [];

  const disputeRef = db.collection(DISPUTES_COLLECTION).doc(disputeId);
  const isAdminCaller = await isCallerActiveAdmin(request);

  const dDoc = await disputeRef.get();
  if (!dDoc.exists) {
    throw new HttpsError("not-found", "Dispute not found.");
  }
  const dispute = dDoc.data() as DisputeRecord;

  const isTaker = dispute.takerId === callerUid;
  const isOwner = dispute.ownerId === callerUid;
  if (!isTaker && !isOwner && !isAdminCaller) {
    throw new HttpsError("permission-denied", "Only dispute participants or admins can submit evidence.");
  }
  if (dispute.status === "RESOLVED") {
    throw new HttpsError("failed-precondition", "Cannot add evidence to an already resolved dispute.");
  }

  const now = Date.now();
  const actorRole: "TAKER" | "RENTER" | "ADMIN" = isTaker ? "TAKER" : isOwner ? "RENTER" : "ADMIN";
  const newEntry: DisputeEvidenceEntry = {
    id: `ev_${now}_${Math.floor(Math.random() * 1000)}`,
    submittedByUid: callerUid,
    submittedByRole: actorRole,
    notes,
    evidenceImages,
    createdAt: now,
  };

  const mergedEntries = [...(Array.isArray(dispute.evidenceEntries) ? dispute.evidenceEntries : []), newEntry];
  const mergedImages = Array.from(new Set([...(dispute.evidenceImages || []), ...evidenceImages]));

  await disputeRef.update({
    evidenceEntries: mergedEntries,
    evidenceImages: mergedImages,
    status: dispute.status === "OPEN" ? "UNDER_REVIEW" : dispute.status,
    updatedAt: now,
  });

  return { success: true, disputeId, entry: newEntry, evidenceCount: mergedEntries.length };
});

// 25. RESPOND TO DISPUTE (OPPOSING PARTY FORMAL RESPONSE)
export const respondToDispute = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const disputeId = requireNonEmptyString(request.data?.disputeId, "disputeId");
  const responseText = requireNonEmptyString(request.data?.response, "response");
  const evidenceImages = Array.isArray(request.data?.evidenceImages)
    ? request.data.evidenceImages.filter((u: any) => typeof u === "string" && u.trim().length > 0).map((u: string) => u.trim())
    : [];

  const disputeRef = db.collection(DISPUTES_COLLECTION).doc(disputeId);
  const dDoc = await disputeRef.get();
  if (!dDoc.exists) {
    throw new HttpsError("not-found", "Dispute not found.");
  }
  const dispute = dDoc.data() as DisputeRecord;

  const isTaker = dispute.takerId === callerUid;
  const isOwner = dispute.ownerId === callerUid;
  if (!isTaker && !isOwner) {
    throw new HttpsError("permission-denied", "Only the borrower or owner on this booking can respond to the dispute.");
  }
  if (dispute.status === "RESOLVED") {
    throw new HttpsError("failed-precondition", "Dispute has already been resolved.");
  }

  const now = Date.now();
  const actorRole: "TAKER" | "RENTER" = isTaker ? "TAKER" : "RENTER";
  const respEntry: DisputeEvidenceEntry = {
    id: `resp_${now}`,
    submittedByUid: callerUid,
    submittedByRole: actorRole,
    notes: `[Formal Response] ${responseText}`,
    evidenceImages,
    createdAt: now,
  };

  const mergedEntries = [...(Array.isArray(dispute.evidenceEntries) ? dispute.evidenceEntries : []), respEntry];
  const mergedImages = Array.from(new Set([...(dispute.evidenceImages || []), ...evidenceImages]));

  const updateFields: Record<string, any> = {
    evidenceEntries: mergedEntries,
    evidenceImages: mergedImages,
    status: "UNDER_REVIEW",
    respondedAt: now,
    updatedAt: now,
  };
  if (isTaker) {
    updateFields.borrowerResponse = responseText;
  } else {
    updateFields.ownerResponse = responseText;
  }

  await disputeRef.update(updateFields);

  const ev = buildBookingEventRecord({
    bookingId: dispute.bookingId,
    itemId: dispute.itemId,
    takerId: dispute.takerId,
    ownerId: dispute.ownerId,
    actorUid: callerUid,
    actorRole,
    eventType: "DISPUTE_RESPONDED",
    fromStatus: "DISPUTED",
    toStatus: "DISPUTED",
    summary: `${actorRole === "TAKER" ? "Borrower" : "Owner"} responded to dispute: ${responseText}`,
    metadata: { disputeId },
  });
  await ev.ref.set(ev.data);

  return { success: true, disputeId, status: "UNDER_REVIEW" };
});

// 26. RESOLVE DISPUTE (ADMIN ARBITRATION ONLY)
export const resolveDispute = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const isAdminCaller = await isCallerActiveAdmin(request);
  if (!isAdminCaller) {
    throw new HttpsError("permission-denied", "Only authorized platform administrators can arbitrate and resolve disputes.");
  }

  const disputeId = requireNonEmptyString(request.data?.disputeId, "disputeId");
  const decisionRaw = requireNonEmptyString(request.data?.decision, "decision").toUpperCase();
  const resolutionSummary = requireNonEmptyString(request.data?.resolutionSummary, "resolutionSummary");

  const validDecisions = ["FULL_REFUND_TO_BORROWER", "PARTIAL_DEDUCTION", "FULL_CLAIM_TO_OWNER", "DISMISSED"];
  if (!validDecisions.includes(decisionRaw)) {
    throw new HttpsError("invalid-argument", `Invalid resolution decision: ${decisionRaw}`);
  }

  const disputeRef = db.collection(DISPUTES_COLLECTION).doc(disputeId);
  const dDoc = await disputeRef.get();
  if (!dDoc.exists) {
    throw new HttpsError("not-found", "Dispute not found.");
  }
  const dispute = dDoc.data() as DisputeRecord;
  if (dispute.status === "RESOLVED") {
    throw new HttpsError("failed-precondition", "Dispute has already been resolved.");
  }

  const bookingRef = db.collection(BOOKINGS_COLLECTION).doc(dispute.bookingId);
  const bDoc = await bookingRef.get();
  if (!bDoc.exists) {
    throw new HttpsError("not-found", "Booking not found.");
  }
  const booking = bDoc.data()!;

  const totalDepositPaise = Math.max(
    0,
    Math.floor(Number(booking.pricingSnapshot?.securityDepositPaise ?? (booking.refundableDepositInr || 0) * 100))
  );

  let approvedDeductionPaise = 0;
  if (decisionRaw === "FULL_REFUND_TO_BORROWER" || decisionRaw === "DISMISSED") {
    approvedDeductionPaise = 0;
  } else if (decisionRaw === "FULL_CLAIM_TO_OWNER") {
    approvedDeductionPaise = Math.min(totalDepositPaise, dispute.claimedAmountPaise || totalDepositPaise);
  } else {
    const rawDeduct = Math.floor(Number(request.data?.approvedDeductionPaise ?? 0));
    if (!Number.isInteger(rawDeduct) || rawDeduct < 0 || (totalDepositPaise > 0 && rawDeduct > totalDepositPaise)) {
      throw new HttpsError(
        "invalid-argument",
        `approvedDeductionPaise (${rawDeduct}) must be within 0..${totalDepositPaise}.`
      );
    }
    approvedDeductionPaise = rawDeduct;
  }

  const lateFeePaise = Math.max(0, Math.floor(Number(booking.lateFeePaise || 0)));
  const refundToBorrowerPaise = Math.max(0, totalDepositPaise - Math.min(totalDepositPaise, approvedDeductionPaise + lateFeePaise));
  const now = Date.now();

  const claimsSnap = await db.collection(DAMAGE_CLAIMS_COLLECTION)
    .where("bookingId", "==", dispute.bookingId)
    .get();

  await db.runTransaction(async (tx) => {
    const depRef = db.collection(SECURITY_DEPOSITS_COLLECTION).doc(dispute.bookingId);
    const inspRef = dispute.inspectionId
      ? db.collection(RETURN_INSPECTIONS_COLLECTION).doc(dispute.inspectionId)
      : null;
    const [depSnap, inspSnap] = await Promise.all([
      tx.get(depRef),
      inspRef ? tx.get(inspRef) : Promise.resolve(null),
    ]);

    tx.update(disputeRef, {
      status: "RESOLVED",
      resolutionDecision: decisionRaw,
      approvedDeductionPaise,
      refundToBorrowerPaise,
      resolutionSummary,
      resolvedBy: callerUid,
      resolvedAt: now,
      updatedAt: now,
    });

    claimsSnap.forEach((cDoc) => {
      tx.update(cDoc.ref, {
        status: approvedDeductionPaise > 0 ? "RESOLVED" : "REJECTED",
        resolutionNotes: resolutionSummary,
        resolvedBy: callerUid,
        resolvedAt: now,
      });
    });

    if (inspSnap && inspSnap.exists) {
      tx.update(inspSnap.ref, {
        status: "RESOLVED",
        deductionPaise: approvedDeductionPaise,
      });
    }

    if (depSnap.exists) {
      tx.update(depRef, { status: "HELD", updatedAt: now });
    }

    tx.update(bookingRef, {
      status: "DEPOSIT_SETTLEMENT_PENDING",
      claimAmountPaise: approvedDeductionPaise,
      hasDamageClaim: approvedDeductionPaise > 0,
      disputeResolvedAt: now,
      disputeResolutionSummary: resolutionSummary,
      updatedAt: now,
    });

    const ev = buildBookingEventRecord({
      bookingId: dispute.bookingId,
      itemId: booking.itemId,
      takerId: booking.takerId,
      ownerId: booking.ownerId,
      actorUid: callerUid,
      actorRole: "ADMIN",
      eventType: "DISPUTE_RESOLVED",
      fromStatus: booking.status,
      toStatus: "DEPOSIT_SETTLEMENT_PENDING",
      summary: `Admin resolved dispute (${decisionRaw}). Deduction: ${approvedDeductionPaise} paise, Refundable: ${refundToBorrowerPaise} paise.`,
      metadata: { disputeId, decision: decisionRaw, approvedDeductionPaise, refundToBorrowerPaise },
    });
    tx.set(ev.ref, ev.data);
  });

  await Promise.all([
    recordAuditLog(
      callerUid,
      (request.auth?.token?.email as string) || "",
      "admin",
      "RESOLVE_DISPUTE",
      disputeId,
      "DISPUTE",
      `Arbitrated dispute for booking ${dispute.bookingId}: ${decisionRaw} (deduction=${approvedDeductionPaise} paise). ${resolutionSummary}`,
      { bookingId: dispute.bookingId, approvedDeductionPaise, refundToBorrowerPaise }
    ),
    db.collection("notifications").add({
      bookingId: dispute.bookingId,
      recipientUid: booking.takerId,
      recipientEmail: booking.takerEmail || "",
      subject: "Dispute Resolved",
      body: `Admin resolved dispute (${decisionRaw}): ₹${Math.round(refundToBorrowerPaise / 100)} eligible for deposit refund. ${resolutionSummary}`,
      eventType: "DISPUTE_RESOLVED",
      timestamp: now,
      isRead: false,
    }),
    db.collection("notifications").add({
      bookingId: dispute.bookingId,
      recipientUid: booking.ownerId,
      recipientEmail: booking.ownerEmail || "",
      subject: "Dispute Resolved",
      body: `Admin resolved dispute (${decisionRaw}): ₹${Math.round(approvedDeductionPaise / 100)} deduction approved. ${resolutionSummary}`,
      eventType: "DISPUTE_RESOLVED",
      timestamp: now,
      isRead: false,
    }),
  ]);

  return {
    success: true,
    disputeId,
    bookingId: dispute.bookingId,
    decision: decisionRaw,
    approvedDeductionPaise,
    refundToBorrowerPaise,
    status: "RESOLVED",
    bookingStatus: "DEPOSIT_SETTLEMENT_PENDING",
  };
});

// =========================================================================
// PHASE 9: CART VALIDATION, MULTI-OWNER CHECKOUT, RENTAL EXTENSION & REVIEWS
// =========================================================================

const CART_ITEMS_COLLECTION = "cartItems";
const CHECKOUTS_COLLECTION = "checkouts";
const REVIEWS_COLLECTION = "reviews";
const ACTIVE_OVERLAP_STATUSES = [
  "PENDING_PAYMENT",
  "PENDING_APPROVAL",
  "APPROVED_AWAITING_PICKUP",
  "READY_FOR_HANDOVER",
  "ACTIVE_IN_USE",
  "RETURN_REQUESTED",
  "RETURN_SCHEDULED",
  "RETURN_IN_TRANSIT",
  "RETURN_RECEIVED",
];

interface NormalizedCartInputLine {
  cartItemId: string;
  itemId: string;
  quantity: number;
  durationMode: "fixed_date_time" | "twenty_four_hour_periods";
  requestedStartAt: number;
  requestedEndAt: number;
  numberOfPeriods: number;
  deliveryMethod: string;
  returnMethod: string;
  selectedScope: string;
  deliveryPartner: string | null;
  destinationPinCode: string;
  deliveryAddress: string;
  instructions: string;
  customerDistrict: string;
  customerState: string;
}

function normalizeCartLineInput(raw: any, fallbackPin: string, fallbackDistrict: string, fallbackState: string): NormalizedCartInputLine {
  const itemId = typeof raw?.itemId === "string" ? raw.itemId.trim() : "";
  const qty = Math.floor(Number(raw?.quantity ?? 1));
  const durationMode = normalizeDurationMode(raw?.durationMode || "twenty_four_hour_periods");
  const now = Date.now();
  const periods = Math.max(1, Math.floor(Number(raw?.numberOfPeriods ?? 1)));
  const startAt = typeof raw?.requestedStartAt === "number" && raw.requestedStartAt > 0
    ? raw.requestedStartAt
    : now;
  const endAt = typeof raw?.requestedEndAt === "number" && raw.requestedEndAt > startAt
    ? raw.requestedEndAt
    : startAt + periods * 24 * 60 * 60 * 1000;

  return {
    cartItemId: typeof raw?.cartItemId === "string" ? raw.cartItemId.trim() : (typeof raw?.id === "string" ? raw.id.trim() : ""),
    itemId,
    quantity: Number.isInteger(qty) ? qty : 1,
    durationMode,
    requestedStartAt: startAt,
    requestedEndAt: endAt,
    numberOfPeriods: periods,
    deliveryMethod: typeof raw?.deliveryMethod === "string" && raw.deliveryMethod.trim()
      ? raw.deliveryMethod.trim().toUpperCase()
      : "VENDOR_DELIVERY",
    returnMethod: raw?.returnMethod ? normalizeReturnMethod(raw.returnMethod) : "vendor_pickup",
    selectedScope: typeof raw?.selectedScope === "string" && raw.selectedScope.trim()
      ? raw.selectedScope.trim().toUpperCase()
      : "CITY_WIDE",
    deliveryPartner: typeof raw?.deliveryPartner === "string" && raw.deliveryPartner.trim()
      ? raw.deliveryPartner.trim()
      : null,
    destinationPinCode: typeof raw?.destinationPinCode === "string" && raw.destinationPinCode.trim()
      ? raw.destinationPinCode.trim()
      : fallbackPin,
    deliveryAddress: typeof raw?.deliveryAddress === "string" ? raw.deliveryAddress.trim() : "",
    instructions: typeof raw?.instructions === "string" ? raw.instructions.trim() : "",
    customerDistrict: typeof raw?.customerDistrict === "string" && raw.customerDistrict.trim()
      ? raw.customerDistrict.trim()
      : fallbackDistrict,
    customerState: typeof raw?.customerState === "string" && raw.customerState.trim()
      ? raw.customerState.trim()
      : fallbackState,
  };
}

function getScopeLogisticsFeePaise(scope: string, item: any): number {
  const s = scope.trim().toUpperCase();
  if (s === "HYPER_LOCAL") return 0;
  if (s === "CITY_WIDE") {
    const feeInr = typeof item?.vendorDeliveryFeeInr === "number" && item.vendorDeliveryFeeInr > 0
      ? Math.max(149, item.vendorDeliveryFeeInr)
      : 149;
    return feeInr * 100;
  }
  if (s === "STATE_LEVEL") return 399 * 100;
  if (s === "NATIONAL") return 799 * 100;
  return (item?.geoScope?.logisticsFeeInr || item?.vendorDeliveryFeeInr || 0) * 100;
}

export const upsertCartItem = onCall({ enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" }, async (request) => {
  const callerUid = requireAuthUid(request);
  const userData = await verifyUserAccountActive(callerUid);
  const data = request.data || {};

  const itemId = requireNonEmptyString(data.itemId, "itemId").slice(0, 128);
  const rawQty = Number(data.quantity ?? 1);
  if (!Number.isInteger(rawQty) || rawQty < 1 || rawQty > 50) {
    throw new HttpsError("invalid-argument", "Quantity must be an integer between 1 and 50.");
  }

  const itemSnap = await db.collection(ITEMS_COLLECTION).doc(itemId).get();
  if (!itemSnap.exists) {
    throw new HttpsError("not-found", "This rental item no longer exists.");
  }
  const item = itemSnap.data()!;
  const approved = item.approvedByAdmin === true || item.isApprovedByAdmin === true;
  const modStatus = String(item.moderationStatus || (approved ? "APPROVED" : "PENDING_REVIEW")).toUpperCase();
  const invStatus = String(item.inventoryStatus || "ACTIVE").toUpperCase();
  const isAvailable = item.isAvailable !== false && item.available !== false;
  if (!approved || modStatus !== "APPROVED" || !isAvailable || invStatus !== "ACTIVE") {
    throw new HttpsError("failed-precondition", "This listing is currently unavailable for rent.");
  }
  if (item.ownerId && item.ownerId === callerUid) {
    throw new HttpsError("failed-precondition", "You cannot add your own rental listing to your cart.");
  }

  const stock = computeStockBreakdown(item);
  const availableStock = Math.max(0, stock.availableStock);
  if (availableStock <= 0) {
    throw new HttpsError("failed-precondition", "This item is currently out of stock.");
  }

  const docId = `${callerUid}_${itemId}`;
  const cartRef = db.collection(CART_ITEMS_COLLECTION).doc(docId);
  const existingSnap = await cartRef.get();
  const incrementIfDuplicate = data.incrementIfDuplicate === true;
  const existingQty = existingSnap.exists ? Number(existingSnap.data()?.quantity || 0) : 0;
  const finalQty = incrementIfDuplicate && existingQty > 0 ? existingQty + rawQty : rawQty;

  if (finalQty > 50 || finalQty > availableStock) {
    throw new HttpsError(
      "failed-precondition",
      `Only ${availableStock} unit(s) are currently available for "${item.title || itemId}".`
    );
  }

  const durationMode = typeof data.durationMode === "string" && data.durationMode.trim()
    ? data.durationMode.trim().slice(0, 64)
    : "TWENTY_FOUR_HOUR_PERIODS";
  const numberOfPeriods = Math.max(1, Math.min(365, Math.floor(Number(data.numberOfPeriods ?? data.periods ?? 1) || 1)));
  const now = Date.now();
  const requestedStartAt = typeof data.requestedStartAt === "number" && data.requestedStartAt > 0
    ? data.requestedStartAt
    : now;
  const requestedEndAt = typeof data.requestedEndAt === "number" && data.requestedEndAt > requestedStartAt
    ? data.requestedEndAt
    : requestedStartAt + numberOfPeriods * 24 * 60 * 60 * 1000;

  const deliveryMethod = typeof data.deliveryMethod === "string" && data.deliveryMethod.trim()
    ? data.deliveryMethod.trim().slice(0, 64)
    : "CUSTOMER_PICKUP";
  const returnMethod = typeof data.returnMethod === "string" && data.returnMethod.trim()
    ? data.returnMethod.trim().slice(0, 64)
    : "CUSTOMER_DROP_OFF";
  const selectedScope = typeof data.selectedScope === "string" && data.selectedScope.trim()
    ? data.selectedScope.trim().slice(0, 64)
    : "HYPER_LOCAL";
  const deliveryPartner = typeof data.deliveryPartner === "string" && data.deliveryPartner.trim()
    ? data.deliveryPartner.trim().slice(0, 64)
    : null;
  const destinationPinCode = typeof data.destinationPinCode === "string" && data.destinationPinCode.trim()
    ? data.destinationPinCode.trim().slice(0, 10)
    : String(userData.pinCode || "").trim().slice(0, 10);
  const deliveryAddress = typeof data.deliveryAddress === "string"
    ? data.deliveryAddress.trim().slice(0, 300)
    : String(userData.address || "").trim().slice(0, 300);
  const instructions = typeof data.instructions === "string"
    ? data.instructions.trim().slice(0, 500)
    : "";

  const imageList = Array.isArray(item.imageUrls) ? item.imageUrls : [];
  const trustedImageUrl = String(item.imageUrl || imageList[0] || "").slice(0, 2048);

  // Authoritative server-derived pricing & ownership (never trusts client prices or ownerId)
  const trustedCartLine: Record<string, any> = {
    id: docId,
    uid: callerUid,
    itemId,
    itemTitle: String(item.title || "Rental Item").slice(0, 200),
    itemImageUrl: trustedImageUrl,
    ownerId: String(item.ownerId || "").slice(0, 128),
    ownerName: String(item.ownerName || "Verified Owner").slice(0, 120),
    quantity: finalQty,
    dailyRateInr: Number(item.dailyRateInr || 0),
    securityDepositInr: Number(item.securityDepositInr || 0),
    durationMode,
    numberOfPeriods,
    requestedStartAt,
    requestedEndAt,
    deliveryMethod,
    returnMethod,
    selectedScope,
    deliveryPartner,
    destinationPinCode,
    deliveryAddress,
    instructions,
    createdAt: existingSnap.exists ? Number(existingSnap.data()?.createdAt || now) : now,
    updatedAt: now,
  };

  await cartRef.set(trustedCartLine, { merge: false });
  return {
    success: true,
    cartItemId: docId,
    cartItem: trustedCartLine,
    wasUpdated: existingSnap.exists,
  };
});

export const updateCartItem = onCall({ enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" }, async (request) => {
  const callerUid = requireAuthUid(request);
  await verifyUserAccountActive(callerUid);
  const data = request.data || {};
  const cartItemId = requireNonEmptyString(data.cartItemId, "cartItemId").slice(0, 256);

  const cartRef = db.collection(CART_ITEMS_COLLECTION).doc(cartItemId);
  const cartSnap = await cartRef.get();
  if (!cartSnap.exists) {
    throw new HttpsError("not-found", "Cart item not found.");
  }
  const existing = cartSnap.data()!;
  if (existing.uid !== callerUid) {
    throw new HttpsError("permission-denied", "You cannot modify another account's cart.");
  }

  const quantity = Number(data.quantity ?? existing.quantity ?? 1);
  if (!Number.isInteger(quantity) || quantity < 1 || quantity > 50) {
    throw new HttpsError("invalid-argument", "Quantity must be an integer between 1 and 50.");
  }

  const itemSnap = await db.collection(ITEMS_COLLECTION).doc(String(existing.itemId)).get();
  if (!itemSnap.exists) {
    throw new HttpsError("failed-precondition", "This rental item is no longer available.");
  }
  const item = itemSnap.data()!;
  const stock = computeStockBreakdown(item);
  if (quantity > Math.max(0, stock.availableStock)) {
    throw new HttpsError(
      "failed-precondition",
      `Only ${Math.max(0, stock.availableStock)} unit(s) are currently available.`
    );
  }

  const numberOfPeriods = Math.max(
    1,
    Math.min(365, Math.floor(Number(data.numberOfPeriods ?? existing.numberOfPeriods ?? 1) || 1))
  );
  const now = Date.now();
  const patch: Record<string, any> = {
    quantity,
    numberOfPeriods,
    dailyRateInr: Number(item.dailyRateInr || existing.dailyRateInr || 0),
    securityDepositInr: Number(item.securityDepositInr || existing.securityDepositInr || 0),
    updatedAt: now,
  };
  if (typeof data.requestedStartAt === "number" && data.requestedStartAt > 0) patch.requestedStartAt = data.requestedStartAt;
  if (typeof data.requestedEndAt === "number" && data.requestedEndAt > 0) patch.requestedEndAt = data.requestedEndAt;
  if (typeof data.deliveryMethod === "string" && data.deliveryMethod.trim()) patch.deliveryMethod = data.deliveryMethod.trim().slice(0, 64);
  if (typeof data.returnMethod === "string" && data.returnMethod.trim()) patch.returnMethod = data.returnMethod.trim().slice(0, 64);
  if (typeof data.selectedScope === "string" && data.selectedScope.trim()) patch.selectedScope = data.selectedScope.trim().slice(0, 64);
  if (typeof data.destinationPinCode === "string") patch.destinationPinCode = data.destinationPinCode.trim().slice(0, 10);
  if (typeof data.deliveryAddress === "string") patch.deliveryAddress = data.deliveryAddress.trim().slice(0, 300);
  if (typeof data.instructions === "string") patch.instructions = data.instructions.trim().slice(0, 500);

  await cartRef.update(patch);
  return { success: true, cartItemId, updated: patch };
});

export const removeCartItem = onCall({ enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" }, async (request) => {
  const callerUid = requireAuthUid(request);
  const cartItemId = requireNonEmptyString(request.data?.cartItemId, "cartItemId").slice(0, 256);

  const cartRef = db.collection(CART_ITEMS_COLLECTION).doc(cartItemId);
  const cartSnap = await cartRef.get();
  if (!cartSnap.exists) {
    return { success: true, deleted: false };
  }
  if (cartSnap.data()?.uid !== callerUid) {
    throw new HttpsError("permission-denied", "You cannot remove items from another account's cart.");
  }
  await cartRef.delete();
  return { success: true, deleted: true, cartItemId };
});

export const validateCart = onCall({ enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" }, async (request) => {
  const callerUid = requireAuthUid(request);
  const userData = await verifyUserAccountActive(callerUid);
  const data = request.data || {};
  const fallbackPin = typeof data.destinationPinCode === "string" && data.destinationPinCode.trim()
    ? data.destinationPinCode.trim()
    : (typeof userData.pinCode === "string" ? userData.pinCode.trim() : "");
  const fallbackDistrict = typeof userData.district === "string" ? userData.district : "";
  const fallbackState = typeof userData.state === "string" ? userData.state : "";

  let rawLines: any[] = [];
  if (Array.isArray(data.lines) && data.lines.length > 0) {
    rawLines = data.lines;
  } else {
    const cartSnap = await db.collection(CART_ITEMS_COLLECTION).where("uid", "==", callerUid).get();
    const cartIdsFilter: string[] | null = Array.isArray(data.cartItemIds) && data.cartItemIds.length > 0
      ? data.cartItemIds.map((id: any) => String(id).trim())
      : null;
    rawLines = cartSnap.docs
      .filter((doc) => !cartIdsFilter || cartIdsFilter.includes(doc.id))
      .map((doc) => ({ cartItemId: doc.id, ...doc.data() }));
  }

  if (rawLines.length === 0) {
    return {
      success: true,
      allValid: false,
      empty: true,
      lines: [],
      ownerGroups: [],
      totalRentalChargePaise: 0,
      totalDiscountsPaise: 0,
      totalDeliveryFeePaise: 0,
      totalTaxesPaise: 0,
      totalDepositPaise: 0,
      totalPayablePaise: 0,
    };
  }

  const normalizedLines = rawLines.map((l) => normalizeCartLineInput(l, fallbackPin, fallbackDistrict, fallbackState));
  const uniqueItemIds = Array.from(new Set(normalizedLines.map((l) => l.itemId).filter(Boolean)));
  const itemDocs = await Promise.all(uniqueItemIds.map((id) => db.collection(ITEMS_COLLECTION).doc(id).get()));
  const itemMap = new Map<string, any>();
  itemDocs.forEach((d) => {
    if (d.exists) itemMap.set(d.id, d.data()!);
  });

  const uniqueOwnerIds = Array.from(new Set(Array.from(itemMap.values()).map((i) => i.ownerId).filter(Boolean)));
  const ownerDocs = await Promise.all(uniqueOwnerIds.map((id) => db.collection(USERS_COLLECTION).doc(id).get()));
  const ownerMap = new Map<string, any>();
  ownerDocs.forEach((d) => {
    if (d.exists) ownerMap.set(d.id, d.data()!);
  });

  const activeBookingsByItem = new Map<string, any[]>();
  await Promise.all(
    uniqueItemIds.map(async (itemId) => {
      const snap = await db
        .collection(BOOKINGS_COLLECTION)
        .where("itemId", "==", itemId)
        .where("status", "in", ACTIVE_OVERLAP_STATUSES)
        .get();
      activeBookingsByItem.set(itemId, snap.docs.map((d) => d.data()));
    })
  );

  // Track cumulative quantity reserved per item in this cart validation pass
  const cumulativeQtyByItem = new Map<string, number>();

  const evaluatedLines: any[] = [];
  let totalRentalChargePaise = 0;
  let totalDiscountsPaise = 0;
  let totalDeliveryFeePaise = 0;
  let totalTaxesPaise = 0;
  let totalDepositPaise = 0;
  let totalPayablePaise = 0;
  let allValid = true;

  for (const line of normalizedLines) {
    let isValid = true;
    let failureReason: string | null = null;
    let pricingSnapshot: any = null;
    let serviceability: any = null;

    if (!line.itemId) {
      isValid = false;
      failureReason = "Missing rental item identifier.";
    } else if (!Number.isInteger(line.quantity) || line.quantity < 1 || line.quantity > 50) {
      isValid = false;
      failureReason = "Quantity must be between 1 and 50.";
    }

    const item = line.itemId ? itemMap.get(line.itemId) : null;
    if (isValid && !item) {
      isValid = false;
      failureReason = "Listing no longer exists.";
    }
    if (isValid && item.ownerId === callerUid) {
      isValid = false;
      failureReason = "You cannot rent your own listing.";
    }
    if (
      isValid &&
      (!item.isAvailable ||
        item.approvedByAdmin === false ||
        item.moderationStatus === "SUSPENDED" ||
        item.moderationStatus === "ARCHIVED" ||
        item.moderationStatus === "REJECTED" ||
        item.inventoryStatus === "INACTIVE" ||
        item.inventoryStatus === "ARCHIVED")
    ) {
      isValid = false;
      failureReason = "Listing is currently unavailable or awaiting moderation approval.";
    }
    if (isValid && item.requireBorrowerKyc === true && userData.kycVerified !== true) {
      isValid = false;
      failureReason = "KYC verification is required to rent this item.";
    }

    const owner = isValid && item ? ownerMap.get(item.ownerId) : null;
    if (isValid && (!owner || owner.status === "SUSPENDED" || owner.status === "BANNED" || owner.status === "DELETED" || owner.isBanned === true)) {
      isValid = false;
      failureReason = "Owner account is unavailable or suspended.";
    }

    if (isValid && item) {
      if (line.deliveryMethod === "CUSTOMER_PICKUP") {
        if (item.allowCustomerPickup === false) {
          isValid = false;
          failureReason = "Store pickup is not enabled for this listing.";
        } else {
          serviceability = { isDeliverable: true, method: "CUSTOMER_PICKUP", reason: "Pickup available at owner location." };
        }
      } else {
        serviceability = evaluateDeliveryServiceability(
          item,
          line.destinationPinCode,
          undefined,
          undefined,
          line.customerDistrict,
          line.customerState
        );
        if (!serviceability.isDeliverable) {
          isValid = false;
          failureReason = serviceability.reason || "Destination PIN code is not serviceable for delivery.";
        }
      }
    }

    if (isValid && item) {
      try {
        const deliveryFeePaise = line.deliveryMethod === "CUSTOMER_PICKUP"
          ? 0
          : getScopeLogisticsFeePaise(line.selectedScope, item);
        pricingSnapshot = calculateBookingPriceInternal(
          item,
          line.durationMode,
          line.requestedStartAt,
          line.requestedEndAt,
          line.numberOfPeriods,
          deliveryFeePaise,
          line.quantity
        );
      } catch (err: any) {
        isValid = false;
        failureReason = err?.message || "Invalid rental dates or duration.";
      }
    }

    if (isValid && item) {
      const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
      const maintenance = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
      const damaged = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
      const usableStock = Math.max(0, totalStock - maintenance - damaged);

      const now = Date.now();
      const existingBookings = activeBookingsByItem.get(line.itemId) || [];
      let overlappingQty = cumulativeQtyByItem.get(line.itemId) || 0;
      for (const b of existingBookings) {
        if (b.status === "PENDING_PAYMENT" && typeof b.reservationExpiresAt === "number" && b.reservationExpiresAt <= now) {
          continue;
        }
        const bStart = b.requestedStartAt || b.rentalStartTimestamp || 0;
        const bEnd = b.requestedEndAt || b.rentalEndTimestamp || 0;
        if (bStart < line.requestedEndAt && bEnd > line.requestedStartAt) {
          overlappingQty += typeof b.quantity === "number" ? b.quantity : 1;
        }
      }
      if (usableStock - overlappingQty < line.quantity) {
        isValid = false;
        failureReason = `Insufficient stock for requested dates (${Math.max(0, usableStock - overlappingQty)} left, ${line.quantity} requested).`;
      } else {
        cumulativeQtyByItem.set(line.itemId, (cumulativeQtyByItem.get(line.itemId) || 0) + line.quantity);
      }
    }

    if (isValid && pricingSnapshot) {
      totalRentalChargePaise += pricingSnapshot.rentalChargePaise || 0;
      totalDiscountsPaise += pricingSnapshot.discountsPaise || 0;
      totalDeliveryFeePaise += pricingSnapshot.deliveryFeePaise || 0;
      totalTaxesPaise += pricingSnapshot.taxesPaise || 0;
      totalDepositPaise += pricingSnapshot.securityDepositPaise || 0;
      totalPayablePaise += pricingSnapshot.grandTotalPaise || 0;
    } else {
      allValid = false;
    }

    evaluatedLines.push({
      cartItemId: line.cartItemId,
      itemId: line.itemId,
      itemTitle: item?.title || "",
      ownerId: item?.ownerId || "",
      ownerName: owner?.fullName || item?.ownerName || "",
      quantity: line.quantity,
      durationMode: line.durationMode,
      numberOfPeriods: line.numberOfPeriods,
      requestedStartAt: line.requestedStartAt,
      requestedEndAt: line.requestedEndAt,
      deliveryMethod: line.deliveryMethod,
      returnMethod: line.returnMethod,
      selectedScope: line.selectedScope,
      destinationPinCode: line.destinationPinCode,
      isValid,
      failureReason,
      pricingSnapshot,
      serviceability,
    });
  }

  // Group lines by owner so multi-owner carts clearly display independent owner workflows
  const ownerGroupMap = new Map<string, any>();
  for (const l of evaluatedLines) {
    const key = l.ownerId || "unknown_owner";
    if (!ownerGroupMap.has(key)) {
      ownerGroupMap.set(key, {
        ownerId: l.ownerId,
        ownerName: l.ownerName,
        lines: [],
        subtotalPayablePaise: 0,
      });
    }
    const g = ownerGroupMap.get(key);
    g.lines.push(l);
    if (l.isValid && l.pricingSnapshot) {
      g.subtotalPayablePaise += l.pricingSnapshot.grandTotalPaise || 0;
    }
  }

  return {
    success: true,
    allValid,
    empty: false,
    lines: evaluatedLines,
    ownerGroups: Array.from(ownerGroupMap.values()),
    totalRentalChargePaise,
    totalDiscountsPaise,
    totalDeliveryFeePaise,
    totalTaxesPaise,
    totalDepositPaise,
    totalPayablePaise,
    currency: "INR",
  };
});

export const createCheckout = onCall({ enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" }, async (request) => {
  const callerUid = requireAuthUid(request);
  const userData = await verifyUserAccountActive(callerUid);
  if (userData.kycStatus === "REJECTED" || userData.kycStatus === "RE_KYC_REQUIRED") {
    throw new HttpsError("failed-precondition", "Complete KYC re-verification before placing checkout orders.");
  }

  const data = request.data || {};
  const idempotencyKey = typeof data.idempotencyKey === "string" ? data.idempotencyKey.trim() : "";
  if (idempotencyKey) {
    const existingSnap = await db
      .collection(CHECKOUTS_COLLECTION)
      .where("takerId", "==", callerUid)
      .where("idempotencyKey", "==", idempotencyKey)
      .limit(1)
      .get();
    if (!existingSnap.empty) {
      const existing = existingSnap.docs[0].data();
      return {
        success: true,
        checkoutId: existing.id,
        checkout: existing,
        bookingIds: existing.bookingIds || [],
        idempotentReplay: true,
      };
    }
  }

  const fallbackPin = typeof data.destinationPinCode === "string" && data.destinationPinCode.trim()
    ? data.destinationPinCode.trim()
    : (typeof userData.pinCode === "string" ? userData.pinCode.trim() : "");
  const fallbackDistrict = typeof userData.district === "string" ? userData.district : "";
  const fallbackState = typeof userData.state === "string" ? userData.state : "";

  const paymentMethodRaw = typeof data.paymentMethod === "string"
    ? data.paymentMethod.trim().toUpperCase()
    : "ONLINE_ESCROW";
  const resolvedPaymentMethod = paymentMethodRaw === "CASH_ON_DELIVERY" || paymentMethodRaw === "COD"
    ? "CASH_ON_DELIVERY"
    : "ONLINE_ESCROW";
  const requirePaymentBeforeApproval = data.requirePaymentBeforeApproval !== false && resolvedPaymentMethod === "ONLINE_ESCROW";

  let rawLines: any[] = [];
  if (Array.isArray(data.lines) && data.lines.length > 0) {
    rawLines = data.lines;
  } else {
    const cartSnap = await db.collection(CART_ITEMS_COLLECTION).where("uid", "==", callerUid).get();
    const cartIdsFilter: string[] | null = Array.isArray(data.cartItemIds) && data.cartItemIds.length > 0
      ? data.cartItemIds.map((id: any) => String(id).trim())
      : null;
    rawLines = cartSnap.docs
      .filter((doc) => !cartIdsFilter || cartIdsFilter.includes(doc.id))
      .map((doc) => ({ cartItemId: doc.id, ...doc.data() }));
  }

  if (rawLines.length === 0) {
    throw new HttpsError("failed-precondition", "Your cart is empty.");
  }
  if (rawLines.length > 25) {
    throw new HttpsError("invalid-argument", "Maximum 25 cart items allowed per checkout.");
  }

  const lines = rawLines.map((l) => normalizeCartLineInput(l, fallbackPin, fallbackDistrict, fallbackState));
  const uniqueItemIds = Array.from(new Set(lines.map((l) => l.itemId).filter(Boolean)));
  if (uniqueItemIds.length === 0) {
    throw new HttpsError("invalid-argument", "No valid itemIds present in checkout request.");
  }

  const checkoutRef = db.collection(CHECKOUTS_COLLECTION).doc();
  const now = Date.now();
  const initialBookingStatus = resolvedPaymentMethod === "ONLINE_ESCROW" && requirePaymentBeforeApproval
    ? "PENDING_PAYMENT"
    : "PENDING_APPROVAL";
  const reservationExpiresAt = initialBookingStatus === "PENDING_PAYMENT"
    ? now + DEFAULT_PAYMENT_RESERVATION_TTL_MS
    : now + DEFAULT_APPROVAL_RESERVATION_TTL_MS;

  const result = await db.runTransaction(async (tx) => {
    // 1. ALL TRANSACTION READS FIRST
    const itemRefs = uniqueItemIds.map((id) => db.collection(ITEMS_COLLECTION).doc(id));
    const itemDocs = await Promise.all(itemRefs.map((ref) => tx.get(ref)));
    const itemMap = new Map<string, any>();
    itemDocs.forEach((doc) => {
      if (doc.exists) itemMap.set(doc.id, doc.data()!);
    });

    const uniqueOwnerIds = Array.from(new Set(Array.from(itemMap.values()).map((i) => i.ownerId).filter(Boolean)));
    const ownerDocs = await Promise.all(uniqueOwnerIds.map((id) => tx.get(db.collection(USERS_COLLECTION).doc(id))));
    const ownerMap = new Map<string, any>();
    ownerDocs.forEach((doc) => {
      if (doc.exists) ownerMap.set(doc.id, doc.data()!);
    });

    const overlapBookingsByItem = new Map<string, any[]>();
    const activeReservationsByItem = new Map<string, number>();
    await Promise.all(
      uniqueItemIds.map(async (itemId) => {
        const bQuery = db
          .collection(BOOKINGS_COLLECTION)
          .where("itemId", "==", itemId)
          .where("status", "in", ACTIVE_OVERLAP_STATUSES);
        const rQuery = db
          .collection(INVENTORY_RESERVATIONS_COLLECTION)
          .where("itemId", "==", itemId)
          .where("status", "in", ["RESERVED", "CONFIRMED"]);
        const [bSnap, rSnap] = await Promise.all([tx.get(bQuery), tx.get(rQuery)]);
        overlapBookingsByItem.set(itemId, bSnap.docs.map((d) => d.data()));
        let activeResUnits = 0;
        rSnap.docs.forEach((d) => {
          const r = d.data();
          if (r.status === "CONFIRMED" || typeof r.expiresAt !== "number" || r.expiresAt > now) {
            activeResUnits += typeof r.quantity === "number" ? r.quantity : 1;
          }
        });
        activeReservationsByItem.set(itemId, activeResUnits);
      })
    );

    const cartRefsToDelete: FirebaseFirestore.DocumentReference[] = [];
    for (const line of lines) {
      if (line.cartItemId) {
        const cRef = db.collection(CART_ITEMS_COLLECTION).doc(line.cartItemId);
        const cDoc = await tx.get(cRef);
        if (cDoc.exists && cDoc.data()?.uid === callerUid) {
          cartRefsToDelete.push(cRef);
        }
      }
    }

    // 2. STRICT AUTHORITATIVE VALIDATION ACROSS EVERY LINE (ZERO PARTIAL COMMITS)
    const addedQtyByItem = new Map<string, number>();
    const preparedBookings: Array<{
      bookingRef: FirebaseFirestore.DocumentReference;
      bookingData: Record<string, any>;
      reservationRef: FirebaseFirestore.DocumentReference;
      reservationData: Record<string, any>;
      eventEntry: { ref: FirebaseFirestore.DocumentReference; data: Record<string, any> };
    }> = [];

    let totalPayablePaise = 0;
    let totalDepositPaise = 0;
    const ownerIdsSet = new Set<string>();
    const takerName = userData.fullName || request.auth!.token.email || "Customer";
    const takerEmail = (request.auth!.token.email || userData.phoneOrEmail || "").toLowerCase();

    for (const line of lines) {
      if (!line.itemId) throw new HttpsError("invalid-argument", "Cart line missing itemId.");
      if (!Number.isInteger(line.quantity) || line.quantity < 1 || line.quantity > 50) {
        throw new HttpsError("invalid-argument", `Invalid quantity (${line.quantity}) for item ${line.itemId}.`);
      }

      const item = itemMap.get(line.itemId);
      if (!item) throw new HttpsError("not-found", `Rental item ${line.itemId} no longer exists.`);
      if (item.ownerId === callerUid) {
        throw new HttpsError("failed-precondition", `You cannot rent your own listing "${item.title}".`);
      }
      if (
        !item.isAvailable ||
        item.approvedByAdmin === false ||
        item.moderationStatus === "SUSPENDED" ||
        item.moderationStatus === "ARCHIVED" ||
        item.moderationStatus === "REJECTED" ||
        item.inventoryStatus === "INACTIVE" ||
        item.inventoryStatus === "ARCHIVED"
      ) {
        throw new HttpsError("failed-precondition", `Item "${item.title}" is currently unavailable or not approved.`);
      }
      if (item.requireBorrowerKyc === true && userData.kycVerified !== true) {
        throw new HttpsError("failed-precondition", `Listing "${item.title}" requires verified KYC before checkout.`);
      }

      const ownerData = ownerMap.get(item.ownerId);
      if (!ownerData || ownerData.status === "SUSPENDED" || ownerData.status === "BANNED" || ownerData.status === "DELETED" || ownerData.isBanned === true) {
        throw new HttpsError("failed-precondition", `Owner of "${item.title}" is currently suspended or unavailable.`);
      }

      if (resolvedPaymentMethod === "CASH_ON_DELIVERY") {
        if (item.allowCashOnDelivery === false || line.selectedScope !== "HYPER_LOCAL") {
          throw new HttpsError(
            "failed-precondition",
            `Cash on Delivery is not eligible for "${item.title}" (${line.selectedScope}).`
          );
        }
      }

      if (line.deliveryMethod === "CUSTOMER_PICKUP") {
        if (item.allowCustomerPickup === false) {
          throw new HttpsError("failed-precondition", `Customer pickup is not allowed for "${item.title}".`);
        }
      } else {
        const svc = evaluateDeliveryServiceability(
          item,
          line.destinationPinCode,
          undefined,
          undefined,
          line.customerDistrict,
          line.customerState
        );
        if (!svc.isDeliverable) {
          throw new HttpsError("failed-precondition", `"${item.title}": ${svc.reason}`);
        }
      }

      const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
      const maintenance = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
      const damaged = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
      const usableStock = Math.max(0, totalStock - maintenance - damaged);

      const existingBookings = overlapBookingsByItem.get(line.itemId) || [];
      let bookedUnits = addedQtyByItem.get(line.itemId) || 0;
      for (const b of existingBookings) {
        if (b.status === "PENDING_PAYMENT" && typeof b.reservationExpiresAt === "number" && b.reservationExpiresAt <= now) {
          continue;
        }
        const bStart = b.requestedStartAt || b.rentalStartTimestamp || 0;
        const bEnd = b.requestedEndAt || b.rentalEndTimestamp || 0;
        if (bStart < line.requestedEndAt && bEnd > line.requestedStartAt) {
          bookedUnits += typeof b.quantity === "number" ? b.quantity : 1;
        }
      }
      if (usableStock - bookedUnits < line.quantity) {
        throw new HttpsError(
          "failed-precondition",
          `Insufficient available units for "${item.title}" (${Math.max(0, usableStock - bookedUnits)} available, ${line.quantity} requested).`
        );
      }
      addedQtyByItem.set(line.itemId, (addedQtyByItem.get(line.itemId) || 0) + line.quantity);

      const deliveryFeePaise = line.deliveryMethod === "CUSTOMER_PICKUP"
        ? 0
        : getScopeLogisticsFeePaise(line.selectedScope, item);
      const pricingSnapshot = calculateBookingPriceInternal(
        item,
        line.durationMode,
        line.requestedStartAt,
        line.requestedEndAt,
        line.numberOfPeriods,
        deliveryFeePaise,
        line.quantity
      );

      const bookingRef = db.collection(BOOKINGS_COLLECTION).doc();
      const reservationRef = db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(bookingRef.id);
      const ownerEmail = (item.ownerEmail || ownerData.email || "").toLowerCase();

      const resolvedLinePeriods = Math.max(
        1,
        typeof line.numberOfPeriods === "number" && Number.isFinite(line.numberOfPeriods)
          ? Math.floor(line.numberOfPeriods)
          : Math.ceil((pricingSnapshot.agreedDurationMs || 86_400_000) / 86_400_000)
      );

      const bookingData: Record<string, any> = {
        id: bookingRef.id,
        checkoutId: checkoutRef.id,
        itemId: line.itemId,
        itemTitle: item.title,
        quantity: line.quantity,
        takerId: callerUid,
        takerName,
        takerEmail,
        ownerId: item.ownerId,
        ownerEmail,
        durationMode: line.durationMode,
        durationDays: resolvedLinePeriods,
        requestedStartAt: line.requestedStartAt,
        requestedEndAt: line.requestedEndAt,
        requestedStartTimestamp: line.requestedStartAt,
        requestedEndTimestamp: line.requestedEndAt,
        agreedDurationMs: pricingSnapshot.agreedDurationMs,
        numberOfPeriods: resolvedLinePeriods,
        rentalSubtotalInr: Math.round((pricingSnapshot.rentalChargePaise || 0) / 100),
        refundableDepositInr: Math.round((pricingSnapshot.securityDepositPaise || 0) / 100),
        logisticsFeeInr: Math.round((pricingSnapshot.deliveryFeePaise || 0) / 100),
        pricingSnapshot,
        selectedScope: line.selectedScope,
        deliveryPartner: line.deliveryPartner,
        deliveryMethod: line.deliveryMethod,
        returnMethod: line.returnMethod,
        paymentMethod: resolvedPaymentMethod,
        destinationPinCode: line.destinationPinCode || null,
        deliveryAddress: line.deliveryAddress || userData.address || "",
        instructions: line.instructions || "",
        status: initialBookingStatus,
        reservationId: reservationRef.id,
        reservationExpiresAt,
        actualHandoverAt: 0,
        rentalStartedAt: 0,
        rentalDueAt: 0,
        rentalDurationMs: pricingSnapshot.agreedDurationMs,
        schemaVersion: 2,
        createdAt: now,
        updatedAt: now,
      };

      const reservationData = {
        id: reservationRef.id,
        bookingId: bookingRef.id,
        checkoutId: checkoutRef.id,
        itemId: line.itemId,
        takerId: callerUid,
        ownerId: item.ownerId,
        quantity: line.quantity,
        startAt: line.requestedStartAt,
        endAt: line.requestedEndAt,
        status: "RESERVED",
        expiresAt: reservationExpiresAt,
        createdAt: now,
        updatedAt: now,
      };

      const eventEntry = buildBookingEventRecord({
        bookingId: bookingRef.id,
        itemId: line.itemId,
        takerId: callerUid,
        ownerId: item.ownerId,
        actorUid: callerUid,
        actorRole: "TAKER",
        eventType: "CHECKOUT_BOOKING_CREATED",
        fromStatus: null,
        toStatus: initialBookingStatus,
        summary: `Booked ${line.quantity} unit(s) of "${item.title}" via multi-item checkout ${checkoutRef.id}.`,
        metadata: {
          checkoutId: checkoutRef.id,
          paymentMethod: resolvedPaymentMethod,
          grandTotalPaise: pricingSnapshot.grandTotalPaise,
        },
      });

      totalPayablePaise += pricingSnapshot.grandTotalPaise || 0;
      totalDepositPaise += pricingSnapshot.securityDepositPaise || 0;
      ownerIdsSet.add(item.ownerId);
      preparedBookings.push({ bookingRef, bookingData, reservationRef, reservationData, eventEntry });
    }

    // 3. ATOMIC TRANSACTION WRITES
    const checkoutData: Record<string, any> = {
      id: checkoutRef.id,
      takerId: callerUid,
      takerName,
      takerEmail,
      bookingIds: preparedBookings.map((b) => b.bookingData.id),
      ownerIds: Array.from(ownerIdsSet),
      itemCount: preparedBookings.length,
      paymentMethod: resolvedPaymentMethod,
      status: initialBookingStatus,
      totalPayablePaise,
      totalDepositPaise,
      currency: "INR",
      destinationPinCode: fallbackPin || null,
      deliveryAddress: typeof data.deliveryAddress === "string" ? data.deliveryAddress.trim() : (userData.address || ""),
      reservationExpiresAt,
      schemaVersion: 2,
      createdAt: now,
      updatedAt: now,
    };
    if (idempotencyKey) {
      checkoutData.idempotencyKey = idempotencyKey;
    }

    tx.set(checkoutRef, checkoutData);
    for (const entry of preparedBookings) {
      tx.set(entry.bookingRef, entry.bookingData);
      tx.set(entry.reservationRef, entry.reservationData);
      tx.set(entry.eventEntry.ref, entry.eventEntry.data);
    }

    for (const [itemId, addedQty] of addedQtyByItem.entries()) {
      const item = itemMap.get(itemId)!;
      const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
      const maintenance = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
      const damaged = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
      const activeRental = typeof item.activeRentalStock === "number" ? item.activeRentalStock : 0;
      const baseReserved = activeReservationsByItem.get(itemId) ?? (typeof item.reservedStock === "number" ? item.reservedStock : 0);
      const nextReserved = baseReserved + addedQty;
      const nextAvailable = Math.max(0, totalStock - nextReserved - activeRental - maintenance - damaged);
      tx.update(db.collection(ITEMS_COLLECTION).doc(itemId), {
        reservedStock: nextReserved,
        availableStock: nextAvailable,
        updatedAt: now,
      });
    }

    cartRefsToDelete.forEach((cRef) => tx.delete(cRef));

    return {
      checkout: checkoutData,
      bookings: preparedBookings.map((b) => b.bookingData),
    };
  });

  // Notify each distinct owner cleanly (no OTP exposure)
  const bookingsByOwner = new Map<string, any[]>();
  result.bookings.forEach((b) => {
    const list = bookingsByOwner.get(b.ownerId) || [];
    list.push(b);
    bookingsByOwner.set(b.ownerId, list);
  });
  for (const [ownerId, ownerBookings] of bookingsByOwner.entries()) {
    const first = ownerBookings[0];
    const notifRef = db.collection("notifications").doc();
    await notifRef.set({
      id: notifRef.id,
      bookingId: first.id,
      recipientUid: ownerId,
      recipientEmail: first.ownerEmail || "",
      subject: `New Checkout Booking (${ownerBookings.length} item${ownerBookings.length > 1 ? "s" : ""})`,
      body: `${result.checkout.takerName} submitted booking(s) for ${ownerBookings.map((b) => `"${b.itemTitle}"`).join(", ")}.`,
      eventType: "BOOKED",
      relatedEntityType: "BOOKING",
      relatedEntityId: first.id,
      actionType: "OPEN_OWNER_BOOKING",
      targetRole: "RENTER",
      timestamp: Date.now(),
      isRead: false,
    });
  }

  return {
    success: true,
    checkoutId: result.checkout.id,
    checkout: result.checkout,
    bookingIds: result.checkout.bookingIds,
    bookings: result.bookings,
  };
});

export const expireCheckout = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const checkoutId = requireNonEmptyString(request.data?.checkoutId, "checkoutId");
  const isAdmin = await isCallerActiveAdmin(request);

  const checkoutRef = db.collection(CHECKOUTS_COLLECTION).doc(checkoutId);
  const reason = typeof request.data?.reason === "string" && request.data.reason.trim()
    ? request.data.reason.trim()
    : "Checkout expired or cancelled before payment completion";

  const outcome = await db.runTransaction(async (tx) => {
    const checkoutDoc = await tx.get(checkoutRef);
    if (!checkoutDoc.exists) throw new HttpsError("not-found", "Checkout record not found.");
    const checkout = checkoutDoc.data()!;
    if (checkout.takerId !== callerUid && !isAdmin) {
      throw new HttpsError("permission-denied", "Unauthorized to expire this checkout.");
    }

    const bookingIds: string[] = Array.isArray(checkout.bookingIds) ? checkout.bookingIds : [];
    const bookingDocs = await Promise.all(
      bookingIds.map((bid) => tx.get(db.collection(BOOKINGS_COLLECTION).doc(bid)))
    );
    const resDocs = await Promise.all(
      bookingIds.map((bid) => tx.get(db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(bid)))
    );

    const uniqueItemIds = Array.from(
      new Set(bookingDocs.filter((d) => d.exists).map((d) => String(d.data()!.itemId)))
    );
    const itemDocs = await Promise.all(
      uniqueItemIds.map((iid) => tx.get(db.collection(ITEMS_COLLECTION).doc(iid)))
    );
    const itemMap = new Map<string, any>();
    itemDocs.forEach((d) => {
      if (d.exists) itemMap.set(d.id, d.data()!);
    });

    const now = Date.now();
    const releaseQtyByItem = new Map<string, number>();
    let expiredBookings = 0;

    for (let i = 0; i < bookingIds.length; i++) {
      const bDoc = bookingDocs[i];
      if (!bDoc.exists) continue;
      const b = bDoc.data()!;
      const cur = normalizeBookingStatusForStateMachine(b.status);
      if (cur === "PENDING_PAYMENT" || cur === "PAYMENT_FAILED" || cur === "PENDING_APPROVAL") {
        tx.update(bDoc.ref, { status: "EXPIRED", expiredAt: now, expirationReason: reason, updatedAt: now });
        const rDoc = resDocs[i];
        if (rDoc.exists && rDoc.data()?.status === "RESERVED") {
          tx.update(rDoc.ref, { status: "EXPIRED", expiredAt: now, updatedAt: now });
          const qty = typeof rDoc.data()?.quantity === "number" ? rDoc.data()!.quantity : (b.quantity || 1);
          releaseQtyByItem.set(b.itemId, (releaseQtyByItem.get(b.itemId) || 0) + qty);
        }
        const ev = buildBookingEventRecord({
          bookingId: b.id,
          itemId: b.itemId,
          takerId: b.takerId,
          ownerId: b.ownerId,
          actorUid: callerUid,
          actorRole: isAdmin ? "ADMIN" : "TAKER",
          eventType: "CHECKOUT_EXPIRED",
          fromStatus: cur,
          toStatus: "EXPIRED",
          summary: reason,
        });
        tx.set(ev.ref, ev.data);
        expiredBookings++;
      }
    }

    for (const [itemId, releaseQty] of releaseQtyByItem.entries()) {
      const item = itemMap.get(itemId);
      if (!item) continue;
      const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
      const maintenance = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
      const damaged = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
      const activeRental = typeof item.activeRentalStock === "number" ? item.activeRentalStock : 0;
      const nextReserved = Math.max(0, (typeof item.reservedStock === "number" ? item.reservedStock : releaseQty) - releaseQty);
      const nextAvailable = Math.max(0, totalStock - nextReserved - activeRental - maintenance - damaged);
      tx.update(db.collection(ITEMS_COLLECTION).doc(itemId), {
        reservedStock: nextReserved,
        availableStock: nextAvailable,
        updatedAt: now,
      });
    }

    tx.update(checkoutRef, {
      status: "EXPIRED",
      expiredAt: now,
      expirationReason: reason,
      updatedAt: now,
    });

    return { checkoutId, expiredBookings, status: "EXPIRED" };
  });

  return { success: true, ...outcome };
});

export const extendRental = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const data = request.data || {};
  const bookingId = requireNonEmptyString(data.bookingId, "bookingId");
  const extraDays = Math.floor(Number(data.extraDays ?? data.extraPeriods ?? 0));
  if (!Number.isInteger(extraDays) || extraDays < 1 || extraDays > 30) {
    throw new HttpsError("invalid-argument", "extraDays must be an integer between 1 and 30.");
  }

  const bookingRef = db.collection(BOOKINGS_COLLECTION).doc(bookingId);
  const reservationRef = db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(bookingId);

  const outcome = await db.runTransaction(async (tx) => {
    const bDoc = await tx.get(bookingRef);
    if (!bDoc.exists) throw new HttpsError("not-found", "Booking not found.");
    const b = bDoc.data()!;
    if (b.takerId !== callerUid) {
      throw new HttpsError("permission-denied", "Only the borrower of this booking can request a rental extension.");
    }
    if (normalizeBookingStatusForStateMachine(b.status) !== "ACTIVE_IN_USE") {
      throw new HttpsError("failed-precondition", "Extensions are permitted only while the rental is ACTIVE_IN_USE.");
    }

    const itemRef = db.collection(ITEMS_COLLECTION).doc(b.itemId);
    const [itemDoc, resDoc, activeSnap] = await Promise.all([
      tx.get(itemRef),
      tx.get(reservationRef),
      tx.get(
        db
          .collection(BOOKINGS_COLLECTION)
          .where("itemId", "==", b.itemId)
          .where("status", "in", ACTIVE_OVERLAP_STATUSES)
      ),
    ]);
    if (!itemDoc.exists) throw new HttpsError("not-found", "Listing not found.");
    const item = itemDoc.data()!;

    const currentEnd = Number(b.rentalEndTimestamp || b.requestedEndAt || Date.now());
    const extensionMs = extraDays * 24 * 60 * 60 * 1000;
    const newEnd = currentEnd + extensionMs;

    const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
    const maintenance = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
    const damaged = typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0;
    const usableStock = Math.max(0, totalStock - maintenance - damaged);
    const bookingQty = typeof b.quantity === "number" ? b.quantity : 1;

    const now = Date.now();
    let conflictingUnits = 0;
    for (const doc of activeSnap.docs) {
      if (doc.id === bookingId) continue;
      const other = doc.data();
      if (other.status === "PENDING_PAYMENT" && typeof other.reservationExpiresAt === "number" && other.reservationExpiresAt <= now) {
        continue;
      }
      const oStart = other.requestedStartAt || other.rentalStartTimestamp || 0;
      const oEnd = other.requestedEndAt || other.rentalEndTimestamp || 0;
      if (oStart < newEnd && oEnd > currentEnd) {
        conflictingUnits += typeof other.quantity === "number" ? other.quantity : 1;
      }
    }

    if (usableStock - conflictingUnits < bookingQty) {
      throw new HttpsError(
        "failed-precondition",
        "Cannot extend rental because the unit(s) are already reserved by another booking during the extended dates."
      );
    }

    const dailyRatePaise = typeof item.dailyRatePaise === "number" && item.dailyRatePaise > 0
      ? item.dailyRatePaise
      : Math.max(0, Number(item.dailyRateInr || 0) * 100);
    const extraRentalPaise = extraDays * dailyRatePaise * bookingQty;
    const extraTaxPaise = Math.round(extraRentalPaise * 0.18);
    const extraPlatformCommissionPaise = Math.round(extraRentalPaise * 0.10);
    const extraTotalPaise = extraRentalPaise + extraTaxPaise;

    const prevPricing = b.pricingSnapshot || {};
    const updatedPricing = {
      ...prevPricing,
      agreedDurationMs: (prevPricing.agreedDurationMs || (currentEnd - (b.requestedStartAt || now))) + extensionMs,
      rentalChargePaise: (prevPricing.rentalChargePaise || 0) + extraRentalPaise,
      taxesPaise: (prevPricing.taxesPaise || prevPricing.taxPaise || 0) + extraTaxPaise,
      platformCommissionPaise: (prevPricing.platformCommissionPaise || 0) + extraPlatformCommissionPaise,
      grandTotalPaise: (prevPricing.grandTotalPaise || 0) + extraTotalPaise,
      calculatedAt: now,
    };

    const nextExtendedDays = Number(b.extendedDays || 0) + extraDays;
    tx.update(bookingRef, {
      extendedDays: nextExtendedDays,
      requestedEndAt: newEnd,
      rentalEndTimestamp: newEnd,
      rentalDueAt: newEnd,
      pricingSnapshot: updatedPricing,
      rentalSubtotalInr: Math.round(updatedPricing.rentalChargePaise / 100),
      updatedAt: now,
    });
    if (resDoc.exists) {
      tx.update(reservationRef, { endAt: newEnd, updatedAt: now });
    }

    const ev = buildBookingEventRecord({
      bookingId,
      itemId: b.itemId,
      takerId: b.takerId,
      ownerId: b.ownerId,
      actorUid: callerUid,
      actorRole: "TAKER",
      eventType: "RENTAL_EXTENDED",
      fromStatus: "ACTIVE_IN_USE",
      toStatus: "ACTIVE_IN_USE",
      summary: `Rental extended by +${extraDays} day(s); additional ₹${Math.round(extraTotalPaise / 100)} calculated on server.`,
      metadata: { extraDays, extraRentalPaise, extraTaxPaise, extraTotalPaise, newEndAt: newEnd },
    });
    tx.set(ev.ref, ev.data);

    return {
      bookingId,
      itemTitle: b.itemTitle,
      takerEmail: b.takerEmail,
      ownerId: b.ownerId,
      ownerEmail: b.ownerEmail,
      extendedDays: nextExtendedDays,
      newEndAt: newEnd,
      extraRentalPaise,
      extraTaxPaise,
      extraTotalPaise,
    };
  });

  const extraInr = Math.round(outcome.extraTotalPaise / 100);
  await Promise.all([
    db.collection("notifications").add({
      recipientUid: callerUid,
      recipientEmail: outcome.takerEmail || "",
      subject: `Rental Extended: +${extraDays} Days`,
      body: `Your rental for "${outcome.itemTitle}" was extended by ${extraDays} day(s) (additional ₹${extraInr}).`,
      eventType: "DELIVERED",
      timestamp: Date.now(),
      isRead: false,
    }),
    outcome.ownerId
      ? db.collection("notifications").add({
          recipientUid: outcome.ownerId,
          recipientEmail: outcome.ownerEmail || "",
          subject: `Rental Extended: ${outcome.itemTitle} (+${extraDays} Days)`,
          body: `Borrower extended "${outcome.itemTitle}" by ${extraDays} day(s) (additional ₹${extraInr}).`,
          eventType: "DELIVERED",
          timestamp: Date.now(),
          isRead: false,
        })
      : Promise.resolve(),
  ]);

  return { success: true, ...outcome };
});

export const submitReview = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  await verifyUserAccountActive(callerUid);
  const data = request.data || {};
  const itemId = requireNonEmptyString(data.itemId, "itemId");
  const rating = Math.floor(Number(data.rating));
  if (!Number.isInteger(rating) || rating < 1 || rating > 5) {
    throw new HttpsError("invalid-argument", "Rating must be an integer between 1 and 5.");
  }
  const comment = typeof data.comment === "string" ? data.comment.trim() : "";
  if (comment.length < 3 || comment.length > 1000) {
    throw new HttpsError("invalid-argument", "Review comment must be between 3 and 1000 characters.");
  }

  // Verify completed booking eligibility for this borrower & item
  const completedSnap = await db
    .collection(BOOKINGS_COLLECTION)
    .where("takerId", "==", callerUid)
    .where("itemId", "==", itemId)
    .get();
  const hasCompletedBooking = completedSnap.docs.some((doc) => {
    const s = normalizeBookingStatusForStateMachine(doc.data()?.status);
    return s === "COMPLETED" || s === "COMPLETED_RETURNED";
  });
  if (!hasCompletedBooking) {
    throw new HttpsError(
      "failed-precondition",
      "Only borrowers who have completed a rental of this item can submit a verified review."
    );
  }

  const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
  const reviewRef = db.collection(REVIEWS_COLLECTION).doc(`rev_${itemId}_${callerUid}`);
  const userRef = db.collection(USERS_COLLECTION).doc(callerUid);

  const outcome = await db.runTransaction(async (tx) => {
    const [itemDoc, existingReviewDoc, userDoc, itemReviewsSnap] = await Promise.all([
      tx.get(itemRef),
      tx.get(reviewRef),
      tx.get(userRef),
      tx.get(db.collection(REVIEWS_COLLECTION).where("itemId", "==", itemId)),
    ]);

    if (!itemDoc.exists) throw new HttpsError("not-found", "Rental item not found.");
    const item = itemDoc.data()!;
    if (item.ownerId === callerUid) {
      throw new HttpsError("permission-denied", "Owners cannot review their own rental listings.");
    }
    if (existingReviewDoc.exists) {
      throw new HttpsError("already-exists", "You have already submitted a review for this listing.");
    }

    const userData = userDoc.data() || {};
    const authorName = userData.fullName || request.auth?.token?.email || "Verified Borrower";
    const now = Date.now();
    const reviewData = {
      id: reviewRef.id,
      itemId,
      authorId: callerUid,
      authorName,
      rating,
      comment,
      status: "APPROVED",
      verifiedRental: true,
      timestamp: now,
    };

    const allRatings = itemReviewsSnap.docs.map((d) => Number(d.data()?.rating || 5));
    allRatings.push(rating);
    const avg = Math.round((allRatings.reduce((a, b) => a + b, 0) / allRatings.length) * 10) / 10;

    tx.set(reviewRef, reviewData);
    tx.update(itemRef, {
      rating: avg,
      reviewCount: allRatings.length,
      updatedAt: now,
    });

    return { review: reviewData, averageRating: avg, reviewCount: allRatings.length };
  });

  return { success: true, ...outcome };
});

// =========================================================================
// PHASE 10: OWNER DELIVERY TRACKING (GENUINE MANUAL OR PROVIDER TRACKING)
// =========================================================================

const VALID_DELIVERY_TRACKING_STATUSES = [
  "AWAITING_DISPATCH",
  "PICKUP_SCHEDULED",
  "DISPATCHED",
  "IN_TRANSIT",
  "DELIVERED",
  "RETURN_PICKUP_SCHEDULED",
  "RETURN_IN_TRANSIT",
  "RETURN_DELIVERED",
  "DELIVERY_FAILED",
];

export const updateDeliveryTracking = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const data = request.data || {};
  const bookingId = requireNonEmptyString(data.bookingId, "bookingId");
  const deliveryStatusRaw = requireNonEmptyString(data.deliveryStatus, "deliveryStatus");
  const deliveryStatus = deliveryStatusRaw.trim().toUpperCase();
  if (!VALID_DELIVERY_TRACKING_STATUSES.includes(deliveryStatus)) {
    throw new HttpsError(
      "invalid-argument",
      `Invalid deliveryStatus "${deliveryStatus}". Must be one of: ${VALID_DELIVERY_TRACKING_STATUSES.join(", ")}.`
    );
  }

  const assignedPartnerName = typeof data.assignedPartnerName === "string" ? data.assignedPartnerName.trim() : "";
  const trackingId = typeof data.trackingId === "string" ? data.trackingId.trim() : "";
  const proofImageUrl = typeof data.proofImageUrl === "string" ? data.proofImageUrl.trim() : "";
  const failureReason = typeof data.failureReason === "string" ? data.failureReason.trim() : "";
  const notes = typeof data.notes === "string" ? data.notes.trim() : "";

  if (deliveryStatus === "DELIVERY_FAILED" && !failureReason) {
    throw new HttpsError("invalid-argument", "failureReason is required when reporting DELIVERY_FAILED.");
  }

  const isAdmin = await isCallerActiveAdmin(request);
  const bookingRef = db.collection(BOOKINGS_COLLECTION).doc(bookingId);

  const outcome = await db.runTransaction(async (tx) => {
    const bDoc = await tx.get(bookingRef);
    if (!bDoc.exists) throw new HttpsError("not-found", "Booking not found.");
    const b = bDoc.data()!;
    if (b.ownerId !== callerUid && !isAdmin) {
      throw new HttpsError("permission-denied", "Only the listing owner or an active admin can update delivery tracking.");
    }

    const now = Date.now();
    const isReturnTrack = deliveryStatus.startsWith("RETURN_");
    const trackingSource = trackingId ? "MANUAL_OR_CARRIER_ENTRY" : "MANUAL_STATUS_ONLY";

    const updateFields: Record<string, any> = {
      deliveryTrackingStatus: deliveryStatus,
      trackingSource,
      deliveryUpdatedAt: now,
      deliveryUpdatedBy: callerUid,
      updatedAt: now,
    };
    if (assignedPartnerName) {
      if (isReturnTrack) updateFields.returnDeliveryPartner = assignedPartnerName;
      else updateFields.deliveryPartner = assignedPartnerName;
    }
    if (trackingId) {
      if (isReturnTrack) updateFields.returnTrackingNumber = trackingId;
      else updateFields.trackingNumber = trackingId;
    }
    if (proofImageUrl) updateFields.deliveryProofImageUrl = proofImageUrl;
    if (failureReason) updateFields.deliveryFailureReason = failureReason;
    if (notes) updateFields.deliveryNotes = notes;

    const currentStatus = normalizeBookingStatusForStateMachine(b.status);
    const eventEntry = buildBookingEventRecord({
      bookingId,
      itemId: b.itemId,
      takerId: b.takerId,
      ownerId: b.ownerId,
      actorUid: callerUid,
      actorRole: isAdmin ? "ADMIN" : "RENTER",
      eventType: "DELIVERY_TRACKING_UPDATED",
      fromStatus: currentStatus,
      toStatus: currentStatus,
      summary: `Logistics updated to ${deliveryStatus}${assignedPartnerName ? ` (${assignedPartnerName})` : ""}${trackingId ? ` • Ref: ${trackingId}` : " (Manual update)"}.`,
      metadata: {
        deliveryStatus,
        assignedPartnerName: assignedPartnerName || null,
        trackingId: trackingId || null,
        trackingSource,
        proofImageUrl: proofImageUrl || null,
        failureReason: failureReason || null,
      },
    });

    tx.update(bookingRef, updateFields);
    tx.set(eventEntry.ref, eventEntry.data);

    return {
      bookingId,
      itemTitle: b.itemTitle,
      takerId: b.takerId,
      takerEmail: b.takerEmail,
      deliveryStatus,
      trackingSource,
      trackingId: trackingId || null,
    };
  });

  if (outcome.takerId) {
    await db.collection("notifications").add({
      recipientUid: outcome.takerId,
      recipientEmail: outcome.takerEmail || "",
      subject: `Logistics Update: ${outcome.itemTitle} (${outcome.deliveryStatus})`,
      body: `Delivery status for "${outcome.itemTitle}" is now ${outcome.deliveryStatus}${outcome.trackingId ? ` (Ref: ${outcome.trackingId})` : " (Updated manually by owner)"}.`,
      eventType: "DELIVERED",
      timestamp: Date.now(),
      isRead: false,
    });
  }

  return { success: true, ...outcome };
});

// =========================================================================
// PHASE 13: ADMIN & SUPER ADMIN GOVERNANCE CALLABLES
// =========================================================================

// 27. DEMOTE ADMINISTRATOR TO REGULAR USER (SUPER ADMIN ONLY)
export const demoteAdmin = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const caller = await verifySuperAdminCaller(request);
  const targetUid = requireNonEmptyString(request.data?.targetUid, "targetUid");
  const reason = typeof request.data?.reason === "string" && request.data.reason.trim()
    ? request.data.reason.trim()
    : "Administrator role revoked by Super Admin";

  if (targetUid === caller.uid) {
    throw new HttpsError("failed-precondition", "Cannot demote your own Super Admin account.");
  }

  const targetAdminDoc = await db.collection(ADMIN_USERS_COLLECTION).doc(targetUid).get();
  if (targetAdminDoc.exists && targetAdminDoc.data()?.role === "super_admin") {
    await assertNotLastActiveSuperAdmin(targetUid);
    throw new HttpsError("failed-precondition", "Cannot demote a Super Admin master root account.");
  }

  const now = Date.now();
  if (targetAdminDoc.exists) {
    await db.collection(ADMIN_USERS_COLLECTION).doc(targetUid).delete();
  }
  await db.collection(USERS_COLLECTION).doc(targetUid).set(
    {
      role: "TAKER",
      activeRole: "TAKER",
      adminLevel: "NONE",
      adminPermissions: [],
      updatedAt: now,
    },
    { merge: true }
  );

  try {
    await auth.revokeRefreshTokens(targetUid);
    await auth.setCustomUserClaims(targetUid, { admin: false, superAdmin: false, role: "TAKER" });
  } catch (e: any) {
    console.warn("demoteAdmin claims update warning:", e?.message);
  }

  await recordAuditLog(
    caller.uid,
    caller.email,
    caller.role,
    "DEMOTE_ADMIN",
    targetUid,
    "ADMIN",
    `Demoted administrator ${targetUid} to regular user. Reason: ${reason}`,
    { reason }
  );

  return { success: true, targetUid, role: "TAKER" };
});

// 28. ADMIN / SUPER ADMIN BOOKING OVERRIDE (AUDITED, NEVER CLIENT WRITE)
export const adminOverrideBookingStatus = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const caller = await verifySuperAdminCaller(request);
  const bookingId = requireNonEmptyString(request.data?.bookingId, "bookingId");
  const targetStatus = requireNonEmptyString(request.data?.targetStatus, "targetStatus").toUpperCase();
  const reason = requireNonEmptyString(request.data?.reason, "reason").slice(0, 500);

  const allowedStatuses = [
    "PENDING_APPROVAL",
    "APPROVED_AWAITING_PICKUP",
    "ACTIVE_IN_USE",
    "RETURN_REQUESTED",
    "RETURN_RECEIVED",
    "DEPOSIT_SETTLEMENT_PENDING",
    "DISPUTED",
    "DECLINED",
    "CANCELLED",
    "COMPLETED",
  ];
  if (!allowedStatuses.includes(targetStatus)) {
    throw new HttpsError("invalid-argument", `Unsupported override status: ${targetStatus}`);
  }

  const bookingRef = db.collection(BOOKINGS_COLLECTION).doc(bookingId);
  const bDoc = await bookingRef.get();
  if (!bDoc.exists) {
    throw new HttpsError("not-found", "Booking not found.");
  }
  const booking = bDoc.data()!;
  const previousStatus = String(booking.status || "UNKNOWN");
  const now = Date.now();

  await db.runTransaction(async (tx) => {
    const freshB = await tx.get(bookingRef);
    if (!freshB.exists) throw new HttpsError("not-found", "Booking not found.");

    tx.update(bookingRef, {
      status: targetStatus,
      adminOverrideNotes: reason,
      adminOverriddenBy: caller.uid,
      adminOverriddenAt: now,
      updatedAt: now,
    });

    const ev = buildBookingEventRecord({
      bookingId,
      itemId: booking.itemId || "",
      takerId: booking.takerId || "",
      ownerId: booking.ownerId || "",
      actorUid: caller.uid,
      actorRole: "ADMIN",
      eventType: "ADMIN_OVERRIDE_BOOKING",
      fromStatus: previousStatus,
      toStatus: targetStatus,
      summary: `Super Admin overrode status from ${previousStatus} -> ${targetStatus}. Reason: ${reason}`,
      metadata: { reason },
    });
    tx.set(ev.ref, ev.data);
  });

  await Promise.all([
    recordAuditLog(
      caller.uid,
      caller.email,
      caller.role,
      "ROOT_OVERRIDE_BOOKING",
      bookingId,
      "BOOKING",
      `Overrode booking ${bookingId} status (${previousStatus} -> ${targetStatus}). Reason: ${reason}`,
      { previousStatus, targetStatus, reason }
    ),
    db.collection("notifications").add({
      bookingId,
      recipientUid: booking.takerId || "",
      recipientEmail: booking.takerEmail || "",
      subject: `Order Status Updated: ${booking.itemTitle || bookingId}`,
      body: `Platform governance updated booking status to ${targetStatus}. Note: ${reason}`,
      eventType: "BOOKING_UPDATE",
      timestamp: now,
      isRead: false,
    }),
    db.collection("notifications").add({
      bookingId,
      recipientUid: booking.ownerId || "",
      recipientEmail: booking.ownerEmail || "",
      subject: `Order Status Updated: ${booking.itemTitle || bookingId}`,
      body: `Platform governance updated booking status to ${targetStatus}. Note: ${reason}`,
      eventType: "BOOKING_UPDATE",
      timestamp: now,
      isRead: false,
    }),
  ]);

  return { success: true, bookingId, previousStatus, targetStatus };
});

// 29. SUPPORT TICKET CREATION & ADMIN GOVERNANCE
export const createSupportTicket = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const userProfile = await verifyUserAccountActive(callerUid);

  const category = typeof request.data?.category === "string" && request.data.category.trim()
    ? request.data.category.trim()
    : "GENERAL";
  const subject = requireNonEmptyString(request.data?.subject, "subject").slice(0, 160);
  const message = requireNonEmptyString(request.data?.message, "message").slice(0, 2000);
  const bookingId = typeof request.data?.bookingId === "string" ? request.data.bookingId.trim() : "";

  const now = Date.now();
  const ticketRef = db.collection(SUPPORT_TICKETS_COLLECTION).doc();
  const ticketData = {
    id: ticketRef.id,
    authorId: callerUid,
    authorName: userProfile.fullName || userProfile.email || callerUid,
    authorEmail: userProfile.email || userProfile.phoneOrEmail || "",
    category,
    subject,
    message,
    ...(bookingId ? { bookingId } : {}),
    status: "OPEN",
    timestamp: now,
    createdAt: now,
    updatedAt: now,
  };
  await ticketRef.set(ticketData);
  return { success: true, ticketId: ticketRef.id, ticket: ticketData };
});

export const updateSupportTicket = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const caller = await verifyCallerAdmin(
    callerUid,
    ["SUPPORT_MANAGE", "SUPPORT_TICKETS", "RESOLVE_DISPUTES"],
    request.auth?.token
  );
  const ticketId = requireNonEmptyString(request.data?.ticketId, "ticketId");
  const nextStatus = requireNonEmptyString(request.data?.status, "status").toUpperCase();
  const resolutionNotes = typeof request.data?.resolutionNotes === "string"
    ? request.data.resolutionNotes.trim().slice(0, 1000)
    : "";
  const assignedAdminUid = typeof request.data?.assignedAdminUid === "string" && request.data.assignedAdminUid.trim()
    ? request.data.assignedAdminUid.trim()
    : caller.uid;
  const internalNote = typeof request.data?.internalNote === "string"
    ? request.data.internalNote.trim().slice(0, 1500)
    : "";

  if (!["OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED"].includes(nextStatus)) {
    throw new HttpsError("invalid-argument", `Invalid ticket status: ${nextStatus}`);
  }

  const ticketRef = db.collection(SUPPORT_TICKETS_COLLECTION).doc(ticketId);
  const ticketSnap = await ticketRef.get();
  if (!ticketSnap.exists) {
    throw new HttpsError("not-found", "Support ticket not found.");
  }
  const ticket = ticketSnap.data()!;
  const now = Date.now();

  await ticketRef.update({
    status: nextStatus,
    resolutionNotes,
    assignedAdminUid,
    updatedAt: now,
  });

  if (internalNote.length > 0) {
    await db.collection(SUPPORT_TICKET_NOTES_COLLECTION).add({
      ticketId,
      authorAdminUid: caller.uid,
      authorAdminEmail: caller.email,
      authorAdminRole: caller.role,
      note: internalNote,
      createdAt: now,
    });
  }

  await Promise.all([
    recordAuditLog(
      caller.uid,
      caller.email,
      caller.role,
      "UPDATE_SUPPORT_TICKET",
      ticketId,
      "SUPPORT_TICKET",
      `Updated ticket "${ticket.subject || ticketId}" to ${nextStatus}. ${resolutionNotes}`,
      { status: nextStatus, assignedAdminUid, hasInternalNote: internalNote.length > 0 },
      {
        previousState: { status: ticket.status, assignedAdminUid: ticket.assignedAdminUid || "" },
        newState: { status: nextStatus, assignedAdminUid },
      }
    ),
    db.collection("notifications").add({
      recipientUid: ticket.authorId || "",
      recipientEmail: ticket.authorEmail || "",
      subject: `Support Ticket ${nextStatus}: ${ticket.subject || ticketId}`,
      body: resolutionNotes || `Your support request status is now ${nextStatus}.`,
      eventType: "SUPPORT_TICKET_UPDATED",
      relatedEntityType: "SUPPORT_TICKET",
      relatedEntityId: ticketId,
      actionType: "OPEN_SUPPORT_TICKET",
      targetRole: ticket.authorRole || "TAKER",
      timestamp: now,
      isRead: false,
    }),
  ]);

  return { success: true, ticketId, status: nextStatus, assignedAdminUid };
});

// 30. PLATFORM CONFIGURATION MANAGEMENT (SUPER ADMIN WRITE)
export const getPlatformConfig = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  await verifyCallerAdmin(callerUid, ["CONFIG_VIEW", "VIEW_DASHBOARD"], request.auth?.token);

  const doc = await db.collection(PLATFORM_SETTINGS_COLLECTION).doc("globalConfig").get();
  const data = doc.exists ? doc.data()! : {};
  return {
    success: true,
    config: {
      platformFeePercent: typeof data.platformFeePercent === "number" ? data.platformFeePercent : 10,
      taxRatePercent: typeof data.taxRatePercent === "number" ? data.taxRatePercent : 0,
      codMaxLimitInr: typeof data.codMaxLimitInr === "number" ? data.codMaxLimitInr : 15000,
      allowedCategories: Array.isArray(data.allowedCategories)
        ? data.allowedCategories
        : ["Cameras", "Drones", "Electronics", "Audio & Sound", "Tools", "Mobility", "Camping"],
      serviceableCities: Array.isArray(data.serviceableCities)
        ? data.serviceableCities
        : ["Bengaluru", "Mumbai", "Delhi", "Hyderabad", "Pune", "Chennai"],
      serviceablePinCodes: Array.isArray(data.serviceablePinCodes) ? data.serviceablePinCodes : [],
      deliveryZones: Array.isArray(data.deliveryZones)
        ? data.deliveryZones
        : ["HYPER_LOCAL", "CITY_WIDE", "STATE_LEVEL", "NATIONAL"],
      cancellationPolicyText: typeof data.cancellationPolicyText === "string"
        ? data.cancellationPolicyText
        : "Free cancellation before owner approval or handover. Verified refunds are processed via payment gateway.",
      damagePolicyText: typeof data.damagePolicyText === "string"
        ? data.damagePolicyText
        : "Security deposit deductions require documented return inspection evidence and allow borrower dispute arbitration.",
      notificationTemplates: typeof data.notificationTemplates === "object" && data.notificationTemplates !== null
        ? data.notificationTemplates
        : {
            bookingApproved: "Your booking has been approved by the owner. Prepare for secure handover.",
            returnReminder: "Your rental return window is approaching. Schedule return pickup or drop-off.",
            refundProcessed: "Your security deposit refund has been processed by the payment gateway.",
          },
      maintenanceMode: data.maintenanceMode === true,
      updatedBy: data.updatedBy || "",
      updatedAt: data.updatedAt || 0,
    },
  };
});

export const updatePlatformConfig = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const caller = await verifySuperAdminCaller(request);
  const data = request.data || {};
  const reason = requireNonEmptyString(data.reason || "Platform configuration update", "reason").slice(0, 300);

  const platformFeePercent = Number(data.platformFeePercent ?? 10);
  const taxRatePercent = Number(data.taxRatePercent ?? 0);
  const codMaxLimitInr = Math.floor(Number(data.codMaxLimitInr ?? 15000));

  if (!Number.isFinite(platformFeePercent) || platformFeePercent < 0 || platformFeePercent > 30) {
    throw new HttpsError("invalid-argument", "platformFeePercent must be between 0 and 30.");
  }
  if (!Number.isFinite(taxRatePercent) || taxRatePercent < 0 || taxRatePercent > 28) {
    throw new HttpsError("invalid-argument", "taxRatePercent must be between 0 and 28.");
  }
  if (!Number.isFinite(codMaxLimitInr) || codMaxLimitInr < 0 || codMaxLimitInr > 100000) {
    throw new HttpsError("invalid-argument", "codMaxLimitInr must be between 0 and 100000.");
  }

  const allowedCategories = Array.isArray(data.allowedCategories)
    ? data.allowedCategories.map((c: any) => String(c).trim()).filter(Boolean)
    : undefined;
  const serviceableCities = Array.isArray(data.serviceableCities)
    ? data.serviceableCities.map((c: any) => String(c).trim()).filter(Boolean)
    : undefined;
  const serviceablePinCodes = Array.isArray(data.serviceablePinCodes)
    ? data.serviceablePinCodes.map((p: any) => String(p).trim()).filter((p: string) => /^\d{6}$/.test(p))
    : undefined;
  const deliveryZones = Array.isArray(data.deliveryZones)
    ? data.deliveryZones.map((z: any) => String(z).trim().toUpperCase()).filter(Boolean)
    : undefined;

  const cfgRef = db.collection(PLATFORM_SETTINGS_COLLECTION).doc("globalConfig");
  const prevSnap = await cfgRef.get();
  const prevData = prevSnap.exists ? prevSnap.data()! : {};

  const now = Date.now();
  const payload: Record<string, any> = {
    platformFeePercent,
    taxRatePercent,
    codMaxLimitInr,
    maintenanceMode: data.maintenanceMode === true,
    updatedBy: caller.uid,
    updatedAt: now,
  };
  if (allowedCategories) payload.allowedCategories = allowedCategories;
  if (serviceableCities) payload.serviceableCities = serviceableCities;
  if (serviceablePinCodes) payload.serviceablePinCodes = serviceablePinCodes;
  if (deliveryZones) payload.deliveryZones = deliveryZones;
  if (typeof data.cancellationPolicyText === "string") {
    payload.cancellationPolicyText = data.cancellationPolicyText.trim().slice(0, 2000);
  }
  if (typeof data.damagePolicyText === "string") {
    payload.damagePolicyText = data.damagePolicyText.trim().slice(0, 2000);
  }
  if (typeof data.notificationTemplates === "object" && data.notificationTemplates !== null) {
    const cleanTemplates: Record<string, string> = {};
    for (const [k, v] of Object.entries(data.notificationTemplates)) {
      if (typeof v === "string" && k.trim().length > 0) {
        cleanTemplates[k.trim().slice(0, 64)] = v.trim().slice(0, 500);
      }
    }
    payload.notificationTemplates = cleanTemplates;
  }

  await cfgRef.set(payload, { merge: true });
  await recordAuditLog(
    caller.uid,
    caller.email,
    caller.role,
    "UPDATE_PLATFORM_CONFIG",
    "globalConfig",
    "PLATFORM",
    `Updated platform config: fee=${platformFeePercent}%, tax=${taxRatePercent}%, codLimit=₹${codMaxLimitInr}. Reason: ${reason}`,
    { reason },
    { previousState: prevData, newState: payload }
  );

  return { success: true, config: payload };
});

// 31. ADMIN FINANCIAL REPORT (STRICT FINANCE/REPORTS RBAC + DATE FILTERS)
export const getAdminFinancialReport = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const caller = await verifyCallerAdmin(
    callerUid,
    ["REPORTS_VIEW", "PAYMENTS_VIEW", "MANAGE_FINANCE"],
    request.auth?.token
  );

  const startDateMs = typeof request.data?.startDateMs === "number" && request.data.startDateMs > 0
    ? Math.floor(request.data.startDateMs)
    : 0;
  const endDateMs = typeof request.data?.endDateMs === "number" && request.data.endDateMs > 0
    ? Math.floor(request.data.endDateMs)
    : 0;

  const inRange = (ts: unknown): boolean => {
    const n = Number(ts || 0);
    if (startDateMs > 0 && n > 0 && n < startDateMs) return false;
    if (endDateMs > 0 && n > 0 && n > endDateMs) return false;
    return true;
  };

  const [paymentsSnap, refundsSnap, settlementsSnap, codSnap, disputesSnap, ledgerSnap] = await Promise.all([
    db.collection(PAYMENTS_COLLECTION).get(),
    db.collection(REFUNDS_COLLECTION).get(),
    db.collection("ownerSettlements").get(),
    db.collection("codCollections").get(),
    db.collection(DISPUTES_COLLECTION).where("status", "in", ["OPEN", "UNDER_REVIEW", "AWAITING_EVIDENCE"]).get(),
    db.collection(LEDGER_ENTRIES_COLLECTION).get(),
  ]);

  let totalCapturedPaise = 0;
  let pendingTransactionsPaise = 0;
  let pendingTransactionsCount = 0;
  let failedPaymentsCount = 0;
  const recentPayments: Array<Record<string, any>> = [];

  paymentsSnap.forEach((doc) => {
    const p = doc.data();
    const ts = Number(p.capturedAt || p.createdAt || 0);
    if (!inRange(ts)) return;
    const amt = Math.max(0, Math.floor(Number(p.capturedAmountPaise || p.amountPaise || 0)));
    if (p.status === "CAPTURED" || p.status === "PARTIALLY_REFUNDED" || p.status === "REFUNDED") {
      totalCapturedPaise += amt;
    } else if (p.status === "CREATED" || p.status === "PENDING" || p.status === "AUTHORIZED") {
      pendingTransactionsCount += 1;
      pendingTransactionsPaise += amt;
    } else if (p.status === "FAILED") {
      failedPaymentsCount += 1;
    }
    recentPayments.push({
      id: doc.id,
      bookingId: p.bookingId || "",
      amountPaise: amt,
      status: p.status || "UNKNOWN",
      paymentMethod: p.paymentMethod || p.paymentChannel || "ONLINE",
      providerReference: p.gatewayPaymentId || p.gatewayOrderId || "",
      timestamp: ts,
    });
  });

  recentPayments.sort((a, b) => b.timestamp - a.timestamp);

  let totalRefundedPaise = 0;
  let pendingRefundsCount = 0;
  const recentRefunds: Array<Record<string, any>> = [];
  refundsSnap.forEach((doc) => {
    const r = doc.data();
    const ts = Number(r.processedAt || r.createdAt || 0);
    if (!inRange(ts)) return;
    const amt = Math.max(0, Math.floor(Number(r.amountPaise || 0)));
    if (r.status === "PROCESSED") {
      totalRefundedPaise += amt;
    } else if (r.status === "PENDING") {
      pendingRefundsCount += 1;
    }
    recentRefunds.push({
      id: doc.id,
      bookingId: r.bookingId || "",
      amountPaise: amt,
      status: r.status || "PENDING",
      reason: r.reason || "",
      timestamp: ts,
    });
  });
  recentRefunds.sort((a, b) => b.timestamp - a.timestamp);

  let platformRevenuePaise = 0;
  ledgerSnap.forEach((doc) => {
    const l = doc.data();
    if (!inRange(l.createdAt)) return;
    const acct = String(l.account || l.accountCode || "").toUpperCase();
    if (acct === "PLATFORM_FEE_REVENUE" || acct === "PLATFORM_COMMISSION") {
      const amt = Math.max(0, Math.floor(Number(l.amountPaise || 0)));
      if (String(l.direction || l.entryType || "").toUpperCase() === "CREDIT") platformRevenuePaise += amt;
      else if (String(l.direction || l.entryType || "").toUpperCase() === "DEBIT") platformRevenuePaise -= amt;
    }
  });
  platformRevenuePaise = Math.max(0, platformRevenuePaise);

  let settledPayoutsPaise = 0;
  let pendingPayoutsPaise = 0;
  settlementsSnap.forEach((doc) => {
    const s = doc.data();
    if (!inRange(s.settledAt || s.createdAt)) return;
    const amt = Math.max(0, Math.floor(Number(s.amountPaise || 0)));
    if (s.status === "PROCESSED") settledPayoutsPaise += amt;
    else if (s.status === "PENDING" || s.status === "PROCESSING" || s.status === "PENDING_PROVIDER_CONFIRMATION") {
      pendingPayoutsPaise += amt;
    }
  });

  let codExpectedPaise = 0;
  let codCollectedPaise = 0;
  codSnap.forEach((doc) => {
    const c = doc.data();
    if (!inRange(c.createdAt)) return;
    codExpectedPaise += Math.max(0, Math.floor(Number(c.expectedAmountPaise || 0)));
    codCollectedPaise += Math.max(0, Math.floor(Number(c.collectedAmountPaise || 0)));
  });

  let openDisputesEscrowPaise = 0;
  disputesSnap.forEach((doc) => {
    openDisputesEscrowPaise += Math.max(0, Math.floor(Number(doc.data().disputedAmountPaise || 0)));
  });

  await recordAuditLog(
    caller.uid,
    caller.email,
    caller.role,
    "VIEW_FINANCIAL_REPORT",
    "FINANCE",
    "PLATFORM",
    "Generated verified platform financial & reconciliation report",
    { startDateMs, endDateMs }
  );

  return {
    success: true,
    report: {
      grossBookingVolumePaise: totalCapturedPaise + codCollectedPaise,
      platformRevenuePaise,
      totalCapturedPaise,
      totalRefundedPaise,
      settledPayoutsPaise,
      pendingPayoutsPaise,
      pendingTransactionsPaise,
      pendingTransactionsCount,
      codExpectedPaise,
      codCollectedPaise,
      failedPaymentsCount,
      pendingRefundsCount,
      openDisputesCount: disputesSnap.size,
      openDisputesEscrowPaise,
      recentPayments: recentPayments.slice(0, 50),
      recentRefunds: recentRefunds.slice(0, 50),
      periodStartMs: startDateMs,
      periodEndMs: endDateMs,
      generatedAt: Date.now(),
    },
  };
});

export const getAdminAuditLogs = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  await verifyCallerAdmin(callerUid, ["SECURITY_AUDIT", "VIEW_AUDIT_LOGS"], request.auth?.token);

  const requestedLimit = Math.min(200, Math.max(10, Math.floor(Number(request.data?.limit ?? 100))));
  const actionFilter = typeof request.data?.actionFilter === "string" ? request.data.actionFilter.trim().toUpperCase() : "";
  const resultFilter = typeof request.data?.resultFilter === "string" ? request.data.resultFilter.trim().toUpperCase() : "";

  const snap = await db.collection(AUDIT_LOGS_COLLECTION)
    .orderBy("timestamp", "desc")
    .limit(requestedLimit)
    .get();

  let logs = snap.docs.map((d) => ({ id: d.id, ...d.data() })) as Array<Record<string, any>>;
  if (actionFilter) {
    logs = logs.filter((l) => String(l.action || "").toUpperCase().includes(actionFilter));
  }
  if (resultFilter) {
    logs = logs.filter((l) => String(l.result || "SUCCESS").toUpperCase() === resultFilter);
  }

  return {
    success: true,
    logs,
  };
});

// 32. UPDATE ADMIN PERMISSIONS & SCOPE (SUPER ADMIN ONLY)
export const updateAdminPermissions = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const caller = await verifySuperAdminCaller(request);
  const data = request.data || {};
  const targetUid = requireNonEmptyString(data.targetUid, "targetUid");
  const reason = typeof data.reason === "string" && data.reason.trim()
    ? data.reason.trim().slice(0, 300)
    : "Permissions updated by Super Admin";

  if (targetUid === caller.uid) {
    throw new HttpsError("failed-precondition", "Cannot modify your own Super Admin permissions.");
  }

  const targetRef = db.collection(ADMIN_USERS_COLLECTION).doc(targetUid);
  const targetSnap = await targetRef.get();
  if (!targetSnap.exists) {
    throw new HttpsError("not-found", "Target administrator not found.");
  }
  const prev = targetSnap.data() as AdminUserRecord;
  if (prev.role === "super_admin") {
    await assertNotLastActiveSuperAdmin(targetUid);
    throw new HttpsError("failed-precondition", "Cannot alter permissions of a Super Admin root account.");
  }

  const nextRole = typeof data.role === "string" && data.role.trim()
    ? data.role.trim() as AdminRole
    : prev.role;
  if (!ALL_ROLES.includes(nextRole) || nextRole === "super_admin") {
    throw new HttpsError("invalid-argument", `Invalid administrator role: ${nextRole}`);
  }

  const validPermissionCodes = new Set([
    ...ADMIN_PERMISSION_CATALOG.map((p) => p.code),
    ...Object.keys(PERMISSION_LEGACY_ALIASES),
    "VIEW_DASHBOARD",
  ]);
  const incomingPerms = Array.isArray(data.permissions)
    ? data.permissions.map((p: any) => String(p).trim().toUpperCase()).filter((p: string) => validPermissionCodes.has(p))
    : ROLE_PERMISSIONS[nextRole] || prev.permissions;

  // Normal admins must NEVER hold ALL_ACCESS or CONFIG_MANAGE or ADMINS_MANAGE
  const sanitizedPermissions = Array.from(new Set(
    incomingPerms.filter((p: string) => p !== "ALL_ACCESS" && p !== "CONFIG_MANAGE" && p !== "ADMINS_MANAGE")
  ));

  const nextDepartment = typeof data.department === "string" && data.department.trim()
    ? data.department.trim().slice(0, 80)
    : ROLE_DEPARTMENTS[nextRole] || prev.department;
  const assignedArea = typeof data.assignedArea === "string" ? data.assignedArea.trim().slice(0, 120) : undefined;
  const revokeSession = data.revokeSession === true;

  const now = Date.now();
  const updatePayload: Record<string, any> = {
    role: nextRole,
    department: nextDepartment,
    permissions: sanitizedPermissions,
    updatedAt: now,
  };
  if (assignedArea !== undefined) {
    updatePayload.assignedArea = assignedArea;
  }

  await targetRef.update(updatePayload);
  await db.collection(USERS_COLLECTION).doc(targetUid).set(
    {
      adminLevel: nextRole.toUpperCase(),
      adminPermissions: sanitizedPermissions,
      ...(assignedArea !== undefined ? { assignedArea } : {}),
      updatedAt: now,
    },
    { merge: true }
  );

  await auth.setCustomUserClaims(
    targetUid,
    buildAdminCustomClaims(nextRole, sanitizedPermissions, prev.status === "ACTIVE")
  );
  if (revokeSession) {
    await auth.revokeRefreshTokens(targetUid);
  }

  await recordAuditLog(
    caller.uid,
    caller.email,
    caller.role,
    "UPDATE_ADMIN_PERMISSIONS",
    targetUid,
    "ADMIN",
    `Updated permissions/role for ${prev.email} (${nextRole}, ${sanitizedPermissions.length} permissions). Reason: ${reason}`,
    { reason, revokeSession },
    {
      previousState: { role: prev.role, department: prev.department, permissions: prev.permissions },
      newState: { role: nextRole, department: nextDepartment, permissions: sanitizedPermissions, assignedArea },
    }
  );

  return {
    success: true,
    targetUid,
    role: nextRole,
    department: nextDepartment,
    permissions: sanitizedPermissions,
    sessionRevoked: revokeSession,
  };
});

// 33. REVOKE ADMINISTRATOR ACTIVE SESSIONS (SUPER ADMIN ONLY)
export const revokeAdminSession = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const caller = await verifySuperAdminCaller(request);
  const targetUid = requireNonEmptyString(request.data?.targetUid, "targetUid");
  const reason = typeof request.data?.reason === "string" && request.data.reason.trim()
    ? request.data.reason.trim().slice(0, 300)
    : "Session revoked by Super Admin";

  if (targetUid === caller.uid) {
    throw new HttpsError("failed-precondition", "Cannot revoke your own active Super Admin session via this endpoint.");
  }

  const targetSnap = await db.collection(ADMIN_USERS_COLLECTION).doc(targetUid).get();
  if (!targetSnap.exists) {
    throw new HttpsError("not-found", "Target administrator not found.");
  }
  const target = targetSnap.data() as AdminUserRecord;
  const now = Date.now();

  await auth.revokeRefreshTokens(targetUid);
  await db.collection(ADMIN_USERS_COLLECTION).doc(targetUid).update({
    sessionRevokedAt: now,
    updatedAt: now,
  });

  await recordAuditLog(
    caller.uid,
    caller.email,
    caller.role,
    "REVOKE_ADMIN_SESSION",
    targetUid,
    "SECURITY",
    `Revoked all active sessions/refresh tokens for admin ${target.email}. Reason: ${reason}`,
    { reason, revokedAt: now }
  );

  return { success: true, targetUid, revokedAt: now };
});

// 34. SECURE ADMINISTRATOR INVITATION WORKFLOW (SUPER ADMIN ONLY)
export const inviteAdmin = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const caller = await verifySuperAdminCaller(request);
  const data = request.data || {};
  const cleanEmail = requireNonEmptyString(data.email, "email").toLowerCase();
  const fullName = requireNonEmptyString(data.fullName, "fullName").slice(0, 120);
  const role = requireNonEmptyString(data.role, "role") as AdminRole;
  const assignedArea = typeof data.assignedArea === "string" ? data.assignedArea.trim().slice(0, 120) : "All India";

  if (!ALL_ROLES.includes(role) || role === "super_admin") {
    throw new HttpsError("invalid-argument", `Invalid invite role: ${role}. Cannot invite secondary super_admin.`);
  }

  const validPermissionCodes = new Set([
    ...ADMIN_PERMISSION_CATALOG.map((p) => p.code),
    ...Object.keys(PERMISSION_LEGACY_ALIASES),
    "VIEW_DASHBOARD",
  ]);
  const rawPerms: string[] = Array.isArray(data.permissions) && data.permissions.length > 0
    ? data.permissions.map((p: any) => String(p).trim().toUpperCase()).filter((p: string) => validPermissionCodes.has(p))
    : ROLE_PERMISSIONS[role] || [];
  const permissions: string[] = Array.from(new Set<string>(
    rawPerms.filter((p: string) => p !== "ALL_ACCESS" && p !== "CONFIG_MANAGE" && p !== "ADMINS_MANAGE")
  ));
  const department = typeof data.department === "string" && data.department.trim()
    ? data.department.trim().slice(0, 80)
    : ROLE_DEPARTMENTS[role] || "Operations";

  let userRecord: admin.auth.UserRecord;
  try {
    userRecord = await auth.getUserByEmail(cleanEmail);
  } catch {
    // Generate cryptographic random bootstrap secret (never persisted or logged)
    const bootstrapPassword = `Rs!${crypto.randomBytes(18).toString("base64url")}9A`;
    userRecord = await auth.createUser({
      email: cleanEmail,
      password: bootstrapPassword,
      displayName: fullName,
      emailVerified: false,
    });
  }

  let recoveryLinkGenerated = false;
  let recoveryLink = "";
  try {
    recoveryLink = await auth.generatePasswordResetLink(cleanEmail);
    recoveryLinkGenerated = true;
  } catch {
    // Emulator or custom domain may not generate external reset URLs; fallback is standard Firebase Reset Password flow
    recoveryLinkGenerated = false;
  }

  const now = Date.now();
  const expiresAt = now + 7 * 24 * 60 * 60 * 1000;
  const inviteRef = db.collection(ADMIN_INVITATIONS_COLLECTION).doc();

  const adminRecord: AdminUserRecord = {
    uid: userRecord.uid,
    email: cleanEmail,
    fullName,
    role,
    department,
    permissions,
    status: "ACTIVE",
    mfaEnrolled: false,
    createdAt: now,
    updatedAt: now,
    lastLoginAt: 0,
    createdBy: caller.uid,
  };

  await Promise.all([
    db.collection(ADMIN_USERS_COLLECTION).doc(userRecord.uid).set(adminRecord, { merge: true }),
    db.collection(USERS_COLLECTION).doc(userRecord.uid).set(
      {
        uid: userRecord.uid,
        fullName,
        email: cleanEmail,
        phoneOrEmail: cleanEmail,
        role: "ADMIN",
        activeRole: "ADMIN",
        accountType: "admin",
        adminLevel: role.toUpperCase(),
        adminPermissions: permissions,
        assignedArea,
        kycVerified: true,
        kycStatus: "VERIFIED",
        status: "ACTIVE",
        createdAt: now,
        updatedAt: now,
      },
      { merge: true }
    ),
    inviteRef.set({
      id: inviteRef.id,
      uid: userRecord.uid,
      email: cleanEmail,
      fullName,
      role,
      department,
      permissions,
      assignedArea,
      invitedBy: caller.uid,
      invitedByEmail: caller.email,
      status: "SENT",
      recoveryLinkGenerated,
      createdAt: now,
      expiresAt,
    }),
    auth.setCustomUserClaims(
      userRecord.uid,
      buildAdminCustomClaims(role, permissions, true)
    ),
  ]);

  await recordAuditLog(
    caller.uid,
    caller.email,
    caller.role,
    "INVITE_ADMIN",
    userRecord.uid,
    "ADMIN",
    `Invited administrator ${fullName} (${cleanEmail}) with role [${role}] and ${permissions.length} permissions.`,
    { inviteId: inviteRef.id, role, department, assignedArea, recoveryLinkGenerated },
    { newState: { email: cleanEmail, role, department, permissions, assignedArea } }
  );

  return {
    success: true,
    inviteId: inviteRef.id,
    uid: userRecord.uid,
    email: cleanEmail,
    role,
    department,
    permissions,
    assignedArea,
    recoveryLinkGenerated,
    ...(recoveryLinkGenerated ? { passwordSetupLink: recoveryLink } : {}),
    expiresAt,
  };
});

// 35. SECURE RECIPIENT-OWNED NOTIFICATION DISMISSAL (NO DIRECT CLIENT DELETES)
export const dismissNotifications = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const callerUid = requireAuthUid(request);
  const callerEmail = typeof request.auth?.token?.email === "string"
    ? request.auth.token.email.trim().toLowerCase()
    : "";
  const notificationId = typeof request.data?.notificationId === "string"
    ? request.data.notificationId.trim()
    : "";
  const clearAll = request.data?.clearAll === true;

  if (!clearAll && !notificationId) {
    throw new HttpsError("invalid-argument", "Provide notificationId or clearAll=true.");
  }

  if (notificationId) {
    const ref = db.collection("notifications").doc(notificationId);
    const snap = await ref.get();
    if (!snap.exists) {
      return { success: true, deletedCount: 0 };
    }
    const n = snap.data()!;
    const ownsByUid = n.recipientUid === callerUid;
    const ownsByEmail = callerEmail.length > 0 && String(n.recipientEmail || "").toLowerCase() === callerEmail;
    if (!ownsByUid && !ownsByEmail) {
      throw new HttpsError("permission-denied", "Cannot delete another user's notification.");
    }
    await ref.delete();
    return { success: true, deletedCount: 1 };
  }

  const queries = [
    db.collection("notifications").where("recipientUid", "==", callerUid).limit(200).get(),
  ];
  if (callerEmail.length > 0) {
    queries.push(db.collection("notifications").where("recipientEmail", "==", callerEmail).limit(200).get());
  }
  const snaps = await Promise.all(queries);
  const uniqueRefs = new Map<string, admin.firestore.DocumentReference>();
  for (const snap of snaps) {
    for (const d of snap.docs) {
      uniqueRefs.set(d.id, d.ref);
    }
  }
  if (uniqueRefs.size === 0) {
    return { success: true, deletedCount: 0 };
  }

  const batch = db.batch();
  uniqueRefs.forEach((ref) => batch.delete(ref));
  await batch.commit();
  return { success: true, deletedCount: uniqueRefs.size };
});

// 36. SUPER-ADMIN-ONLY LEGACY DATA SECURITY HARDENING MIGRATION (DRY-RUN & APPLY)
export const runSecurityHardeningMigration = onCall(
  { enforceAppCheck: ENFORCE_APP_CHECK, timeoutSeconds: 300 },
  async (request) => {
    const caller = await verifySuperAdminCaller(request);
    const dryRun = request.data?.dryRun !== false;
    const projectId = process.env.GCLOUD_PROJECT || "rentsphere-9a9a2";

    const report = await executeSecurityHardeningMigration({
      db,
      dryRun,
      projectId,
    });

    await recordAuditLog(
      caller.uid,
      caller.email,
      caller.role,
      dryRun ? "SECURITY_HARDENING_MIGRATION_DRY_RUN" : "SECURITY_HARDENING_MIGRATION_APPLY",
      report.runId,
      "SECURITY",
      `${report.mode}: plannedWrites=${report.totalPlannedWrites}, appliedWrites=${report.totalAppliedWrites}, otpFieldsRemoved=${report.plaintextOtpFieldsRemoved}, forgedAdminFlags=${report.unauthorizedAdminFlagsDetected}`,
      {
        mode: report.mode,
        totalPlannedWrites: report.totalPlannedWrites,
        totalAppliedWrites: report.totalAppliedWrites,
        plaintextOtpFieldsRemoved: report.plaintextOtpFieldsRemoved,
        unauthorizedAdminFlagsDetected: report.unauthorizedAdminFlagsDetected,
        unauthorizedAdminFlagsSanitized: report.unauthorizedAdminFlagsSanitized,
        reviewsPlanned: report.reviewsStatusBackfill.plannedUpdates,
        adminUsersPlanned: report.adminUsersPermissionBackfill.plannedUpdates,
        stockAnomaliesCount: report.itemsStockAudit.anomalies.length,
      }
    );

    return {
      success: true,
      report,
    };
  }
);

// =========================================================================
// PHASE 8 & 10: PAYMENT GATEWAY, WEBHOOKS, DEPOSITS, LEDGER & OWNER SETTLEMENTS
// =========================================================================
export {
  createPaymentOrder,
  verifyPayment,
  processPaymentWebhook,
  initiateRefund,
  processRefundWebhook,
  reconcilePayment,
  reconcileRefund,
  calculateOwnerEarnings,
  initiateOwnerSettlement,
  processSettlementWebhook,
  reconcileSettlement,
  submitPayoutOnboarding,
  reviewPayoutOnboarding,
} from "./payments";

// =========================================================================
// PHASE 14: FCM NOTIFICATIONS, TOKEN MANAGEMENT & SCHEDULED BACKGROUND TASKS
// =========================================================================
export {
  registerFcmToken,
  unregisterFcmToken,
  markNotificationsRead,
  onNotificationCreated,
  sendBookingNotification,
  sendPaymentNotification,
  sendReturnReminder,
  sendOverdueNotification,
  sendRefundNotification,
  processScheduledRentalTasks,
  runScheduledRentalTasksNow,
} from "./notifications";

// =========================================================================
// AUTOMATION, EXPLICIT CONTENT MODERATION & BOOKING AUTO-ACCEPT
// =========================================================================
export {
  getAutomationConfig,
  updateAutomationConfig,
  getAutomationAuditHistory,
  getOwnerAutoAcceptSettings,
  updateOwnerAutoAcceptSettings,
  submitListingAppeal,
  getAdminModerationQueue,
  reviewModerationDecision,
} from "./automation";





