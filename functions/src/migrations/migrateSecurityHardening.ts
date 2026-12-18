import * as admin from "firebase-admin";
import { FieldValue } from "firebase-admin/firestore";
import { AdminRole, ROLE_PERMISSIONS } from "../types";

export interface SecurityMigrationStats {
  scanned: number;
  plannedUpdates: number;
  appliedUpdates: number;
  anomalies: string[];
}

export interface SecurityHardeningReport {
  runId: string;
  mode: "DRY_RUN" | "APPLY";
  projectId: string;
  startedAt: number;
  completedAt: number;
  bookingsOtpCleanup: SecurityMigrationStats;
  reviewsStatusBackfill: SecurityMigrationStats;
  usersAccountAudit: SecurityMigrationStats;
  adminUsersPermissionBackfill: SecurityMigrationStats;
  itemsStockAudit: SecurityMigrationStats;
  plaintextOtpFieldsRemoved: number;
  unauthorizedAdminFlagsDetected: number;
  unauthorizedAdminFlagsSanitized: number;
  totalPlannedWrites: number;
  totalAppliedWrites: number;
}

const BATCH_LIMIT = 350;
const LEGACY_PLAINTEXT_OTP_FIELDS = [
  "pickupOtp",
  "returnOtp",
  "handoverOtp",
  "otpCode",
  "verificationOtp",
];

function emptyStats(): SecurityMigrationStats {
  return {
    scanned: 0,
    plannedUpdates: 0,
    appliedUpdates: 0,
    anomalies: [],
  };
}

interface PendingUpdate {
  ref: FirebaseFirestore.DocumentReference;
  data: Record<string, any>;
}

async function commitUpdates(
  db: FirebaseFirestore.Firestore,
  updates: PendingUpdate[]
): Promise<number> {
  if (updates.length === 0) return 0;
  let committed = 0;
  for (let i = 0; i < updates.length; i += BATCH_LIMIT) {
    const slice = updates.slice(i, i + BATCH_LIMIT);
    const batch = db.batch();
    for (const u of slice) {
      batch.set(u.ref, u.data, { merge: true });
    }
    await batch.commit();
    committed += slice.length;
  }
  return committed;
}

/**
 * Non-destructive, idempotent Security Hardening Migration for RentSphere.
 *
 * Actions performed:
 * 1. Bookings: Strips all legacy plaintext OTP fields (`pickupOtp`, `returnOtp`, `handoverOtp`,
 *    `otpCode`, `verificationOtp`) across ALL booking statuses so secrets only exist hashed in
 *    `handoverChallenges` and `returnChallenges`.
 * 2. Reviews: Backfills `status: "APPROVED"` on legacy reviews missing a `status` field so they
 *    remain readable under the moderated public read rule (`resource.data.status == 'APPROVED'`).
 * 3. Admin Users: Backfills `permissions` array and `status` on legacy `adminUsers/{uid}` docs
 *    so RBAC rules (`hasPermission(...)`) evaluate accurately without locking out active admins.
 * 4. Users: Audits `users/{uid}` for unauthorized/inconsistent admin flags (`isAdmin: true`,
 *    `role: ADMIN/SUPER_ADMIN`, or non-empty `adminPermissions`) without a matching active
 *    `adminUsers/{uid}` doc, sanitizing spoofed flags in APPLY mode without deleting user data;
 *    also backfills missing `status` (`ACTIVE` or `SUSPENDED` based on `isBanned`).
 * 5. Items: Read-only audit of negative stock counters or inconsistent inventory math (flagged
 *    in anomalies without mutating live inventory silently).
 *
 * Defaults to DRY_RUN unless explicitly invoked with `{ dryRun: false }`.
 */
export async function runSecurityHardeningMigration(options: {
  db: FirebaseFirestore.Firestore;
  dryRun?: boolean;
  projectId?: string;
}): Promise<SecurityHardeningReport> {
  const db = options.db;
  const dryRun = options.dryRun !== false;
  const startedAt = Date.now();
  const runId = `sec_mig_${startedAt}`;
  const projectId =
    options.projectId || process.env.GCLOUD_PROJECT || "rentsphere-9a9a2";

  const report: SecurityHardeningReport = {
    runId,
    mode: dryRun ? "DRY_RUN" : "APPLY",
    projectId,
    startedAt,
    completedAt: startedAt,
    bookingsOtpCleanup: emptyStats(),
    reviewsStatusBackfill: emptyStats(),
    usersAccountAudit: emptyStats(),
    adminUsersPermissionBackfill: emptyStats(),
    itemsStockAudit: emptyStats(),
    plaintextOtpFieldsRemoved: 0,
    unauthorizedAdminFlagsDetected: 0,
    unauthorizedAdminFlagsSanitized: 0,
    totalPlannedWrites: 0,
    totalAppliedWrites: 0,
  };

  // -------------------------------------------------------------------------
  // 1. Load trusted adminUsers first to cross-check users & backfill permissions
  // -------------------------------------------------------------------------
  const adminSnap = await db.collection("adminUsers").get();
  const activeAdminUids = new Set<string>();
  const adminUpdates: PendingUpdate[] = [];

  for (const doc of adminSnap.docs) {
    report.adminUsersPermissionBackfill.scanned++;
    const data = doc.data() || {};
    const status = String(data.status || "ACTIVE").toUpperCase();
    if (status === "ACTIVE" || data.isActive === true) {
      activeAdminUids.add(doc.id);
    }

    const patch: Record<string, any> = {};
    if (!data.status) {
      patch.status = data.isActive === false ? "SUSPENDED" : "ACTIVE";
    }
    const roleKey = String(data.role || "support_agent").toLowerCase() as AdminRole;
    if (!Array.isArray(data.permissions) || data.permissions.length === 0) {
      const defaults = ROLE_PERMISSIONS[roleKey] || ROLE_PERMISSIONS.support_agent;
      patch.permissions = defaults;
    }

    if (Object.keys(patch).length > 0) {
      patch.updatedAt = Date.now();
      report.adminUsersPermissionBackfill.plannedUpdates++;
      adminUpdates.push({ ref: doc.ref, data: patch });
    }
  }

  // -------------------------------------------------------------------------
  // 2. Strip legacy plaintext OTP fields from ALL bookings
  // -------------------------------------------------------------------------
  const bookingSnap = await db.collection("bookings").get();
  const bookingUpdates: PendingUpdate[] = [];

  for (const doc of bookingSnap.docs) {
    report.bookingsOtpCleanup.scanned++;
    const data = doc.data() || {};
    const patch: Record<string, any> = {};
    let foundOtpFields = 0;

    for (const field of LEGACY_PLAINTEXT_OTP_FIELDS) {
      if (data[field] !== undefined) {
        patch[field] = FieldValue.delete();
        foundOtpFields++;
      }
    }

    if (foundOtpFields > 0) {
      patch.securityHardenedAt = Date.now();
      report.bookingsOtpCleanup.plannedUpdates++;
      report.plaintextOtpFieldsRemoved += foundOtpFields;
      bookingUpdates.push({ ref: doc.ref, data: patch });
    }
  }

  // -------------------------------------------------------------------------
  // 3. Backfill missing moderation `status: "APPROVED"` on legacy reviews
  // -------------------------------------------------------------------------
  const reviewSnap = await db.collection("reviews").get();
  const reviewUpdates: PendingUpdate[] = [];

  for (const doc of reviewSnap.docs) {
    report.reviewsStatusBackfill.scanned++;
    const data = doc.data() || {};
    if (!data.status) {
      report.reviewsStatusBackfill.plannedUpdates++;
      reviewUpdates.push({
        ref: doc.ref,
        data: { status: "APPROVED", migratedAt: Date.now() },
      });
    }
  }

  // -------------------------------------------------------------------------
  // 4. Audit users/{uid} for missing status and unauthorized admin flags
  // -------------------------------------------------------------------------
  const userSnap = await db.collection("users").get();
  const userUpdates: PendingUpdate[] = [];

  for (const doc of userSnap.docs) {
    report.usersAccountAudit.scanned++;
    const data = doc.data() || {};
    const patch: Record<string, any> = {};

    const roleUpper = String(data.role || "TAKER").toUpperCase();
    const hasAdminFlag =
      data.isAdmin === true ||
      data.isSuperAdmin === true ||
      roleUpper === "ADMIN" ||
      roleUpper === "SUPER_ADMIN" ||
      (Array.isArray(data.adminPermissions) && data.adminPermissions.length > 0);

    if (hasAdminFlag && !activeAdminUids.has(doc.id)) {
      report.unauthorizedAdminFlagsDetected++;
      report.usersAccountAudit.anomalies.push(
        `User ${doc.id} has privileged flags (role=${roleUpper}, isAdmin=${Boolean(
          data.isAdmin
        )}) without matching active adminUsers doc`
      );
      patch.isAdmin = false;
      patch.isSuperAdmin = false;
      patch.adminPermissions = [];
      if (roleUpper === "ADMIN" || roleUpper === "SUPER_ADMIN") {
        patch.role = "TAKER";
      }
      report.unauthorizedAdminFlagsSanitized++;
    }

    if (!data.status) {
      patch.status = data.isBanned === true ? "SUSPENDED" : "ACTIVE";
    }

    if (Object.keys(patch).length > 0) {
      patch.updatedAt = Date.now();
      report.usersAccountAudit.plannedUpdates++;
      userUpdates.push({ ref: doc.ref, data: patch });
    }
  }

  // -------------------------------------------------------------------------
  // 5. Audit items/{itemId} for negative or inconsistent inventory counters
  // -------------------------------------------------------------------------
  const itemSnap = await db.collection("items").get();
  for (const doc of itemSnap.docs) {
    report.itemsStockAudit.scanned++;
    const data = doc.data() || {};
    const total = Number(data.totalStock ?? 0);
    const reserved = Number(data.reservedStock ?? 0);
    const active = Number(data.activeRentalStock ?? 0);
    const maint = Number(data.underMaintenanceStock ?? 0);
    const damaged = Number(data.damagedUnavailableStock ?? 0);
    const available = Number(data.availableStock ?? 0);

    if (total < 0 || reserved < 0 || active < 0 || maint < 0 || damaged < 0 || available < 0) {
      report.itemsStockAudit.anomalies.push(
        `Item ${doc.id} has negative stock counter (total=${total}, reserved=${reserved}, active=${active}, available=${available})`
      );
    }
    const expectedAvailable = Math.max(0, total - reserved - active - maint - damaged);
    if (data.totalStock !== undefined && data.availableStock !== undefined && available !== expectedAvailable) {
      report.itemsStockAudit.anomalies.push(
        `Item ${doc.id} availableStock=${available} differs from computed=${expectedAvailable}`
      );
    }
  }

  report.totalPlannedWrites =
    adminUpdates.length +
    bookingUpdates.length +
    reviewUpdates.length +
    userUpdates.length;

  // -------------------------------------------------------------------------
  // 6. Commit updates only when dryRun === false
  // -------------------------------------------------------------------------
  if (!dryRun) {
    report.adminUsersPermissionBackfill.appliedUpdates = await commitUpdates(db, adminUpdates);
    report.bookingsOtpCleanup.appliedUpdates = await commitUpdates(db, bookingUpdates);
    report.reviewsStatusBackfill.appliedUpdates = await commitUpdates(db, reviewUpdates);
    report.usersAccountAudit.appliedUpdates = await commitUpdates(db, userUpdates);
    report.totalAppliedWrites =
      report.adminUsersPermissionBackfill.appliedUpdates +
      report.bookingsOtpCleanup.appliedUpdates +
      report.reviewsStatusBackfill.appliedUpdates +
      report.usersAccountAudit.appliedUpdates;

    await db.collection("adminAuditLogs").doc(runId).set({
      id: runId,
      actorId: "SYSTEM_MIGRATION",
      actorRole: "SUPER_ADMIN",
      action: "SECURITY_HARDENING_MIGRATION_APPLIED",
      targetCollection: "MULTI_COLLECTION",
      targetId: runId,
      result: "SUCCESS",
      summary: {
        plaintextOtpFieldsRemoved: report.plaintextOtpFieldsRemoved,
        reviewsBackfilled: report.reviewsStatusBackfill.appliedUpdates,
        adminUsersBackfilled: report.adminUsersPermissionBackfill.appliedUpdates,
        unauthorizedAdminFlagsSanitized: report.unauthorizedAdminFlagsSanitized,
        totalAppliedWrites: report.totalAppliedWrites,
      },
      timestamp: Date.now(),
      createdAt: FieldValue.serverTimestamp(),
    });
  }

  report.completedAt = Date.now();
  return report;
}

if (require.main === module) {
  const args = process.argv.slice(2);
  const apply = args.includes("--apply");
  const projectIdArg = args.find((a) => a.startsWith("--project="));
  const projectId = projectIdArg
    ? projectIdArg.split("=")[1]
    : process.env.GCLOUD_PROJECT || "rentsphere-9a9a2";

  if (!admin.apps.length) {
    admin.initializeApp({ projectId });
  }

  runSecurityHardeningMigration({
    db: admin.firestore(),
    dryRun: !apply,
    projectId,
  })
    .then((report) => {
      console.log(JSON.stringify(report, null, 2));
      process.exit(0);
    })
    .catch((err) => {
      console.error("Security hardening migration failed:", err);
      process.exit(1);
    });
}
