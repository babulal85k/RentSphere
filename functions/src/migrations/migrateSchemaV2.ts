import * as admin from "firebase-admin";
import * as crypto from "crypto";
import { FieldValue } from "firebase-admin/firestore";

export interface CollectionMigrationStats {
  scanned: number;
  alreadyV2: number;
  plannedUpdates: number;
  appliedUpdates: number;
  skipped: number;
  anomalies: string[];
}

export interface MigrationReport {
  runId: string;
  mode: "DRY_RUN" | "APPLY";
  projectId: string;
  startedAt: number;
  completedAt: number;
  targetSchemaVersion: number;
  collections: {
    users: CollectionMigrationStats;
    items: CollectionMigrationStats;
    bookings: CollectionMigrationStats;
    inventoryReservationsBackfill: CollectionMigrationStats;
    notifications: CollectionMigrationStats;
    payments: CollectionMigrationStats;
    reviews: CollectionMigrationStats;
    adminAuditLogs: CollectionMigrationStats;
  };
  legacyBookingStatusMappings: Record<string, number>;
  plaintextKycMaskedCount: number;
  plaintextOtpRemovedCount: number;
  totalPlannedWrites: number;
  totalAppliedWrites: number;
}

const TARGET_SCHEMA_VERSION = 2;
const BATCH_LIMIT = 350;

const LEGACY_BOOKING_STATUS_MAP: Record<string, string> = {
  COMPLETED_RETURNED: "COMPLETED",
  PENDING: "PENDING_APPROVAL",
  APPROVED: "APPROVED_AWAITING_PICKUP",
  ACTIVE: "ACTIVE_IN_USE",
};

const TERMINAL_OTP_CLEANUP_STATUSES = new Set([
  "COMPLETED",
  "COMPLETED_RETURNED",
  "DECLINED",
  "CANCELLED",
  "PAYMENT_FAILED",
  "EXPIRED",
]);

function emptyStats(): CollectionMigrationStats {
  return {
    scanned: 0,
    alreadyV2: 0,
    plannedUpdates: 0,
    appliedUpdates: 0,
    skipped: 0,
    anomalies: [],
  };
}

function maskKycDocumentNumber(raw: string): string {
  const clean = raw.replace(/[\s-]+/g, "").trim();
  if (!clean) return "";
  if (clean.includes("X") || clean.includes("*")) return clean;
  if (clean.length <= 4) return "XXXX";
  return "X".repeat(clean.length - 4) + clean.slice(-4);
}

function hashKycDocumentNumber(raw: string): string {
  const normalized = raw.replace(/[\s-]+/g, "").trim().toUpperCase();
  return crypto.createHash("sha256").update(normalized).digest("hex");
}

function inrToPaise(val: unknown): number {
  const num = Number(val);
  if (!Number.isFinite(num) || num <= 0) return 0;
  return Math.round(num * 100);
}

interface PendingWrite {
  ref: FirebaseFirestore.DocumentReference;
  data: Record<string, any>;
  merge: boolean;
}

async function commitBatchedWrites(
  db: FirebaseFirestore.Firestore,
  writes: PendingWrite[]
): Promise<number> {
  if (writes.length === 0) return 0;
  let committed = 0;
  for (let i = 0; i < writes.length; i += BATCH_LIMIT) {
    const slice = writes.slice(i, i + BATCH_LIMIT);
    const batch = db.batch();
    for (const w of slice) {
      batch.set(w.ref, w.data, { merge: w.merge });
    }
    await batch.commit();
    committed += slice.length;
  }
  return committed;
}

/**
 * Non-destructive, idempotent Schema v2 migration engine for RentSphere.
 * Preserves all existing users, items, bookings, payments, reviews, KYC status, and audit logs.
 * Defaults to dryRun = true unless explicitly invoked with { dryRun: false }.
 */
export async function runSchemaV2Migration(options: {
  db: FirebaseFirestore.Firestore;
  dryRun?: boolean;
  projectId?: string;
}): Promise<MigrationReport> {
  const db = options.db;
  const dryRun = options.dryRun !== false;
  const startedAt = Date.now();
  const runId = `mig_v2_${startedAt}_${crypto.randomBytes(3).toString("hex")}`;
  const projectId = options.projectId || process.env.GCLOUD_PROJECT || "rentsphere-9a9a2";

  const report: MigrationReport = {
    runId,
    mode: dryRun ? "DRY_RUN" : "APPLY",
    projectId,
    startedAt,
    completedAt: startedAt,
    targetSchemaVersion: TARGET_SCHEMA_VERSION,
    collections: {
      users: emptyStats(),
      items: emptyStats(),
      bookings: emptyStats(),
      inventoryReservationsBackfill: emptyStats(),
      notifications: emptyStats(),
      payments: emptyStats(),
      reviews: emptyStats(),
      adminAuditLogs: emptyStats(),
    },
    legacyBookingStatusMappings: {},
    plaintextKycMaskedCount: 0,
    plaintextOtpRemovedCount: 0,
    totalPlannedWrites: 0,
    totalAppliedWrites: 0,
  };

  const pendingWrites: PendingWrite[] = [];

  // Load existing items & bookings first so cross-collection calculations are accurate
  const [usersSnap, itemsSnap, bookingsSnap, reservationsSnap, notificationsSnap, paymentsSnap, reviewsSnap, auditSnap] =
    await Promise.all([
      db.collection("users").get(),
      db.collection("items").get(),
      db.collection("bookings").get(),
      db.collection("inventoryReservations").get(),
      db.collection("notifications").get(),
      db.collection("payments").get(),
      db.collection("reviews").get(),
      db.collection("adminAuditLogs").get(),
    ]);

  const ownerUidsWithListings = new Set<string>();
  for (const d of itemsSnap.docs) {
    const ownerId = String(d.data().ownerId || "").trim();
    if (ownerId) ownerUidsWithListings.add(ownerId);
  }

  const emailToUid = new Map<string, string>();
  const existingUserIds = new Set<string>();
  const existingReservationIds = new Set<string>(reservationsSnap.docs.map((d) => d.id));

  // Track active stock commitments per item from live bookings
  const reservedByItem = new Map<string, number>();
  const activeByItem = new Map<string, number>();

  for (const bDoc of bookingsSnap.docs) {
    const b = bDoc.data();
    const rawStatus = String(b.status || "");
    const mappedStatus = LEGACY_BOOKING_STATUS_MAP[rawStatus] || rawStatus;
    const itemId = String(b.itemId || "");
    const qty = Math.max(1, Math.floor(Number(b.quantity || 1)));
    if (!itemId) continue;
    if (["PENDING_PAYMENT", "PENDING_APPROVAL", "APPROVED_AWAITING_PICKUP", "READY_FOR_HANDOVER"].includes(mappedStatus)) {
      reservedByItem.set(itemId, (reservedByItem.get(itemId) || 0) + qty);
    } else if (["ACTIVE_IN_USE", "RETURN_REQUESTED", "RETURN_SCHEDULED", "RETURN_IN_TRANSIT", "RETURN_RECEIVED", "RETURN_INSPECTION_PENDING", "RETURN_INSPECTED"].includes(mappedStatus)) {
      activeByItem.set(itemId, (activeByItem.get(itemId) || 0) + qty);
    }
  }

  // -------------------------------------------------------------------------
  // 1. USERS (preserve UID, KYC status, dual-role capability, mask plaintext KYC)
  // -------------------------------------------------------------------------
  for (const doc of usersSnap.docs) {
    report.collections.users.scanned += 1;
    const u = doc.data();
    existingUserIds.add(doc.id);

    const emailCandidate = String(u.email || (String(u.phoneOrEmail || "").includes("@") ? u.phoneOrEmail : "")).trim().toLowerCase();
    if (emailCandidate) emailToUid.set(emailCandidate, doc.id);

    const phoneCandidate = String(u.phoneNumber || (!String(u.phoneOrEmail || "").includes("@") ? u.phoneOrEmail : "")).trim();
    const rawRole = String(u.role || "TAKER").toUpperCase();
    const isAdmin = rawRole === "ADMIN" || rawRole === "SUPER_ADMIN";
    const hasPlaintextKyc = typeof u.kycDocumentNumber === "string" && u.kycDocumentNumber.trim().length > 0;

    if (u.schemaVersion === TARGET_SCHEMA_VERSION && !hasPlaintextKyc) {
      report.collections.users.alreadyV2 += 1;
      continue;
    }

    const patch: Record<string, any> = {
      schemaVersion: TARGET_SCHEMA_VERSION,
      migratedAt: startedAt,
    };

    if (!u.email && emailCandidate) patch.email = emailCandidate;
    if (!u.phoneNumber && phoneCandidate) patch.phoneNumber = phoneCandidate;
    if (!u.status) patch.status = u.isBanned ? "BANNED" : "ACTIVE";
    if (typeof u.borrowerEnabled !== "boolean") patch.borrowerEnabled = !isAdmin;
    if (typeof u.renterEnabled !== "boolean") {
      patch.renterEnabled = !isAdmin && (rawRole === "RENTER" || ownerUidsWithListings.has(doc.id));
    }
    if (!u.activeRole && !isAdmin) {
      patch.activeRole = rawRole === "RENTER" ? "RENTER" : "TAKER";
    }
    if (!u.kycStatus) {
      patch.kycStatus = u.kycVerified === true ? "VERIFIED" : "NOT_SUBMITTED";
    }

    if (hasPlaintextKyc) {
      const rawDocNum = String(u.kycDocumentNumber).trim();
      patch.kycDocumentNumberMasked = u.kycDocumentNumberMasked || maskKycDocumentNumber(rawDocNum);
      patch.kycDocumentNumberHash = u.kycDocumentNumberHash || hashKycDocumentNumber(rawDocNum);
      patch.kycDocumentNumber = FieldValue.delete();
      report.plaintextKycMaskedCount += 1;
    }

    report.collections.users.plannedUpdates += 1;
    pendingWrites.push({ ref: doc.ref, data: patch, merge: true });
  }

  // -------------------------------------------------------------------------
  // 2. ITEMS (preserve listings, backfill moderationStatus, paise, 6-field stock)
  // -------------------------------------------------------------------------
  for (const doc of itemsSnap.docs) {
    report.collections.items.scanned += 1;
    const item = doc.data();

    if (item.schemaVersion === TARGET_SCHEMA_VERSION && item.moderationStatus && item.dailyRatePaise !== undefined) {
      report.collections.items.alreadyV2 += 1;
      continue;
    }

    const totalStock = Math.max(1, Math.floor(Number(item.totalStock || 1)));
    const underMaintenanceStock = Math.max(0, Math.floor(Number(item.underMaintenanceStock || 0)));
    const damagedUnavailableStock = Math.max(0, Math.floor(Number(item.damagedUnavailableStock || 0)));
    const computedReserved = reservedByItem.get(doc.id) ?? Math.max(0, Math.floor(Number(item.reservedStock || 0)));
    const computedActive = activeByItem.get(doc.id) ?? Math.max(0, Math.floor(Number(item.activeRentalStock || 0)));
    const availableStock = Math.max(0, totalStock - computedReserved - computedActive - underMaintenanceStock - damagedUnavailableStock);

    const isApproved = item.isApprovedByAdmin === true || item.approvedByAdmin === true || item.moderationStatus === "APPROVED";
    const moderationStatus = item.moderationStatus || (isApproved ? "APPROVED" : "PENDING_REVIEW");

    const patch: Record<string, any> = {
      schemaVersion: TARGET_SCHEMA_VERSION,
      migratedAt: startedAt,
      moderationStatus,
      isApprovedByAdmin: moderationStatus === "APPROVED",
      dailyRatePaise: Number(item.dailyRatePaise || 0) > 0 ? Math.floor(Number(item.dailyRatePaise)) : inrToPaise(item.dailyRateInr),
      securityDepositPaise:
        Number(item.securityDepositPaise || 0) > 0
          ? Math.floor(Number(item.securityDepositPaise))
          : inrToPaise(item.securityDepositInr),
      totalStock,
      reservedStock: computedReserved,
      activeRentalStock: computedActive,
      underMaintenanceStock,
      damagedUnavailableStock,
      availableStock,
      inventoryStatus: item.inventoryStatus || "ACTIVE",
    };

    report.collections.items.plannedUpdates += 1;
    pendingWrites.push({ ref: doc.ref, data: patch, merge: true });
  }

  // -------------------------------------------------------------------------
  // 3. BOOKINGS (preserve all records, safely map legacy statuses, remove terminal OTPs,
  //    backfill paise pricingSnapshot and inventoryReservations for live bookings)
  // -------------------------------------------------------------------------
  for (const doc of bookingsSnap.docs) {
    report.collections.bookings.scanned += 1;
    const b = doc.data();
    const rawStatus = String(b.status || "");
    const mappedStatus = LEGACY_BOOKING_STATUS_MAP[rawStatus] || rawStatus;
    const statusChanged = mappedStatus !== rawStatus;
    const hasPlaintextOtp =
      (typeof b.pickupOtp === "string" && b.pickupOtp.length > 0) ||
      (typeof b.returnOtp === "string" && b.returnOtp.length > 0);
    const shouldStripOtp = hasPlaintextOtp && TERMINAL_OTP_CLEANUP_STATUSES.has(mappedStatus);

    if (
      b.schemaVersion === TARGET_SCHEMA_VERSION &&
      !statusChanged &&
      !shouldStripOtp &&
      b.pricingSnapshot
    ) {
      report.collections.bookings.alreadyV2 += 1;
    } else {
      const patch: Record<string, any> = {
        schemaVersion: TARGET_SCHEMA_VERSION,
        migratedAt: startedAt,
      };

      if (statusChanged) {
        patch.status = mappedStatus;
        patch.legacyStatus = rawStatus;
        const mapKey = `${rawStatus} -> ${mappedStatus}`;
        report.legacyBookingStatusMappings[mapKey] = (report.legacyBookingStatusMappings[mapKey] || 0) + 1;
      }

      if (shouldStripOtp) {
        if (b.pickupOtp !== undefined) patch.pickupOtp = FieldValue.delete();
        if (b.returnOtp !== undefined) patch.returnOtp = FieldValue.delete();
        patch.legacyPlaintextOtpRemovedAt = startedAt;
        report.plaintextOtpRemovedCount += 1;
      }

      // Normalize pricingSnapshot in integer paise without mutating financial totals
      const existingSnap = b.pricingSnapshot || {};
      const rentalChargePaise = Number(existingSnap.rentalChargePaise || inrToPaise(b.rentalAmountInr || b.totalRentalInr));
      const securityDepositPaise = Number(existingSnap.securityDepositPaise || inrToPaise(b.securityDepositInr));
      const deliveryFeePaise = Number(existingSnap.deliveryFeePaise || inrToPaise(b.deliveryFeeInr));
      const taxesPaise = Number(existingSnap.taxesPaise ?? existingSnap.taxPaise ?? 0);
      const discountsPaise = Number(existingSnap.discountsPaise ?? existingSnap.discountPaise ?? 0);
      const grandTotalPaise = Number(
        existingSnap.grandTotalPaise ??
          existingSnap.totalAmountPaise ??
          (rentalChargePaise + securityDepositPaise + deliveryFeePaise + taxesPaise - discountsPaise)
      );

      patch.pricingSnapshot = {
        ...existingSnap,
        rentalChargePaise,
        securityDepositPaise,
        deliveryFeePaise,
        taxesPaise,
        discountsPaise,
        grandTotalPaise: Math.max(0, grandTotalPaise),
        currency: existingSnap.currency || "INR",
      };

      if (!b.quantity || Number(b.quantity) < 1) {
        patch.quantity = 1;
      }

      report.collections.bookings.plannedUpdates += 1;
      pendingWrites.push({ ref: doc.ref, data: patch, merge: true });
    }

    // Backfill inventoryReservations for live legacy bookings if absent
    const isReservedState = ["PENDING_PAYMENT", "PENDING_APPROVAL", "APPROVED_AWAITING_PICKUP", "READY_FOR_HANDOVER"].includes(mappedStatus);
    const isActiveState = ["ACTIVE_IN_USE", "RETURN_REQUESTED", "RETURN_SCHEDULED", "RETURN_IN_TRANSIT"].includes(mappedStatus);
    if ((isReservedState || isActiveState) && b.itemId) {
      report.collections.inventoryReservationsBackfill.scanned += 1;
      if (existingReservationIds.has(doc.id)) {
        report.collections.inventoryReservationsBackfill.alreadyV2 += 1;
      } else {
        report.collections.inventoryReservationsBackfill.plannedUpdates += 1;
        pendingWrites.push({
          ref: db.collection("inventoryReservations").doc(doc.id),
          data: {
            id: doc.id,
            bookingId: doc.id,
            itemId: b.itemId,
            ownerId: b.ownerId || "",
            takerId: b.takerId || "",
            quantity: Math.max(1, Math.floor(Number(b.quantity || 1))),
            status: isActiveState ? "ACTIVE" : "RESERVED",
            requestedStartAt: Number(b.requestedStartAt || b.createdAt || startedAt),
            requestedEndAt: Number(b.rentalDueAt || b.requestedEndAt || startedAt + 86_400_000),
            expiresAt: isActiveState ? 0 : Number(b.reservationExpiresAt || startedAt + 7 * 86_400_000),
            schemaVersion: TARGET_SCHEMA_VERSION,
            migratedAt: startedAt,
            createdAt: Number(b.createdAt || startedAt),
            updatedAt: startedAt,
          },
          merge: true,
        });
      }
    }
  }

  // -------------------------------------------------------------------------
  // 4. NOTIFICATIONS (backfill recipientUid from recipientEmail for strict rules)
  // -------------------------------------------------------------------------
  for (const doc of notificationsSnap.docs) {
    report.collections.notifications.scanned += 1;
    const n = doc.data();
    if (n.schemaVersion === TARGET_SCHEMA_VERSION && n.recipientUid) {
      report.collections.notifications.alreadyV2 += 1;
      continue;
    }
    const email = String(n.recipientEmail || "").trim().toLowerCase();
    const matchedUid = n.recipientUid || (email ? emailToUid.get(email) || "" : "");
    if (!matchedUid) {
      report.collections.notifications.skipped += 1;
      report.collections.notifications.anomalies.push(
        `Notification ${doc.id} has no recipientUid and email '${email}' matched no user.`
      );
      continue;
    }
    report.collections.notifications.plannedUpdates += 1;
    pendingWrites.push({
      ref: doc.ref,
      data: {
        recipientUid: matchedUid,
        schemaVersion: TARGET_SCHEMA_VERSION,
        migratedAt: startedAt,
      },
      merge: true,
    });
  }

  // -------------------------------------------------------------------------
  // 5. PAYMENTS, REVIEWS & AUDIT LOGS (preserve history & stamp schemaVersion: 2)
  // -------------------------------------------------------------------------
  const stampSimpleCollection = (
    snap: FirebaseFirestore.QuerySnapshot,
    stats: CollectionMigrationStats,
    collectionName: string
  ) => {
    for (const doc of snap.docs) {
      stats.scanned += 1;
      const data = doc.data();
      if (data.schemaVersion === TARGET_SCHEMA_VERSION) {
        stats.alreadyV2 += 1;
        continue;
      }
      if (collectionName === "reviews" && data.reviewerId && !existingUserIds.has(String(data.reviewerId))) {
        stats.anomalies.push(`Review ${doc.id} references unknown reviewerId ${data.reviewerId}.`);
      }
      stats.plannedUpdates += 1;
      pendingWrites.push({
        ref: doc.ref,
        data: {
          schemaVersion: TARGET_SCHEMA_VERSION,
          migratedAt: startedAt,
        },
        merge: true,
      });
    }
  };

  stampSimpleCollection(paymentsSnap, report.collections.payments, "payments");
  stampSimpleCollection(reviewsSnap, report.collections.reviews, "reviews");
  stampSimpleCollection(auditSnap, report.collections.adminAuditLogs, "adminAuditLogs");

  report.totalPlannedWrites = pendingWrites.length;

  if (!dryRun && pendingWrites.length > 0) {
    const applied = await commitBatchedWrites(db, pendingWrites);
    report.totalAppliedWrites = applied;
    report.collections.users.appliedUpdates = report.collections.users.plannedUpdates;
    report.collections.items.appliedUpdates = report.collections.items.plannedUpdates;
    report.collections.bookings.appliedUpdates = report.collections.bookings.plannedUpdates;
    report.collections.inventoryReservationsBackfill.appliedUpdates =
      report.collections.inventoryReservationsBackfill.plannedUpdates;
    report.collections.notifications.appliedUpdates = report.collections.notifications.plannedUpdates;
    report.collections.payments.appliedUpdates = report.collections.payments.plannedUpdates;
    report.collections.reviews.appliedUpdates = report.collections.reviews.plannedUpdates;
    report.collections.adminAuditLogs.appliedUpdates = report.collections.adminAuditLogs.plannedUpdates;

    // Record immutable migration run audit document
    await db.collection("migrationRuns").doc(runId).set({
      ...report,
      completedAt: Date.now(),
    });
  }

  report.completedAt = Date.now();
  return report;
}

// CLI Entrypoint: defaults to --dry-run; requires explicit --apply to mutate Firestore.
if (require.main === module) {
  const args = process.argv.slice(2);
  const applyMode = args.includes("--apply");
  const projectArg = args.find((a) => a.startsWith("--project="));
  const projectId = projectArg ? projectArg.split("=")[1] : process.env.GCLOUD_PROJECT || "rentsphere-9a9a2";

  if (admin.apps.length === 0) {
    admin.initializeApp({ projectId });
  }

  runSchemaV2Migration({
    db: admin.firestore(),
    dryRun: !applyMode,
    projectId,
  })
    .then((report) => {
      console.log(JSON.stringify(report, null, 2));
      process.exit(0);
    })
    .catch((err) => {
      console.error("[MIGRATION ERROR]", err);
      process.exit(1);
    });
}
