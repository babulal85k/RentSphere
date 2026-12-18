import * as fs from "fs";
import * as path from "path";
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
} from "@firebase/rules-unit-testing";
import type { RulesTestEnvironment } from "@firebase/rules-unit-testing";
import {
  doc,
  getDoc,
  setDoc,
  updateDoc,
  deleteDoc,
  collection,
  getDocs,
  query,
  where,
} from "firebase/firestore";
import { ref, uploadBytes, getBytes, deleteObject } from "firebase/storage";

const PROJECT_ID = "rentsphere-9a9a2";

describe("RentSphere Database & Storage Security Rebuild — 56-Test Emulator Suite", () => {
  let testEnv: RulesTestEnvironment;

  before(async () => {
    const repoRoot = fs.existsSync(path.resolve(process.cwd(), "firestore.rules"))
      ? process.cwd()
      : path.resolve(process.cwd(), "..");
    testEnv = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: {
        rules: fs.readFileSync(path.join(repoRoot, "firestore.rules"), "utf8"),
        host: "127.0.0.1",
        port: 8080,
      },
      storage: {
        rules: fs.readFileSync(path.join(repoRoot, "storage.rules"), "utf8"),
        host: "127.0.0.1",
        port: 9199,
      },
    });
  });

  after(async () => {
    if (testEnv) {
      await testEnv.cleanup();
    }
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
    await testEnv.clearStorage();

    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      const storage = ctx.storage();

      // Users
      await setDoc(doc(db, "users", "borrower_1"), {
        uid: "borrower_1",
        fullName: "Borrower One",
        email: "borrower1@test.com",
        role: "TAKER",
        activeRole: "TAKER",
        accountType: "customer",
        kycStatus: "VERIFIED",
        kycVerified: true,
        kycDocumentNumber: "1234-5678-9012",
        status: "ACTIVE",
        isBanned: false,
      });

      await setDoc(doc(db, "users", "borrower_2"), {
        uid: "borrower_2",
        fullName: "Borrower Two",
        email: "borrower2@test.com",
        role: "TAKER",
        activeRole: "TAKER",
        accountType: "customer",
        kycStatus: "VERIFIED",
        kycVerified: true,
        status: "ACTIVE",
        isBanned: false,
      });

      await setDoc(doc(db, "users", "owner_1"), {
        uid: "owner_1",
        fullName: "Owner One",
        email: "owner1@test.com",
        role: "RENTER",
        activeRole: "RENTER",
        accountType: "vendor",
        kycStatus: "VERIFIED",
        kycVerified: true,
        status: "ACTIVE",
        isBanned: false,
      });

      await setDoc(doc(db, "users", "owner_2"), {
        uid: "owner_2",
        fullName: "Owner Two",
        email: "owner2@test.com",
        role: "RENTER",
        activeRole: "RENTER",
        accountType: "vendor",
        kycStatus: "VERIFIED",
        kycVerified: true,
        status: "ACTIVE",
        isBanned: false,
      });

      await setDoc(doc(db, "users", "suspended_user"), {
        uid: "suspended_user",
        fullName: "Suspended User",
        email: "suspended@test.com",
        role: "TAKER",
        activeRole: "TAKER",
        accountType: "customer",
        kycStatus: "NOT_SUBMITTED",
        kycVerified: false,
        status: "SUSPENDED",
        isBanned: false,
      });

      await setDoc(doc(db, "users", "forged_super"), {
        uid: "forged_super",
        fullName: "Forged Attacker",
        role: "SUPER_ADMIN",
        isAdmin: true,
        isSuperAdmin: true,
        adminLevel: "SUPER_ADMIN",
        adminPermissions: ["ALL_ACCESS"],
        status: "ACTIVE",
        isBanned: false,
      });

      // Admins (RBAC directory)
      await setDoc(doc(db, "adminUsers", "super_admin_1"), {
        uid: "super_admin_1",
        role: "super_admin",
        status: "ACTIVE",
        permissions: ["ALL_ACCESS"],
      });

      await setDoc(doc(db, "adminUsers", "platform_admin_1"), {
        uid: "platform_admin_1",
        role: "platform_admin",
        status: "ACTIVE",
        permissions: [
          "USERS_VIEW", "USERS_MANAGE", "OWNERS_VIEW", "OWNERS_VERIFY",
          "LISTINGS_VIEW", "LISTINGS_MODERATE", "BOOKINGS_VIEW", "SUPPORT_VIEW",
          "SECURITY_AUDIT", "CONFIG_VIEW",
        ],
      });

      await setDoc(doc(db, "adminUsers", "support_admin"), {
        uid: "support_admin",
        role: "support_agent",
        status: "ACTIVE",
        permissions: ["SUPPORT_VIEW", "SUPPORT_MANAGE"],
      });

      await setDoc(doc(db, "adminUsers", "finance_admin"), {
        uid: "finance_admin",
        role: "finance_manager",
        status: "ACTIVE",
        permissions: ["PAYMENTS_VIEW", "REFUNDS_MANAGE", "REPORTS_VIEW"],
      });

      await setDoc(doc(db, "adminUsers", "suspended_admin"), {
        uid: "suspended_admin",
        role: "platform_admin",
        status: "SUSPENDED",
        permissions: ["ALL_ACCESS"],
      });

      // Admin governance & audit docs
      await setDoc(doc(db, "adminInvitations", "inv_1"), {
        id: "inv_1",
        email: "invitee@test.com",
        role: "support_agent",
        status: "SENT",
      });
      await setDoc(doc(db, "platformSettings", "globalConfig"), {
        platformFeePercent: 10,
        taxRatePercent: 0,
        codMaxLimitInr: 15000,
      });
      await setDoc(doc(db, "adminConfigurations", "fees"), { commissionPercent: 10 });
      await setDoc(doc(db, "adminAuditLogs", "log_1"), {
        id: "log_1",
        adminId: "super_admin_1",
        action: "UPDATE_PLATFORM_CONFIG",
        result: "SUCCESS",
        timestamp: Date.now(),
      });
      await setDoc(doc(db, "auditLogs", "alog_1"), { id: "alog_1", action: "TEST", timestamp: Date.now() });

      // Items & Stores
      await setDoc(doc(db, "items", "item_approved"), {
        id: "item_approved",
        ownerId: "owner_1",
        title: "Sony A7 IV",
        approvedByAdmin: true,
        moderationStatus: "APPROVED",
        isAvailable: true,
        inventoryStatus: "ACTIVE",
      });
      await setDoc(doc(db, "items", "item_pending"), {
        id: "item_pending",
        ownerId: "owner_1",
        title: "Pending Drone",
        approvedByAdmin: false,
        moderationStatus: "PENDING_REVIEW",
        isAvailable: true,
        inventoryStatus: "ACTIVE",
      });
      await setDoc(doc(db, "items", "item_suspended"), {
        id: "item_suspended",
        ownerId: "owner_1",
        title: "Suspended Camera",
        approvedByAdmin: false,
        moderationStatus: "SUSPENDED",
        isAvailable: false,
        inventoryStatus: "INACTIVE",
      });
      await setDoc(doc(db, "stores", "store_1"), {
        id: "store_1",
        ownerId: "owner_1",
        name: "Owner One Studio",
        status: "ACTIVE",
      });

      // Cart, Checkout, Booking, Events, Reservations, Challenges
      await setDoc(doc(db, "cartItems", "cart_b1"), {
        id: "cart_b1",
        uid: "borrower_1",
        itemId: "item_approved",
        quantity: 1,
      });
      await setDoc(doc(db, "checkouts", "chk_1"), {
        id: "chk_1",
        takerId: "borrower_1",
        totalPayablePaise: 500000,
        status: "PENDING_PAYMENT",
      });
      await setDoc(doc(db, "bookings", "bk_1"), {
        id: "bk_1",
        itemId: "item_approved",
        takerId: "borrower_1",
        ownerId: "owner_1",
        status: "PENDING_APPROVAL",
        paymentStatus: "CAPTURED",
        grandTotalInr: 5000,
      });
      await setDoc(doc(db, "bookingEvents", "ev_1"), {
        id: "ev_1",
        bookingId: "bk_1",
        takerId: "borrower_1",
        ownerId: "owner_1",
        eventType: "CREATED",
      });
      await setDoc(doc(db, "inventoryReservations", "res_1"), {
        id: "res_1",
        bookingId: "bk_1",
        takerId: "borrower_1",
        ownerId: "owner_1",
        quantity: 1,
        status: "ACTIVE",
      });
      await setDoc(doc(db, "handoverChallenges", "bk_1"), {
        bookingId: "bk_1",
        otpHash: "secret_salted_hash",
        salt: "random_salt",
      });
      await setDoc(doc(db, "returnChallenges", "ret_1"), {
        returnRequestId: "ret_1",
        otpHash: "secret_return_hash",
        salt: "random_salt",
      });
      await setDoc(doc(db, "handoverRecords", "hr_1"), {
        bookingId: "bk_1",
        customerId: "borrower_1",
        vendorId: "owner_1",
        condition: "same_condition",
      });
      await setDoc(doc(db, "returnRequests", "ret_1"), {
        bookingId: "bk_1",
        customerId: "borrower_1",
        vendorId: "owner_1",
        status: "PENDING",
      });
      await setDoc(doc(db, "returnInspections", "insp_1"), {
        bookingId: "bk_1",
        customerId: "borrower_1",
        vendorId: "owner_1",
        condition: "normal_wear",
      });

      // Financial records
      await setDoc(doc(db, "payments", "pay_1"), {
        id: "pay_1",
        bookingId: "bk_1",
        takerId: "borrower_1",
        ownerId: "owner_1",
        amountPaise: 500000,
        status: "CAPTURED",
      });
      await setDoc(doc(db, "paymentEvents", "pe_1"), { id: "pe_1", event: "payment.captured" });
      await setDoc(doc(db, "refunds", "ref_1"), {
        id: "ref_1",
        bookingId: "bk_1",
        takerId: "borrower_1",
        ownerId: "owner_1",
        amountPaise: 200000,
        status: "PENDING",
      });
      await setDoc(doc(db, "securityDeposits", "bk_1"), {
        bookingId: "bk_1",
        takerId: "borrower_1",
        ownerId: "owner_1",
        depositAmountPaise: 200000,
        status: "COLLECTED",
      });
      await setDoc(doc(db, "ledgerEntries", "led_1"), {
        id: "led_1",
        actorUid: "borrower_1",
        amountPaise: 500000,
        account: "PLATFORM_FEE_REVENUE",
      });
      await setDoc(doc(db, "ownerSettlements", "stl_1"), {
        id: "stl_1",
        ownerId: "owner_1",
        amountPaise: 300000,
        status: "PENDING",
      });
      await setDoc(doc(db, "codCollections", "cod_1"), {
        bookingId: "bk_1",
        takerId: "borrower_1",
        ownerId: "owner_1",
        expectedAmountPaise: 500000,
      });
      await setDoc(doc(db, "transactions", "tx_1"), {
        bookingId: "bk_1",
        takerId: "borrower_1",
        ownerId: "owner_1",
        amountPaise: 500000,
      });

      // Notifications, Reviews, Support, Disputes
      await setDoc(doc(db, "notifications", "notif_1"), {
        id: "notif_1",
        recipientUid: "borrower_1",
        recipientEmail: "borrower1@test.com",
        subject: "Booking Confirmed",
        body: "Your booking is confirmed.",
        isRead: false,
      });
      await setDoc(doc(db, "reviews", "rev_approved"), {
        id: "rev_approved",
        itemId: "item_approved",
        authorId: "borrower_1",
        rating: 5,
        comment: "Great lens!",
        status: "APPROVED",
      });
      await setDoc(doc(db, "reviews", "rev_hidden"), {
        id: "rev_hidden",
        itemId: "item_approved",
        authorId: "borrower_1",
        rating: 1,
        comment: "Moderated spam",
        status: "HIDDEN",
      });
      await setDoc(doc(db, "support_tickets", "tkt_1"), {
        id: "tkt_1",
        authorId: "borrower_1",
        subject: "Pickup question",
        message: "Where is the pickup point?",
        status: "OPEN",
        assignedAdminUid: "support_admin",
      });
      await setDoc(doc(db, "supportTicketInternalNotes", "note_1"), {
        id: "note_1",
        ticketId: "tkt_1",
        authorAdminUid: "support_admin",
        note: "Private internal escalation note",
      });
      await setDoc(doc(db, "disputes", "dsp_1"), {
        id: "dsp_1",
        bookingId: "bk_1",
        customerId: "borrower_1",
        vendorId: "owner_1",
        status: "OPEN",
      });
      await setDoc(doc(db, "disputeEvidence", "de_1"), {
        id: "de_1",
        disputeId: "dsp_1",
        customerId: "borrower_1",
        vendorId: "owner_1",
        submittedBy: "borrower_1",
      });

      // Seed Storage files for read/overwrite tests
      const jpgBytes = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3]);
      await uploadBytes(ref(storage, "kyc_documents/borrower_1/pan.jpg"), jpgBytes, { contentType: "image/jpeg" });
      await uploadBytes(ref(storage, "handover/owner_1/pre_check.jpg"), jpgBytes, { contentType: "image/jpeg" });
      await uploadBytes(ref(storage, "return_proofs/borrower_1/post_check.jpg"), jpgBytes, { contentType: "image/jpeg" });
      await uploadBytes(ref(storage, "dispute_evidence/borrower_1/crack.jpg"), jpgBytes, { contentType: "image/jpeg" });
      await uploadBytes(ref(storage, "damage_claims/owner_1/scratch.jpg"), jpgBytes, { contentType: "image/jpeg" });
      await uploadBytes(ref(storage, "support_attachments/borrower_1/receipt.pdf"), new Uint8Array([37, 80, 68, 70]), { contentType: "application/pdf" });
      await uploadBytes(ref(storage, "items/owner_1/camera.jpg"), jpgBytes, { contentType: "image/jpeg" });
      await uploadBytes(ref(storage, "stores/owner_1/banner.jpg"), jpgBytes, { contentType: "image/jpeg" });
    });
  });

  // =========================================================================
  // GROUP A: USERS, PROFILES & PRIVILEGE ESCALATION (Tests 1–10)
  // =========================================================================

  it("01. blocks anonymous reads of user profiles", async () => {
    const anonDb = testEnv.unauthenticatedContext().firestore();
    await assertFails(getDoc(doc(anonDb, "users", "borrower_1")));
  });

  it("02. blocks borrower from reading another user's private profile or KYC data", async () => {
    const b2 = testEnv.authenticatedContext("borrower_2", { email: "borrower2@test.com" }).firestore();
    await assertFails(getDoc(doc(b2, "users", "borrower_1")));
  });

  it("03. allows user to read own profile and create a valid non-admin TAKER profile", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1", { email: "borrower1@test.com" }).firestore();
    await assertSucceeds(getDoc(doc(b1, "users", "borrower_1")));

    const newUser = testEnv.authenticatedContext("new_user_1", { email: "new1@test.com" }).firestore();
    await assertSucceeds(
      setDoc(doc(newUser, "users", "new_user_1"), {
        uid: "new_user_1",
        fullName: "New Member",
        email: "new1@test.com",
        role: "TAKER",
        activeRole: "TAKER",
        accountType: "customer",
        kycVerified: false,
        kycStatus: "NOT_SUBMITTED",
        isBanned: false,
        status: "ACTIVE",
      })
    );
  });

  it("04. [Mandatory #5] blocks user from promoting themselves to ADMIN or SUPER_ADMIN on create", async () => {
    const attacker = testEnv.authenticatedContext("attacker_1").firestore();
    await assertFails(
      setDoc(doc(attacker, "users", "attacker_1"), {
        uid: "attacker_1",
        role: "ADMIN",
        activeRole: "ADMIN",
        status: "ACTIVE",
      })
    );
    await assertFails(
      setDoc(doc(attacker, "users", "attacker_1"), {
        uid: "attacker_1",
        role: "TAKER",
        isAdmin: true,
        status: "ACTIVE",
      })
    );
    await assertFails(
      setDoc(doc(attacker, "users", "attacker_1"), {
        uid: "attacker_1",
        role: "TAKER",
        adminLevel: "SUPER_ADMIN",
        status: "ACTIVE",
      })
    );
  });

  it("05. blocks self-KYC approval on create and update", async () => {
    const attacker = testEnv.authenticatedContext("attacker_kyc").firestore();
    await assertFails(
      setDoc(doc(attacker, "users", "attacker_kyc"), {
        uid: "attacker_kyc",
        role: "RENTER",
        kycVerified: true,
        kycStatus: "VERIFIED",
        status: "ACTIVE",
      })
    );
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    await assertFails(updateDoc(doc(b1, "users", "borrower_1"), { kycStatus: "APPROVED", kycVerified: true }));
  });

  it("06. allows active user to update safe profile fields", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    await assertSucceeds(
      updateDoc(doc(b1, "users", "borrower_1"), {
        fullName: "Borrower One Updated",
        city: "Bengaluru",
        pinCode: "560034",
        bio: "Photography enthusiast",
        updatedAt: Date.now(),
      })
    );
  });

  it("07. [Mandatory #5] blocks user from tampering with role, status, isBanned, or adminPermissions on update", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    await assertFails(updateDoc(doc(b1, "users", "borrower_1"), { role: "SUPER_ADMIN" }));
    await assertFails(updateDoc(doc(b1, "users", "borrower_1"), { adminPermissions: ["ALL_ACCESS"] }));
    await assertFails(updateDoc(doc(b1, "users", "borrower_1"), { isBanned: false, status: "ACTIVE", walletBalancePaise: 999999 }));
  });

  it("08. blocks DoS oversized string payloads on user profile update", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    await assertFails(updateDoc(doc(b1, "users", "borrower_1"), { bio: "x".repeat(600) }));
    await assertFails(updateDoc(doc(b1, "users", "borrower_1"), { fullName: "A".repeat(200) }));
  });

  it("09. [Mandatory #20] blocks suspended user from updating profile, creating cart items, or creating tickets", async () => {
    const susp = testEnv.authenticatedContext("suspended_user").firestore();
    await assertFails(updateDoc(doc(susp, "users", "suspended_user"), { fullName: "Unblock Me" }));
    await assertFails(setDoc(doc(susp, "cartItems", "cart_susp"), { uid: "suspended_user", itemId: "item_approved", quantity: 1 }));
    await assertFails(
      setDoc(doc(susp, "support_tickets", "tkt_susp"), {
        authorId: "suspended_user",
        status: "OPEN",
        subject: "Help",
        message: "Suspended user ticket",
      })
    );
  });

  it("10. blocks direct client deletion of user profile documents", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    await assertFails(deleteDoc(doc(b1, "users", "borrower_1")));
  });

  // =========================================================================
  // GROUP B: RBAC, ADMIN DIRECTORY, PLATFORM CONFIG & AUDIT LOGS (Tests 11–20)
  // =========================================================================

  it("11. [Mandatory #6 & #7] blocks ordinary Admin from becoming Super Admin or editing own adminUsers permissions", async () => {
    const adm = testEnv.authenticatedContext("platform_admin_1", { admin: true }).firestore();
    await assertFails(updateDoc(doc(adm, "adminUsers", "platform_admin_1"), { role: "super_admin", permissions: ["ALL_ACCESS"] }));
    await assertFails(setDoc(doc(adm, "adminUsers", "platform_admin_1"), { role: "super_admin", status: "ACTIVE" }));
  });

  it("12. restricts reading other admins in adminUsers to ADMINS_VIEW / Super Admin", async () => {
    const supportAdm = testEnv.authenticatedContext("support_admin", { admin: true }).firestore();
    await assertSucceeds(getDoc(doc(supportAdm, "adminUsers", "support_admin"))); // self read ok
    await assertFails(getDoc(doc(supportAdm, "adminUsers", "platform_admin_1"))); // other admin denied
  });

  it("13. allows active Super Admin to read adminUsers, adminInvitations, platformSettings, and adminAuditLogs", async () => {
    const sa = testEnv.authenticatedContext("super_admin_1", { admin: true, superAdmin: true }).firestore();
    await assertSucceeds(getDoc(doc(sa, "adminUsers", "platform_admin_1")));
    await assertSucceeds(getDoc(doc(sa, "adminInvitations", "inv_1")));
    await assertSucceeds(getDoc(doc(sa, "platformSettings", "globalConfig")));
    await assertSucceeds(getDoc(doc(sa, "adminAuditLogs", "log_1")));
  });

  it("14. [Mandatory #19] blocks unauthorized users and admins from modifying platformSettings or adminConfigurations", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    const adm = testEnv.authenticatedContext("platform_admin_1", { admin: true }).firestore();
    const sa = testEnv.authenticatedContext("super_admin_1", { admin: true, superAdmin: true }).firestore();
    await assertFails(updateDoc(doc(b1, "platformSettings", "globalConfig"), { platformFeePercent: 0 }));
    await assertFails(updateDoc(doc(adm, "platformSettings", "globalConfig"), { platformFeePercent: 0 }));
    await assertFails(updateDoc(doc(sa, "platformSettings", "globalConfig"), { platformFeePercent: 0 })); // backend-only write
    await assertFails(setDoc(doc(adm, "adminConfigurations", "fees"), { commissionPercent: 0 }));
  });

  it("15. [Mandatory #15] blocks ALL clients (including Super Admin) from altering or creating immutable audit logs", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    const sa = testEnv.authenticatedContext("super_admin_1", { admin: true, superAdmin: true }).firestore();
    await assertFails(setDoc(doc(b1, "adminAuditLogs", "forged"), { action: "FAKE" }));
    await assertFails(updateDoc(doc(sa, "adminAuditLogs", "log_1"), { result: "TAMPERED" }));
    await assertFails(deleteDoc(doc(sa, "adminAuditLogs", "log_1")));
    await assertFails(deleteDoc(doc(sa, "auditLogs", "alog_1")));
  });

  it("16. blocks normal admin WITHOUT SECURITY_AUDIT from reading adminAuditLogs", async () => {
    const supportAdm = testEnv.authenticatedContext("support_admin", { admin: true }).firestore();
    await assertFails(getDoc(doc(supportAdm, "adminAuditLogs", "log_1")));
  });

  it("17. allows normal admin WITH SECURITY_AUDIT to read adminAuditLogs", async () => {
    const platAdm = testEnv.authenticatedContext("platform_admin_1", { admin: true }).firestore();
    await assertSucceeds(getDoc(doc(platAdm, "adminAuditLogs", "log_1")));
  });

  it("18. blocks suspended admin holding stale custom claims from accessing privileged collections", async () => {
    const suspAdm = testEnv.authenticatedContext("suspended_admin", { admin: true, superAdmin: false }).firestore();
    await assertFails(getDoc(doc(suspAdm, "users", "borrower_1")));
    await assertFails(getDoc(doc(suspAdm, "bookings", "bk_1")));
    await assertFails(getDoc(doc(suspAdm, "adminAuditLogs", "log_1")));
    await assertFails(getDoc(doc(suspAdm, "payments", "pay_1")));
  });

  it("19. blocks user with forged SUPER_ADMIN Firestore profile fields from accessing admin collections", async () => {
    const forged = testEnv.authenticatedContext("forged_super").firestore();
    await assertFails(getDoc(doc(forged, "adminAuditLogs", "log_1")));
    await assertFails(getDoc(doc(forged, "platformSettings", "globalConfig")));
    await assertFails(getDoc(doc(forged, "users", "borrower_1")));
  });

  it("20. blocks ordinary admin from reading adminInvitations (Super Admin only)", async () => {
    const platAdm = testEnv.authenticatedContext("platform_admin_1", { admin: true }).firestore();
    await assertFails(getDoc(doc(platAdm, "adminInvitations", "inv_1")));
  });

  // =========================================================================
  // GROUP C: RENTAL ITEMS, STORES & QUERY EVALUATION (Tests 21–27)
  // =========================================================================

  it("21. allows unauthenticated public GET on approved item and LIST query where approvedByAdmin == true", async () => {
    const anonDb = testEnv.unauthenticatedContext().firestore();
    await assertSucceeds(getDoc(doc(anonDb, "items", "item_approved")));
    await assertSucceeds(getDocs(query(collection(anonDb, "items"), where("approvedByAdmin", "==", true))));
  });

  it("22. blocks public GET on pending/suspended items and blocks unfiltered public items scans", async () => {
    const anonDb = testEnv.unauthenticatedContext().firestore();
    await assertFails(getDoc(doc(anonDb, "items", "item_pending")));
    await assertFails(getDoc(doc(anonDb, "items", "item_suspended")));
    await assertFails(getDocs(collection(anonDb, "items")));
  });

  it("23. allows owner to GET and LIST their own unapproved items", async () => {
    const owner1 = testEnv.authenticatedContext("owner_1").firestore();
    await assertSucceeds(getDoc(doc(owner1, "items", "item_pending")));
    await assertSucceeds(getDocs(query(collection(owner1, "items"), where("ownerId", "==", "owner_1"))));
  });

  it("24. [Mandatory #4] prevents owner from approving, creating, or mutating stock/moderation on own listing directly", async () => {
    const owner1 = testEnv.authenticatedContext("owner_1").firestore();
    await assertFails(updateDoc(doc(owner1, "items", "item_pending"), { approvedByAdmin: true, moderationStatus: "APPROVED" }));
    await assertFails(updateDoc(doc(owner1, "items", "item_approved"), { reservedStock: 0, availableStock: 99 }));
    await assertFails(setDoc(doc(owner1, "items", "item_direct"), { ownerId: "owner_1", approvedByAdmin: true }));
  });

  it("25. [Mandatory #16] blocks user from deleting another user's listing directly", async () => {
    const owner2 = testEnv.authenticatedContext("owner_2").firestore();
    await assertFails(deleteDoc(doc(owner2, "items", "item_approved")));
  });

  it("26. allows public reads of active stores and denies direct client writes", async () => {
    const anonDb = testEnv.unauthenticatedContext().firestore();
    const owner1 = testEnv.authenticatedContext("owner_1").firestore();
    await assertSucceeds(getDoc(doc(anonDb, "stores", "store_1")));
    await assertFails(updateDoc(doc(owner1, "stores", "store_1"), { name: "Tampered" }));
  });

  it("27. enforces LISTINGS_VIEW RBAC on reading unapproved listings", async () => {
    const platAdm = testEnv.authenticatedContext("platform_admin_1", { admin: true }).firestore();
    const finAdm = testEnv.authenticatedContext("finance_admin", { admin: true }).firestore();
    await assertSucceeds(getDoc(doc(platAdm, "items", "item_pending")));
    await assertFails(getDoc(doc(finAdm, "items", "item_pending")));
  });

  // =========================================================================
  // GROUP D: CART, BOOKINGS, RESERVATIONS & OTP CHALLENGES (Tests 28–36)
  // =========================================================================

  it("28. allows active borrower to manage own cartItems and blocks cross-user cart access", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    const b2 = testEnv.authenticatedContext("borrower_2").firestore();
    await assertSucceeds(setDoc(doc(b1, "cartItems", "cart_new"), { uid: "borrower_1", itemId: "item_approved", quantity: 2 }));
    await assertSucceeds(updateDoc(doc(b1, "cartItems", "cart_b1"), { quantity: 3 }));
    await assertSucceeds(deleteDoc(doc(b1, "cartItems", "cart_b1")));
    await assertFails(getDoc(doc(b2, "cartItems", "cart_new")));
    await assertFails(deleteDoc(doc(b2, "cartItems", "cart_new")));
  });

  it("29. enforces strict cartItems validator bounds (quantity 1..50, no extraneous keys, max string length)", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    await assertFails(setDoc(doc(b1, "cartItems", "bad_qty0"), { uid: "borrower_1", itemId: "item_approved", quantity: 0 }));
    await assertFails(setDoc(doc(b1, "cartItems", "bad_qty99"), { uid: "borrower_1", itemId: "item_approved", quantity: 99 }));
    await assertFails(setDoc(doc(b1, "cartItems", "bad_extra"), { uid: "borrower_1", itemId: "item_approved", quantity: 1, hackedField: true }));
    await assertFails(setDoc(doc(b1, "cartItems", "bad_dos"), { uid: "borrower_1", itemId: "item_approved", quantity: 1, instructions: "a".repeat(600) }));
  });

  it("30. [Mandatory #1] allows borrower to read own booking and blocks another borrower from reading it", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    const b2 = testEnv.authenticatedContext("borrower_2").firestore();
    await assertSucceeds(getDoc(doc(b1, "bookings", "bk_1")));
    await assertFails(getDoc(doc(b2, "bookings", "bk_1")));
  });

  it("31. [Mandatory #2] allows owner to read own booking and blocks unrelated owner from reading it", async () => {
    const o1 = testEnv.authenticatedContext("owner_1").firestore();
    const o2 = testEnv.authenticatedContext("owner_2").firestore();
    await assertSucceeds(getDoc(doc(o1, "bookings", "bk_1")));
    await assertFails(getDoc(doc(o2, "bookings", "bk_1")));
  });

  it("32. [Mandatory #3] blocks borrower and owner from modifying booking status or totals directly", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    const o1 = testEnv.authenticatedContext("owner_1").firestore();
    await assertFails(updateDoc(doc(b1, "bookings", "bk_1"), { status: "ACTIVE_IN_USE" }));
    await assertFails(updateDoc(doc(o1, "bookings", "bk_1"), { status: "COMPLETED", grandTotalInr: 1 }));
    await assertFails(deleteDoc(doc(b1, "bookings", "bk_1")));
  });

  it("33. [Mandatory #13] blocks ALL client reads and writes to handoverChallenges (OTP hashes)", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    const o1 = testEnv.authenticatedContext("owner_1").firestore();
    const sa = testEnv.authenticatedContext("super_admin_1", { admin: true, superAdmin: true }).firestore();
    await assertFails(getDoc(doc(b1, "handoverChallenges", "bk_1")));
    await assertFails(getDoc(doc(o1, "handoverChallenges", "bk_1")));
    await assertFails(getDoc(doc(sa, "handoverChallenges", "bk_1")));
    await assertFails(updateDoc(doc(b1, "handoverChallenges", "bk_1"), { attemptCount: 0 }));
  });

  it("34. [Mandatory #14] blocks ALL client reads and writes to returnChallenges (OTP hashes)", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    const sa = testEnv.authenticatedContext("super_admin_1", { admin: true, superAdmin: true }).firestore();
    await assertFails(getDoc(doc(b1, "returnChallenges", "ret_1")));
    await assertFails(getDoc(doc(sa, "returnChallenges", "ret_1")));
    await assertFails(setDoc(doc(b1, "returnChallenges", "ret_1"), { otpHash: "fake" }));
  });

  it("35. allows participants to read bookingEvents, reservations, checkouts, handover/return records while blocking writes", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    await assertSucceeds(getDoc(doc(b1, "bookingEvents", "ev_1")));
    await assertSucceeds(getDoc(doc(b1, "inventoryReservations", "res_1")));
    await assertSucceeds(getDoc(doc(b1, "checkouts", "chk_1")));
    await assertSucceeds(getDoc(doc(b1, "handoverRecords", "hr_1")));
    await assertSucceeds(getDoc(doc(b1, "returnRequests", "ret_1")));
    await assertSucceeds(getDoc(doc(b1, "returnInspections", "insp_1")));
    await assertFails(updateDoc(doc(b1, "returnRequests", "ret_1"), { status: "RECEIVED" }));
  });

  it("36. blocks unrelated users from reading bookingEvents, handoverRecords, returnRequests, or returnInspections", async () => {
    const b2 = testEnv.authenticatedContext("borrower_2").firestore();
    await assertFails(getDoc(doc(b2, "bookingEvents", "ev_1")));
    await assertFails(getDoc(doc(b2, "handoverRecords", "hr_1")));
    await assertFails(getDoc(doc(b2, "returnRequests", "ret_1")));
    await assertFails(getDoc(doc(b2, "returnInspections", "insp_1")));
  });

  // =========================================================================
  // GROUP E: FINANCIAL DATA ISOLATION (Tests 37–42)
  // =========================================================================

  it("37. allows participants to read own financial records and blocks unrelated users", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    const b2 = testEnv.authenticatedContext("borrower_2").firestore();
    await assertSucceeds(getDoc(doc(b1, "payments", "pay_1")));
    await assertSucceeds(getDoc(doc(b1, "refunds", "ref_1")));
    await assertSucceeds(getDoc(doc(b1, "securityDeposits", "bk_1")));
    await assertSucceeds(getDoc(doc(b1, "codCollections", "cod_1")));
    await assertSucceeds(getDoc(doc(b1, "transactions", "tx_1")));
    await assertFails(getDoc(doc(b2, "payments", "pay_1")));
    await assertFails(getDoc(doc(b2, "securityDeposits", "bk_1")));
  });

  it("38. [Mandatory #10] blocks users from modifying payment status or amounts directly", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    const o1 = testEnv.authenticatedContext("owner_1").firestore();
    await assertFails(updateDoc(doc(b1, "payments", "pay_1"), { status: "CAPTURED", amountPaise: 0 }));
    await assertFails(setDoc(doc(o1, "payments", "fake_pay"), { status: "CAPTURED" }));
  });

  it("39. [Mandatory #11] blocks users from modifying deposit settlement or refund records directly", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    const o1 = testEnv.authenticatedContext("owner_1").firestore();
    await assertFails(updateDoc(doc(b1, "securityDeposits", "bk_1"), { status: "REFUNDED" }));
    await assertFails(updateDoc(doc(o1, "refunds", "ref_1"), { status: "PROCESSED" }));
  });

  it("40. blocks cross-owner settlement reads and ALL direct writes to ledgerEntries & ownerSettlements", async () => {
    const o1 = testEnv.authenticatedContext("owner_1").firestore();
    const o2 = testEnv.authenticatedContext("owner_2").firestore();
    await assertSucceeds(getDoc(doc(o1, "ownerSettlements", "stl_1")));
    await assertFails(getDoc(doc(o2, "ownerSettlements", "stl_1")));
    await assertFails(updateDoc(doc(o1, "ownerSettlements", "stl_1"), { status: "PROCESSED" }));
    await assertFails(setDoc(doc(o1, "ledgerEntries", "fake_led"), { amountPaise: 999999 }));
  });

  it("41. blocks non-finance admin (support_admin) from reading financial collections", async () => {
    const sup = testEnv.authenticatedContext("support_admin", { admin: true }).firestore();
    await assertFails(getDoc(doc(sup, "payments", "pay_1")));
    await assertFails(getDoc(doc(sup, "paymentEvents", "pe_1")));
    await assertFails(getDoc(doc(sup, "refunds", "ref_1")));
    await assertFails(getDoc(doc(sup, "ledgerEntries", "led_1")));
    await assertFails(getDoc(doc(sup, "ownerSettlements", "stl_1")));
  });

  it("42. allows finance_admin to read financial collections while still denying direct client writes", async () => {
    const fin = testEnv.authenticatedContext("finance_admin", { admin: true }).firestore();
    await assertSucceeds(getDoc(doc(fin, "payments", "pay_1")));
    await assertSucceeds(getDoc(doc(fin, "paymentEvents", "pe_1")));
    await assertSucceeds(getDoc(doc(fin, "refunds", "ref_1")));
    await assertSucceeds(getDoc(doc(fin, "ledgerEntries", "led_1")));
    await assertSucceeds(getDoc(doc(fin, "ownerSettlements", "stl_1")));
    await assertFails(updateDoc(doc(fin, "payments", "pay_1"), { status: "REFUNDED" }));
  });

  // =========================================================================
  // GROUP F: NOTIFICATIONS, REVIEWS, SUPPORT TICKETS & DISPUTES (Tests 43–50)
  // =========================================================================

  it("43. allows notification recipient to read and toggle ONLY isRead while blocking content edits", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1", { email: "borrower1@test.com" }).firestore();
    await assertSucceeds(getDoc(doc(b1, "notifications", "notif_1")));
    await assertSucceeds(updateDoc(doc(b1, "notifications", "notif_1"), { isRead: true }));
    await assertFails(updateDoc(doc(b1, "notifications", "notif_1"), { subject: "Tampered", isRead: true }));
  });

  it("44. [Mandatory #8] blocks user from reading another user's private notification", async () => {
    const b2 = testEnv.authenticatedContext("borrower_2", { email: "borrower2@test.com" }).firestore();
    await assertFails(getDoc(doc(b2, "notifications", "notif_1")));
  });

  it("45. [Mandatory #9] blocks user from forging notification recipients or creating/deleting notifications directly", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1", { email: "borrower1@test.com" }).firestore();
    await assertFails(
      setDoc(doc(b1, "notifications", "forged_n"), {
        recipientUid: "owner_1",
        recipientEmail: "owner1@test.com",
        subject: "Fake Admin Alert",
        body: "Send refund immediately",
      })
    );
    await assertFails(deleteDoc(doc(b1, "notifications", "notif_1")));
  });

  it("46. allows public read of APPROVED reviews and hides moderated/HIDDEN reviews from public", async () => {
    const anonDb = testEnv.unauthenticatedContext().firestore();
    const platAdm = testEnv.authenticatedContext("platform_admin_1", { admin: true }).firestore();
    await assertSucceeds(getDoc(doc(anonDb, "reviews", "rev_approved")));
    await assertFails(getDoc(doc(anonDb, "reviews", "rev_hidden")));
    await assertSucceeds(getDoc(doc(platAdm, "reviews", "rev_hidden")));
  });

  it("47. [Mandatory #17] blocks direct client review creation for an unrelated rental", async () => {
    const b2 = testEnv.authenticatedContext("borrower_2").firestore();
    await assertFails(
      setDoc(doc(b2, "reviews", "rev_fake"), {
        itemId: "item_approved",
        authorId: "borrower_2",
        rating: 1,
        comment: "Fake competitor review",
        status: "APPROVED",
      })
    );
  });

  it("48. allows active user to create valid OPEN support ticket and blocks admin field injection or status updates", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    await assertSucceeds(
      setDoc(doc(b1, "support_tickets", "tkt_valid"), {
        authorId: "borrower_1",
        status: "OPEN",
        subject: "Need invoice copy",
        message: "Please share my tax receipt.",
      })
    );
    await assertFails(
      setDoc(doc(b1, "support_tickets", "tkt_inject"), {
        authorId: "borrower_1",
        status: "RESOLVED",
        assignedAdminUid: "support_admin",
        subject: "Injected",
        message: "Bad",
      })
    );
    await assertFails(updateDoc(doc(b1, "support_tickets", "tkt_1"), { status: "RESOLVED" }));
  });

  it("49. protects supportTicketInternalNotes strictly for support-permitted admins", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    const sup = testEnv.authenticatedContext("support_admin", { admin: true }).firestore();
    const fin = testEnv.authenticatedContext("finance_admin", { admin: true }).firestore();
    await assertFails(getDoc(doc(b1, "supportTicketInternalNotes", "note_1")));
    await assertFails(getDoc(doc(fin, "supportTicketInternalNotes", "note_1")));
    await assertSucceeds(getDoc(doc(sup, "supportTicketInternalNotes", "note_1")));
    await assertFails(setDoc(doc(sup, "supportTicketInternalNotes", "note_2"), { note: "Direct client write blocked" }));
  });

  it("50. [Mandatory #18] blocks unauthorized users from resolving disputes or mutating disputeEvidence directly", async () => {
    const b1 = testEnv.authenticatedContext("borrower_1").firestore();
    const b2 = testEnv.authenticatedContext("borrower_2").firestore();
    const sup = testEnv.authenticatedContext("support_admin", { admin: true }).firestore();
    await assertSucceeds(getDoc(doc(b1, "disputes", "dsp_1")));
    await assertSucceeds(getDoc(doc(b1, "disputeEvidence", "de_1")));
    await assertSucceeds(getDoc(doc(sup, "disputes", "dsp_1")));
    await assertFails(getDoc(doc(b2, "disputes", "dsp_1")));
    await assertFails(updateDoc(doc(b1, "disputes", "dsp_1"), { status: "RESOLVED" }));
    await assertFails(updateDoc(doc(b2, "disputes", "dsp_1"), { status: "RESOLVED" }));
  });

  // =========================================================================
  // GROUP G: FIREBASE STORAGE SECURITY RULES (Tests 51–56)
  // =========================================================================

  it("51. allows active owner to upload valid images to /items and /stores while blocking cross-owner writes", async () => {
    const o1Storage = testEnv.authenticatedContext("owner_1").storage();
    const o2Storage = testEnv.authenticatedContext("owner_2").storage();
    const anonStorage = testEnv.unauthenticatedContext().storage();
    const jpg = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 9, 8, 7]);

    await assertSucceeds(uploadBytes(ref(o1Storage, "items/owner_1/lens.jpg"), jpg, { contentType: "image/jpeg" }));
    await assertSucceeds(uploadBytes(ref(o1Storage, "stores/owner_1/logo.jpg"), jpg, { contentType: "image/jpeg" }));
    await assertSucceeds(getBytes(ref(anonStorage, "items/owner_1/camera.jpg")));
    await assertSucceeds(getBytes(ref(anonStorage, "stores/owner_1/banner.jpg")));
    await assertFails(uploadBytes(ref(o2Storage, "items/owner_1/hijack.jpg"), jpg, { contentType: "image/jpeg" }));
  });

  it("52. [Mandatory #20] blocks suspended or banned user from uploading to Storage paths", async () => {
    const suspStorage = testEnv.authenticatedContext("suspended_user", { suspended: true }).storage();
    const bannedStorage = testEnv.authenticatedContext("banned_user", { banned: true }).storage();
    const jpg = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3]);
    await assertFails(uploadBytes(ref(suspStorage, "items/suspended_user/a.jpg"), jpg, { contentType: "image/jpeg" }));
    await assertFails(uploadBytes(ref(suspStorage, "avatars/suspended_user/a.jpg"), jpg, { contentType: "image/jpeg" }));
    await assertFails(uploadBytes(ref(suspStorage, "kyc_documents/suspended_user/a.jpg"), jpg, { contentType: "image/jpeg" }));
    await assertFails(uploadBytes(ref(suspStorage, "handover/suspended_user/a.jpg"), jpg, { contentType: "image/jpeg" }));
    await assertFails(uploadBytes(ref(bannedStorage, "kyc_documents/banned_user/a.jpg"), jpg, { contentType: "image/jpeg" }));
  });

  it("53. [Mandatory #12] keeps private KYC documents strictly readable ONLY by owner or active KYC-authorized admin (blocks suspended_admin & support_admin)", async () => {
    const anonStorage = testEnv.unauthenticatedContext().storage();
    const b1Storage = testEnv.authenticatedContext("borrower_1").storage();
    const b2Storage = testEnv.authenticatedContext("borrower_2").storage();
    const supAdmStorage = testEnv.authenticatedContext("support_admin", { admin: true, supportAdmin: true, kycReviewer: false }).storage();
    const suspAdmStorage = testEnv.authenticatedContext("suspended_admin", { admin: true, kycReviewer: true, suspended: true }).storage();
    const platAdmStorage = testEnv.authenticatedContext("platform_admin_1", { admin: true, kycReviewer: true }).storage();
    const superAdmStorage = testEnv.authenticatedContext("super_admin_1", { admin: true, superAdmin: true }).storage();

    await assertSucceeds(getBytes(ref(b1Storage, "kyc_documents/borrower_1/pan.jpg")));
    await assertSucceeds(getBytes(ref(platAdmStorage, "kyc_documents/borrower_1/pan.jpg")));
    await assertSucceeds(getBytes(ref(superAdmStorage, "kyc_documents/borrower_1/pan.jpg")));
    await assertFails(getBytes(ref(anonStorage, "kyc_documents/borrower_1/pan.jpg")));
    await assertFails(getBytes(ref(b2Storage, "kyc_documents/borrower_1/pan.jpg")));
    await assertFails(getBytes(ref(supAdmStorage, "kyc_documents/borrower_1/pan.jpg")));
    await assertFails(getBytes(ref(suspAdmStorage, "kyc_documents/borrower_1/pan.jpg")));
  });

  it("54. enforces authenticated UID ownership, MIME type, file size (<= 5MB), and create-only immutability on KYC uploads (Aadhaar/PAN/Passport/DL)", async () => {
    const anonStorage = testEnv.unauthenticatedContext().storage();
    const b1Storage = testEnv.authenticatedContext("borrower_1").storage();
    const b2Storage = testEnv.authenticatedContext("borrower_2").storage();
    const validJpg = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3, 4]);
    const validPdf = new Uint8Array([37, 80, 68, 70, 45]);
    const oversized = new Uint8Array(5 * 1024 * 1024 + 128);

    // Owner uploading Aadhaar, PAN, Passport, Driving Licence to own UID folder succeeds
    await assertSucceeds(uploadBytes(ref(b1Storage, "kyc_documents/borrower_1/aadhaar_001.pdf"), validPdf, { contentType: "application/pdf" }));
    await assertSucceeds(uploadBytes(ref(b1Storage, "kyc_documents/borrower_1/passport_001.jpg"), validJpg, { contentType: "image/jpeg" }));
    await assertSucceeds(uploadBytes(ref(b1Storage, "kyc_documents/borrower_1/driving_licence_001.png"), validJpg, { contentType: "image/png" }));

    // Unauthenticated upload rejected
    await assertFails(uploadBytes(ref(anonStorage, "kyc_documents/borrower_1/unauth.jpg"), validJpg, { contentType: "image/jpeg" }));
    // Cross-user upload rejected (User B writing to User A's private folder)
    await assertFails(uploadBytes(ref(b2Storage, "kyc_documents/borrower_1/spoof.jpg"), validJpg, { contentType: "image/jpeg" }));
    // Invalid MIME types rejected
    await assertFails(uploadBytes(ref(b1Storage, "kyc_documents/borrower_1/malware.exe"), validPdf, { contentType: "application/octet-stream" }));
    await assertFails(uploadBytes(ref(b1Storage, "kyc_documents/borrower_1/xss.svg"), validPdf, { contentType: "image/svg+xml" }));
    // Oversized (> 5 MB) rejected
    await assertFails(uploadBytes(ref(b1Storage, "kyc_documents/borrower_1/huge.pdf"), oversized, { contentType: "application/pdf" }));
    // Overwrite & delete of existing KYC file blocked (even by owner or other user)
    await assertFails(uploadBytes(ref(b1Storage, "kyc_documents/borrower_1/pan.jpg"), validPdf, { contentType: "application/pdf" }));
    await assertFails(uploadBytes(ref(b2Storage, "kyc_documents/borrower_1/pan.jpg"), validPdf, { contentType: "application/pdf" }));
    await assertFails(deleteObject(ref(b1Storage, "kyc_documents/borrower_1/pan.jpg")));
  });

  it("55. isolates handover, return, dispute, damage claim, and support attachments from unrelated users and blocks tampering", async () => {
    const b1Storage = testEnv.authenticatedContext("borrower_1").storage();
    const b2Storage = testEnv.authenticatedContext("borrower_2").storage();
    const o1Storage = testEnv.authenticatedContext("owner_1").storage();
    const supAdmStorage = testEnv.authenticatedContext("support_admin", { admin: true, supportAdmin: true }).storage();
    const platAdmStorage = testEnv.authenticatedContext("platform_admin_1", { admin: true, bookingAdmin: true, kycReviewer: true }).storage();
    const jpg = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 4, 5, 6]);

    // Uploader & authorized admin can read; unrelated authenticated user (borrower_2) is BLOCKED
    await assertSucceeds(getBytes(ref(o1Storage, "handover/owner_1/pre_check.jpg")));
    await assertSucceeds(getBytes(ref(platAdmStorage, "handover/owner_1/pre_check.jpg")));
    await assertFails(getBytes(ref(b2Storage, "handover/owner_1/pre_check.jpg")));

    await assertSucceeds(getBytes(ref(b1Storage, "return_proofs/borrower_1/post_check.jpg")));
    await assertFails(getBytes(ref(b2Storage, "return_proofs/borrower_1/post_check.jpg")));

    await assertSucceeds(getBytes(ref(b1Storage, "dispute_evidence/borrower_1/crack.jpg")));
    await assertSucceeds(getBytes(ref(supAdmStorage, "dispute_evidence/borrower_1/crack.jpg")));
    await assertFails(getBytes(ref(b2Storage, "dispute_evidence/borrower_1/crack.jpg")));

    await assertSucceeds(getBytes(ref(o1Storage, "damage_claims/owner_1/scratch.jpg")));
    await assertSucceeds(getBytes(ref(supAdmStorage, "damage_claims/owner_1/scratch.jpg")));
    await assertFails(getBytes(ref(b2Storage, "damage_claims/owner_1/scratch.jpg")));

    await assertSucceeds(getBytes(ref(b1Storage, "support_attachments/borrower_1/receipt.pdf")));
    await assertSucceeds(getBytes(ref(supAdmStorage, "support_attachments/borrower_1/receipt.pdf")));
    await assertFails(getBytes(ref(b2Storage, "support_attachments/borrower_1/receipt.pdf")));

    // Active user can CREATE new evidence, but CANNOT overwrite or delete existing evidence
    await assertSucceeds(uploadBytes(ref(o1Storage, "handover/owner_1/new_shot.jpg"), jpg, { contentType: "image/jpeg" }));
    await assertFails(uploadBytes(ref(o1Storage, "handover/owner_1/pre_check.jpg"), jpg, { contentType: "image/jpeg" }));
    await assertFails(deleteObject(ref(b1Storage, "dispute_evidence/borrower_1/crack.jpg")));
  });

  it("56. enforces default deny on arbitrary Storage directories", async () => {
    const b1Storage = testEnv.authenticatedContext("borrower_1").storage();
    const saStorage = testEnv.authenticatedContext("super_admin_1", { admin: true, superAdmin: true }).storage();
    const jpg = new Uint8Array([0xff, 0xd8, 0xff, 0xe0]);
    await assertFails(uploadBytes(ref(b1Storage, "random_dir/hack.jpg"), jpg, { contentType: "image/jpeg" }));
    await assertFails(uploadBytes(ref(saStorage, "system_backups/dump.jpg"), jpg, { contentType: "image/jpeg" }));
  });
});
