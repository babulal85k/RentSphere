import { expect } from "chai";
import * as fs from "fs";
import * as path from "path";
import * as admin from "firebase-admin";
import {
  initializeTestEnvironment,
  RulesTestEnvironment,
  assertFails,
  assertSucceeds,
} from "@firebase/rules-unit-testing";
import { doc, getDoc, setDoc, updateDoc } from "firebase/firestore";

const PROJECT_ID = "rentsphere-9a9a2";
const AUTH_HOST = process.env.FIREBASE_AUTH_EMULATOR_HOST || "127.0.0.1:9099";
const FUNCTIONS_BASE = `http://127.0.0.1:5001/${PROJECT_ID}/us-central1`;

async function createAuthUserAndToken(
  email: string,
  password: string,
  customClaims?: Record<string, any>
): Promise<{ uid: string; idToken: string }> {
  let uid: string;
  try {
    const existing = await admin.auth().getUserByEmail(email);
    uid = existing.uid;
  } catch {
    const created = await admin.auth().createUser({ email, password, emailVerified: true });
    uid = created.uid;
  }
  if (customClaims) {
    await admin.auth().setCustomUserClaims(uid, customClaims);
  }
  const resp = await fetch(
    `http://${AUTH_HOST}/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=fake-api-key`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email, password, returnSecureToken: true }),
    }
  );
  const json: any = await resp.json();
  if (!json.idToken) {
    throw new Error(`Auth emulator sign-in failed for ${email}: ${JSON.stringify(json)}`);
  }
  return { uid, idToken: json.idToken };
}

async function callCallable(name: string, data: Record<string, any>, idToken?: string) {
  const headers: Record<string, string> = { "Content-Type": "application/json" };
  if (idToken) headers["Authorization"] = `Bearer ${idToken}`;
  const resp = await fetch(`${FUNCTIONS_BASE}/${name}`, {
    method: "POST",
    headers,
    body: JSON.stringify({ data }),
  });
  const body: any = await resp.json().catch(() => ({}));
  return { status: resp.status, body };
}

describe("Phase 9 — Automated Product Approval, Explicit Content Moderation & Booking Auto-Accept", function () {
  this.timeout(90000);

  let testEnv: RulesTestEnvironment;
  let db: admin.firestore.Firestore;

  let superAdminUid: string;
  let superAdminToken: string;
  let modAdminUid: string;
  let modAdminToken: string;
  let ownerUid: string;
  let ownerToken: string;
  let borrowerUid: string;
  let borrowerToken: string;
  let suspendedBorrowerUid: string;
  let suspendedBorrowerToken: string;
  let strangerUid: string;
  let strangerToken: string;

  let approvedItemId: string;
  let rejectedAppealItemId: string;
  let moderationRecordIdForSecurityTest: string;

  before(async () => {
    process.env.FIRESTORE_EMULATOR_HOST = "127.0.0.1:8080";
    process.env.FIREBASE_AUTH_EMULATOR_HOST = AUTH_HOST;

    if (admin.apps.length === 0) {
      admin.initializeApp({ projectId: PROJECT_ID });
    }
    db = admin.firestore();

    testEnv = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: {
        host: "127.0.0.1",
        port: 8080,
        rules: fs.readFileSync(path.resolve(__dirname, "../../../firestore.rules"), "utf8"),
      },
    });
    await testEnv.clearFirestore();

    const sa = await createAuthUserAndToken("super_auto@rentsphere.test", "Pass1234!", {
      superAdmin: true,
      admin: true,
      role: "super_admin",
    });
    superAdminUid = sa.uid;
    superAdminToken = sa.idToken;

    const ma = await createAuthUserAndToken("mod_admin@rentsphere.test", "Pass1234!", {
      admin: true,
      role: "admin",
    });
    modAdminUid = ma.uid;
    modAdminToken = ma.idToken;

    const ow = await createAuthUserAndToken("owner_auto@rentsphere.test", "Pass1234!");
    ownerUid = ow.uid;
    ownerToken = ow.idToken;

    const br = await createAuthUserAndToken("borrower_auto@rentsphere.test", "Pass1234!");
    borrowerUid = br.uid;
    borrowerToken = br.idToken;

    const sb = await createAuthUserAndToken("suspended_auto@rentsphere.test", "Pass1234!");
    suspendedBorrowerUid = sb.uid;
    suspendedBorrowerToken = sb.idToken;

    const st = await createAuthUserAndToken("stranger_auto@rentsphere.test", "Pass1234!");
    strangerUid = st.uid;
    strangerToken = st.idToken;

    const now = Date.now();
    await Promise.all([
      db.collection("adminUsers").doc(superAdminUid).set({
        uid: superAdminUid,
        email: "super_auto@rentsphere.test",
        role: "super_admin",
        status: "ACTIVE",
        permissions: ["ALL_ACCESS"],
        createdAt: now,
      }),
      db.collection("adminUsers").doc(modAdminUid).set({
        uid: modAdminUid,
        email: "mod_admin@rentsphere.test",
        role: "admin",
        status: "ACTIVE",
        permissions: ["LISTINGS_VIEW", "LISTINGS_MODERATE", "MODERATE_ITEMS", "SECURITY_AUDIT"],
        createdAt: now,
      }),
      db.collection("users").doc(ownerUid).set({
        uid: ownerUid,
        fullName: "Verified Owner",
        email: "owner_auto@rentsphere.test",
        role: "RENTER",
        activeRole: "RENTER",
        renterEnabled: true,
        borrowerEnabled: true,
        kycVerified: true,
        kycStatus: "VERIFIED",
        status: "ACTIVE",
        city: "Bengaluru",
        state: "Karnataka",
        pinCode: "560001",
      }),
      db.collection("users").doc(borrowerUid).set({
        uid: borrowerUid,
        fullName: "Verified Borrower",
        email: "borrower_auto@rentsphere.test",
        role: "TAKER",
        activeRole: "TAKER",
        borrowerEnabled: true,
        kycVerified: true,
        kycStatus: "VERIFIED",
        status: "ACTIVE",
        city: "Bengaluru",
        state: "Karnataka",
        pinCode: "560001",
      }),
      db.collection("users").doc(suspendedBorrowerUid).set({
        uid: suspendedBorrowerUid,
        fullName: "Suspended Borrower",
        email: "suspended_auto@rentsphere.test",
        role: "TAKER",
        activeRole: "TAKER",
        borrowerEnabled: true,
        status: "SUSPENDED",
        isBanned: true,
        city: "Bengaluru",
        state: "Karnataka",
        pinCode: "560001",
      }),
      db.collection("users").doc(strangerUid).set({
        uid: strangerUid,
        fullName: "Stranger Account",
        email: "stranger_auto@rentsphere.test",
        role: "TAKER",
        activeRole: "TAKER",
        borrowerEnabled: true,
        renterEnabled: true,
        status: "ACTIVE",
        city: "Bengaluru",
        state: "Karnataka",
        pinCode: "560001",
      }),
    ]);
  });

  after(async () => {
    if (testEnv) await testEnv.cleanup();
  });

  // =========================================================================
  // 1. SUPER ADMIN GLOBAL AUTOMATION CONTROLS & SECURITY
  // =========================================================================
  it("Super Admin can configure global Automation & Moderation settings with audit log; ordinary users & non-super admins are rejected", async () => {
    // Ordinary user rejected
    const userAttempt = await callCallable(
      "updateAutomationConfig",
      { productAutoApprovalEnabled: true },
      ownerToken
    );
    expect(userAttempt.status).to.equal(403);

    // Ordinary Admin (non-Super Admin) rejected
    const adminAttempt = await callCallable(
      "updateAutomationConfig",
      { productAutoApprovalEnabled: true },
      modAdminToken
    );
    expect(adminAttempt.status).to.equal(403);

    // Super Admin succeeds & writes audit history
    const superRes = await callCallable(
      "updateAutomationConfig",
      {
        productAutoApprovalEnabled: true,
        bookingAutoAcceptPlatformEnabled: true,
        explicitContentDetectionEnabled: true,
        automaticRejectionEnabled: true,
        manualReviewQueueEnabled: true,
        moderationConfidenceThreshold: 0.85,
        notifyOnAutoDecision: true,
      },
      superAdminToken
    );
    expect(superRes.status).to.equal(200);
    expect(superRes.body.result.config.productAutoApprovalEnabled).to.equal(true);

    const auditRes = await callCallable("getAutomationAuditHistory", { limit: 10 }, superAdminToken);
    expect(auditRes.status).to.equal(200);
    expect(auditRes.body.result.entries.some((e: any) => e.action === "UPDATE_AUTOMATION_CONFIG")).to.equal(true);
  });

  // =========================================================================
  // 2. PRODUCT AUTO-APPROVAL, EXPLICIT REJECTION, UNCERTAIN, DUPLICATE & APPEAL
  // =========================================================================
  it("Product #1 & #6: Safe listing is automatically approved, medical equipment is not falsely rejected, and duplicate listing routes to manual review", async () => {
    const safeRes = await callCallable(
      "createRentalItem",
      {
        title: "Sony Alpha A7 IV Mirrorless Kit",
        category: "Cameras",
        description: "Full-frame 33MP camera body with 24-70mm lens, 2 batteries, charger, and carry case.",
        dailyRateInr: 1800,
        securityDepositInr: 4000,
        city: "Bengaluru",
        state: "Karnataka",
        pinCode: "560001",
        totalStock: 1,
        imageUrls: ["https://storage.googleapis.com/rentsphere-9a9a2/safe_sony_a7iv.jpg"],
      },
      ownerToken
    );
    expect(safeRes.status).to.equal(200);
    expect(safeRes.body.result.moderationDecision).to.equal("AUTO_APPROVED");
    expect(safeRes.body.result.approvedByAdmin).to.equal(true);
    expect(safeRes.body.result.isAvailable).to.equal(true);
    approvedItemId = safeRes.body.result.itemId;
    moderationRecordIdForSecurityTest = safeRes.body.result.moderationRecordId;

    // Legitimate medical equipment must NOT be falsely rejected
    const medicalRes = await callCallable(
      "createRentalItem",
      {
        title: "Portable Nebulizer & Digital Oximeter Kit",
        category: "Medical Equipment",
        description: "Sanitized home respiratory care nebulizer compressor with pulse oximeter and clean tubing.",
        dailyRateInr: 250,
        securityDepositInr: 800,
        city: "Bengaluru",
        state: "Karnataka",
        pinCode: "560001",
        imageUrls: ["https://storage.googleapis.com/rentsphere-9a9a2/safe_nebulizer.jpg"],
      },
      ownerToken
    );
    expect(medicalRes.status).to.equal(200);
    expect(medicalRes.body.result.moderationDecision).to.equal("AUTO_APPROVED");

    // Duplicate listing (same owner + title + category) routed to MANUAL_REVIEW instead of auto-approved
    const dupRes = await callCallable(
      "createRentalItem",
      {
        title: "Sony Alpha A7 IV Mirrorless Kit",
        category: "Cameras",
        description: "Duplicate listing submission with identical title and category for verification.",
        dailyRateInr: 1800,
        securityDepositInr: 4000,
        city: "Bengaluru",
        state: "Karnataka",
        pinCode: "560001",
        imageUrls: ["https://storage.googleapis.com/rentsphere-9a9a2/safe_sony_dup.jpg"],
      },
      ownerToken
    );
    expect(dupRes.status).to.equal(200);
    expect(dupRes.body.result.moderationDecision).to.equal("MANUAL_REVIEW");
    expect(dupRes.body.result.approvedByAdmin).to.equal(false);
  });

  it("Product #2, #3, #4, #5 & #7: Rejects explicit image & explicit description without banning owner, routes uncertain content to manual review, supports appeal + admin override, and blocks owner self-approval", async () => {
    // Explicit image rejected automatically
    const explicitImgRes = await callCallable(
      "createRentalItem",
      {
        title: "Studio Backdrop Kit 2026",
        category: "Event Gear",
        description: "Standard studio backdrop stand with fabric sheet and carrying bag.",
        dailyRateInr: 600,
        securityDepositInr: 1000,
        city: "Bengaluru",
        state: "Karnataka",
        pinCode: "560001",
        imageUrls: ["https://storage.googleapis.com/rentsphere-9a9a2/explicit_adult_test_01.jpg"],
      },
      ownerToken
    );
    expect(explicitImgRes.status).to.equal(200);
    expect(explicitImgRes.body.result.moderationDecision).to.equal("AUTO_REJECTED");
    expect(explicitImgRes.body.result.approvedByAdmin).to.equal(false);
    rejectedAppealItemId = explicitImgRes.body.result.itemId;

    // Owner account must NOT be automatically banned after a single rejected listing
    const ownerDocAfter = await db.collection("users").doc(ownerUid).get();
    expect(ownerDocAfter.data()?.status).to.equal("ACTIVE");
    expect(ownerDocAfter.data()?.isBanned).to.not.equal(true);

    // Explicit description rejected automatically
    const explicitTextRes = await callCallable(
      "createRentalItem",
      {
        title: "Private Explicit Sexual Service Listing",
        category: "Other",
        description: "Offering explicit sexual adult escort content and prohibited material.",
        dailyRateInr: 1000,
        securityDepositInr: 500,
        city: "Bengaluru",
        state: "Karnataka",
        pinCode: "560001",
        imageUrls: ["https://storage.googleapis.com/rentsphere-9a9a2/safe_cover.jpg"],
      },
      ownerToken
    );
    expect(explicitTextRes.status).to.equal(200);
    expect(explicitTextRes.body.result.moderationDecision).to.equal("AUTO_REJECTED");
    expect(explicitTextRes.body.result.approvedByAdmin).to.equal(false);

    // Uncertain AI image routed to MANUAL_REVIEW (unpublished)
    const uncertainRes = await callCallable(
      "createRentalItem",
      {
        title: "Mannequin Display Stand for Tailoring",
        category: "Clothing & Fashion",
        description: "Adjustable tailoring dress form mannequin for boutique fitting and sewing.",
        dailyRateInr: 300,
        securityDepositInr: 700,
        city: "Bengaluru",
        state: "Karnataka",
        pinCode: "560001",
        imageUrls: ["https://storage.googleapis.com/rentsphere-9a9a2/uncertain_ai_test_mannequin.jpg"],
      },
      ownerToken
    );
    expect(uncertainRes.status).to.equal(200);
    expect(uncertainRes.body.result.moderationDecision).to.equal("MANUAL_REVIEW");
    expect(uncertainRes.body.result.approvedByAdmin).to.equal(false);

    // Owner CANNOT approve their own listing
    const selfApprove = await callCallable(
      "reviewModerationDecision",
      { itemId: rejectedAppealItemId, decision: "APPROVE", reviewReason: "Self approve attempt" },
      ownerToken
    );
    expect(selfApprove.status).to.equal(403);

    // Owner appeals false-positive rejection -> enters APPEALS queue -> Moderator overrides to APPROVE
    const appealRes = await callCallable(
      "submitListingAppeal",
      {
        itemId: rejectedAppealItemId,
        reason: "This was a lighting studio photo of an empty backdrop stand falsely flagged.",
      },
      ownerToken
    );
    expect(appealRes.status).to.equal(200);
    expect(appealRes.body.result.appealStatus).to.equal("PENDING");

    const queueRes = await callCallable("getAdminModerationQueue", { bucket: "APPEALS" }, modAdminToken);
    expect(queueRes.status).to.equal(200);
    expect(queueRes.body.result.records.some((r: any) => r.itemId === rejectedAppealItemId)).to.equal(true);

    const overrideRes = await callCallable(
      "reviewModerationDecision",
      {
        itemId: rejectedAppealItemId,
        decision: "APPROVE",
        reviewReason: "Verified studio backdrop equipment; false positive overridden.",
      },
      modAdminToken
    );
    expect(overrideRes.status).to.equal(200);
    expect(overrideRes.body.result.approvedByAdmin).to.equal(true);
  });

  // =========================================================================
  // 3. BOOKING AUTO-ACCEPT: OFF, ON, CONCURRENCY, UNPAID, INVALID BORROWER, DISABLE
  // =========================================================================
  it("Booking Auto-Accept: respects default OFF, auto-accepts when ON & valid, prevents concurrent double-booking, skips unpaid online bookings, blocks suspended borrower, and honors instant disable", async () => {
    const dayMs = 24 * 3600 * 1000;
    const baseStart = Date.now() + 2 * dayMs;

    // 1. Default OFF: COD booking stays PENDING_APPROVAL
    const offRes = await callCallable(
      "createRentalBooking",
      {
        itemId: approvedItemId,
        quantity: 1,
        durationMode: "TWENTY_FOUR_HOUR_PERIODS",
        numberOfPeriods: 1,
        requestedStartAt: baseStart,
        requestedEndAt: baseStart + dayMs,
        deliveryMethod: "CUSTOMER_PICKUP",
        paymentMethod: "CASH_ON_DELIVERY",
      },
      borrowerToken
    );
    expect(offRes.status).to.equal(200);
    expect(offRes.body.result.autoAccepted).to.equal(false);
    expect(offRes.body.result.booking.status).to.equal("PENDING_APPROVAL");

    // 2. Owner enables Auto-Accept
    const enableRes = await callCallable(
      "updateOwnerAutoAcceptSettings",
      {
        autoAcceptEnabled: true,
        minRentalHours: 24,
        maxRentalHours: 168,
        minNoticeHours: 1,
        minRemainingStockBuffer: 0,
        allowedDeliveryMethods: ["CUSTOMER_PICKUP", "VENDOR_DELIVERY"],
      },
      ownerToken
    );
    expect(enableRes.status).to.equal(200);
    expect(enableRes.body.result.settings.autoAcceptEnabled).to.equal(true);

    // 3. Concurrent booking requests on the SAME 1-unit non-overlapping future window:
    //    Strictly ONE auto-accepts, and the conflicting concurrent request is rejected!
    const slot2Start = baseStart + 10 * dayMs;
    const slot2End = slot2Start + 2 * dayMs;
    const [r1, r2] = await Promise.all([
      callCallable(
        "createRentalBooking",
        {
          itemId: approvedItemId,
          quantity: 1,
          durationMode: "TWENTY_FOUR_HOUR_PERIODS",
          numberOfPeriods: 2,
          requestedStartAt: slot2Start,
          requestedEndAt: slot2End,
          deliveryMethod: "CUSTOMER_PICKUP",
          paymentMethod: "CASH_ON_DELIVERY",
        },
        borrowerToken
      ),
      callCallable(
        "createRentalBooking",
        {
          itemId: approvedItemId,
          quantity: 1,
          durationMode: "TWENTY_FOUR_HOUR_PERIODS",
          numberOfPeriods: 2,
          requestedStartAt: slot2Start,
          requestedEndAt: slot2End,
          deliveryMethod: "CUSTOMER_PICKUP",
          paymentMethod: "CASH_ON_DELIVERY",
        },
        strangerToken
      ),
    ]);
    const statuses = [r1.status, r2.status].sort();
    expect(statuses).to.deep.equal([200, 400]);
    const winner = r1.status === 200 ? r1 : r2;
    const loser = r1.status === 200 ? r2 : r1;
    expect(loser.body?.error?.status).to.equal("FAILED_PRECONDITION");
    expect(winner.body.result.autoAccepted).to.equal(true);
    expect(winner.body.result.booking.status).to.equal("APPROVED_AWAITING_PICKUP");

    // 4. Online booking requiring payment before approval must NOT auto-accept while unpaid
    const slot3Start = baseStart + 20 * dayMs;
    const unpaidRes = await callCallable(
      "createRentalBooking",
      {
        itemId: approvedItemId,
        quantity: 1,
        durationMode: "TWENTY_FOUR_HOUR_PERIODS",
        numberOfPeriods: 1,
        requestedStartAt: slot3Start,
        requestedEndAt: slot3Start + dayMs,
        deliveryMethod: "CUSTOMER_PICKUP",
        paymentMethod: "ONLINE_ESCROW",
        requirePaymentBeforeApproval: true,
      },
      borrowerToken
    );
    expect(unpaidRes.status).to.equal(200);
    expect(unpaidRes.body.result.autoAccepted).to.equal(false);
    expect(unpaidRes.body.result.booking.status).to.equal("PENDING_PAYMENT");

    // 5. Suspended borrower is rejected
    const slot4Start = baseStart + 25 * dayMs;
    const suspRes = await callCallable(
      "createRentalBooking",
      {
        itemId: approvedItemId,
        quantity: 1,
        durationMode: "TWENTY_FOUR_HOUR_PERIODS",
        numberOfPeriods: 1,
        requestedStartAt: slot4Start,
        requestedEndAt: slot4Start + dayMs,
        deliveryMethod: "CUSTOMER_PICKUP",
        paymentMethod: "CASH_ON_DELIVERY",
      },
      suspendedBorrowerToken
    );
    expect(suspRes.status).to.equal(403);

    // 6. Owner disables Auto-Accept immediately -> next eligible booking stays PENDING_APPROVAL
    const disableRes = await callCallable(
      "updateOwnerAutoAcceptSettings",
      { autoAcceptEnabled: false },
      ownerToken
    );
    expect(disableRes.status).to.equal(200);

    const slot5Start = baseStart + 30 * dayMs;
    const afterDisableRes = await callCallable(
      "createRentalBooking",
      {
        itemId: approvedItemId,
        quantity: 1,
        durationMode: "TWENTY_FOUR_HOUR_PERIODS",
        numberOfPeriods: 1,
        requestedStartAt: slot5Start,
        requestedEndAt: slot5Start + dayMs,
        deliveryMethod: "CUSTOMER_PICKUP",
        paymentMethod: "CASH_ON_DELIVERY",
      },
      borrowerToken
    );
    expect(afterDisableRes.status).to.equal(200);
    expect(afterDisableRes.body.result.autoAccepted).to.equal(false);
    expect(afterDisableRes.body.result.booking.status).to.equal("PENDING_APPROVAL");
  });

  // =========================================================================
  // 4. FIRESTORE SECURITY RULES TESTS
  // =========================================================================
  it("Firestore Rules: blocks client writes to automationConfig/items/moderationRecords and blocks cross-user reads of moderation records & owner auto-accept settings", async () => {
    const ownerFs = testEnv.authenticatedContext(ownerUid).firestore();
    const strangerFs = testEnv.authenticatedContext(strangerUid).firestore();

    // Ordinary user cannot modify global automation settings
    await assertFails(
      setDoc(doc(ownerFs, "platformSettings", "automationConfig"), { productAutoApprovalEnabled: true })
    );

    // Client cannot directly modify listing approval status
    await assertFails(
      updateDoc(doc(ownerFs, "items", approvedItemId), { approvedByAdmin: true, moderationStatus: "APPROVED" })
    );

    // Owner can read their own moderation record, but CANNOT modify it
    await assertSucceeds(getDoc(doc(ownerFs, "moderationRecords", moderationRecordIdForSecurityTest)));
    await assertFails(
      updateDoc(doc(ownerFs, "moderationRecords", moderationRecordIdForSecurityTest), { decision: "AUTO_APPROVED" })
    );

    // Stranger CANNOT read another user's moderation record or owner auto-accept settings
    await assertFails(getDoc(doc(strangerFs, "moderationRecords", moderationRecordIdForSecurityTest)));
    await assertFails(getDoc(doc(strangerFs, "ownerAutomationSettings", ownerUid)));

    // Owner can read own auto-accept settings, but cannot write directly bypassing backend validation
    await assertSucceeds(getDoc(doc(ownerFs, "ownerAutomationSettings", ownerUid)));
    await assertFails(
      setDoc(doc(ownerFs, "ownerAutomationSettings", ownerUid), { autoAcceptEnabled: true })
    );
  });
});
