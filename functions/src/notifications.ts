import * as admin from "firebase-admin";
import * as crypto from "crypto";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import { onSchedule } from "firebase-functions/v2/scheduler";
import { onDocumentCreated } from "firebase-functions/v2/firestore";
import { ENFORCE_APP_CHECK } from "./appCheckConfig";

function getDb() {
  if (admin.apps.length === 0) {
    admin.initializeApp();
  }
  return admin.firestore();
}

const FCM_TOKENS_COLLECTION = "fcmTokens";
const NOTIFICATIONS_COLLECTION = "notifications";
const USERS_COLLECTION = "users";
const ADMIN_USERS_COLLECTION = "adminUsers";
const BOOKINGS_COLLECTION = "bookings";
const HANDOVER_CHALLENGES_COLLECTION = "handoverChallenges";
const RETURN_CHALLENGES_COLLECTION = "returnChallenges";
const REFUNDS_COLLECTION = "refunds";
const OWNER_SETTLEMENTS_COLLECTION = "ownerSettlements";

function requireUid(request: any): string {
  if (!request.auth?.uid) {
    throw new HttpsError("unauthenticated", "Authentication required.");
  }
  return String(request.auth.uid);
}

async function isActiveAdmin(request: any): Promise<boolean> {
  if (!request.auth?.uid) return false;
  const token = request.auth.token || {};
  const hasClaim = token.admin === true || token.superAdmin === true || token.role === "super_admin";
  if (!hasClaim) return false;
  const snap = await getDb().collection(ADMIN_USERS_COLLECTION).doc(String(request.auth.uid)).get();
  return snap.exists && snap.data()?.status === "ACTIVE";
}

function tokenDocId(token: string): string {
  return crypto.createHash("sha256").update(token.trim()).digest("hex").slice(0, 32);
}

/**
 * Strip sensitive OTP codes, identity document numbers, and payment secrets
 * so they can NEVER leak via push notifications or notification history.
 */
export function sanitizeNotificationContent(raw: string): string {
  if (!raw || typeof raw !== "string") return "";
  let clean = raw;
  // Redact explicit OTP / PIN / verification codes (4-8 digits)
  clean = clean.replace(/\b(otp|pin|passcode|verification\s*code)\s*[:#=-]?\s*\d{4,8}\b/gi, "$1: [REDACTED]");
  // Redact 12-digit Aadhaar-like numbers (with optional spaces/dashes)
  clean = clean.replace(/\b\d{4}[\s-]?\d{4}[\s-]?\d{4}\b/g, "[ID-REDACTED]");
  // Redact Indian PAN format (ABCDE1234F)
  clean = clean.replace(/\b[A-Z]{5}\d{4}[A-Z]\b/g, "[ID-REDACTED]");
  // Redact payment/API secret keys
  clean = clean.replace(/\b(rzp_live_|rzp_test_|sk_live_|sk_test_)[A-Za-z0-9_]+\b/gi, "[SECRET-REDACTED]");
  return clean.trim();
}

function isNotificationAllowedByPrefs(
  prefs: Record<string, any> | undefined,
  eventType: string
): boolean {
  if (!prefs || typeof prefs !== "object") return true;
  const upper = eventType.toUpperCase();
  if (upper.includes("BOOK") && prefs.booked === false) return false;
  if (upper.includes("APPROV") && prefs.approved === false) return false;
  if ((upper.includes("DELIVER") || upper.includes("HANDOVER")) && prefs.delivered === false) return false;
  if ((upper.includes("REJECT") || upper.includes("DECLIN")) && prefs.rejected === false) return false;
  return true;
}

async function deliverFcmPushToUid(params: {
  recipientUid: string;
  title: string;
  body: string;
  eventType: string;
  bookingId?: string;
  relatedEntityType?: string;
  relatedEntityId?: string;
  actionType?: string;
  targetRole?: string;
  notificationId?: string;
}): Promise<{
  attempted: boolean;
  status: "SENT" | "PARTIAL" | "FAILED" | "NO_TOKENS" | "SUPPRESSED_BY_PREFS";
  tokenCount: number;
  sentCount: number;
  failedCount: number;
  prunedCount: number;
  errorMessage?: string;
}> {
  const db = getDb();
  if (!params.recipientUid) {
    return { attempted: false, status: "NO_TOKENS", tokenCount: 0, sentCount: 0, failedCount: 0, prunedCount: 0 };
  }

  const [userDoc, tokensSnap] = await Promise.all([
    db.collection(USERS_COLLECTION).doc(params.recipientUid).get(),
    db.collection(FCM_TOKENS_COLLECTION)
      .where("uid", "==", params.recipientUid)
      .where("isActive", "==", true)
      .get(),
  ]);

  if (userDoc.exists) {
    const prefs = userDoc.data()?.notificationPreferences as Record<string, any> | undefined;
    if (!isNotificationAllowedByPrefs(prefs, params.eventType)) {
      return {
        attempted: false,
        status: "SUPPRESSED_BY_PREFS",
        tokenCount: tokensSnap.size,
        sentCount: 0,
        failedCount: 0,
        prunedCount: 0,
      };
    }
  }

  if (tokensSnap.empty) {
    return { attempted: false, status: "NO_TOKENS", tokenCount: 0, sentCount: 0, failedCount: 0, prunedCount: 0 };
  }

  const tokens = tokensSnap.docs.map((d) => String(d.data().token || "")).filter(Boolean);
  if (tokens.length === 0) {
    return { attempted: false, status: "NO_TOKENS", tokenCount: 0, sentCount: 0, failedCount: 0, prunedCount: 0 };
  }

  // In Firebase Functions Emulator, simulate multi-device dispatch while honoring invalid-token markers for tests
  if (process.env.FUNCTIONS_EMULATOR === "true") {
    let prunedCount = 0;
    let sentCount = 0;
    let failedCount = 0;
    const staleDeletes: Promise<any>[] = [];
    tokensSnap.docs.forEach((docSnap) => {
      const tok = String(docSnap.data().token || "");
      if (tok.startsWith("invalid_token_") || tok.includes("EXPIRED_TOKEN")) {
        prunedCount += 1;
        failedCount += 1;
        staleDeletes.push(docSnap.ref.delete());
      } else {
        sentCount += 1;
      }
    });
    if (staleDeletes.length > 0) {
      await Promise.all(staleDeletes);
    }
    const status = sentCount === tokens.length ? "SENT" : (sentCount > 0 ? "PARTIAL" : "FAILED");
    if (failedCount > 0) {
      await db.collection("notificationDeliveryLogs").add({
        notificationId: params.notificationId || "",
        recipientUid: params.recipientUid,
        eventType: params.eventType,
        status,
        tokenCount: tokens.length,
        sentCount,
        failedCount,
        prunedCount,
        errorMessage: "Pruned invalid/expired FCM token(s)",
        createdAt: Date.now(),
      });
    }
    return { attempted: true, status, tokenCount: tokens.length, sentCount, failedCount, prunedCount };
  }

  const safeTitle = sanitizeNotificationContent(params.title).slice(0, 120);
  const safeBody = sanitizeNotificationContent(params.body).slice(0, 500);

  try {
    const response = await admin.messaging().sendEachForMulticast({
      tokens,
      notification: {
        title: safeTitle,
        body: safeBody,
      },
      data: {
        notificationId: params.notificationId || "",
        title: safeTitle,
        body: safeBody,
        eventType: params.eventType,
        bookingId: params.bookingId || "",
        relatedEntityType: params.relatedEntityType || "",
        relatedEntityId: params.relatedEntityId || params.bookingId || "",
        actionType: params.actionType || "",
        targetRole: params.targetRole || "",
      },
      android: {
        priority: "high",
        notification: {
          channelId: "rentsphere_device_alerts",
        },
      },
    });

    let prunedCount = 0;
    const errorCodes: string[] = [];
    const staleDeletes: Promise<any>[] = [];
    response.responses.forEach((resp, idx) => {
      if (!resp.success) {
        const code = resp.error?.code || "unknown";
        errorCodes.push(code);
        if (
          code === "messaging/registration-token-not-registered" ||
          code === "messaging/invalid-registration-token"
        ) {
          prunedCount += 1;
          staleDeletes.push(tokensSnap.docs[idx].ref.delete());
        }
      }
    });
    if (staleDeletes.length > 0) {
      await Promise.all(staleDeletes);
    }

    const failedCount = response.failureCount;
    const status =
      failedCount === 0 ? "SENT" : (response.successCount > 0 ? "PARTIAL" : "FAILED");

    if (failedCount > 0) {
      await db.collection("notificationDeliveryLogs").add({
        notificationId: params.notificationId || "",
        recipientUid: params.recipientUid,
        eventType: params.eventType,
        status,
        tokenCount: tokens.length,
        sentCount: response.successCount,
        failedCount,
        prunedCount,
        errorMessage: errorCodes.slice(0, 5).join(", "),
        createdAt: Date.now(),
      });
    }

    return {
      attempted: true,
      status,
      tokenCount: tokens.length,
      sentCount: response.successCount,
      failedCount,
      prunedCount,
      ...(errorCodes.length > 0 ? { errorMessage: errorCodes.slice(0, 3).join(", ") } : {}),
    };
  } catch (err: any) {
    const errorMessage = String(err?.message || "FCM dispatch error").slice(0, 300);
    console.error("FCM multicast dispatch failed:", errorMessage);
    await db.collection("notificationDeliveryLogs").add({
      notificationId: params.notificationId || "",
      recipientUid: params.recipientUid,
      eventType: params.eventType,
      status: "FAILED",
      tokenCount: tokens.length,
      sentCount: 0,
      failedCount: tokens.length,
      prunedCount: 0,
      errorMessage,
      createdAt: Date.now(),
    }).catch(() => {});
    return {
      attempted: true,
      status: "FAILED",
      tokenCount: tokens.length,
      sentCount: 0,
      failedCount: tokens.length,
      prunedCount: 0,
      errorMessage,
    };
  }
}

export async function createAndDispatchNotification(params: {
  recipientUid: string;
  recipientEmail?: string;
  subject: string;
  body: string;
  eventType: string;
  bookingId?: string;
  relatedEntityType?: string;
  relatedEntityId?: string;
  actionType?: string;
  targetRole?: string;
  dedupeKey?: string;
}): Promise<{ created: boolean; notificationId: string; pushResult?: any }> {
  const db = getDb();
  const safeSubject = sanitizeNotificationContent(params.subject).slice(0, 160);
  const safeBody = sanitizeNotificationContent(params.body).slice(0, 1000);
  const now = Date.now();
  const effectiveEntityId = params.relatedEntityId || params.bookingId || "";
  const effectiveEntityType = params.relatedEntityType || (params.bookingId ? "BOOKING" : "");

  const docRef = params.dedupeKey
    ? db.collection(NOTIFICATIONS_COLLECTION).doc(params.dedupeKey)
    : db.collection(NOTIFICATIONS_COLLECTION).doc();

  const created = await db.runTransaction(async (tx) => {
    if (params.dedupeKey) {
      const existing = await tx.get(docRef);
      if (existing.exists) return false;
    }
    tx.set(docRef, {
      id: docRef.id,
      recipientUid: params.recipientUid,
      recipientEmail: (params.recipientEmail || "").trim().toLowerCase(),
      subject: safeSubject,
      body: safeBody,
      eventType: params.eventType,
      ...(params.bookingId ? { bookingId: params.bookingId } : {}),
      ...(effectiveEntityType ? { relatedEntityType: effectiveEntityType } : {}),
      ...(effectiveEntityId ? { relatedEntityId: effectiveEntityId } : {}),
      ...(params.actionType ? { actionType: params.actionType } : {}),
      ...(params.targetRole ? { targetRole: params.targetRole } : {}),
      pushDispatched: true,
      timestamp: now,
      isRead: false,
    });
    return true;
  });

  if (!created) {
    return { created: false, notificationId: docRef.id };
  }

  const pushResult = await deliverFcmPushToUid({
    recipientUid: params.recipientUid,
    title: safeSubject,
    body: safeBody,
    eventType: params.eventType,
    bookingId: params.bookingId,
    relatedEntityType: effectiveEntityType,
    relatedEntityId: effectiveEntityId,
    actionType: params.actionType,
    targetRole: params.targetRole,
    notificationId: docRef.id,
  });

  await docRef.update({
    pushDeliveryStatus: pushResult.status,
    pushTokenCount: pushResult.tokenCount,
    pushSentCount: pushResult.sentCount,
    pushAttemptedAt: Date.now(),
    ...(pushResult.errorMessage ? { pushError: pushResult.errorMessage } : {}),
  }).catch(() => {});

  return { created: true, notificationId: docRef.id, pushResult };
}

// =========================================================================
// 1b. MARK IN-APP NOTIFICATIONS AS READ (RECIPIENT-VERIFIED)
// =========================================================================

export const markNotificationsRead = onCall({ enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" }, async (request) => {
  const callerUid = requireUid(request);
  const notificationId = typeof request.data?.notificationId === "string"
    ? request.data.notificationId.trim()
    : "";
  const markAll = request.data?.markAll === true;

  if (!markAll && !notificationId) {
    throw new HttpsError("invalid-argument", "Provide notificationId or markAll=true.");
  }

  const db = getDb();
  const now = Date.now();

  if (notificationId) {
    const ref = db.collection(NOTIFICATIONS_COLLECTION).doc(notificationId);
    const snap = await ref.get();
    if (!snap.exists) {
      return { success: true, updatedCount: 0 };
    }
    const n = snap.data()!;
    if (String(n.recipientUid || "") !== callerUid) {
      throw new HttpsError("permission-denied", "Cannot mark another user's notification as read.");
    }
    if (n.isRead === true) {
      return { success: true, updatedCount: 0 };
    }
    await ref.update({ isRead: true, readAt: now });
    return { success: true, updatedCount: 1 };
  }

  const unreadSnap = await db.collection(NOTIFICATIONS_COLLECTION)
    .where("recipientUid", "==", callerUid)
    .where("isRead", "==", false)
    .limit(200)
    .get();

  if (unreadSnap.empty) {
    return { success: true, updatedCount: 0 };
  }

  const batch = db.batch();
  unreadSnap.docs.forEach((d) => batch.update(d.ref, { isRead: true, readAt: now }));
  await batch.commit();
  return { success: true, updatedCount: unreadSnap.size };
});

// =========================================================================
// 1. FCM DEVICE TOKEN REGISTRATION & REMOVAL
// =========================================================================

export const registerFcmToken = onCall({ enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" }, async (request) => {
  const callerUid = requireUid(request);
  const token = typeof request.data?.token === "string" ? request.data.token.trim() : "";
  if (token.length < 20 || token.length > 4096) {
    throw new HttpsError("invalid-argument", "A valid FCM device token is required.");
  }
  const platform = typeof request.data?.platform === "string" && request.data.platform.trim()
    ? request.data.platform.trim().toUpperCase()
    : "ANDROID";
  const deviceId = typeof request.data?.deviceId === "string" ? request.data.deviceId.trim().slice(0, 128) : "";

  const db = getDb();
  const docId = tokenDocId(token);
  const now = Date.now();

  await db.collection(FCM_TOKENS_COLLECTION).doc(docId).set(
    {
      id: docId,
      uid: callerUid,
      token,
      platform,
      deviceId,
      isActive: true,
      updatedAt: now,
      createdAt: now,
    },
    { merge: true }
  );

  return { success: true, tokenId: docId, uid: callerUid };
});

export const unregisterFcmToken = onCall({ enforceAppCheck: ENFORCE_APP_CHECK, invoker: "public" }, async (request) => {
  const callerUid = requireUid(request);
  const token = typeof request.data?.token === "string" ? request.data.token.trim() : "";
  const clearAll = request.data?.clearAll === true;
  const db = getDb();

  if (clearAll) {
    const snap = await db.collection(FCM_TOKENS_COLLECTION).where("uid", "==", callerUid).get();
    if (!snap.empty) {
      const batch = db.batch();
      snap.docs.forEach((d) => batch.delete(d.ref));
      await batch.commit();
    }
    return { success: true, removedCount: snap.size };
  }

  if (!token) {
    throw new HttpsError("invalid-argument", "token or clearAll=true is required.");
  }

  const docId = tokenDocId(token);
  const ref = db.collection(FCM_TOKENS_COLLECTION).doc(docId);
  const snap = await ref.get();
  if (!snap.exists) {
    return { success: true, removedCount: 0 };
  }
  if (snap.data()?.uid !== callerUid) {
    throw new HttpsError("permission-denied", "Cannot unregister an FCM token owned by another account.");
  }
  await ref.delete();
  return { success: true, removedCount: 1 };
});

// =========================================================================
// 2. FIRESTORE TRIGGER: DISPATCH FCM PUSH FOR ALL BACKEND NOTIFICATIONS
// =========================================================================

export const onNotificationCreated = onDocumentCreated(
  `${NOTIFICATIONS_COLLECTION}/{notificationId}`,
  async (event) => {
    const data = event.data?.data();
    if (!data || data.pushDispatched === true) return;
    const recipientUid = typeof data.recipientUid === "string" ? data.recipientUid.trim() : "";
    if (!recipientUid) return;

    const safeTitle = sanitizeNotificationContent(String(data.subject || "RentSphere Update"));
    const safeBody = sanitizeNotificationContent(String(data.body || ""));

    const pushResult = await deliverFcmPushToUid({
      recipientUid,
      title: safeTitle,
      body: safeBody,
      eventType: String(data.eventType || "GENERAL"),
      bookingId: typeof data.bookingId === "string" ? data.bookingId : undefined,
      relatedEntityType: typeof data.relatedEntityType === "string" ? data.relatedEntityType : undefined,
      relatedEntityId: typeof data.relatedEntityId === "string" ? data.relatedEntityId : undefined,
      actionType: typeof data.actionType === "string" ? data.actionType : undefined,
      targetRole: typeof data.targetRole === "string" ? data.targetRole : undefined,
      notificationId: event.params.notificationId,
    });

    await event.data?.ref.update({
      subject: safeTitle,
      body: safeBody,
      pushDispatched: true,
      pushDeliveryStatus: pushResult.status,
      pushTokenCount: pushResult.tokenCount,
      pushSentCount: pushResult.sentCount,
      pushAttemptedAt: Date.now(),
      ...(pushResult.errorMessage ? { pushError: pushResult.errorMessage } : {}),
    });
  }
);

// =========================================================================
// 3. NOTIFICATION CALLABLES (BOOKING, PAYMENT, RETURN, OVERDUE, REFUND)
// =========================================================================

async function verifyBookingNotificationAccess(request: any, bookingId: string, ownerOrAdminOnly: boolean) {
  const callerUid = requireUid(request);
  const db = getDb();
  const bDoc = await db.collection(BOOKINGS_COLLECTION).doc(bookingId).get();
  if (!bDoc.exists) throw new HttpsError("not-found", "Booking not found.");
  const booking = bDoc.data()!;
  const adminFlag = await isActiveAdmin(request);

  if (ownerOrAdminOnly) {
    if (booking.ownerId !== callerUid && !adminFlag) {
      throw new HttpsError("permission-denied", "Only the owner or an active admin can send this notification.");
    }
  } else {
    if (booking.takerId !== callerUid && booking.ownerId !== callerUid && !adminFlag) {
      throw new HttpsError("permission-denied", "Only booking participants or an active admin can trigger this notification.");
    }
  }
  return { callerUid, booking };
}

export const sendBookingNotification = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const bookingId = typeof request.data?.bookingId === "string" ? request.data.bookingId.trim() : "";
  if (!bookingId) throw new HttpsError("invalid-argument", "bookingId is required.");
  const { booking } = await verifyBookingNotificationAccess(request, bookingId, false);

  const eventType = typeof request.data?.eventType === "string" && request.data.eventType.trim()
    ? request.data.eventType.trim().toUpperCase()
    : "BOOKING_UPDATE";
  const subject = typeof request.data?.subject === "string" && request.data.subject.trim()
    ? request.data.subject.trim()
    : `Booking Update: ${booking.itemTitle || bookingId}`;
  const body = typeof request.data?.body === "string" && request.data.body.trim()
    ? request.data.body.trim()
    : `Status is now ${booking.status}.`;
  const targetRole = typeof request.data?.targetRole === "string" ? request.data.targetRole.toUpperCase() : "BOTH";
  const dedupeKeyBase = typeof request.data?.dedupeKey === "string" ? request.data.dedupeKey.trim() : "";

  const results: any[] = [];
  if (targetRole === "BOTH" || targetRole === "BORROWER" || targetRole === "TAKER") {
    results.push(
      await createAndDispatchNotification({
        recipientUid: booking.takerId,
        recipientEmail: booking.takerEmail,
        subject,
        body,
        eventType,
        bookingId,
        dedupeKey: dedupeKeyBase ? `${dedupeKeyBase}_taker` : undefined,
      })
    );
  }
  if (targetRole === "BOTH" || targetRole === "OWNER" || targetRole === "RENTER") {
    results.push(
      await createAndDispatchNotification({
        recipientUid: booking.ownerId,
        recipientEmail: booking.ownerEmail,
        subject,
        body,
        eventType,
        bookingId,
        dedupeKey: dedupeKeyBase ? `${dedupeKeyBase}_owner` : undefined,
      })
    );
  }
  return { success: true, dispatched: results };
});

export const sendPaymentNotification = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const bookingId = typeof request.data?.bookingId === "string" ? request.data.bookingId.trim() : "";
  if (!bookingId) throw new HttpsError("invalid-argument", "bookingId is required.");
  const { booking } = await verifyBookingNotificationAccess(request, bookingId, false);

  const status = typeof request.data?.paymentStatus === "string" ? request.data.paymentStatus.trim().toUpperCase() : "UPDATED";
  const dedupeKey = typeof request.data?.dedupeKey === "string" ? request.data.dedupeKey.trim() : "";

  const res = await createAndDispatchNotification({
    recipientUid: booking.takerId,
    recipientEmail: booking.takerEmail,
    subject: `Payment ${status}: ${booking.itemTitle || bookingId}`,
    body: `Payment status for booking #${bookingId.slice(0, 8)} is ${status}.`,
    eventType: "PAYMENT_UPDATE",
    bookingId,
    dedupeKey: dedupeKey || undefined,
  });
  return { success: true, ...res };
});

export const sendReturnReminder = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const bookingId = typeof request.data?.bookingId === "string" ? request.data.bookingId.trim() : "";
  if (!bookingId) throw new HttpsError("invalid-argument", "bookingId is required.");
  const { booking } = await verifyBookingNotificationAccess(request, bookingId, true);

  if (booking.status !== "ACTIVE_IN_USE") {
    throw new HttpsError("failed-precondition", "Return reminders apply only to ACTIVE_IN_USE bookings.");
  }
  const dayKey = new Date().toISOString().slice(0, 10);
  const res = await createAndDispatchNotification({
    recipientUid: booking.takerId,
    recipientEmail: booking.takerEmail,
    subject: `Return Reminder: ${booking.itemTitle || bookingId}`,
    body: `Your rental for "${booking.itemTitle || bookingId}" is approaching its return due time. Please initiate return in the app.`,
    eventType: "RETURN_REMINDER",
    bookingId,
    dedupeKey: `ret_rem_${bookingId}_${dayKey}`,
  });
  return { success: true, ...res };
});

export const sendOverdueNotification = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const bookingId = typeof request.data?.bookingId === "string" ? request.data.bookingId.trim() : "";
  if (!bookingId) throw new HttpsError("invalid-argument", "bookingId is required.");
  const { booking } = await verifyBookingNotificationAccess(request, bookingId, true);

  if (booking.status !== "ACTIVE_IN_USE") {
    throw new HttpsError("failed-precondition", "Overdue alerts apply only to ACTIVE_IN_USE bookings.");
  }
  const dayKey = new Date().toISOString().slice(0, 10);
  const [borrowerRes, ownerRes] = await Promise.all([
    createAndDispatchNotification({
      recipientUid: booking.takerId,
      recipientEmail: booking.takerEmail,
      subject: `Overdue Rental Alert: ${booking.itemTitle || bookingId}`,
      body: `Your rental for "${booking.itemTitle || bookingId}" is past its due time. Return immediately to avoid extra late fees.`,
      eventType: "OVERDUE_ALERT",
      bookingId,
      dedupeKey: `overdue_${bookingId}_${dayKey}_taker`,
    }),
    createAndDispatchNotification({
      recipientUid: booking.ownerId,
      recipientEmail: booking.ownerEmail,
      subject: `Overdue Asset Notice: ${booking.itemTitle || bookingId}`,
      body: `Rental for "${booking.itemTitle || bookingId}" has passed its return due date. Overdue monitoring is active.`,
      eventType: "OVERDUE_ALERT",
      bookingId,
      dedupeKey: `overdue_${bookingId}_${dayKey}_owner`,
    }),
  ]);
  return { success: true, borrower: borrowerRes, owner: ownerRes };
});

export const sendRefundNotification = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  const bookingId = typeof request.data?.bookingId === "string" ? request.data.bookingId.trim() : "";
  if (!bookingId) throw new HttpsError("invalid-argument", "bookingId is required.");
  const { booking } = await verifyBookingNotificationAccess(request, bookingId, true);

  const refundStatus = typeof request.data?.refundStatus === "string" ? request.data.refundStatus.trim().toUpperCase() : "PROCESSED";
  const amountPaise = Math.max(0, Math.floor(Number(request.data?.amountPaise ?? booking.refundedDepositPaise ?? 0)));
  const dedupeKey = typeof request.data?.dedupeKey === "string" ? request.data.dedupeKey.trim() : "";

  const res = await createAndDispatchNotification({
    recipientUid: booking.takerId,
    recipientEmail: booking.takerEmail,
    subject: `Deposit Refund ${refundStatus}`,
    body: `Deposit refund of ₹${Math.round(amountPaise / 100)} for "${booking.itemTitle || bookingId}" is ${refundStatus}.`,
    eventType: "REFUND_UPDATE",
    bookingId,
    dedupeKey: dedupeKey || undefined,
  });
  return { success: true, ...res };
});

// =========================================================================
// 4. SCHEDULED BACKGROUND OPERATIONS (CLOUD SCHEDULER + ADMIN RUNNER)
// =========================================================================

export async function runScheduledRentalTasksEngine(): Promise<{
  handoverRemindersSent: number;
  returnRemindersSent: number;
  overdueAlertsSent: number;
  expiredChallengesCleaned: number;
  stalePendingRefundsFound: number;
  stalePendingSettlementsFound: number;
  executedAt: number;
}> {
  const db = getDb();
  const now = Date.now();
  const dayKey = new Date(now).toISOString().slice(0, 10);
  const sixHoursMs = 6 * 3600_000;
  const twentyFourHoursMs = 24 * 3600_000;

  let handoverRemindersSent = 0;
  let returnRemindersSent = 0;
  let overdueAlertsSent = 0;
  let expiredChallengesCleaned = 0;

  // A. Handover reminders for approved bookings starting within 6 hours
  const pickupSnap = await db
    .collection(BOOKINGS_COLLECTION)
    .where("status", "in", ["APPROVED_AWAITING_PICKUP", "READY_FOR_HANDOVER"])
    .limit(100)
    .get();

  for (const doc of pickupSnap.docs) {
    const b = doc.data();
    const startAt = Number(b.requestedStartAt || b.requestedStartTimestamp || 0);
    if (startAt > 0 && startAt - now <= sixHoursMs && startAt - now >= -sixHoursMs) {
      const [tRes, oRes] = await Promise.all([
        createAndDispatchNotification({
          recipientUid: b.takerId,
          recipientEmail: b.takerEmail,
          subject: `Upcoming Pickup Handover: ${b.itemTitle || doc.id}`,
          body: `Your pickup handover for "${b.itemTitle || doc.id}" is coming up. Generate your secure OTP/QR challenge at physical meetup.`,
          eventType: "HANDOVER_REMINDER",
          bookingId: doc.id,
          dedupeKey: `sched_handover_${doc.id}_${dayKey}_taker`,
        }),
        createAndDispatchNotification({
          recipientUid: b.ownerId,
          recipientEmail: b.ownerEmail,
          subject: `Upcoming Handover: ${b.itemTitle || doc.id}`,
          body: `Scheduled handover for "${b.itemTitle || doc.id}" is approaching. Inspect the item and verify borrower's OTP/QR at handover.`,
          eventType: "HANDOVER_REMINDER",
          bookingId: doc.id,
          dedupeKey: `sched_handover_${doc.id}_${dayKey}_owner`,
        }),
      ]);
      if (tRes.created) handoverRemindersSent += 1;
      if (oRes.created) handoverRemindersSent += 1;
    }
  }

  // B. Return due reminders (within 24h) & Overdue monitoring (past rentalDueAt)
  const activeSnap = await db
    .collection(BOOKINGS_COLLECTION)
    .where("status", "==", "ACTIVE_IN_USE")
    .limit(200)
    .get();

  for (const doc of activeSnap.docs) {
    const b = doc.data();
    const dueAt = Number(b.rentalDueAt || b.rentalEndTimestamp || 0);
    if (dueAt <= 0) continue;

    if (dueAt < now) {
      // Overdue rental
      const [tRes, oRes] = await Promise.all([
        createAndDispatchNotification({
          recipientUid: b.takerId,
          recipientEmail: b.takerEmail,
          subject: `Overdue Rental Notice: ${b.itemTitle || doc.id}`,
          body: `Your rental for "${b.itemTitle || doc.id}" is overdue. Please initiate return immediately to limit overdue charges.`,
          eventType: "OVERDUE_ALERT",
          bookingId: doc.id,
          dedupeKey: `sched_overdue_${doc.id}_${dayKey}_taker`,
        }),
        createAndDispatchNotification({
          recipientUid: b.ownerId,
          recipientEmail: b.ownerEmail,
          subject: `Asset Overdue Alert: ${b.itemTitle || doc.id}`,
          body: `Booking for "${b.itemTitle || doc.id}" is past its due time. Track return status in Renter Studio.`,
          eventType: "OVERDUE_ALERT",
          bookingId: doc.id,
          dedupeKey: `sched_overdue_${doc.id}_${dayKey}_owner`,
        }),
      ]);
      if (tRes.created) overdueAlertsSent += 1;
      if (oRes.created) overdueAlertsSent += 1;

      if (!b.isOverdueFlagged) {
        await doc.ref.update({ isOverdueFlagged: true, overdueFlaggedAt: now, updatedAt: now });
      }
    } else if (dueAt - now <= twentyFourHoursMs) {
      // Return due within 24 hours
      const tRes = await createAndDispatchNotification({
        recipientUid: b.takerId,
        recipientEmail: b.takerEmail,
        subject: `Return Due Within 24 Hours: ${b.itemTitle || doc.id}`,
        body: `Your rental for "${b.itemTitle || doc.id}" is due soon. Schedule pickup or drop-off in the app to avoid late fees.`,
        eventType: "RETURN_REMINDER",
        bookingId: doc.id,
        dedupeKey: `sched_return_rem_${doc.id}_${dayKey}_taker`,
      });
      if (tRes.created) returnRemindersSent += 1;
    }
  }

  // C. Expired handover & return challenge cleanup (> 24h past expiry)
  const challengeCutoff = now - twentyFourHoursMs;
  const [expiredHandoverSnap, expiredReturnSnap] = await Promise.all([
    db.collection(HANDOVER_CHALLENGES_COLLECTION).where("expiresAt", "<=", challengeCutoff).limit(100).get(),
    db.collection(RETURN_CHALLENGES_COLLECTION).where("expiresAt", "<=", challengeCutoff).limit(100).get(),
  ]);

  if (!expiredHandoverSnap.empty || !expiredReturnSnap.empty) {
    const batch = db.batch();
    expiredHandoverSnap.docs.forEach((d) => {
      batch.delete(d.ref);
      expiredChallengesCleaned += 1;
    });
    expiredReturnSnap.docs.forEach((d) => {
      batch.delete(d.ref);
      expiredChallengesCleaned += 1;
    });
    await batch.commit();
  }

  // D. Pending refund & settlement reconciliation audit scan (> 24h pending)
  const staleCutoff = now - twentyFourHoursMs;
  const [staleRefundsSnap, staleSettlementsSnap] = await Promise.all([
    db.collection(REFUNDS_COLLECTION).where("status", "==", "PENDING").where("createdAt", "<=", staleCutoff).limit(50).get(),
    db.collection(OWNER_SETTLEMENTS_COLLECTION).where("status", "==", "PENDING").where("createdAt", "<=", staleCutoff).limit(50).get(),
  ]);

  if (!staleRefundsSnap.empty || !staleSettlementsSnap.empty) {
    const activeAdmins = await db.collection(ADMIN_USERS_COLLECTION).where("status", "==", "ACTIVE").limit(5).get();
    for (const admDoc of activeAdmins.docs) {
      const adm = admDoc.data();
      await createAndDispatchNotification({
        recipientUid: admDoc.id,
        recipientEmail: adm.email || "",
        subject: "Financial Reconciliation Attention Required",
        body: `Scheduled reconciliation scan found ${staleRefundsSnap.size} stale pending refund(s) and ${staleSettlementsSnap.size} stale pending owner settlement(s).`,
        eventType: "ADMIN_RECONCILIATION_ALERT",
        dedupeKey: `sched_reconcile_${dayKey}_${admDoc.id}`,
      });
    }
  }

  return {
    handoverRemindersSent,
    returnRemindersSent,
    overdueAlertsSent,
    expiredChallengesCleaned,
    stalePendingRefundsFound: staleRefundsSnap.size,
    stalePendingSettlementsFound: staleSettlementsSnap.size,
    executedAt: now,
  };
}

export const processScheduledRentalTasks = onSchedule("every 15 minutes", async () => {
  await runScheduledRentalTasksEngine();
});

export const runScheduledRentalTasksNow = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  requireUid(request);
  if (!(await isActiveAdmin(request))) {
    throw new HttpsError("permission-denied", "Only active administrators can manually trigger scheduled rental tasks.");
  }
  const summary = await runScheduledRentalTasksEngine();
  return { success: true, ...summary };
});
