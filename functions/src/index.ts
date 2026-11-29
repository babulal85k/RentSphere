import * as admin from "firebase-admin";
import * as crypto from "crypto";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import {
  AdminRole,
  ALL_ROLES,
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
} from "./types";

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

/**
 * Helper: Record tamper-proof admin audit log
 */
async function recordAuditLog(
  adminId: string,
  adminEmail: string,
  adminRole: string,
  action: string,
  targetId: string,
  targetType: string,
  details: string,
  metadata?: Record<string, any>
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
      metadata: metadata || {},
      timestamp: Date.now(),
    };
    await logDoc.set(log);
  } catch (err) {
    console.error("Failed to write admin audit log:", err);
  }
}

/**
 * Helper: Verify that caller is an active administrator with required permission
 */
async function verifyCallerAdmin(
  callerUid: string,
  requiredPermission?: string
): Promise<AdminUserRecord> {
  const adminDoc = await db.collection(ADMIN_USERS_COLLECTION).doc(callerUid).get();
  if (!adminDoc.exists) {
    const userDoc = await db.collection(USERS_COLLECTION).doc(callerUid).get();
    if (userDoc.exists && (userDoc.data()?.role === "SUPER_ADMIN" || userDoc.data()?.accountType === "super_admin")) {
      return {
        uid: callerUid,
        email: userDoc.data()?.email || userDoc.data()?.phoneOrEmail || "",
        fullName: userDoc.data()?.fullName || "Super Admin",
        role: "super_admin",
        department: "Governance",
        permissions: ["ALL_ACCESS"],
        status: "ACTIVE",
        mfaEnrolled: false,
        createdAt: Date.now()
      };
    }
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
    const hasPermission =
      adminData.permissions &&
      (adminData.permissions.includes("ALL_ACCESS") ||
        adminData.permissions.includes(requiredPermission));
    if (!hasPermission) {
      throw new HttpsError(
        "permission-denied",
        `Access Denied: Missing required permission [${requiredPermission}].`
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
  const callerAdmin = await verifyCallerAdmin(callerUid);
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

// =========================================================================
// 1. INITIALIZE SUPER ADMIN (ONE-TIME BOOTSTRAP)
// =========================================================================
export const initializeSuperAdmin = onCall(
  { enforceAppCheck: false },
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

      // Assign Root Custom Claims
      await auth.setCustomUserClaims(targetUid, {
        admin: true,
        superAdmin: true,
        role: "super_admin",
      });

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
  { enforceAppCheck: false },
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

    // Update lastLoginAt
    await db.collection(ADMIN_USERS_COLLECTION).doc(uid).update({
      lastLoginAt: Date.now(),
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
      claims: {
        admin: token.admin,
        superAdmin: token.superAdmin || false,
        role: token.role || adminRecord.role,
      },
    };
  }
);

// =========================================================================
// 3. GET ADMIN DASHBOARD METRICS
// =========================================================================
export const getAdminDashboard = onCall(
  { enforceAppCheck: false },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError(
        "unauthenticated",
        "Authentication required to view platform metrics."
      );
    }

    const caller = await verifyCallerAdmin(request.auth.uid, "VIEW_DASHBOARD");

    // Compute metrics directly from Firestore collections
    const [
      vendorsSnap,
      customersSnap,
      bookingsSnap,
      pendingKycSnap,
      disputesSnap,
    ] = await Promise.all([
      db.collection(USERS_COLLECTION).where("role", "==", "RENTER").count().get(),
      db.collection(USERS_COLLECTION).where("role", "==", "TAKER").count().get(),
      db.collection(BOOKINGS_COLLECTION).where("status", "in", [
        "ACTIVE_IN_USE",
        "APPROVED_AWAITING_PICKUP",
      ]).count().get(),
      db.collection(USERS_COLLECTION)
        .where("role", "==", "RENTER")
        .where("kycStatus", "==", "PENDING")
        .count()
        .get(),
      db.collection(BOOKINGS_COLLECTION).where("status", "==", "DISPUTED").count().get(),
    ]);

    // Calculate platform commissions & payouts from booking documents
    const allBookingsSnap = await db.collection(BOOKINGS_COLLECTION).limit(200).get();
    let totalCommission = 0;
    let pendingPayouts = 0;

    allBookingsSnap.forEach((doc) => {
      const b = doc.data();
      const damageShield = Number(b.damageShieldInr) || 0;
      const logisticsFee = Number(b.logisticsFeeInr) || 0;
      totalCommission += damageShield + Math.floor(logisticsFee * 0.2);

      if (b.status === "COMPLETED_RETURNED") {
        pendingPayouts += 1;
      }
    });

    const stats: AdminDashboardStats = {
      totalVendors: vendorsSnap.data().count,
      totalCustomers: customersSnap.data().count,
      activeBookings: bookingsSnap.data().count,
      pendingVendorApprovals: pendingKycSnap.data().count,
      totalPlatformCommission: totalCommission,
      pendingPayouts: pendingPayouts,
      openDisputes: disputesSnap.data().count,
      retrievedAt: Date.now(),
    };

    await recordAuditLog(
      caller.uid,
      caller.email,
      caller.role,
      "VIEW_DASHBOARD",
      "PLATFORM",
      "PLATFORM",
      `Retrieved platform overview metrics`
    );

    return stats;
  }
);

// =========================================================================
// 4. CREATE ADMINISTRATOR (SUPER ADMIN ONLY)
// =========================================================================
export const createAdmin = onCall(
  { enforceAppCheck: false },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError(
        "unauthenticated",
        "Authentication required to provision administrators."
      );
    }

    const caller = await verifyCallerAdmin(request.auth.uid, "MANAGE_ADMINS");
    if (caller.role !== "super_admin") {
      throw new HttpsError(
        "permission-denied",
        "Only the Super Admin is authorized to provision new administrator accounts."
      );
    }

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

    // Set custom claims
    await auth.setCustomUserClaims(newUser.uid, {
      admin: true,
      superAdmin: false,
      role: role,
    });

    const assignedDepartment = department || ROLE_DEPARTMENTS[role as AdminRole] || "Operations";
    const assignedPermissions = (Array.isArray(permissions) && permissions.length > 0)
      ? permissions
      : (ROLE_PERMISSIONS[role as AdminRole] || []);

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
  { enforceAppCheck: false },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError(
        "unauthenticated",
        "Authentication required to provision user accounts."
      );
    }

    const caller = await verifyCallerAdmin(request.auth.uid);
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
  { enforceAppCheck: false },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError(
        "unauthenticated",
        "Authentication required to modify administrator status."
      );
    }

    const caller = await verifyCallerAdmin(request.auth.uid, "SUSPEND_ADMINS");
    if (caller.role !== "super_admin") {
      throw new HttpsError(
        "permission-denied",
        "Only the Super Admin is authorized to suspend or reactivate administrators."
      );
    }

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
    const newStatus = suspend ? "SUSPENDED" : "ACTIVE";

    // Update Firestore
    await db.collection(ADMIN_USERS_COLLECTION).doc(targetUid).update({
      status: newStatus,
      updatedAt: Date.now(),
    });

    if (suspend) {
      // Revoke refresh tokens immediately
      await auth.revokeRefreshTokens(targetUid);
      // Remove admin privilege claims
      await auth.setCustomUserClaims(targetUid, {
        admin: false,
        superAdmin: false,
        suspended: true,
      });
    } else {
      // Restore claims
      await auth.setCustomUserClaims(targetUid, {
        admin: true,
        superAdmin: false,
        role: targetData.role,
      });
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
  { enforceAppCheck: false },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError(
        "unauthenticated",
        "Authentication required to assign roles."
      );
    }

    const caller = await verifyCallerAdmin(request.auth.uid, "ASSIGN_ROLES");
    if (caller.role !== "super_admin") {
      throw new HttpsError(
        "permission-denied",
        "Only the Super Admin can reassign administrator roles and permissions."
      );
    }

    const { targetUid, newRole, customPermissions, department } = request.data || {};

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
    await db.collection(USERS_COLLECTION).doc(targetUid).set(
      {
        role: "ADMIN",
        adminLevel: newRole.toUpperCase(),
        adminPermissions: permissions,
        kycVerified: true,
        kycStatus: "VERIFIED",
        updatedAt: Date.now(),
      },
      { merge: true }
    );

    // Update custom claims
    await auth.setCustomUserClaims(targetUid, {
      admin: true,
      superAdmin: false,
      role: newRole,
    });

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
  { enforceAppCheck: false },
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
  { enforceAppCheck: false },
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
  { enforceAppCheck: false },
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
  { enforceAppCheck: false },
  async (request) => {
    const caller = await verifySuperAdminCaller(request);
    const { targetUid, reason } = request.data || {};
    if (!targetUid || typeof targetUid !== "string") {
      throw new HttpsError("invalid-argument", "Missing or invalid targetUid.");
    }
    const cleanUid = targetUid.trim();
    if (cleanUid === caller.uid) {
      throw new HttpsError("failed-precondition", "Cannot suspend your own Super Admin account.");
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
    const adminDocRef = db.collection(ADMIN_USERS_COLLECTION).doc(cleanUid);
    const adminDoc = await adminDocRef.get();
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
  { enforceAppCheck: false },
  async (request) => {
    const caller = await verifySuperAdminCaller(request);
    const { targetUid, reason } = request.data || {};
    if (!targetUid || typeof targetUid !== "string") {
      throw new HttpsError("invalid-argument", "Missing or invalid targetUid.");
    }
    const cleanUid = targetUid.trim();
    if (cleanUid === caller.uid) {
      throw new HttpsError("failed-precondition", "Cannot ban your own Super Admin account.");
    }
    if (!reason || typeof reason !== "string" || reason.trim().length === 0) {
      throw new HttpsError("invalid-argument", "A valid policy violation reason is required to ban an account.");
    }

    const now = Date.now();
    const reasonText = reason.trim();

    // Check if target is last Super Admin
    const adminDocRef = db.collection(ADMIN_USERS_COLLECTION).doc(cleanUid);
    const adminDoc = await adminDocRef.get();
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
  { enforceAppCheck: false },
  async (request) => {
    const caller = await verifySuperAdminCaller(request);
    const { targetUid, reason } = request.data || {};
    if (!targetUid || typeof targetUid !== "string") {
      throw new HttpsError("invalid-argument", "Missing or invalid targetUid.");
    }
    const cleanUid = targetUid.trim();
    const now = Date.now();
    const reasonText = reason?.trim() || "Reactivated by Super Admin";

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

    const adminDocRef = db.collection(ADMIN_USERS_COLLECTION).doc(cleanUid);
    const adminDoc = await adminDocRef.get();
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
// RENTAL ENGINE: DURATION & PRICING HELPERS
// =========================================================================

function hashOtp(otp: string, salt: string): string {
  return crypto.createHash("sha256").update(otp.trim() + ":" + salt).digest("hex");
}

function generateRandomOtp(): string {
  return Math.floor(100000 + Math.random() * 900000).toString();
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
  deliveryFeePaise: number = 0
): BookingPricingSnapshot {
  const dailyRatePaise = itemData.dailyRatePaise || (itemData.dailyRateInr ? itemData.dailyRateInr * 100 : 100000);
  const securityDepositPaise = itemData.securityDepositPaise || (itemData.securityDepositInr ? itemData.securityDepositInr * 100 : 500000);
  const settings = itemData.rentalSettings || {};
  const minHours = settings.minimumDurationHours || 24;
  const maxHours = settings.maximumDurationHours || 720;
  const minPeriods = settings.minimumPeriods || 1;
  const maxPeriods = settings.maximumPeriods || 30;

  let agreedDurationMs = 0;
  let rentalChargePaise = 0;
  let discountsPaise = 0;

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
      rentalChargePaise = dailyRatePaise;
    } else {
      const fullDays = Math.floor(durationHours / 24);
      const remainingHours = Math.ceil(durationHours % 24);
      rentalChargePaise = fullDays * dailyRatePaise + remainingHours * hourlyRatePaise;
    }
  } else if (durationMode === "twenty_four_hour_periods") {
    if (!numberOfPeriods || numberOfPeriods < minPeriods || numberOfPeriods > maxPeriods) {
      throw new HttpsError(
        "invalid-argument",
        `Number of 24-hour periods (${numberOfPeriods}) must be between ${minPeriods} and ${maxPeriods}.`
      );
    }
    agreedDurationMs = numberOfPeriods * 24 * 60 * 60 * 1000;
    rentalChargePaise = numberOfPeriods * dailyRatePaise;

    // Period volume discounts
    if (numberOfPeriods >= 30) {
      discountsPaise = Math.round(rentalChargePaise * 0.20); // 20% discount for monthly
    } else if (numberOfPeriods >= 7) {
      discountsPaise = Math.round(rentalChargePaise * 0.10); // 10% discount for weekly
    }
  } else {
    throw new HttpsError("invalid-argument", `Unsupported duration mode: ${durationMode}`);
  }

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
export const calculateBookingPrice = onCall({ enforceAppCheck: false }, async (request) => {
  const { itemId, durationMode, requestedStartAt, requestedEndAt, numberOfPeriods, deliveryFeePaise } = request.data || {};
  if (!itemId || !durationMode) {
    throw new HttpsError("invalid-argument", "Missing required parameters: itemId, durationMode.");
  }
  const itemDoc = await db.collection(ITEMS_COLLECTION).doc(itemId).get();
  if (!itemDoc.exists) {
    throw new HttpsError("not-found", "Rental item not found.");
  }
  return calculateBookingPriceInternal(
    itemDoc.data(),
    durationMode,
    requestedStartAt,
    requestedEndAt,
    numberOfPeriods,
    deliveryFeePaise || 0
  );
});

// 7b. EVALUATE ITEM SERVICEABILITY
export const evaluateItemServiceability = onCall({ enforceAppCheck: false }, async (request) => {
  const { itemId, customerPin, customerLat, customerLon, customerDistrict, customerState } = request.data || {};
  if (!itemId) {
    throw new HttpsError("invalid-argument", "Missing required parameter: itemId.");
  }
  const itemDoc = await db.collection(ITEMS_COLLECTION).doc(itemId).get();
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

// 8. CREATE RENTAL BOOKING (ATOMIC TRANSACTION WITH INVENTORY & SERVICEABILITY REVALIDATION)
export const createRentalBooking = onCall({ enforceAppCheck: false }, async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication required to create a booking.");
  }
  const {
    itemId,
    durationMode,
    requestedStartAt,
    requestedEndAt,
    numberOfPeriods,
    selectedScope,
    deliveryPartner,
    deliveryMethod,
    destinationPinCode,
    customerLat,
    customerLon,
    customerDistrict,
    customerState,
    quantity,
  } = request.data || {};

  if (!itemId) {
    throw new HttpsError("invalid-argument", "Missing required parameter: itemId.");
  }

  const requestedQuantity = typeof quantity === "number" && quantity > 0 ? Math.floor(quantity) : 1;

  // Enforce account status: customer must be active
  const userData = await verifyUserAccountActive(request.auth.uid);

  const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
  const bookingRef = db.collection(BOOKINGS_COLLECTION).doc();

  const bookingResult = await db.runTransaction(async (transaction) => {
    const itemDoc = await transaction.get(itemRef);
    if (!itemDoc.exists) {
      throw new HttpsError("not-found", "Rental item not found.");
    }
    const item = itemDoc.data()!;

    if (!item.isAvailable || item.inventoryStatus === "INACTIVE") {
      throw new HttpsError("failed-precondition", "This item is currently inactive or not available for rental.");
    }

    // Verify vendor account status
    await verifyUserAccountActive(item.ownerId);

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

    // Serviceability check if delivery requested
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
        throw new HttpsError(
          "failed-precondition",
          `Destination not serviceable for delivery: ${svc.reason}`
        );
      }
    } else if (deliveryMethod === "CUSTOMER_PICKUP" && item.allowCustomerPickup === false) {
      throw new HttpsError(
        "failed-precondition",
        "Customer pickup is not supported for this product by the owner."
      );
    }

    const deliveryFeePaise = (item.geoScope?.logisticsFeeInr || (item.vendorDeliveryFeeInr || 0)) * 100;

    const pricingSnapshot = calculateBookingPriceInternal(
      item,
      durationMode,
      requestedStartAt,
      requestedEndAt,
      numberOfPeriods,
      deliveryFeePaise
    );

    const startAt = requestedStartAt || Date.now();
    const endAt = requestedEndAt || (startAt + pricingSnapshot.agreedDurationMs);

    // Query active overlapping bookings inside transaction
    const activeBookingsQuery = db.collection(BOOKINGS_COLLECTION)
      .where("itemId", "==", itemId)
      .where("status", "in", ["PENDING_APPROVAL", "APPROVED_AWAITING_PICKUP", "ACTIVE_IN_USE"]);
    const activeBookingsSnapshot = await transaction.get(activeBookingsQuery);

    let bookedUnits = 0;
    activeBookingsSnapshot.forEach((doc) => {
      const b = doc.data();
      const bStart = b.actualHandoverAt || b.requestedStartAt || b.createdAt || 0;
      const bEnd = b.rentalDueAt || b.requestedEndAt || (bStart + (b.rentalDurationMs || 86400000));
      // Overlap condition: startA < endB && endA > startB
      if (startAt < bEnd && endAt > bStart) {
        bookedUnits += (typeof b.quantity === "number" ? b.quantity : 1);
      }
    });

    const remainingAvailable = usableStock - bookedUnits;
    if (remainingAvailable < requestedQuantity) {
      throw new HttpsError(
        "failed-precondition",
        `Insufficient units available for the selected rental dates. Only ${Math.max(0, remainingAvailable)} unit(s) available, but ${requestedQuantity} requested.`
      );
    }

    const takerName = userData.fullName || request.auth!.token.email || "Customer";
    const takerEmail = request.auth!.token.email || userData.phoneOrEmail || "";

    const bookingData = {
      id: bookingRef.id,
      itemId,
      itemTitle: item.title,
      quantity: requestedQuantity,
      takerId: request.auth!.uid,
      takerName,
      takerEmail: takerEmail.toLowerCase(),
      ownerId: item.ownerId,
      ownerEmail: (item.ownerEmail || "").toLowerCase(),
      durationMode,
      requestedStartAt: startAt,
      requestedEndAt: endAt,
      numberOfPeriods: numberOfPeriods || null,
      pricingSnapshot,
      selectedScope: selectedScope || "CITY_WIDE",
      deliveryPartner: deliveryPartner || null,
      deliveryMethod: deliveryMethod || "VENDOR_DELIVERY",
      destinationPinCode: destinationPinCode || null,
      status: "PENDING_APPROVAL",
      actualHandoverAt: null,
      rentalStartedAt: null,
      rentalDueAt: null,
      rentalDurationMs: pricingSnapshot.agreedDurationMs,
      createdAt: Date.now(),
      updatedAt: Date.now(),
    };

    transaction.set(bookingRef, bookingData);
    return bookingData;
  });

  return { success: true, booking: bookingResult };
});

// 8b. VENDOR UPDATE INVENTORY AND DELIVERY COVERAGE
export const updateVendorItemInventoryAndCoverage = onCall({ enforceAppCheck: false }, async (request) => {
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

  if (!itemId) {
    throw new HttpsError("invalid-argument", "Missing required parameter: itemId.");
  }

  const itemRef = db.collection(ITEMS_COLLECTION).doc(itemId);
  const itemDoc = await itemRef.get();
  if (!itemDoc.exists) {
    throw new HttpsError("not-found", "Rental item not found.");
  }
  const item = itemDoc.data()!;

  if (item.ownerId !== request.auth.uid) {
    const callerDoc = await db.collection(ADMIN_USERS_COLLECTION).doc(request.auth.uid).get();
    if (!callerDoc.exists) {
      throw new HttpsError("permission-denied", "Only the product owner or an administrator can update inventory.");
    }
  }

  const newTotalStock = typeof totalStock === "number" ? Math.max(1, Math.floor(totalStock)) : (item.totalStock || 1);
  const newMaintenance = typeof underMaintenanceStock === "number" ? Math.max(0, Math.floor(underMaintenanceStock)) : (item.underMaintenanceStock || 0);
  const newDamaged = typeof damagedUnavailableStock === "number" ? Math.max(0, Math.floor(damagedUnavailableStock)) : (item.damagedUnavailableStock || 0);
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
export const generateHandoverChallenge = onCall({ enforceAppCheck: false }, async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication required.");
  }
  const { bookingId } = request.data || {};
  const bookingDoc = await db.collection(BOOKINGS_COLLECTION).doc(bookingId).get();
  if (!bookingDoc.exists) {
    throw new HttpsError("not-found", "Booking not found.");
  }
  const booking = bookingDoc.data()!;
  if (booking.status !== "APPROVED_AWAITING_PICKUP") {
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

  return {
    success: true,
    bookingId,
    qrToken,
    customerOtp: plainOtp, // Customer receives OTP; vendor only scans QR
    expiresAt,
  };
});

// 10. SCAN HANDOVER QR
export const scanHandoverQR = onCall({ enforceAppCheck: false }, async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication required.");
  }
  const { bookingId, qrToken } = request.data || {};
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

  const bookingDoc = await db.collection(BOOKINGS_COLLECTION).doc(bookingId).get();
  const booking = bookingDoc.data()!;

  return {
    valid: true,
    bookingId,
    itemTitle: booking.itemTitle,
    takerName: booking.takerName,
    agreedDurationMs: booking.rentalDurationMs || booking.pricingSnapshot?.agreedDurationMs,
  };
});

// 11. VERIFY HANDOVER OTP
export const verifyHandoverOTP = onCall({ enforceAppCheck: false }, async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication required.");
  }
  const { bookingId, enteredOtp } = request.data || {};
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

  const enteredHash = hashOtp(enteredOtp || "", ch.salt);
  const isValid = enteredHash === ch.otpHash;

  await db.collection(HANDOVER_CHALLENGES_COLLECTION).doc(bookingId).update({
    attemptCount: ch.attemptCount + 1,
  });

  if (!isValid) {
    return { verified: false, remainingAttempts: ch.maxAttempts - (ch.attemptCount + 1) };
  }

  return { verified: true };
});

// 12. CONFIRM HANDOVER
export const confirmHandover = onCall({ enforceAppCheck: false }, async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication required to confirm handover.");
  }
  const { bookingId, qrToken, enteredOtp, condition, accessories, evidenceImages } = request.data || {};

  const bookingDocRef = db.collection(BOOKINGS_COLLECTION).doc(bookingId);
  const challengeDocRef = db.collection(HANDOVER_CHALLENGES_COLLECTION).doc(bookingId);

  let handoverRecord: HandoverRecord | null = null;

  await db.runTransaction(async (transaction) => {
    const bDoc = await transaction.get(bookingDocRef);
    if (!bDoc.exists) {
      throw new HttpsError("not-found", "Booking not found.");
    }
    const booking = bDoc.data()!;

    // Idempotent safety: if already ACTIVE_IN_USE, retrieve existing handover record
    if (booking.status === "ACTIVE_IN_USE") {
      return;
    }

    if (booking.status !== "APPROVED_AWAITING_PICKUP") {
      throw new HttpsError("failed-precondition", `Cannot handover booking in ${booking.status} state.`);
    }

    // Verify both customer and vendor accounts are active
    await verifyUserAccountActive(booking.takerId);
    await verifyUserAccountActive(booking.ownerId);

    const chDoc = await transaction.get(challengeDocRef);
    if (!chDoc.exists) {
      throw new HttpsError("not-found", "Handover challenge not found.");
    }
    const ch = chDoc.data() as HandoverChallenge;

    if (ch.isUsed) {
      throw new HttpsError("failed-precondition", "Handover challenge has already been used.");
    }
    if (Date.now() > ch.expiresAt) {
      throw new HttpsError("failed-precondition", "Handover challenge has expired.");
    }
    if (ch.qrToken !== qrToken) {
      throw new HttpsError("permission-denied", "QR challenge token mismatch.");
    }

    const enteredHash = hashOtp(enteredOtp || "", ch.salt);
    if (enteredHash !== ch.otpHash) {
      throw new HttpsError("permission-denied", "Invalid handover OTP.");
    }

    const now = Date.now();
    const agreedDurationMs = booking.rentalDurationMs || booking.pricingSnapshot?.agreedDurationMs || (24 * 3600 * 1000);
    const actualHandoverAt = now;
    const rentalStartedAt = now;
    const rentalDueAt = actualHandoverAt + agreedDurationMs;

    // Record handover delay if actualHandover is past requested start
    const originalStart = booking.requestedStartAt || now;
    const handoverDelayMs = Math.max(0, actualHandoverAt - originalStart);

    transaction.update(bookingDocRef, {
      status: "ACTIVE_IN_USE",
      actualHandoverAt,
      rentalStartedAt,
      rentalDueAt,
      rentalDurationMs: agreedDurationMs,
      handoverDelayMs,
      updatedAt: now,
    });

    transaction.update(challengeDocRef, { isUsed: true });

    const handoverRecordRef = db.collection(HANDOVER_RECORDS_COLLECTION).doc();
    handoverRecord = {
      id: handoverRecordRef.id,
      bookingId,
      vendorId: booking.ownerId,
      customerId: booking.takerId,
      handoverType: "vendor_delivery",
      verifiedBy: request.auth?.uid || "STAFF",
      qrVerified: true,
      otpVerified: true,
      customerConfirmed: true,
      handoverAt: now,
      productCondition: condition || "excellent",
      accessories: accessories || [],
      evidenceImages: evidenceImages || [],
      status: "completed",
      createdAt: now,
    };
    transaction.set(handoverRecordRef, handoverRecord);

    // Initial escrow ledger entry
    const ledgerRef = db.collection(LEDGER_ENTRIES_COLLECTION).doc();
    const ledgerEntry: LedgerEntry = {
      id: ledgerRef.id,
      bookingId,
      type: "RENTAL_ESCROW_HOLD",
      amountPaise: booking.pricingSnapshot?.grandTotalPaise || 0,
      sourceUid: booking.takerId,
      destinationUid: "ESCROW",
      status: "COMPLETED",
      referenceId: handoverRecord.id,
      notes: "Escrow hold confirmed upon verified physical handover.",
      createdAt: now,
    };
    transaction.set(ledgerRef, ledgerEntry);
  });

  return { success: true, handoverRecord };
});

// =========================================================================
// RETURN WORKFLOW: REQUEST, METHOD SELECTION, RETURN OTP + QR
// =========================================================================

// 13. REQUEST RETURN
export const requestReturn = onCall({ enforceAppCheck: false }, async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication required to request return.");
  }
  const { bookingId, returnMethod, requestedDate, requestedTimeSlot, pickupLocation, customerNotes } = request.data || {};

  const bookingDoc = await db.collection(BOOKINGS_COLLECTION).doc(bookingId).get();
  if (!bookingDoc.exists) {
    throw new HttpsError("not-found", "Booking not found.");
  }
  const booking = bookingDoc.data()!;

  if (booking.takerId !== request.auth.uid) {
    throw new HttpsError("permission-denied", "Only the customer who rented this item can request a return.");
  }

  // Enforce customer account status
  await verifyUserAccountActive(request.auth.uid);

  if (booking.status !== "ACTIVE_IN_USE" && booking.status !== "RETURN_REQUESTED") {
    throw new HttpsError("failed-precondition", `Return can only be requested for active rentals (current: ${booking.status}).`);
  }

  // Prevent duplicate open return requests
  const existingReqs = await db.collection(RETURN_REQUESTS_COLLECTION)
    .where("bookingId", "==", bookingId)
    .where("status", "in", ["PENDING", "APPROVED", "SCHEDULED", "IN_TRANSIT"])
    .get();

  if (!existingReqs.empty) {
    throw new HttpsError("already-exists", "An active return request is already in progress for this booking.");
  }

  const validMethods: ReturnMethod[] = ["vendor_pickup", "rentsphere_pickup", "customer_drop_off"];
  if (!validMethods.includes(returnMethod)) {
    throw new HttpsError("invalid-argument", `Unsupported return method: ${returnMethod}`);
  }

  const returnReqRef = db.collection(RETURN_REQUESTS_COLLECTION).doc();
  const returnReq: ReturnRequest = {
    id: returnReqRef.id,
    bookingId,
    customerId: request.auth.uid,
    vendorId: booking.ownerId,
    returnMethod,
    requestedDate: requestedDate || new Date().toISOString().split("T")[0],
    requestedTimeSlot: requestedTimeSlot || "Morning (09:00 - 12:00)",
    pickupLocation: pickupLocation || "Customer Address",
    customerNotes: customerNotes || "",
    status: "PENDING",
    createdAt: Date.now(),
  };

  await returnReqRef.set(returnReq);
  await db.collection(BOOKINGS_COLLECTION).doc(bookingId).update({
    status: "RETURN_REQUESTED",
    activeReturnRequestId: returnReqRef.id,
    updatedAt: Date.now(),
  });

  return { success: true, returnRequest: returnReq };
});

// 14. APPROVE RETURN REQUEST
export const approveReturnRequest = onCall({ enforceAppCheck: false }, async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication required.");
  }
  const { returnRequestId } = request.data || {};
  const reqDoc = await db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId).get();
  if (!reqDoc.exists) {
    throw new HttpsError("not-found", "Return request not found.");
  }
  const now = Date.now();
  await db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId).update({
    status: "APPROVED",
    approvedAt: now,
  });
  return { success: true };
});

// 15. SCHEDULE RETURN
export const scheduleReturn = onCall({ enforceAppCheck: false }, async (request) => {
  const { returnRequestId, scheduledTimestamp } = request.data || {};
  const now = Date.now();
  await db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId).update({
    status: "SCHEDULED",
    scheduledAt: scheduledTimestamp || now,
  });
  return { success: true };
});

// 16. ASSIGN RETURN PICKUP
export const assignReturnPickup = onCall({ enforceAppCheck: false }, async (request) => {
  const { returnRequestId, staffId, staffName } = request.data || {};
  await db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId).update({
    assignedStaffId: staffId,
    assignedStaffName: staffName,
    status: "IN_TRANSIT",
  });
  return { success: true };
});

// 17. GENERATE RETURN CHALLENGE (INDEPENDENT CREDENTIALS)
export const generateReturnChallenge = onCall({ enforceAppCheck: false }, async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication required.");
  }
  const { returnRequestId } = request.data || {};
  const reqDoc = await db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId).get();
  if (!reqDoc.exists) {
    throw new HttpsError("not-found", "Return request not found.");
  }
  const returnReq = reqDoc.data() as ReturnRequest;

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

  return {
    success: true,
    returnRequestId,
    qrToken,
    customerReturnOtp: plainOtp,
    expiresAt,
  };
});

// 18. SCAN RETURN QR
export const scanReturnQR = onCall({ enforceAppCheck: false }, async (request) => {
  const { returnRequestId, qrToken } = request.data || {};
  const chDoc = await db.collection(RETURN_CHALLENGES_COLLECTION).doc(returnRequestId).get();
  if (!chDoc.exists) {
    throw new HttpsError("not-found", "Return challenge not found.");
  }
  const ch = chDoc.data() as ReturnChallenge;
  if (ch.isUsed || Date.now() > ch.expiresAt || ch.qrToken !== qrToken) {
    throw new HttpsError("permission-denied", "Invalid or expired return QR token.");
  }
  return { valid: true, bookingId: ch.bookingId };
});

// 19. VERIFY RETURN OTP
export const verifyReturnOTP = onCall({ enforceAppCheck: false }, async (request) => {
  const { returnRequestId, enteredOtp } = request.data || {};
  const chDoc = await db.collection(RETURN_CHALLENGES_COLLECTION).doc(returnRequestId).get();
  if (!chDoc.exists) {
    throw new HttpsError("not-found", "Return challenge not found.");
  }
  const ch = chDoc.data() as ReturnChallenge;
  if (ch.attemptCount >= ch.maxAttempts) {
    throw new HttpsError("resource-exhausted", "Maximum return verification attempts exceeded.");
  }
  const enteredHash = hashOtp(enteredOtp || "", ch.salt);
  await db.collection(RETURN_CHALLENGES_COLLECTION).doc(returnRequestId).update({
    attemptCount: ch.attemptCount + 1,
  });
  return { verified: enteredHash === ch.otpHash };
});

// 20. CONFIRM RETURN RECEIPT (STOPS RENTAL CLOCK & COMPUTES OVERDUE)
export const confirmReturnReceipt = onCall({ enforceAppCheck: false }, async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication required to confirm return.");
  }
  const { returnRequestId, qrToken, enteredOtp } = request.data || {};

  const reqDocRef = db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId);
  const chDocRef = db.collection(RETURN_CHALLENGES_COLLECTION).doc(returnRequestId);

  let bookingResult: any = null;

  await db.runTransaction(async (transaction) => {
    const rDoc = await transaction.get(reqDocRef);
    if (!rDoc.exists) {
      throw new HttpsError("not-found", "Return request not found.");
    }
    const returnReq = rDoc.data() as ReturnRequest;

    const chDoc = await transaction.get(chDocRef);
    if (!chDoc.exists) {
      throw new HttpsError("not-found", "Return challenge not found.");
    }
    const ch = chDoc.data() as ReturnChallenge;
    if (ch.isUsed) {
      throw new HttpsError("failed-precondition", "Return challenge already completed.");
    }
    if (ch.qrToken !== qrToken || hashOtp(enteredOtp || "", ch.salt) !== ch.otpHash) {
      throw new HttpsError("permission-denied", "Invalid return QR or OTP credentials.");
    }

    const bookingDocRef = db.collection(BOOKINGS_COLLECTION).doc(returnReq.bookingId);
    const bDoc = await transaction.get(bookingDocRef);
    const booking = bDoc.data()!;

    const now = Date.now();
    const actualHandoverAt = booking.actualHandoverAt || booking.createdAt;
    const rentalDueAt = booking.rentalDueAt || (actualHandoverAt + (booking.rentalDurationMs || 0));

    // Stop rental clock at verified physical return receipt timestamp!
    const returnReceivedAt = now;
    const actualRentalDurationMs = returnReceivedAt - actualHandoverAt;
    const rawOverdueDurationMs = Math.max(0, returnReceivedAt - rentalDueAt);

    // Pickup-delay responsibility logic:
    // If customer requested return before due time, but vendor/RentSphere delayed collection, waive late fee!
    let responsibleDelayParty: "CUSTOMER" | "VENDOR" | "PLATFORM" = "CUSTOMER";
    let lateFeePaise = 0;

    const requestedBeforeDue = returnReq.createdAt <= rentalDueAt;
    if (rawOverdueDurationMs > 0 && requestedBeforeDue && returnReq.returnMethod !== "customer_drop_off") {
      responsibleDelayParty = returnReq.returnMethod === "rentsphere_pickup" ? "PLATFORM" : "VENDOR";
      lateFeePaise = 0; // Customer is not charged for platform or vendor delay!
    } else if (rawOverdueDurationMs > (60 * 60 * 1000)) { // 1 hour grace period
      const overdueHours = Math.ceil(rawOverdueDurationMs / (3600 * 1000));
      const hourlyLateFee = (booking.pricingSnapshot?.rentalChargePaise ? Math.round(booking.pricingSnapshot.rentalChargePaise / 24) : 5000);
      lateFeePaise = overdueHours * hourlyLateFee;
    }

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

    transaction.update(chDocRef, { isUsed: true });

    bookingResult = {
      bookingId: booking.id,
      returnReceivedAt,
      actualRentalDurationMs,
      overdueDurationMs: rawOverdueDurationMs,
      lateFeePaise,
      responsibleDelayParty,
    };
  });

  return { success: true, ...bookingResult };
});

// =========================================================================
// RETURN INSPECTION & DEPOSIT SETTLEMENT
// =========================================================================

// 21. SUBMIT RETURN INSPECTION
export const submitReturnInspection = onCall({ enforceAppCheck: false }, async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication required for return inspection.");
  }
  const { returnRequestId, condition, missingAccessories, evidenceImages, vendorNotes, claimAmountPaise } = request.data || {};

  const reqDoc = await db.collection(RETURN_REQUESTS_COLLECTION).doc(returnRequestId).get();
  if (!reqDoc.exists) {
    throw new HttpsError("not-found", "Return request not found.");
  }
  const returnReq = reqDoc.data() as ReturnRequest;
  const bookingDocRef = db.collection(BOOKINGS_COLLECTION).doc(returnReq.bookingId);
  const bookingDoc = await bookingDocRef.get();
  const booking = bookingDoc.data()!;

  const validConditions: InspectionCondition[] = [
    "same_condition",
    "normal_wear",
    "minor_damage",
    "major_damage",
    "missing_parts",
  ];
  if (!validConditions.includes(condition)) {
    throw new HttpsError("invalid-argument", `Invalid condition: ${condition}`);
  }

  const isDamageClaim = condition === "minor_damage" || condition === "major_damage" || condition === "missing_parts";
  const finalClaimPaise = isDamageClaim ? (claimAmountPaise || 0) : 0; // Normal wear triggers NO damage deduction!

  const now = Date.now();
  const inspectionRef = db.collection(RETURN_INSPECTIONS_COLLECTION).doc();
  const inspectionRecord: ReturnInspection = {
    id: inspectionRef.id,
    bookingId: returnReq.bookingId,
    returnRequestId,
    inspectedBy: request.auth.uid,
    condition,
    evidenceImages: evidenceImages || [],
    missingAccessories: missingAccessories || [],
    vendorNotes: vendorNotes || "",
    claimAmountPaise: finalClaimPaise,
    status: isDamageClaim ? "CLAIM_OPENED" : "PASSED",
    inspectedAt: now,
  };

  await inspectionRef.set(inspectionRecord);

  if (isDamageClaim && finalClaimPaise > 0) {
    const claimRef = db.collection(DAMAGE_CLAIMS_COLLECTION).doc();
    await claimRef.set({
      id: claimRef.id,
      bookingId: returnReq.bookingId,
      customerId: booking.takerId,
      vendorId: booking.ownerId,
      inspectionId: inspectionRef.id,
      claimAmountPaise: finalClaimPaise,
      condition,
      evidenceImages: evidenceImages || [],
      status: "OPEN",
      createdAt: now,
    });
  }

  await bookingDocRef.update({
    status: "RETURN_INSPECTED",
    inspectionId: inspectionRef.id,
    inspectionCondition: condition,
    hasDamageClaim: isDamageClaim && finalClaimPaise > 0,
    claimAmountPaise: finalClaimPaise,
    updatedAt: now,
  });

  return { success: true, inspection: inspectionRecord };
});

// 22. PROCESS DEPOSIT REFUND & SETTLEMENT
export const processDepositRefund = onCall({ enforceAppCheck: false }, async (request) => {
  const { bookingId } = request.data || {};
  const bookingDocRef = db.collection(BOOKINGS_COLLECTION).doc(bookingId);

  let settlementResult: any = null;

  await db.runTransaction(async (transaction) => {
    const bDoc = await transaction.get(bookingDocRef);
    if (!bDoc.exists) {
      throw new HttpsError("not-found", "Booking not found.");
    }
    const booking = bDoc.data()!;

    // Duplicate refund prevention: check ledger entries
    const existingRefund = await db.collection(LEDGER_ENTRIES_COLLECTION)
      .where("bookingId", "==", bookingId)
      .where("type", "==", "DEPOSIT_REFUND")
      .get();

    if (!existingRefund.empty) {
      throw new HttpsError("already-exists", "Deposit refund has already been processed for this booking.");
    }

    const totalDepositPaise = booking.pricingSnapshot?.securityDepositPaise || (booking.refundableDepositInr ? booking.refundableDepositInr * 100 : 0);
    const claimAmountPaise = booking.claimAmountPaise || 0;
    const lateFeePaise = booking.lateFeePaise || 0;

    const refundableAmountPaise = Math.max(0, totalDepositPaise - claimAmountPaise - lateFeePaise);
    const now = Date.now();

    // 1. Record deposit refund in ledger
    const refundLedgerRef = db.collection(LEDGER_ENTRIES_COLLECTION).doc();
    transaction.set(refundLedgerRef, {
      id: refundLedgerRef.id,
      bookingId,
      type: "DEPOSIT_REFUND",
      amountPaise: refundableAmountPaise,
      sourceUid: "ESCROW",
      destinationUid: booking.takerId,
      status: "COMPLETED",
      referenceId: booking.id,
      notes: `Deposit refund processed. Total: ${totalDepositPaise}, Deductions: ${claimAmountPaise + lateFeePaise}`,
      createdAt: now,
    });

    // 2. Vendor payout ledger entry
    const rentalChargePaise = booking.pricingSnapshot?.rentalChargePaise || 0;
    const platformCommissionPaise = booking.pricingSnapshot?.platformCommissionPaise || 0;
    const vendorEarningsPaise = Math.max(0, rentalChargePaise - platformCommissionPaise + claimAmountPaise);

    const vendorPayoutRef = db.collection(LEDGER_ENTRIES_COLLECTION).doc();
    transaction.set(vendorPayoutRef, {
      id: vendorPayoutRef.id,
      bookingId,
      type: "VENDOR_PAYOUT",
      amountPaise: vendorEarningsPaise,
      sourceUid: "ESCROW",
      destinationUid: booking.ownerId,
      status: "COMPLETED",
      referenceId: booking.id,
      notes: "Vendor payout completed from rental escrow.",
      createdAt: now,
    });

    transaction.update(bookingDocRef, {
      status: "COMPLETED",
      refundedDepositPaise: refundableAmountPaise,
      vendorPayoutPaise: vendorEarningsPaise,
      settledAt: now,
      updatedAt: now,
    });

    settlementResult = {
      bookingId,
      refundedDepositPaise: refundableAmountPaise,
      vendorEarningsPaise,
      status: "COMPLETED",
    };
  });

  return { success: true, ...settlementResult };
});

