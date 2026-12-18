import { expect } from "chai";
import * as admin from "firebase-admin";
import { runSchemaV2Migration } from "../src/migrations/migrateSchemaV2";

const PROJECT_ID = "rentsphere-9a9a2";
process.env.GCLOUD_PROJECT = PROJECT_ID;
process.env.FIRESTORE_EMULATOR_HOST = process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8080";

if (admin.apps.length === 0) {
  admin.initializeApp({ projectId: PROJECT_ID });
}

const db = admin.firestore();

describe("Phase 16 — Non-Destructive Schema v2 Data Migration Suite", () => {
  const legacyOwnerUid = "p16_legacy_owner";
  const legacyBorrowerUid = "p16_legacy_borrower";
  const legacyItemId = "p16_legacy_item";
  const legacyCompletedBookingId = "p16_legacy_booking_completed";
  const legacyActiveBookingId = "p16_legacy_booking_active";
  const legacyNotifId = "p16_legacy_notif";
  const legacyPaymentId = "p16_legacy_payment";
  const legacyReviewId = "p16_legacy_review";
  const legacyAuditId = "p16_legacy_audit";
  let appliedRunId = "";

  before(async () => {
    const now = Date.now();
    await Promise.all([
      // Legacy v1 owner with plaintext KYC doc number and legacy phoneOrEmail
      db.collection("users").doc(legacyOwnerUid).set({
        uid: legacyOwnerUid,
        fullName: "Legacy Renter One",
        phoneOrEmail: "p16owner@legacy.in",
        role: "RENTER",
        kycVerified: true,
        kycDocumentType: "Aadhaar",
        kycDocumentNumber: "1234 5678 9012",
        city: "Mumbai",
        state: "Maharashtra",
        createdAt: now - 86_400_000,
      }),
      db.collection("users").doc(legacyBorrowerUid).set({
        uid: legacyBorrowerUid,
        fullName: "Legacy Borrower One",
        phoneOrEmail: "p16borrower@legacy.in",
        role: "TAKER",
        kycVerified: false,
        createdAt: now - 86_400_000,
      }),
      // Legacy v1 item using INR fields and approvedByAdmin without moderationStatus or 6-field stock
      db.collection("items").doc(legacyItemId).set({
        id: legacyItemId,
        ownerId: legacyOwnerUid,
        title: "Legacy Nikon Z8",
        dailyRateInr: 1500,
        securityDepositInr: 3000,
        approvedByAdmin: true,
        isAvailable: true,
        totalStock: 3,
        createdAt: now - 86_400_000,
      }),
      // Legacy completed booking with COMPLETED_RETURNED and plaintext OTPs
      db.collection("bookings").doc(legacyCompletedBookingId).set({
        id: legacyCompletedBookingId,
        itemId: legacyItemId,
        ownerId: legacyOwnerUid,
        takerId: legacyBorrowerUid,
        status: "COMPLETED_RETURNED",
        pickupOtp: "123456",
        returnOtp: "654321",
        rentalAmountInr: 3000,
        securityDepositInr: 3000,
        deliveryFeeInr: 100,
        createdAt: now - 5 * 86_400_000,
      }),
      // Legacy active booking using old "ACTIVE" status without inventoryReservations doc
      db.collection("bookings").doc(legacyActiveBookingId).set({
        id: legacyActiveBookingId,
        itemId: legacyItemId,
        ownerId: legacyOwnerUid,
        takerId: legacyBorrowerUid,
        status: "ACTIVE",
        pickupOtp: "998877",
        rentalAmountInr: 1500,
        securityDepositInr: 3000,
        createdAt: now - 3600_000,
      }),
      // Legacy notification with recipientEmail only (no recipientUid)
      db.collection("notifications").doc(legacyNotifId).set({
        id: legacyNotifId,
        recipientEmail: "p16borrower@legacy.in",
        subject: "Legacy Alert",
        body: "Your booking was created.",
        timestamp: now - 3600_000,
      }),
      // Legacy payment, review, audit log
      db.collection("payments").doc(legacyPaymentId).set({
        id: legacyPaymentId,
        bookingId: legacyCompletedBookingId,
        amountPaise: 610000,
        status: "CAPTURED",
        createdAt: now - 5 * 86_400_000,
      }),
      db.collection("reviews").doc(legacyReviewId).set({
        id: legacyReviewId,
        itemId: legacyItemId,
        reviewerId: legacyBorrowerUid,
        rating: 5,
        comment: "Great legacy gear!",
        createdAt: now - 4 * 86_400_000,
      }),
      db.collection("adminAuditLogs").doc(legacyAuditId).set({
        id: legacyAuditId,
        action: "LEGACY_APPROVAL",
        adminUid: "legacy_admin",
        timestamp: now - 10 * 86_400_000,
      }),
    ]);
  });

  after(async () => {
    const deletes = [
      db.collection("users").doc(legacyOwnerUid).delete(),
      db.collection("users").doc(legacyBorrowerUid).delete(),
      db.collection("items").doc(legacyItemId).delete(),
      db.collection("bookings").doc(legacyCompletedBookingId).delete(),
      db.collection("bookings").doc(legacyActiveBookingId).delete(),
      db.collection("inventoryReservations").doc(legacyActiveBookingId).delete(),
      db.collection("notifications").doc(legacyNotifId).delete(),
      db.collection("payments").doc(legacyPaymentId).delete(),
      db.collection("reviews").doc(legacyReviewId).delete(),
      db.collection("adminAuditLogs").doc(legacyAuditId).delete(),
    ];
    if (appliedRunId) {
      deletes.push(db.collection("migrationRuns").doc(appliedRunId).delete());
    }
    await Promise.all(deletes.map((p) => p.catch(() => {})));
  });

  it("1. Dry-run generates exact migration report without mutating any Firestore document", async () => {
    const dryReport = await runSchemaV2Migration({ db, dryRun: true, projectId: PROJECT_ID });

    expect(dryReport.mode).to.equal("DRY_RUN");
    expect(dryReport.totalAppliedWrites).to.equal(0);
    expect(dryReport.totalPlannedWrites).to.be.at.least(10);
    expect(dryReport.plaintextKycMaskedCount).to.be.at.least(1);
    expect(dryReport.plaintextOtpRemovedCount).to.be.at.least(1);
    expect(dryReport.legacyBookingStatusMappings["COMPLETED_RETURNED -> COMPLETED"]).to.be.at.least(1);
    expect(dryReport.legacyBookingStatusMappings["ACTIVE -> ACTIVE_IN_USE"]).to.be.at.least(1);

    // Verify ZERO mutations occurred during dry-run
    const ownerDoc = await db.collection("users").doc(legacyOwnerUid).get();
    expect(ownerDoc.data()?.schemaVersion).to.equal(undefined);
    expect(ownerDoc.data()?.kycDocumentNumber).to.equal("1234 5678 9012");

    const completedDoc = await db.collection("bookings").doc(legacyCompletedBookingId).get();
    expect(completedDoc.data()?.status).to.equal("COMPLETED_RETURNED");
    expect(completedDoc.data()?.pickupOtp).to.equal("123456");

    const resDoc = await db.collection("inventoryReservations").doc(legacyActiveBookingId).get();
    expect(resDoc.exists).to.equal(false);
  });

  it("2. Apply migrates all collections non-destructively with zero data loss and sanitizes sensitive fields", async () => {
    const applyReport = await runSchemaV2Migration({ db, dryRun: false, projectId: PROJECT_ID });
    appliedRunId = applyReport.runId;

    expect(applyReport.mode).to.equal("APPLY");
    expect(applyReport.totalAppliedWrites).to.equal(applyReport.totalPlannedWrites);
    expect(applyReport.totalAppliedWrites).to.be.at.least(10);

    // Audit doc persisted
    const runDoc = await db.collection("migrationRuns").doc(appliedRunId).get();
    expect(runDoc.exists).to.equal(true);
    expect(runDoc.data()?.mode).to.equal("APPLY");

    // 1. Users preserved, dual-role backfilled, plaintext KYC masked & hashed
    const ownerData = (await db.collection("users").doc(legacyOwnerUid).get()).data()!;
    expect(ownerData.schemaVersion).to.equal(2);
    expect(ownerData.fullName).to.equal("Legacy Renter One");
    expect(ownerData.email).to.equal("p16owner@legacy.in");
    expect(ownerData.kycVerified).to.equal(true);
    expect(ownerData.kycStatus).to.equal("VERIFIED");
    expect(ownerData.borrowerEnabled).to.equal(true);
    expect(ownerData.renterEnabled).to.equal(true);
    expect(ownerData.activeRole).to.equal("RENTER");
    expect(ownerData.kycDocumentNumber).to.equal(undefined);
    expect(ownerData.kycDocumentNumberMasked).to.equal("XXXXXXXX9012");
    expect(ownerData.kycDocumentNumberHash).to.be.a("string").and.have.length(64);

    // 2. Items preserved with moderationStatus, paise pricing & 6-field stock matching active booking
    const itemData = (await db.collection("items").doc(legacyItemId).get()).data()!;
    expect(itemData.schemaVersion).to.equal(2);
    expect(itemData.title).to.equal("Legacy Nikon Z8");
    expect(itemData.moderationStatus).to.equal("APPROVED");
    expect(itemData.isApprovedByAdmin).to.equal(true);
    expect(itemData.dailyRatePaise).to.equal(150000);
    expect(itemData.securityDepositPaise).to.equal(300000);
    expect(itemData.totalStock).to.equal(3);
    expect(itemData.activeRentalStock).to.equal(1);
    expect(itemData.availableStock).to.equal(2);

    // 3. Completed booking mapped safely & terminal plaintext OTPs stripped
    const completedData = (await db.collection("bookings").doc(legacyCompletedBookingId).get()).data()!;
    expect(completedData.schemaVersion).to.equal(2);
    expect(completedData.status).to.equal("COMPLETED");
    expect(completedData.legacyStatus).to.equal("COMPLETED_RETURNED");
    expect(completedData.pickupOtp).to.equal(undefined);
    expect(completedData.returnOtp).to.equal(undefined);
    expect(completedData.pricingSnapshot.rentalChargePaise).to.equal(300000);
    expect(completedData.pricingSnapshot.securityDepositPaise).to.equal(300000);
    expect(completedData.pricingSnapshot.deliveryFeePaise).to.equal(10000);
    expect(completedData.pricingSnapshot.grandTotalPaise).to.equal(610000);

    // 4. Active booking preserved as ACTIVE_IN_USE (NOT silently closed!) & reservation backfilled
    const activeData = (await db.collection("bookings").doc(legacyActiveBookingId).get()).data()!;
    expect(activeData.schemaVersion).to.equal(2);
    expect(activeData.status).to.equal("ACTIVE_IN_USE");
    expect(activeData.legacyStatus).to.equal("ACTIVE");

    const resData = (await db.collection("inventoryReservations").doc(legacyActiveBookingId).get()).data()!;
    expect(resData.status).to.equal("ACTIVE");
    expect(resData.itemId).to.equal(legacyItemId);
    expect(resData.quantity).to.equal(1);

    // 5. Notification recipientUid backfilled
    const notifData = (await db.collection("notifications").doc(legacyNotifId).get()).data()!;
    expect(notifData.recipientUid).to.equal(legacyBorrowerUid);
    expect(notifData.schemaVersion).to.equal(2);

    // 6. Payment, Review, and Audit Log history preserved intact
    const [paySnap, revSnap, audSnap] = await Promise.all([
      db.collection("payments").doc(legacyPaymentId).get(),
      db.collection("reviews").doc(legacyReviewId).get(),
      db.collection("adminAuditLogs").doc(legacyAuditId).get(),
    ]);
    expect(paySnap.data()?.amountPaise).to.equal(610000);
    expect(paySnap.data()?.schemaVersion).to.equal(2);
    expect(revSnap.data()?.comment).to.equal("Great legacy gear!");
    expect(revSnap.data()?.schemaVersion).to.equal(2);
    expect(audSnap.data()?.action).to.equal("LEGACY_APPROVAL");
    expect(audSnap.data()?.schemaVersion).to.equal(2);
  });

  it("3. Second migration run is 100% idempotent with zero duplicate writes", async () => {
    const secondRun = await runSchemaV2Migration({ db, dryRun: false, projectId: PROJECT_ID });
    expect(secondRun.totalPlannedWrites).to.equal(0);
    expect(secondRun.totalAppliedWrites).to.equal(0);
    expect(secondRun.collections.users.alreadyV2).to.be.at.least(2);
    expect(secondRun.collections.items.alreadyV2).to.be.at.least(1);
    expect(secondRun.collections.bookings.alreadyV2).to.be.at.least(2);
  });
});
