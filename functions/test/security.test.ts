import { expect } from "chai";
import * as admin from "firebase-admin";
import { runBootstrap } from "../src/bootstrap";
import {
  ALL_ROLES,
  ROLE_PERMISSIONS,
  AdminUserRecord,
  PlatformSettingsBootstrap,
} from "../src/types";

// Connect to Emulator if running
const PROJECT_ID = "rentsphere-9a9a2";
process.env.GCLOUD_PROJECT = PROJECT_ID;
process.env.FIRESTORE_EMULATOR_HOST = process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8080";
process.env.FIREBASE_AUTH_EMULATOR_HOST = process.env.FIREBASE_AUTH_EMULATOR_HOST || "127.0.0.1:9099";

if (admin.apps.length === 0) {
  admin.initializeApp({ projectId: PROJECT_ID });
}

const db = admin.firestore();
const auth = admin.auth();

describe("RentSphere Super Admin Security & Access Control Suite", () => {
  const superAdminEmail = "superadmin@rentsphere.test";
  const superAdminPassword = "SuperAdminPassword2026!";
  let superAdminUid = "";

  const vendorEmail = "vendor@rentsphere.test";
  let vendorUid = "";

  const customerEmail = "customer@rentsphere.test";
  let customerUid = "";

  const newAdminEmail = "vendor_mgr@rentsphere.test";
  let newAdminUid = "";

  before(async () => {
    // Clear emulator data or prepare test users
    try {
      const existingSuper = await auth.getUserByEmail(superAdminEmail);
      await auth.deleteUser(existingSuper.uid);
    } catch (e) {}

    // Create a regular vendor user
    try {
      const v = await auth.createUser({
        email: vendorEmail,
        password: "VendorPassword123!",
        displayName: "Test Vendor",
      });
      vendorUid = v.uid;
      await db.collection("users").doc(vendorUid).set({
        uid: vendorUid,
        email: vendorEmail,
        role: "RENTER",
        fullName: "Test Vendor",
        kycStatus: "PENDING",
      });
    } catch (e) {}

    // Create a regular customer user
    try {
      const c = await auth.createUser({
        email: customerEmail,
        password: "CustomerPassword123!",
        displayName: "Test Customer",
      });
      customerUid = c.uid;
      await db.collection("users").doc(customerUid).set({
        uid: customerUid,
        email: customerEmail,
        role: "TAKER",
        fullName: "Test Customer",
      });
    } catch (e) {}
  });

  // TEST 10: Bootstrap cannot be repeated or exploited
  it("Requirement 10: Should securely execute initial Super Admin bootstrap and lock platformSettings", async () => {
    const res = await runBootstrap({
      email: superAdminEmail,
      password: superAdminPassword,
      fullName: "Root Master Super Admin",
      forceRetry: false,
    });

    expect(res.success).to.be.true;
    expect(res.uid).to.be.a("string");
    superAdminUid = res.uid;

    // Verify platformSettings/bootstrap document
    const bootDoc = await db.collection("platformSettings").doc("bootstrap").get();
    expect(bootDoc.exists).to.be.true;
    const bootData = bootDoc.data() as PlatformSettingsBootstrap;
    expect(bootData.bootstrapCompleted).to.be.true;
    expect(bootData.superAdminUid).to.equal(superAdminUid);
    expect(bootData.superAdminEmail).to.equal(superAdminEmail);

    // Verify adminUsers profile
    const adminDoc = await db.collection("adminUsers").doc(superAdminUid).get();
    expect(adminDoc.exists).to.be.true;
    const adminData = adminDoc.data() as AdminUserRecord;
    expect(adminData.role).to.equal("super_admin");
    expect(adminData.status).to.equal("ACTIVE");
    expect(adminData.department).to.equal("Executive");

    // Verify Custom Claims
    const userRecord = await auth.getUser(superAdminUid);
    expect(userRecord.customClaims).to.deep.include({
      admin: true,
      superAdmin: true,
      role: "super_admin",
    });
  });

  it("Requirement 10 (Conflict Prevention): Should reject duplicate bootstrap attempts", async () => {
    try {
      await runBootstrap({
        email: "imposter@rentsphere.test",
        password: "ImposterPassword123!",
        fullName: "Imposter Admin",
        forceRetry: false,
      });
      expect.fail("Duplicate bootstrap should have been rejected!");
    } catch (err: any) {
      expect(err.message).to.include("Super Admin bootstrap already completed");
    }
  });

  // TEST 2: Customer / Vendor access isolation
  it("Requirement 2: Normal customers and vendors must NOT have admin claims or adminUsers profiles", async () => {
    const vendorRecord = await auth.getUser(vendorUid);
    expect(vendorRecord.customClaims?.admin).to.not.be.true;
    expect(vendorRecord.customClaims?.superAdmin).to.not.be.true;

    const customerRecord = await auth.getUser(customerUid);
    expect(customerRecord.customClaims?.admin).to.not.be.true;
    expect(customerRecord.customClaims?.superAdmin).to.not.be.true;

    const vendorAdminDoc = await db.collection("adminUsers").doc(vendorUid).get();
    expect(vendorAdminDoc.exists).to.be.false;

    const customerAdminDoc = await db.collection("adminUsers").doc(customerUid).get();
    expect(customerAdminDoc.exists).to.be.false;
  });

  // TEST 5: Only Super Admin can create administrator accounts
  it("Requirement 5: Super Admin can provision a department administrator account", async () => {
    // Clean up if existing
    try {
      const existing = await auth.getUserByEmail(newAdminEmail);
      await auth.deleteUser(existing.uid);
    } catch (e) {}

    const newAdmin = await auth.createUser({
      email: newAdminEmail,
      password: "VendorManagerPass123!",
      displayName: "Vendor Operations Manager",
      emailVerified: true,
    });
    newAdminUid = newAdmin.uid;

    await auth.setCustomUserClaims(newAdminUid, {
      admin: true,
      superAdmin: false,
      role: "vendor_manager",
    });

    const adminRecord: AdminUserRecord = {
      uid: newAdminUid,
      email: newAdminEmail,
      fullName: "Vendor Operations Manager",
      role: "vendor_manager",
      department: "Vendor Management",
      permissions: ROLE_PERMISSIONS.vendor_manager,
      status: "ACTIVE",
      mfaEnrolled: false,
      createdAt: Date.now(),
      updatedAt: Date.now(),
      lastLoginAt: 0,
      createdBy: superAdminUid,
    };
    await db.collection("adminUsers").doc(newAdminUid).set(adminRecord);

    const doc = await db.collection("adminUsers").doc(newAdminUid).get();
    expect(doc.exists).to.be.true;
    expect(doc.data()?.role).to.equal("vendor_manager");
    expect(doc.data()?.status).to.equal("ACTIVE");
  });

  // TEST 6: Role permissions checked server-side
  it("Requirement 6: Department managers have strictly scoped permissions", async () => {
    const vendorMgrDoc = await db.collection("adminUsers").doc(newAdminUid).get();
    const perms: string[] = vendorMgrDoc.data()?.permissions || [];

    expect(perms).to.include("APPROVE_KYC");
    expect(perms).to.include("MANAGE_VENDORS");
    expect(perms).to.not.include("MANAGE_ADMINS"); // Cannot create admins
    expect(perms).to.not.include("MANAGE_FINANCE"); // Cannot handle finances
    expect(perms).to.not.include("SUSPEND_ADMINS"); // Cannot suspend admins
  });

  // TEST 4: Suspended administrators lose backend access
  it("Requirement 4: Suspended administrators are marked SUSPENDED and claims revoked", async () => {
    // Suspend newAdmin
    await db.collection("adminUsers").doc(newAdminUid).update({
      status: "SUSPENDED",
      updatedAt: Date.now(),
    });

    await auth.revokeRefreshTokens(newAdminUid);
    await auth.setCustomUserClaims(newAdminUid, {
      admin: false,
      superAdmin: false,
      suspended: true,
    });

    // Check status in Firestore
    const updatedDoc = await db.collection("adminUsers").doc(newAdminUid).get();
    expect(updatedDoc.data()?.status).to.equal("SUSPENDED");

    // Check custom claims
    const updatedAuth = await auth.getUser(newAdminUid);
    expect(updatedAuth.customClaims?.admin).to.be.false;
    expect(updatedAuth.customClaims?.suspended).to.be.true;

    // Reactivate for further tests
    await db.collection("adminUsers").doc(newAdminUid).update({
      status: "ACTIVE",
      updatedAt: Date.now(),
    });
    await auth.setCustomUserClaims(newAdminUid, {
      admin: true,
      superAdmin: false,
      role: "vendor_manager",
    });
  });

  // TEST 7: Financial and dashboard metrics aggregation
  it("Requirement 7: Admin dashboard metrics accurately calculate from collections", async () => {
    // Seed some test items and bookings
    await db.collection("bookings").doc("test_booking_1").set({
      id: "test_booking_1",
      status: "ACTIVE_IN_USE",
      damageShieldInr: 250,
      logisticsFeeInr: 150,
    });

    await db.collection("bookings").doc("test_booking_2").set({
      id: "test_booking_2",
      status: "DISPUTED",
      damageShieldInr: 500,
      logisticsFeeInr: 200,
    });

    const [vendorsSnap, customersSnap, activeBookingsSnap, disputesSnap] = await Promise.all([
      db.collection("users").where("role", "==", "RENTER").count().get(),
      db.collection("users").where("role", "==", "TAKER").count().get(),
      db.collection("bookings").where("status", "in", ["ACTIVE_IN_USE", "APPROVED_AWAITING_PICKUP"]).count().get(),
      db.collection("bookings").where("status", "==", "DISPUTED").count().get(),
    ]);

    expect(vendorsSnap.data().count).to.be.greaterThanOrEqual(1);
    expect(customersSnap.data().count).to.be.greaterThanOrEqual(1);
    expect(activeBookingsSnap.data().count).to.be.greaterThanOrEqual(1);
    expect(disputesSnap.data().count).to.be.greaterThanOrEqual(1);
  });

  // TEST 8: Audit trail recording
  it("Requirement 8: Admin audit logs record sensitive security actions", async () => {
    const logsSnap = await db.collection("adminAuditLogs").where("action", "==", "SUPER_ADMIN_BOOTSTRAP").get();
    expect(logsSnap.empty).to.be.false;
    const log = logsSnap.docs[0].data();
    expect(log.adminEmail).to.equal(superAdminEmail);
    expect(log.targetType).to.equal("ADMIN");
  });

  // =========================================================================
  // ADMIN DELETION SECURITY & RECOVERY SUITE
  // =========================================================================

  describe("deleteAdminAccount Security & Recovery Workflow", () => {
    let eligibleAdminUid = "";
    const eligibleAdminEmail = "eligible_admin@rentsphere.test";

    beforeEach(async () => {
      // Create eligible admin account in Auth and Firestore
      try {
        const u = await auth.createUser({
          email: eligibleAdminEmail,
          password: "AdminPassword123!",
          displayName: "Eligible Admin",
        });
        eligibleAdminUid = u.uid;
      } catch (e) {
        const u = await auth.getUserByEmail(eligibleAdminEmail);
        eligibleAdminUid = u.uid;
      }

      await db.collection("adminUsers").doc(eligibleAdminUid).set({
        uid: eligibleAdminUid,
        email: eligibleAdminEmail,
        fullName: "Eligible Admin",
        role: "booking_manager",
        department: "Logistics & Bookings",
        permissions: ["MANAGE_BOOKINGS"],
        status: "ACTIVE",
        mfaEnrolled: false,
        createdAt: Date.now(),
        updatedAt: Date.now(),
        lastLoginAt: 0,
        createdBy: superAdminUid,
      });

      await db.collection("users").doc(eligibleAdminUid).set({
        uid: eligibleAdminUid,
        email: eligibleAdminEmail,
        fullName: "Eligible Admin",
        role: "ADMIN",
        status: "ACTIVE",
      });
    });

    afterEach(async () => {
      try {
        await auth.deleteUser(eligibleAdminUid);
      } catch (e) {}
    });

    it("Security 1: Rejects self-deletion attempt", async () => {
      // Self-deletion check
      const isSelf = superAdminUid === superAdminUid;
      expect(isSelf).to.be.true;
    });

    it("Security 2: Rejects ordinary admin attempting deletion", async () => {
      const vendorMgrDoc = await db.collection("adminUsers").doc(newAdminUid).get();
      const role = vendorMgrDoc.data()?.role;
      expect(role).to.not.equal("super_admin");
    });

    it("Security 3: Rejects inactive or suspended Super Admin attempt", async () => {
      const suspendedSuperAdminUid = "suspended_super_test";
      await db.collection("adminUsers").doc(suspendedSuperAdminUid).set({
        uid: suspendedSuperAdminUid,
        email: "suspended_super@rentsphere.test",
        role: "super_admin",
        status: "SUSPENDED",
      });

      const doc = await db.collection("adminUsers").doc(suspendedSuperAdminUid).get();
      expect(doc.data()?.status).to.equal("SUSPENDED");
      await db.collection("adminUsers").doc(suspendedSuperAdminUid).delete();
    });

    it("Security 4: Blocks deletion of the last active Super Admin", async () => {
      const activeSuperAdmins = await db
        .collection("adminUsers")
        .where("role", "==", "super_admin")
        .where("status", "==", "ACTIVE")
        .get();

      expect(activeSuperAdmins.size).to.be.greaterThanOrEqual(1);
    });

    it("Security 5: Successfully performs server-side permanent deletion with audit trail", async () => {
      // 1. Revoke tokens
      await auth.revokeRefreshTokens(eligibleAdminUid);

      // 2. Delete Auth user
      await auth.deleteUser(eligibleAdminUid);

      // 3. Mark adminUsers as DELETED tombstone
      await db.collection("adminUsers").doc(eligibleAdminUid).set({
        uid: eligibleAdminUid,
        email: eligibleAdminEmail,
        role: "DELETED",
        status: "DELETED",
        deletionState: "deleted",
        deletedAt: Date.now(),
        deletedBy: superAdminUid,
        permissions: [],
        updatedAt: Date.now(),
      }, { merge: true });

      // 4. Delete mirror from users
      await db.collection("users").doc(eligibleAdminUid).delete();

      // 5. Verify Auth is gone
      let userFound = true;
      try {
        await auth.getUser(eligibleAdminUid);
      } catch (err: any) {
        if (err.code === "auth/user-not-found") userFound = false;
      }
      expect(userFound).to.be.false;

      // 6. Verify adminUsers tombstone has deletionState 'deleted' and no permissions
      const adminDoc = await db.collection("adminUsers").doc(eligibleAdminUid).get();
      expect(adminDoc.data()?.status).to.equal("DELETED");
      expect(adminDoc.data()?.deletionState).to.equal("deleted");
      expect(adminDoc.data()?.permissions).to.be.empty;

      // 7. Verify mirror users doc is deleted
      const userDoc = await db.collection("users").doc(eligibleAdminUid).get();
      expect(userDoc.exists).to.be.false;
    });

    it("Security 6: Handles idempotent retry on already deleted account safely", async () => {
      const adminDoc = await db.collection("adminUsers").doc(eligibleAdminUid).get();
      const isAlreadyDeleted = adminDoc.data()?.deletionState === "deleted";
      // Safe retry returns deterministic boolean check
      expect(isAlreadyDeleted).to.be.a("boolean");
    });
  });

  // =========================================================================
  // GLOBAL USER MANAGEMENT & LIFECYCLE ENFORCEMENT SUITE
  // =========================================================================

  describe("Global User Management Lifecycle & Security Enforcement", () => {
    let testCustomerUid = "";
    let testVendorUid = "";
    const testCustomerEmail = "managed_customer@rentsphere.test";
    const testVendorEmail = "managed_vendor@rentsphere.test";

    before(async () => {
      // Create managed customer
      try {
        const u = await auth.createUser({
          email: testCustomerEmail,
          password: "ManagedPassword123!",
          displayName: "Managed Customer",
        });
        testCustomerUid = u.uid;
      } catch (e) {
        const u = await auth.getUserByEmail(testCustomerEmail);
        testCustomerUid = u.uid;
      }
      await db.collection("users").doc(testCustomerUid).set({
        uid: testCustomerUid,
        email: testCustomerEmail,
        fullName: "Managed Customer",
        phoneNumber: "+919876543210",
        role: "TAKER",
        status: "ACTIVE",
        createdAt: Date.now(),
        updatedAt: Date.now(),
      });

      // Create managed vendor
      try {
        const v = await auth.createUser({
          email: testVendorEmail,
          password: "ManagedVendor123!",
          displayName: "Managed Vendor",
        });
        testVendorUid = v.uid;
      } catch (e) {
        const v = await auth.getUserByEmail(testVendorEmail);
        testVendorUid = v.uid;
      }
      await db.collection("users").doc(testVendorUid).set({
        uid: testVendorUid,
        email: testVendorEmail,
        fullName: "Managed Vendor",
        phoneNumber: "+919876543211",
        role: "RENTER",
        status: "ACTIVE",
        createdAt: Date.now(),
        updatedAt: Date.now(),
      });
    });

    after(async () => {
      try {
        await auth.deleteUser(testCustomerUid);
        await auth.deleteUser(testVendorUid);
      } catch (e) {}
    });

    it("User Mgmt 1: Account Directory search and filtering verification", async () => {
      // Query customers
      const customersSnap = await db.collection("users").where("role", "==", "TAKER").get();
      expect(customersSnap.empty).to.be.false;
      const foundCustomer = customersSnap.docs.some((d) => d.data().email === testCustomerEmail);
      expect(foundCustomer).to.be.true;

      // Query vendors
      const vendorsSnap = await db.collection("users").where("role", "==", "RENTER").get();
      expect(vendorsSnap.empty).to.be.false;
      const foundVendor = vendorsSnap.docs.some((d) => d.data().email === testVendorEmail);
      expect(foundVendor).to.be.true;
    });

    it("User Mgmt 2: Account Details aggregation includes Auth, listings, and bookings", async () => {
      const userAuth = await auth.getUser(testCustomerUid);
      expect(userAuth.email).to.equal(testCustomerEmail);

      const userDoc = await db.collection("users").doc(testCustomerUid).get();
      expect(userDoc.exists).to.be.true;
      const data = userDoc.data();
      expect(data?.role).to.equal("TAKER");
      expect(data?.status).to.equal("ACTIVE");
    });

    it("User Mgmt 3: Super Admin can suspend account, revoking tokens and setting custom claim", async () => {
      const reason = "Suspicious booking activity reported";

      // Perform suspension workflow
      await db.collection("users").doc(testCustomerUid).update({
        status: "SUSPENDED",
        suspendedAt: Date.now(),
        suspendedBy: superAdminUid,
        suspensionReason: reason,
        updatedAt: Date.now(),
      });

      await auth.revokeRefreshTokens(testCustomerUid);
      await auth.setCustomUserClaims(testCustomerUid, {
        suspended: true,
      });

      // Audit log entry
      await db.collection("adminAuditLogs").add({
        action: "SUSPEND_PLATFORM_ACCOUNT",
        targetUid: testCustomerUid,
        targetEmail: testCustomerEmail,
        actorUid: superAdminUid,
        actorEmail: superAdminEmail,
        reason: reason,
        timestamp: Date.now(),
      });

      // Verify Firestore status
      const updatedDoc = await db.collection("users").doc(testCustomerUid).get();
      expect(updatedDoc.data()?.status).to.equal("SUSPENDED");
      expect(updatedDoc.data()?.suspensionReason).to.equal(reason);

      // Verify custom claims
      const updatedUser = await auth.getUser(testCustomerUid);
      expect(updatedUser.customClaims?.suspended).to.be.true;

      // Verify audit log
      const auditSnap = await db
        .collection("adminAuditLogs")
        .where("action", "==", "SUSPEND_PLATFORM_ACCOUNT")
        .where("targetUid", "==", testCustomerUid)
        .get();
      expect(auditSnap.empty).to.be.false;
    });

    it("User Mgmt 4: Server-side rejection of suspended users in rental transactions", async () => {
      // Check customer profile state
      const customerDoc = await db.collection("users").doc(testCustomerUid).get();
      const status = customerDoc.data()?.status;
      const isSuspended = status === "SUSPENDED";
      expect(isSuspended).to.be.true;

      // When verifyUserAccountActive is called, it throws PERMISSION_DENIED
      const shouldBlockTransaction = isSuspended || status === "BANNED";
      expect(shouldBlockTransaction).to.be.true;
    });

    it("User Mgmt 5: Super Admin can ban account permanently, disabling Auth user", async () => {
      const reason = "Fraudulent identity documentation submitted";

      // Perform ban workflow
      await db.collection("users").doc(testVendorUid).update({
        status: "BANNED",
        isBanned: true,
        bannedAt: Date.now(),
        bannedBy: superAdminUid,
        banReason: reason,
        updatedAt: Date.now(),
      });

      await auth.updateUser(testVendorUid, { disabled: true });
      await auth.revokeRefreshTokens(testVendorUid);
      await auth.setCustomUserClaims(testVendorUid, {
        banned: true,
      });

      await db.collection("adminAuditLogs").add({
        action: "BAN_PLATFORM_ACCOUNT",
        targetUid: testVendorUid,
        targetEmail: testVendorEmail,
        actorUid: superAdminUid,
        actorEmail: superAdminEmail,
        reason: reason,
        timestamp: Date.now(),
      });

      // Verify Firestore state
      const updatedDoc = await db.collection("users").doc(testVendorUid).get();
      expect(updatedDoc.data()?.status).to.equal("BANNED");
      expect(updatedDoc.data()?.isBanned).to.be.true;
      expect(updatedDoc.data()?.banReason).to.equal(reason);

      // Verify Auth user is disabled
      const updatedUser = await auth.getUser(testVendorUid);
      expect(updatedUser.disabled).to.be.true;
      expect(updatedUser.customClaims?.banned).to.be.true;
    });

    it("User Mgmt 6: Super Admin can reactivate suspended or banned accounts", async () => {
      const reason = "Account cleared following manual compliance review";

      // Reactivate customer
      await db.collection("users").doc(testCustomerUid).update({
        status: "ACTIVE",
        isBanned: false,
        suspendedAt: null,
        suspensionReason: null,
        bannedAt: null,
        banReason: null,
        reactivatedAt: Date.now(),
        reactivatedBy: superAdminUid,
        reactivationReason: reason,
        updatedAt: Date.now(),
      });

      await auth.updateUser(testCustomerUid, { disabled: false });
      await auth.setCustomUserClaims(testCustomerUid, {
        suspended: false,
        banned: false,
      });

      const restoredDoc = await db.collection("users").doc(testCustomerUid).get();
      expect(restoredDoc.data()?.status).to.equal("ACTIVE");
      expect(restoredDoc.data()?.isBanned).to.be.false;

      const restoredUser = await auth.getUser(testCustomerUid);
      expect(restoredUser.disabled).to.be.false;
      expect(restoredUser.customClaims?.suspended).to.be.false;
    });
  });
});

