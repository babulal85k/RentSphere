import * as admin from "firebase-admin";
import { expect } from "chai";
import { runSecurityHardeningMigration } from "../src/migrations/migrateSecurityHardening";

describe("Security Hardening Data Migration (Phase 14)", function () {
  this.timeout(60000);

  let db: admin.firestore.Firestore;

  before(async () => {
    if (!admin.apps.length) {
      admin.initializeApp({ projectId: "rentsphere-9a9a2" });
    }
    db = admin.firestore();
  });

  async function clearTestDocs() {
    const refs = [
      db.collection("bookings").doc("mig_booking_otp"),
      db.collection("reviews").doc("mig_review_legacy"),
      db.collection("users").doc("mig_user_forged_admin"),
      db.collection("users").doc("mig_user_real_admin"),
      db.collection("adminUsers").doc("mig_user_real_admin"),
      db.collection("items").doc("mig_item_negative"),
    ];
    for (const ref of refs) {
      await ref.delete().catch(() => {});
    }
  }

  beforeEach(async () => {
    await clearTestDocs();
  });

  after(async () => {
    await clearTestDocs();
  });

  it("detects legacy OTPs, missing review status, forged admin flags, and negative stock in DRY_RUN without mutating data, then repairs idempotently in APPLY", async () => {
    await db.collection("bookings").doc("mig_booking_otp").set({
      id: "mig_booking_otp",
      borrowerId: "b1",
      ownerId: "o1",
      status: "APPROVED_AWAITING_PICKUP",
      pickupOtp: "123456",
      returnOtp: "654321",
    });

    await db.collection("reviews").doc("mig_review_legacy").set({
      id: "mig_review_legacy",
      itemId: "item_1",
      reviewerId: "b1",
      rating: 5,
      comment: "Great item",
    });

    await db.collection("users").doc("mig_user_forged_admin").set({
      id: "mig_user_forged_admin",
      name: "Forger",
      role: "SUPER_ADMIN",
      isAdmin: true,
      adminPermissions: ["ALL_ACCESS"],
    });

    await db.collection("users").doc("mig_user_real_admin").set({
      id: "mig_user_real_admin",
      name: "Real Admin",
      role: "ADMIN",
      isAdmin: true,
    });

    await db.collection("adminUsers").doc("mig_user_real_admin").set({
      uid: "mig_user_real_admin",
      role: "finance_manager",
      isActive: true,
    });

    await db.collection("items").doc("mig_item_negative").set({
      id: "mig_item_negative",
      totalStock: 1,
      reservedStock: 2,
      availableStock: -1,
    });

    // 1. DRY RUN
    const dryReport = await runSecurityHardeningMigration({
      db,
      dryRun: true,
      projectId: "rentsphere-9a9a2",
    });

    expect(dryReport.mode).to.equal("DRY_RUN");
    expect(dryReport.plaintextOtpFieldsRemoved).to.be.at.least(2);
    expect(dryReport.reviewsStatusBackfill.plannedUpdates).to.be.at.least(1);
    expect(dryReport.unauthorizedAdminFlagsDetected).to.be.at.least(1);
    expect(dryReport.adminUsersPermissionBackfill.plannedUpdates).to.be.at.least(1);
    expect(dryReport.itemsStockAudit.anomalies.some((a) => a.includes("mig_item_negative"))).to.equal(true);
    expect(dryReport.totalAppliedWrites).to.equal(0);

    // Verify DRY_RUN did not modify booking
    const bookingAfterDry = (await db.collection("bookings").doc("mig_booking_otp").get()).data()!;
    expect(bookingAfterDry.pickupOtp).to.equal("123456");

    // 2. APPLY
    const applyReport = await runSecurityHardeningMigration({
      db,
      dryRun: false,
      projectId: "rentsphere-9a9a2",
    });

    expect(applyReport.mode).to.equal("APPLY");
    expect(applyReport.totalAppliedWrites).to.be.greaterThan(0);

    const bookingAfterApply = (await db.collection("bookings").doc("mig_booking_otp").get()).data()!;
    expect(bookingAfterApply.pickupOtp).to.equal(undefined);
    expect(bookingAfterApply.returnOtp).to.equal(undefined);
    expect(bookingAfterApply.status).to.equal("APPROVED_AWAITING_PICKUP");

    const reviewAfterApply = (await db.collection("reviews").doc("mig_review_legacy").get()).data()!;
    expect(reviewAfterApply.status).to.equal("APPROVED");

    const forgedAfterApply = (await db.collection("users").doc("mig_user_forged_admin").get()).data()!;
    expect(forgedAfterApply.isAdmin).to.equal(false);
    expect(forgedAfterApply.role).to.equal("TAKER");
    expect(forgedAfterApply.status).to.equal("ACTIVE");

    // Real admin untouched in users & permissions backfilled in adminUsers
    const realAdminUser = (await db.collection("users").doc("mig_user_real_admin").get()).data()!;
    expect(realAdminUser.isAdmin).to.equal(true);
    const realAdminDoc = (await db.collection("adminUsers").doc("mig_user_real_admin").get()).data()!;
    expect(realAdminDoc.status).to.equal("ACTIVE");
    expect(realAdminDoc.permissions).to.include("PAYMENTS_VIEW");

    // Audit log recorded
    const auditSnap = await db.collection("adminAuditLogs").doc(applyReport.runId).get();
    expect(auditSnap.exists).to.equal(true);

    // 3. IDEMPOTENCY RE-RUN
    const secondDry = await runSecurityHardeningMigration({
      db,
      dryRun: true,
      projectId: "rentsphere-9a9a2",
    });
    expect(secondDry.bookingsOtpCleanup.plannedUpdates).to.equal(0);
    expect(secondDry.reviewsStatusBackfill.plannedUpdates).to.equal(0);
    expect(secondDry.unauthorizedAdminFlagsDetected).to.equal(0);
    expect(secondDry.adminUsersPermissionBackfill.plannedUpdates).to.equal(0);
  });
});
