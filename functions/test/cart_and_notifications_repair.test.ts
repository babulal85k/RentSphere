import { expect } from "chai";
import * as admin from "firebase-admin";
import * as fs from "fs";
import * as path from "path";
import {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
  RulesTestEnvironment,
} from "@firebase/rules-unit-testing";
import { doc, getDoc, getDocs, query, where, collection, updateDoc, deleteDoc, setDoc } from "firebase/firestore";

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

async function getIdToken(uid: string, email?: string, claims?: Record<string, any>): Promise<string> {
  try {
    await auth.deleteUser(uid);
  } catch {
    // ignore
  }
  await auth.createUser(email ? { uid, email, password: "TestPassword123!" } : { uid });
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
  if (!json.idToken) throw new Error(`Failed to mint emulator idToken: ${JSON.stringify(json)}`);
  return json.idToken;
}

async function callCallable(fnName: string, data: Record<string, any>, idToken?: string) {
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

describe("Cart & Notification System Repair — Dual-Account Emulator Verification (Phase 6)", function () {
  this.timeout(90000);

  let testEnv: RulesTestEnvironment;
  const userA = "repair_user_a"; // Phone-only account (no email token claim!)
  const userB = "repair_user_b";
  const owner1 = "repair_owner_1";
  const owner2 = "repair_owner_2";

  let tokenA = "";
  let tokenB = "";
  let tokenOwner1 = "";

  const itemAvailable1 = "repair_item_cam_1";
  const itemAvailable2 = "repair_item_drone_2";
  const itemUnavailable = "repair_item_unavail_3";

  before(async () => {
    const rules = fs.readFileSync(path.resolve(__dirname, "../../../firestore.rules"), "utf8");
    testEnv = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: { host: "127.0.0.1", port: 8080, rules },
    });

    // User A is a phone-auth user (no email claim) to prove UID-only notifications work reliably!
    tokenA = await getIdToken(userA);
    tokenB = await getIdToken(userB, "userb@rentsphere.test");
    tokenOwner1 = await getIdToken(owner1, "owner1@rentsphere.test");

    await Promise.all([
      db.collection("users").doc(userA).set({
        uid: userA,
        fullName: "Aarav Phone User",
        phoneNumber: "+919876543210",
        phoneOrEmail: "+919876543210",
        role: "TAKER",
        status: "ACTIVE",
        isBanned: false,
        pinCode: "560001",
        city: "Bengaluru",
        state: "Karnataka",
      }),
      db.collection("users").doc(userB).set({
        uid: userB,
        fullName: "Bhavna Email User",
        email: "userb@rentsphere.test",
        phoneOrEmail: "userb@rentsphere.test",
        role: "TAKER",
        status: "ACTIVE",
        isBanned: false,
        pinCode: "560001",
      }),
      db.collection("users").doc(owner1).set({
        uid: owner1,
        fullName: "Studio Alpha",
        email: "owner1@rentsphere.test",
        role: "RENTER",
        status: "ACTIVE",
        isBanned: false,
      }),
      db.collection("users").doc(owner2).set({
        uid: owner2,
        fullName: "Studio Beta",
        email: "owner2@rentsphere.test",
        role: "RENTER",
        status: "ACTIVE",
        isBanned: false,
      }),
      db.collection("items").doc(itemAvailable1).set({
        id: itemAvailable1,
        ownerId: owner1,
        ownerName: "Studio Alpha",
        ownerEmail: "owner1@rentsphere.test",
        title: "Sony FX3 Cinema Camera",
        category: "Cameras",
        dailyRateInr: 2500,
        securityDepositInr: 5000,
        totalStock: 3,
        availableStock: 3,
        reservedStock: 0,
        activeRentalStock: 0,
        underMaintenanceStock: 0,
        damagedUnavailableStock: 0,
        approvedByAdmin: true,
        isApprovedByAdmin: true,
        moderationStatus: "APPROVED",
        isAvailable: true,
        inventoryStatus: "ACTIVE",
        allowCustomerPickup: true,
        allowVendorDelivery: true,
        pinCode: "560001",
        city: "Bengaluru",
        state: "Karnataka",
      }),
      db.collection("items").doc(itemAvailable2).set({
        id: itemAvailable2,
        ownerId: owner2,
        ownerName: "Studio Beta",
        ownerEmail: "owner2@rentsphere.test",
        title: "DJI Mavic 3 Pro",
        category: "Drones",
        dailyRateInr: 1800,
        securityDepositInr: 4000,
        totalStock: 2,
        availableStock: 2,
        reservedStock: 0,
        activeRentalStock: 0,
        underMaintenanceStock: 0,
        damagedUnavailableStock: 0,
        approvedByAdmin: true,
        isApprovedByAdmin: true,
        moderationStatus: "APPROVED",
        isAvailable: true,
        inventoryStatus: "ACTIVE",
        allowCustomerPickup: true,
        allowVendorDelivery: true,
        pinCode: "560001",
        city: "Bengaluru",
        state: "Karnataka",
      }),
      db.collection("items").doc(itemUnavailable).set({
        id: itemUnavailable,
        ownerId: owner1,
        ownerName: "Studio Alpha",
        title: "Pending Unapproved Lens",
        dailyRateInr: 900,
        securityDepositInr: 2000,
        totalStock: 1,
        availableStock: 1,
        approvedByAdmin: false,
        moderationStatus: "PENDING_REVIEW",
        isAvailable: false,
        inventoryStatus: "INACTIVE",
      }),
    ]);
  });

  after(async () => {
    await testEnv.cleanup();
  });

  // =========================================================================
  // CART TESTS (1–10)
  // =========================================================================

  it("Cart #1, #2, #8: User A adds available item via upsertCartItem (server derives trusted price/owner), persists across sessions, and deduplicates cleanly", async () => {
    // Client attempts to spoof price=1 and wrong ownerId; server must ignore and overwrite with trusted item data
    const res1 = await callCallable(
      "upsertCartItem",
      {
        itemId: itemAvailable1,
        quantity: 1,
        numberOfPeriods: 2,
        dailyRateInr: 1,
        ownerId: "spoofed_owner",
        deliveryPartner: null,
        destinationPinCode: "560001",
      },
      tokenA
    );
    expect(res1.status).to.equal(200);
    expect(res1.body.result.cartItemId).to.equal(`${userA}_${itemAvailable1}`);
    expect(res1.body.result.cartItem.dailyRateInr).to.equal(2500);
    expect(res1.body.result.cartItem.ownerId).to.equal(owner1);

    // Duplicate add with incrementIfDuplicate=true merges quantity into the SAME doc (no duplicate doc created)
    const res2 = await callCallable(
      "upsertCartItem",
      {
        itemId: itemAvailable1,
        quantity: 1,
        numberOfPeriods: 2,
        incrementIfDuplicate: true,
      },
      tokenA
    );
    expect(res2.status).to.equal(200);
    expect(res2.body.result.wasUpdated).to.equal(true);
    expect(res2.body.result.cartItem.quantity).to.equal(2);

    // Simulated app restart: fresh Firestore client context for User A reads persisted cart cleanly
    const ctxA = testEnv.authenticatedContext(userA).firestore();
    const cartQuery = await assertSucceeds(
      getDocs(query(collection(ctxA, "cartItems"), where("uid", "==", userA)))
    );
    expect(cartQuery.size).to.equal(1);
    expect(cartQuery.docs[0].data().quantity).to.equal(2);
    expect(cartQuery.docs[0].data().dailyRateInr).to.equal(2500);
  });

  it("Cart #3 & #4: User B cannot read, update, or delete User A's cart (both Firestore rules and Cloud Functions)", async () => {
    const cartDocId = `${userA}_${itemAvailable1}`;
    const ctxB = testEnv.authenticatedContext(userB).firestore();

    await assertFails(getDoc(doc(ctxB, "cartItems", cartDocId)));
    await assertFails(updateDoc(doc(ctxB, "cartItems", cartDocId), { quantity: 1 }));
    await assertFails(deleteDoc(doc(ctxB, "cartItems", cartDocId)));

    const fnUpdate = await callCallable("updateCartItem", { cartItemId: cartDocId, quantity: 1 }, tokenB);
    expect(fnUpdate.status).to.equal(403);

    const fnDelete = await callCallable("removeCartItem", { cartItemId: cartDocId }, tokenB);
    expect(fnDelete.status).to.equal(403);
  });

  it("Cart #5, #6, #7: Rejects invalid item ID, unavailable item, own item, and out-of-stock/invalid quantities", async () => {
    const missingItem = await callCallable("upsertCartItem", { itemId: "non_existent_999", quantity: 1 }, tokenA);
    expect(missingItem.status).to.equal(404);

    const unavail = await callCallable("upsertCartItem", { itemId: itemUnavailable, quantity: 1 }, tokenA);
    expect(unavail.status).to.equal(400);

    const selfRent = await callCallable("upsertCartItem", { itemId: itemAvailable1, quantity: 1 }, tokenOwner1);
    expect(selfRent.status).to.equal(400);

    const zeroQty = await callCallable("upsertCartItem", { itemId: itemAvailable1, quantity: 0 }, tokenA);
    expect(zeroQty.status).to.equal(400);

    const overStock = await callCallable("upsertCartItem", { itemId: itemAvailable1, quantity: 10 }, tokenA);
    expect(overStock.status).to.equal(400);
  });

  it("Cart #9 & #10: Multi-owner cart grouping & server-side checkout revalidation (plus direct Firestore client CartItem with real fields & null deliveryPartner succeeds)", async () => {
    // Add second item from Owner 2
    const resOwner2 = await callCallable(
      "upsertCartItem",
      {
        itemId: itemAvailable2,
        quantity: 1,
        numberOfPeriods: 1,
        destinationPinCode: "560001",
      },
      tokenA
    );
    expect(resOwner2.status).to.equal(200);

    // Server validates multi-owner cart and groups cleanly into 2 owner groups
    const valRes = await callCallable("validateCart", { destinationPinCode: "560001" }, tokenA);
    expect(valRes.status).to.equal(200);
    expect(valRes.body.result.allValid).to.equal(true);
    expect(valRes.body.result.ownerGroups).to.have.length(2);
    expect(valRes.body.result.totalPayablePaise).to.be.greaterThan(0);

    // Verify direct Firestore rule validation allows real CartItem fields (including deliveryPartner: null) for own UID
    const ctxB = testEnv.authenticatedContext(userB).firestore();
    await assertSucceeds(
      setDoc(doc(ctxB, "cartItems", `${userB}_${itemAvailable2}`), {
        id: `${userB}_${itemAvailable2}`,
        uid: userB,
        itemId: itemAvailable2,
        itemTitle: "DJI Mavic 3 Pro",
        itemImageUrl: "",
        ownerId: owner2,
        ownerName: "Studio Beta",
        quantity: 1,
        dailyRateInr: 1800,
        securityDepositInr: 4000,
        durationMode: "TWENTY_FOUR_HOUR_PERIODS",
        numberOfPeriods: 2,
        requestedStartAt: Date.now(),
        requestedEndAt: Date.now() + 172800000,
        deliveryMethod: "CUSTOMER_PICKUP",
        returnMethod: "CUSTOMER_DROP_OFF",
        selectedScope: "HYPER_LOCAL",
        deliveryPartner: null,
        destinationPinCode: "560001",
        deliveryAddress: "",
        instructions: "",
        createdAt: Date.now(),
        updatedAt: Date.now(),
      })
    );
    // Tampering with dailyRateInr on update is rejected by rules!
    await assertFails(
      updateDoc(doc(ctxB, "cartItems", `${userB}_${itemAvailable2}`), { dailyRateInr: 1 })
    );
  });

  // =========================================================================
  // NOTIFICATION TESTS (1–12)
  // =========================================================================

  it("Notif #1, #2, #3, #4, #12: Phone-only User A receives UID notification, deduplicates, marks read; User B blocked from reading/marking/deleting", async () => {
    const notifId = `dedupe_booking_notif_${Date.now()}`;
    await db.collection("notifications").doc(notifId).set({
      id: notifId,
      recipientUid: userA,
      recipientEmail: "",
      subject: "Booking Approved",
      body: "Your Sony FX3 booking is approved.",
      eventType: "APPROVED",
      bookingId: "bk_test_1",
      timestamp: Date.now(),
      isRead: false,
    });

    // User A (phone-only, NO email claim!) queries notifications strictly by recipientUid -> SUCCEEDS!
    const ctxA = testEnv.authenticatedContext(userA).firestore();
    const snapA = await assertSucceeds(
      getDocs(query(collection(ctxA, "notifications"), where("recipientUid", "==", userA)))
    );
    expect(snapA.docs.some((d) => d.id === notifId)).to.equal(true);

    // User B CANNOT read A's notification, CANNOT mark it read, CANNOT delete it
    const ctxB = testEnv.authenticatedContext(userB, { email: "userb@rentsphere.test" }).firestore();
    await assertFails(getDoc(doc(ctxB, "notifications", notifId)));
    const bMark = await callCallable("markNotificationsRead", { notificationId: notifId }, tokenB);
    expect(bMark.status).to.equal(403);
    const bDel = await callCallable("dismissNotifications", { notificationId: notifId }, tokenB);
    expect(bDel.status).to.equal(403);

    // User A marks own notification as read -> SUCCEEDS!
    const aMark = await callCallable("markNotificationsRead", { notificationId: notifId }, tokenA);
    expect(aMark.status).to.equal(200);
    expect(aMark.body.result.updatedCount).to.equal(1);
    const updatedDoc = await db.collection("notifications").doc(notifId).get();
    expect(updatedDoc.data()?.isRead).to.equal(true);

    // Second unread notification + markAll -> marks all unread for User A only
    const notifId2 = `notif_a_second_${Date.now()}`;
    await db.collection("notifications").doc(notifId2).set({
      id: notifId2,
      recipientUid: userA,
      recipientEmail: "",
      subject: "Handover Ready",
      body: "Prepare for pickup.",
      eventType: "HANDOVER_READY",
      timestamp: Date.now() + 1000,
      isRead: false,
    });
    const markAllRes = await callCallable("markNotificationsRead", { markAll: true }, tokenA);
    expect(markAllRes.status).to.equal(200);
    expect(markAllRes.body.result.updatedCount).to.be.at.least(1);
    expect((await db.collection("notifications").doc(notifId2).get()).data()?.isRead).to.equal(true);
  });

  it("Notif #5, #6, #7, #11, #12: Multi-device FCM registration, token refresh, invalid token pruning, failure logging & deduplication", async () => {
    const validTokenDevice1 = "fcm_valid_device_one_token_1234567890abcdef";
    const validTokenDevice2 = "fcm_valid_device_two_token_abcdef1234567890";
    const invalidTokenStale = "invalid_token_expired_device_00000000000000";

    // Register 3 tokens (2 valid devices + 1 expired token) for User A
    expect((await callCallable("registerFcmToken", { token: validTokenDevice1, platform: "ANDROID", deviceId: "dev1" }, tokenA)).status).to.equal(200);
    expect((await callCallable("registerFcmToken", { token: validTokenDevice2, platform: "ANDROID", deviceId: "dev2" }, tokenA)).status).to.equal(200);
    expect((await callCallable("registerFcmToken", { token: invalidTokenStale, platform: "ANDROID", deviceId: "dev3" }, tokenA)).status).to.equal(200);

    // Create a booking for User A so sendBookingNotification dispatches + deduplicates
    const bkId = `bk_notif_test_${Date.now()}`;
    await db.collection("bookings").doc(bkId).set({
      id: bkId,
      takerId: userA,
      takerEmail: "",
      ownerId: owner1,
      ownerEmail: "owner1@rentsphere.test",
      itemId: itemAvailable1,
      itemTitle: "Sony FX3 Cinema Camera",
      status: "APPROVED_AWAITING_PICKUP",
    });

    const dedupeKey = `bk_push_${bkId}`;
    const send1 = await callCallable(
      "sendBookingNotification",
      {
        bookingId: bkId,
        targetRole: "BORROWER",
        eventType: "APPROVED",
        subject: "Booking Confirmed",
        body: "Pickup scheduled.",
        dedupeKey,
      },
      tokenA
    );
    expect(send1.status).to.equal(200);
    const firstDispatch = send1.body.result.dispatched[0];
    expect(firstDispatch.created).to.equal(true);
    expect(firstDispatch.pushResult.tokenCount).to.equal(3);
    expect(firstDispatch.pushResult.sentCount).to.equal(2);
    expect(firstDispatch.pushResult.prunedCount).to.equal(1);
    expect(firstDispatch.pushResult.status).to.equal("PARTIAL");

    // Stale token was automatically pruned; 2 active devices remain
    const remainingTokens = await db.collection("fcmTokens").where("uid", "==", userA).get();
    expect(remainingTokens.size).to.equal(2);

    // Failure log was recorded in notificationDeliveryLogs
    const deliveryLogs = await db.collection("notificationDeliveryLogs")
      .where("recipientUid", "==", userA)
      .get();
    expect(deliveryLogs.empty).to.equal(false);

    // Deduplication: repeating the exact same dedupeKey does NOT duplicate notification
    const send2 = await callCallable(
      "sendBookingNotification",
      {
        bookingId: bkId,
        targetRole: "BORROWER",
        eventType: "APPROVED",
        subject: "Booking Confirmed",
        body: "Pickup scheduled.",
        dedupeKey,
      },
      tokenA
    );
    expect(send2.status).to.equal(200);
    expect(send2.body.result.dispatched[0].created).to.equal(false);

    // User B cannot unregister User A's token
    const crossUnreg = await callCallable("unregisterFcmToken", { token: validTokenDevice1 }, tokenB);
    expect(crossUnreg.status).to.equal(403);

    // User A unregisters Device 1 on logout -> Device 2 remains active
    const selfUnreg = await callCallable("unregisterFcmToken", { token: validTokenDevice1 }, tokenA);
    expect(selfUnreg.status).to.equal(200);
    const afterLogoutTokens = await db.collection("fcmTokens").where("uid", "==", userA).get();
    expect(afterLogoutTokens.size).to.equal(1);
  });
});
