import * as admin from "firebase-admin";
import { FieldValue } from "firebase-admin/firestore";
import * as crypto from "crypto";
import { onCall, onRequest, HttpsError } from "firebase-functions/v2/https";
import { ENFORCE_APP_CHECK } from "./appCheckConfig";
import { tryAutoAcceptCapturedBooking } from "./automation";

// Lazy getters so firebase-admin can be initialized by index.ts first
function getDb() {
  if (admin.apps.length === 0) {
    admin.initializeApp();
  }
  return admin.firestore();
}

const BOOKINGS_COLLECTION = "bookings";
const CHECKOUTS_COLLECTION = "checkouts";
const ITEMS_COLLECTION = "items";
const USERS_COLLECTION = "users";
const ADMIN_USERS_COLLECTION = "adminUsers";
const AUDIT_LOGS_COLLECTION = "adminAuditLogs";
const INVENTORY_RESERVATIONS_COLLECTION = "inventoryReservations";
const BOOKING_EVENTS_COLLECTION = "bookingEvents";
const PAYMENTS_COLLECTION = "payments";
const PAYMENT_EVENTS_COLLECTION = "paymentEvents";
const REFUNDS_COLLECTION = "refunds";
const SECURITY_DEPOSITS_COLLECTION = "securityDeposits";
const LEDGER_ENTRIES_COLLECTION = "ledgerEntries";
const OWNER_SETTLEMENTS_COLLECTION = "ownerSettlements";
const COD_COLLECTIONS_COLLECTION = "codCollections";
const NOTIFICATIONS_COLLECTION = "notifications";

export type PaymentLifecycleStatus =
  | "CREATED"
  | "PENDING"
  | "AUTHORIZED"
  | "CAPTURED"
  | "REFUND_PENDING"
  | "PARTIALLY_REFUNDED"
  | "REFUNDED"
  | "FAILED";

export type DepositMode = "AUTH_HOLD" | "COLLECTED_DEPOSIT" | "COD";

export interface ProviderOrderResult {
  gatewayOrderId: string;
  amountPaise: number;
  currency: "INR";
  status: string;
  raw?: Record<string, any>;
}

export interface ProviderPaymentStatusResult {
  gatewayPaymentId: string;
  gatewayOrderId: string;
  amountPaise: number;
  currency: string;
  method: string;
  status: string; // e.g. "created", "authorized", "captured", "refunded", "failed"
  captured: boolean;
  providerReference?: string;
}

export interface ProviderRefundResult {
  gatewayRefundId: string;
  gatewayPaymentId: string;
  amountPaise: number;
  currency: string;
  status: string; // "pending", "processed", "failed"
}

export interface ProviderSettlementResult {
  transferId: string;
  amountPaise: number;
  currency: string;
  status: string; // "pending", "processed", "settled", "failed"
  providerReference?: string;
}

export interface PaymentProviderAdapter {
  readonly providerName: "RAZORPAY";
  createOrder(input: {
    amountPaise: number;
    currency: "INR";
    receipt: string;
    notes: Record<string, string>;
  }): Promise<ProviderOrderResult>;
  verifyPaymentSignature(input: {
    gatewayOrderId: string;
    gatewayPaymentId: string;
    signature: string;
  }): boolean;
  verifyWebhookSignature(rawBody: Buffer | string, signatureHeader: string): boolean;
  fetchPaymentStatus(gatewayPaymentId: string): Promise<ProviderPaymentStatusResult>;
  createRefund(input: {
    gatewayPaymentId: string;
    amountPaise: number;
    idempotencyKey: string;
    notes?: Record<string, string>;
  }): Promise<ProviderRefundResult>;
  fetchRefundStatus(gatewayPaymentId: string, gatewayRefundId: string): Promise<ProviderRefundResult>;
  createSettlementTransfer(input: {
    linkedAccountId: string;
    amountPaise: number;
    currency: "INR";
    referenceId: string;
    notes?: Record<string, string>;
  }): Promise<ProviderSettlementResult>;
  fetchSettlementStatus(transferId: string): Promise<ProviderSettlementResult>;
}

function getRazorpayConfig() {
  const keyId = (process.env.RAZORPAY_KEY_ID || "").trim();
  const keySecret = (process.env.RAZORPAY_KEY_SECRET || "").trim();
  const webhookSecret = (process.env.RAZORPAY_WEBHOOK_SECRET || keySecret).trim();
  // Lock production base URL strictly to Razorpay HTTPS; allow local HTTP sandbox ONLY in emulator
  const isEmulator = process.env.FUNCTIONS_EMULATOR === "true";
  const customBase = (process.env.RAZORPAY_API_BASE_URL || "").trim();
  const apiBase = isEmulator && customBase ? customBase.replace(/\/+$/, "") : "https://api.razorpay.com/v1";
  return { keyId, keySecret, webhookSecret, apiBase };
}

function timingSafeHexEquals(expectedHex: string, actualHex: string): boolean {
  const cleanExpected = expectedHex.trim().toLowerCase();
  const cleanActual = actualHex.trim().toLowerCase();
  if (!cleanExpected || cleanExpected.length !== cleanActual.length) return false;
  try {
    return crypto.timingSafeEqual(Buffer.from(cleanExpected, "utf8"), Buffer.from(cleanActual, "utf8"));
  } catch {
    return false;
  }
}

export class RazorpayProviderAdapter implements PaymentProviderAdapter {
  readonly providerName = "RAZORPAY" as const;

  private async requestJson(
    method: "GET" | "POST",
    pathSuffix: string,
    body?: Record<string, any>
  ): Promise<any> {
    const { keyId, keySecret, apiBase } = getRazorpayConfig();
    if (!keyId || !keySecret) {
      throw new HttpsError(
        "failed-precondition",
        "Razorpay API credentials (RAZORPAY_KEY_ID / RAZORPAY_KEY_SECRET) are not configured on the backend."
      );
    }
    const authHeader = "Basic " + Buffer.from(`${keyId}:${keySecret}`).toString("base64");
    const resp = await fetch(`${apiBase}${pathSuffix}`, {
      method,
      headers: {
        Authorization: authHeader,
        "Content-Type": "application/json",
      },
      body: body ? JSON.stringify(body) : undefined,
    });
    const text = await resp.text();
    let json: any = {};
    try {
      json = text ? JSON.parse(text) : {};
    } catch {
      json = { rawText: text };
    }
    if (!resp.ok) {
      const desc = json?.error?.description || json?.message || `Gateway HTTP ${resp.status}`;
      throw new HttpsError("failed-precondition", `Payment provider error: ${desc}`);
    }
    return json;
  }

  async createOrder(input: {
    amountPaise: number;
    currency: "INR";
    receipt: string;
    notes: Record<string, string>;
  }): Promise<ProviderOrderResult> {
    const res = await this.requestJson("POST", "/orders", {
      amount: input.amountPaise,
      currency: input.currency,
      receipt: input.receipt,
      notes: input.notes,
      payment_capture: 1,
    });
    return {
      gatewayOrderId: String(res.id),
      amountPaise: Number(res.amount ?? input.amountPaise),
      currency: "INR",
      status: String(res.status || "created"),
      raw: res,
    };
  }

  verifyPaymentSignature(input: {
    gatewayOrderId: string;
    gatewayPaymentId: string;
    signature: string;
  }): boolean {
    const { keySecret } = getRazorpayConfig();
    if (!keySecret || !input.signature) return false;
    const expected = crypto
      .createHmac("sha256", keySecret)
      .update(`${input.gatewayOrderId}|${input.gatewayPaymentId}`)
      .digest("hex");
    return timingSafeHexEquals(expected, input.signature);
  }

  verifyWebhookSignature(rawBody: Buffer | string, signatureHeader: string): boolean {
    const { webhookSecret } = getRazorpayConfig();
    if (!webhookSecret || !signatureHeader) return false;
    const expected = crypto
      .createHmac("sha256", webhookSecret)
      .update(rawBody)
      .digest("hex");
    return timingSafeHexEquals(expected, signatureHeader);
  }

  async fetchPaymentStatus(gatewayPaymentId: string): Promise<ProviderPaymentStatusResult> {
    const res = await this.requestJson("GET", `/payments/${encodeURIComponent(gatewayPaymentId)}`);
    const statusStr = String(res.status || "unknown").toLowerCase();
    return {
      gatewayPaymentId: String(res.id || gatewayPaymentId),
      gatewayOrderId: String(res.order_id || ""),
      amountPaise: Number(res.amount || 0),
      currency: String(res.currency || "INR"),
      method: String(res.method || "online"),
      status: statusStr,
      captured: statusStr === "captured" || res.captured === true,
      providerReference: res.acquirer_data?.rrn || res.acquirer_data?.upi_transaction_id || String(res.id),
    };
  }

  async createRefund(input: {
    gatewayPaymentId: string;
    amountPaise: number;
    idempotencyKey: string;
    notes?: Record<string, string>;
  }): Promise<ProviderRefundResult> {
    const res = await this.requestJson("POST", `/payments/${encodeURIComponent(input.gatewayPaymentId)}/refund`, {
      amount: input.amountPaise,
      speed: "normal",
      receipt: input.idempotencyKey.slice(0, 40),
      notes: input.notes || {},
    });
    return {
      gatewayRefundId: String(res.id),
      gatewayPaymentId: String(res.payment_id || input.gatewayPaymentId),
      amountPaise: Number(res.amount || input.amountPaise),
      currency: String(res.currency || "INR"),
      status: String(res.status || "pending").toLowerCase(),
    };
  }

  async fetchRefundStatus(gatewayPaymentId: string, gatewayRefundId: string): Promise<ProviderRefundResult> {
    const res = await this.requestJson(
      "GET",
      `/payments/${encodeURIComponent(gatewayPaymentId)}/refunds/${encodeURIComponent(gatewayRefundId)}`
    );
    return {
      gatewayRefundId: String(res.id || gatewayRefundId),
      gatewayPaymentId: String(res.payment_id || gatewayPaymentId),
      amountPaise: Number(res.amount || 0),
      currency: String(res.currency || "INR"),
      status: String(res.status || "pending").toLowerCase(),
    };
  }

  async createSettlementTransfer(input: {
    linkedAccountId: string;
    amountPaise: number;
    currency: "INR";
    referenceId: string;
    notes?: Record<string, string>;
  }): Promise<ProviderSettlementResult> {
    const res = await this.requestJson("POST", "/transfers", {
      account: input.linkedAccountId,
      amount: input.amountPaise,
      currency: input.currency,
      notes: { ...(input.notes || {}), referenceId: input.referenceId },
    });
    return {
      transferId: String(res.id),
      amountPaise: Number(res.amount || input.amountPaise),
      currency: String(res.currency || "INR"),
      status: String(res.status || "pending").toLowerCase(),
      providerReference: res.recipient_settlement_id || String(res.id),
    };
  }

  async fetchSettlementStatus(transferId: string): Promise<ProviderSettlementResult> {
    const res = await this.requestJson("GET", `/transfers/${encodeURIComponent(transferId)}`);
    return {
      transferId: String(res.id || transferId),
      amountPaise: Number(res.amount || 0),
      currency: String(res.currency || "INR"),
      status: String(res.status || "pending").toLowerCase(),
      providerReference: res.recipient_settlement_id || String(res.id),
    };
  }
}

export function getActivePaymentProvider(): PaymentProviderAdapter {
  return new RazorpayProviderAdapter();
}

export function determineDepositHandling(paymentChannelRaw: string, isCod: boolean): {
  depositMode: DepositMode;
  isAuthHoldSupported: boolean;
  disclosure: string;
} {
  if (isCod) {
    return {
      depositMode: "COD",
      isAuthHoldSupported: false,
      disclosure: "Cash on Delivery: collect payable charges & deposit directly at confirmed handover with collection evidence.",
    };
  }
  const channel = paymentChannelRaw.trim().toUpperCase();
  const supportsAuthHold = channel === "CARD_AUTH_HOLD";
  if (supportsAuthHold) {
    return {
      depositMode: "AUTH_HOLD",
      isAuthHoldSupported: true,
      disclosure: "Authorization Hold placed on card limit; captured only for verified post-return deductions.",
    };
  }
  return {
    depositMode: "COLLECTED_DEPOSIT",
    isAuthHoldSupported: false,
    disclosure:
      "Refundable security deposit collected upfront (not a bank hold or escrow) and refunded to original payment method after return inspection.",
  };
}

// =========================================================================
// BALANCED IMMUTABLE DOUBLE-ENTRY LEDGER HELPERS
// =========================================================================

export interface LedgerPostingLine {
  accountCode: string;
  entrySide: "DEBIT" | "CREDIT";
  type: string;
  amountPaise: number;
  actorUid: string;
  sourceUid: string;
  destinationUid: string;
  notes: string;
}

export async function postBalancedLedgerGroup(
  tx: admin.firestore.Transaction,
  params: {
    ledgerGroupId: string;
    bookingId: string;
    paymentId?: string;
    referenceId: string;
    lines: LedgerPostingLine[];
  }
): Promise<{ posted: boolean }> {
  const db = getDb();
  const activeLines = params.lines.filter((l) => l.amountPaise > 0);
  if (activeLines.length === 0) return { posted: false };

  let debitTotal = 0;
  let creditTotal = 0;
  for (const line of activeLines) {
    if (!Number.isInteger(line.amountPaise) || line.amountPaise <= 0) {
      throw new HttpsError("internal", `Ledger line ${line.accountCode} has non-positive or non-integer paise.`);
    }
    if (line.entrySide === "DEBIT") debitTotal += line.amountPaise;
    else creditTotal += line.amountPaise;
  }
  if (debitTotal !== creditTotal) {
    throw new HttpsError(
      "internal",
      `Unbalanced ledger group ${params.ledgerGroupId}: debits=${debitTotal} != credits=${creditTotal}`
    );
  }

  const firstRef = db.collection(LEDGER_ENTRIES_COLLECTION).doc(`${params.ledgerGroupId}_L0`);
  const existing = await tx.get(firstRef);
  if (existing.exists) {
    return { posted: false };
  }

  const now = Date.now();
  activeLines.forEach((line, index) => {
    const entryId = `${params.ledgerGroupId}_L${index}`;
    const ref = db.collection(LEDGER_ENTRIES_COLLECTION).doc(entryId);
    tx.set(ref, {
      id: entryId,
      ledgerGroupId: params.ledgerGroupId,
      bookingId: params.bookingId,
      paymentId: params.paymentId || null,
      accountCode: line.accountCode,
      entrySide: line.entrySide,
      type: line.type,
      amountPaise: line.amountPaise,
      currency: "INR",
      actorUid: line.actorUid,
      sourceUid: line.sourceUid,
      destinationUid: line.destinationUid,
      status: "POSTED",
      referenceId: params.referenceId,
      notes: line.notes,
      createdAt: now,
    });
  });

  return { posted: true };
}

async function isPaymentAdmin(uid: string, token: Record<string, any>): Promise<boolean> {
  const hasClaim = token?.admin === true || token?.superAdmin === true || token?.role === "super_admin";
  if (!hasClaim) return false;
  const adm = await getDb().collection(ADMIN_USERS_COLLECTION).doc(uid).get();
  return adm.exists && adm.data()?.status === "ACTIVE";
}

function getRawBodyBuffer(req: any): Buffer {
  if (Buffer.isBuffer(req.rawBody)) return req.rawBody;
  if (typeof req.rawBody === "string") return Buffer.from(req.rawBody, "utf8");
  return Buffer.from(JSON.stringify(req.body || {}), "utf8");
}

// Shared idempotent capture logic used by BOTH verifyPayment and processPaymentWebhook
async function applyPaymentCaptureAtomic(params: {
  paymentId: string;
  gatewayPaymentId: string;
  gatewayOrderId: string;
  capturedAmountPaise: number;
  providerMethod: string;
  providerReference: string;
  webhookEventId?: string;
}) {
  const db = getDb();
  const paymentRef = db.collection(PAYMENTS_COLLECTION).doc(params.paymentId);

  const txResult = await db.runTransaction(async (tx) => {
    const payDoc = await tx.get(paymentRef);
    if (!payDoc.exists) throw new HttpsError("not-found", "Payment record not found.");
    const payment = payDoc.data()!;

    if (payment.status === "CAPTURED" || payment.status === "REFUNDED" || payment.status === "PARTIALLY_REFUNDED") {
      return { alreadyCaptured: true, bookingId: payment.bookingId, bookingIds: [] as string[], paymentId: payment.id };
    }

    if (params.capturedAmountPaise !== payment.amountPaise) {
      throw new HttpsError(
        "failed-precondition",
        `Amount mismatch: expected ${payment.amountPaise} paise, gateway reported ${params.capturedAmountPaise} paise.`
      );
    }

    const targetBookingIds: string[] = Array.isArray(payment.bookingIds) && payment.bookingIds.length > 0
      ? payment.bookingIds
      : [payment.bookingId as string];
    const isMultiBooking = targetBookingIds.length > 1;
    const checkoutRef = payment.checkoutId
      ? db.collection(CHECKOUTS_COLLECTION).doc(String(payment.checkoutId))
      : null;

    // 1. ALL TRANSACTION READS FIRST (bookings, deposits, reservations, checkout, ledger idempotency docs)
    const [bookingDocs, depositDocs, resDocs, checkoutDoc, existingLedgerDocs] = await Promise.all([
      Promise.all(targetBookingIds.map((bid) => tx.get(db.collection(BOOKINGS_COLLECTION).doc(bid)))),
      Promise.all(targetBookingIds.map((bid) => tx.get(db.collection(SECURITY_DEPOSITS_COLLECTION).doc(bid)))),
      Promise.all(targetBookingIds.map((bid) => tx.get(db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(bid)))),
      checkoutRef ? tx.get(checkoutRef) : Promise.resolve(null),
      Promise.all(
        targetBookingIds.map((bid) => {
          const gid = isMultiBooking ? `ledgrp_cap_${params.paymentId}_${bid}` : `ledgrp_cap_${params.paymentId}`;
          return tx.get(db.collection(LEDGER_ENTRIES_COLLECTION).doc(`${gid}_L0`));
        })
      ),
    ]);

    for (let i = 0; i < targetBookingIds.length; i++) {
      if (!bookingDocs[i].exists) {
        throw new HttpsError("not-found", `Booking ${targetBookingIds[i]} not found for payment.`);
      }
    }

    const now = Date.now();

    // 2. COMPUTE BALANCED LEDGER ENTRIES & ALL WRITES AFTER ALL READS COMPLETE
    for (let i = 0; i < targetBookingIds.length; i++) {
      const bDoc = bookingDocs[i];
      const booking = bDoc.data()!;
      const bookingId = bDoc.id;
      const pricing = booking.pricingSnapshot || {};
      const expectedBookingAmount = isMultiBooking
        ? Math.max(0, Math.floor(Number(pricing.grandTotalPaise || 0)))
        : payment.amountPaise;

      const rentalChargePaise = Math.max(0, Math.floor(Number(pricing.rentalChargePaise || 0)));
      const securityDepositPaise = Math.max(0, Math.floor(Number(pricing.securityDepositPaise || 0)));
      const deliveryFeePaise = Math.max(0, Math.floor(Number(pricing.deliveryFeePaise || 0)));
      const taxesPaise = Math.max(0, Math.floor(Number(pricing.taxesPaise || pricing.taxPaise || 0)));
      const platformCommissionPaise = Math.min(
        rentalChargePaise,
        Math.max(0, Math.floor(Number(pricing.platformCommissionPaise || 0)))
      );
      const ownerPayablePaise = Math.max(0, rentalChargePaise - platformCommissionPaise);
      const sumSplit = rentalChargePaise + securityDepositPaise + deliveryFeePaise + taxesPaise;
      const balancingAdjustment = expectedBookingAmount - sumSplit;

      const lines: LedgerPostingLine[] = [
        {
          accountCode: "BORROWER_GATEWAY_CLEARING",
          entrySide: "DEBIT",
          type: "PAYMENT_CAPTURE",
          amountPaise: expectedBookingAmount,
          actorUid: booking.takerId,
          sourceUid: booking.takerId,
          destinationUid: "PLATFORM_GATEWAY",
          notes: `Gateway capture ${params.gatewayPaymentId} for booking ${bookingId}`,
        },
        {
          accountCode: "OWNER_PAYABLE",
          entrySide: "CREDIT",
          type: "RENTAL_CHARGE_PAYABLE",
          amountPaise: ownerPayablePaise,
          actorUid: booking.ownerId,
          sourceUid: booking.takerId,
          destinationUid: booking.ownerId,
          notes: `Owner rental payable before payout settlement for booking ${bookingId}`,
        },
        {
          accountCode: "PLATFORM_FEE_REVENUE",
          entrySide: "CREDIT",
          type: "PLATFORM_FEE",
          amountPaise: platformCommissionPaise,
          actorUid: booking.ownerId,
          sourceUid: booking.ownerId,
          destinationUid: "PLATFORM",
          notes: `Platform service fee for booking ${bookingId}`,
        },
        {
          accountCode: "SECURITY_DEPOSIT_LIABILITY",
          entrySide: "CREDIT",
          type: "SECURITY_DEPOSIT_HOLD",
          amountPaise: securityDepositPaise,
          actorUid: booking.takerId,
          sourceUid: booking.takerId,
          destinationUid: "DEPOSIT_LIABILITY",
          notes: `Refundable security deposit (${payment.depositMode})`,
        },
        {
          accountCode: "DELIVERY_FEE_CLEARING",
          entrySide: "CREDIT",
          type: "DELIVERY_FEE",
          amountPaise: deliveryFeePaise + (balancingAdjustment > 0 ? balancingAdjustment : 0),
          actorUid: booking.ownerId,
          sourceUid: booking.takerId,
          destinationUid: booking.ownerId,
          notes: `Logistics & delivery fee for booking ${bookingId}`,
        },
        {
          accountCode: "TAX_GST_PAYABLE",
          entrySide: "CREDIT",
          type: "TAX_GST",
          amountPaise: taxesPaise,
          actorUid: "PLATFORM",
          sourceUid: booking.takerId,
          destinationUid: "TAX_AUTHORITY",
          notes: `Applicable tax for booking ${bookingId}`,
        },
      ];

      const ledgerGroupId = isMultiBooking ? `ledgrp_cap_${params.paymentId}_${bookingId}` : `ledgrp_cap_${params.paymentId}`;
      if (!existingLedgerDocs[i].exists) {
        const activeLines = lines.filter((l) => l.amountPaise > 0);
        if (activeLines.length > 0) {
          let debits = 0;
          let credits = 0;
          activeLines.forEach((l) => {
            if (l.entrySide === "DEBIT") debits += l.amountPaise;
            else credits += l.amountPaise;
          });
          if (debits !== credits) {
            throw new HttpsError("internal", `Unbalanced ledger group ${ledgerGroupId}: debits=${debits} != credits=${credits}`);
          }
          activeLines.forEach((line, index) => {
            const entryId = `${ledgerGroupId}_L${index}`;
            tx.set(db.collection(LEDGER_ENTRIES_COLLECTION).doc(entryId), {
              id: entryId,
              ledgerGroupId,
              bookingId,
              paymentId: params.paymentId,
              accountCode: line.accountCode,
              entrySide: line.entrySide,
              type: line.type,
              amountPaise: line.amountPaise,
              currency: "INR",
              actorUid: line.actorUid,
              sourceUid: line.sourceUid,
              destinationUid: line.destinationUid,
              status: "POSTED",
              referenceId: params.gatewayPaymentId,
              notes: line.notes,
              createdAt: now,
            });
          });
        }
      }

      if (depositDocs[i].exists) {
        tx.update(depositDocs[i].ref, {
          status: payment.depositMode === "AUTH_HOLD" ? "AUTHORIZED_HOLD" : "COLLECTED",
          paymentId: params.paymentId,
          gatewayPaymentId: params.gatewayPaymentId,
          collectedAt: now,
          updatedAt: now,
        });
      }

      if (booking.status === "PENDING_PAYMENT" || booking.status === "PAYMENT_FAILED") {
        tx.update(bDoc.ref, {
          status: "PENDING_APPROVAL",
          paymentStatus: "CAPTURED",
          paymentId: params.paymentId,
          paidAt: now,
          reservationExpiresAt: now + 24 * 60 * 60 * 1000,
          updatedAt: now,
        });
        if (resDocs[i].exists) {
          tx.update(resDocs[i].ref, {
            expiresAt: now + 24 * 60 * 60 * 1000,
            updatedAt: now,
          });
        }
        const evRef = db.collection(BOOKING_EVENTS_COLLECTION).doc();
        tx.set(evRef, {
          id: evRef.id,
          bookingId,
          itemId: booking.itemId,
          takerId: booking.takerId,
          ownerId: booking.ownerId,
          actorUid: booking.takerId,
          actorRole: "TAKER",
          eventType: "PAYMENT_CAPTURED",
          fromStatus: booking.status,
          toStatus: "PENDING_APPROVAL",
          summary: `Payment of ₹${(expectedBookingAmount / 100).toFixed(2)} verified and captured.`,
          createdAt: now,
        });
      } else {
        tx.update(bDoc.ref, {
          paymentStatus: "CAPTURED",
          paymentId: params.paymentId,
          paidAt: now,
          updatedAt: now,
        });
      }
    }

    tx.update(paymentRef, {
      status: "CAPTURED",
      gatewayPaymentId: params.gatewayPaymentId,
      gatewayOrderId: params.gatewayOrderId,
      paymentMethod: params.providerMethod,
      providerReference: params.providerReference,
      webhookEventId: params.webhookEventId || payment.webhookEventId || null,
      capturedAmountPaise: params.capturedAmountPaise,
      capturedAt: now,
      updatedAt: now,
    });

    if (checkoutDoc && checkoutDoc.exists && checkoutRef) {
      tx.update(checkoutRef, {
        status: "PAYMENT_CAPTURED",
        paymentStatus: "CAPTURED",
        paymentId: params.paymentId,
        paidAt: now,
        updatedAt: now,
      });
    }

    return {
      alreadyCaptured: false,
      bookingId: payment.bookingId,
      bookingIds: targetBookingIds,
      checkoutId: payment.checkoutId || null,
      paymentId: params.paymentId,
      capturedAmountPaise: params.capturedAmountPaise,
    };
  });

  if (!txResult.alreadyCaptured && Array.isArray(txResult.bookingIds)) {
    for (const bId of txResult.bookingIds) {
      await tryAutoAcceptCapturedBooking(bId).catch(() => {});
    }
  }

  return txResult;
}

// =========================================================================
// 1. CREATE PAYMENT ORDER (ONLINE GATEWAY OR COD REGISTRATION)
// =========================================================================
export const createPaymentOrder = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  if (!request.auth?.uid) throw new HttpsError("unauthenticated", "Authentication required.");
  const callerUid = request.auth.uid;
  const db = getDb();

  const data = request.data || {};
  const bookingId = typeof data.bookingId === "string" ? data.bookingId.trim() : "";
  const checkoutId = typeof data.checkoutId === "string" ? data.checkoutId.trim() : "";
  if (!bookingId && !checkoutId) {
    throw new HttpsError("invalid-argument", "bookingId or checkoutId is required.");
  }

  const paymentMethodReq = typeof data.paymentMethod === "string"
    ? data.paymentMethod.trim().toUpperCase()
    : "ONLINE_ESCROW";
  const paymentChannel = typeof data.paymentChannel === "string"
    ? data.paymentChannel.trim().toUpperCase()
    : "UPI";

  const isCod = paymentMethodReq === "CASH_ON_DELIVERY" || paymentMethodReq === "COD";

  let targetBookings: any[] = [];
  if (checkoutId && !bookingId) {
    const cDoc = await db.collection(CHECKOUTS_COLLECTION).doc(checkoutId).get();
    if (!cDoc.exists) throw new HttpsError("not-found", "Checkout record not found.");
    const cData = cDoc.data()!;
    if (cData.takerId !== callerUid) {
      throw new HttpsError("permission-denied", "Only the borrower can initiate payment for this checkout.");
    }
    const bIds: string[] = Array.isArray(cData.bookingIds) ? cData.bookingIds : [];
    if (bIds.length === 0) throw new HttpsError("failed-precondition", "Checkout has no bookings.");
    const bDocs = await Promise.all(bIds.map((id) => db.collection(BOOKINGS_COLLECTION).doc(id).get()));
    targetBookings = bDocs.filter((d) => d.exists).map((d) => ({ id: d.id, ...d.data()! }));
    if (targetBookings.length !== bIds.length) {
      throw new HttpsError("failed-precondition", "One or more checkout bookings were not found.");
    }
    for (const b of targetBookings) {
      if (!["PENDING_PAYMENT", "PAYMENT_FAILED", "PENDING_APPROVAL"].includes(b.status)) {
        throw new HttpsError("failed-precondition", `Cannot pay checkout because booking ${b.id} is ${b.status}.`);
      }
    }
  } else {
    const bookingDoc = await db.collection(BOOKINGS_COLLECTION).doc(bookingId).get();
    if (!bookingDoc.exists) throw new HttpsError("not-found", "Booking not found.");
    const booking = { id: bookingDoc.id, ...bookingDoc.data()! } as any;
    if (booking.takerId !== callerUid) {
      throw new HttpsError("permission-denied", "Only the borrower can initiate payment for this booking.");
    }
    if (!["PENDING_PAYMENT", "PAYMENT_FAILED", "PENDING_APPROVAL"].includes(booking.status)) {
      throw new HttpsError("failed-precondition", `Cannot create payment order in booking status ${booking.status}.`);
    }
    targetBookings = [booking];
  }

  const primaryBooking = targetBookings[0];
  const targetBookingIds = targetBookings.map((b) => String(b.id));
  const amountPaise = targetBookings.reduce(
    (sum, b) => sum + Math.floor(Number(b.pricingSnapshot?.grandTotalPaise || 0)),
    0
  );
  const depositPaise = targetBookings.reduce(
    (sum, b) => sum + Math.floor(Number(b.pricingSnapshot?.securityDepositPaise || 0)),
    0
  );
  if (!Number.isInteger(amountPaise) || amountPaise <= 0) {
    throw new HttpsError("failed-precondition", "Booking does not have a valid server-computed total.");
  }

  if (isCod) {
    for (const b of targetBookings) {
      const itemDoc = await db.collection(ITEMS_COLLECTION).doc(b.itemId).get();
      const item = itemDoc.data() || {};
      if (item.allowCashOnDelivery === false) {
        throw new HttpsError("failed-precondition", `Cash on Delivery is not permitted for "${item.title || b.itemTitle}".`);
      }
    }
    const capability = determineDepositHandling("COD", true);
    const entityKey = checkoutId && !bookingId ? checkoutId : primaryBooking.id;
    const paymentId = `pay_cod_${entityKey}`;
    const now = Date.now();

    await db.runTransaction(async (tx) => {
      const existing = await tx.get(db.collection(PAYMENTS_COLLECTION).doc(paymentId));
      if (existing.exists) return;

      tx.set(db.collection(PAYMENTS_COLLECTION).doc(paymentId), {
        id: paymentId,
        bookingId: primaryBooking.id,
        bookingIds: targetBookingIds,
        checkoutId: checkoutId || primaryBooking.checkoutId || null,
        takerId: callerUid,
        ownerId: targetBookingIds.length === 1 ? primaryBooking.ownerId : "MULTI_OWNER",
        provider: "COD_OFFLINE",
        gatewayOrderId: null,
        gatewayPaymentId: null,
        amountPaise,
        currency: "INR",
        paymentMethod: "CASH_ON_DELIVERY",
        depositMode: capability.depositMode,
        status: "PENDING",
        createdAt: now,
        updatedAt: now,
      });

      for (const b of targetBookings) {
        const bAmount = Math.floor(Number(b.pricingSnapshot?.grandTotalPaise || 0));
        const bDeposit = Math.floor(Number(b.pricingSnapshot?.securityDepositPaise || 0));
        tx.set(db.collection(SECURITY_DEPOSITS_COLLECTION).doc(b.id), {
          id: b.id,
          bookingId: b.id,
          checkoutId: checkoutId || b.checkoutId || null,
          takerId: b.takerId,
          ownerId: b.ownerId,
          amountPaise: bDeposit,
          currency: "INR",
          depositMode: "COD",
          isAuthHoldSupported: false,
          disclosure: capability.disclosure,
          status: "COD_PENDING_COLLECTION",
          refundedAmountPaise: 0,
          deductedAmountPaise: 0,
          createdAt: now,
          updatedAt: now,
        });

        tx.set(db.collection(COD_COLLECTIONS_COLLECTION).doc(b.id), {
          id: b.id,
          bookingId: b.id,
          checkoutId: checkoutId || b.checkoutId || null,
          takerId: b.takerId,
          ownerId: b.ownerId,
          expectedAmountPaise: bAmount,
          collectedAmountPaise: 0,
          status: "PENDING_COLLECTION",
          createdAt: now,
          updatedAt: now,
        });
      }
    });

    return {
      success: true,
      paymentId,
      provider: "COD_OFFLINE",
      amountPaise,
      currency: "INR",
      depositMode: "COD",
      disclosure: capability.disclosure,
      status: "PENDING",
    };
  }

  // Return existing unpaid CREATED order idempotently if already generated
  const existingPayQuery = checkoutId && !bookingId
    ? await db
        .collection(PAYMENTS_COLLECTION)
        .where("checkoutId", "==", checkoutId)
        .where("status", "==", "CREATED")
        .limit(1)
        .get()
    : await db
        .collection(PAYMENTS_COLLECTION)
        .where("bookingId", "==", primaryBooking.id)
        .where("status", "==", "CREATED")
        .limit(1)
        .get();
  if (!existingPayQuery.empty) {
    const existing = existingPayQuery.docs[0].data();
    return {
      success: true,
      paymentId: existing.id,
      gatewayOrderId: existing.gatewayOrderId,
      provider: existing.provider,
      amountPaise: existing.amountPaise,
      currency: "INR",
      depositMode: existing.depositMode,
      keyId: getRazorpayConfig().keyId,
      idempotentReplay: true,
    };
  }

  const provider = getActivePaymentProvider();
  const entityKey = checkoutId && !bookingId ? checkoutId : primaryBooking.id;
  const orderRes = await provider.createOrder({
    amountPaise,
    currency: "INR",
    receipt: `rcpt_${entityKey}`.slice(0, 40),
    notes: {
      bookingId: primaryBooking.id,
      checkoutId: checkoutId || primaryBooking.checkoutId || "",
      takerId: callerUid,
      ownerId: targetBookingIds.length === 1 ? primaryBooking.ownerId : "MULTI_OWNER",
    },
  });

  const capability = determineDepositHandling(paymentChannel, false);
  const paymentId = `pay_${entityKey}_${Date.now()}`;
  const now = Date.now();

  await db.collection(PAYMENTS_COLLECTION).doc(paymentId).set({
    id: paymentId,
    bookingId: primaryBooking.id,
    bookingIds: targetBookingIds,
    checkoutId: checkoutId || primaryBooking.checkoutId || null,
    takerId: callerUid,
    ownerId: targetBookingIds.length === 1 ? primaryBooking.ownerId : "MULTI_OWNER",
    provider: provider.providerName,
    gatewayOrderId: orderRes.gatewayOrderId,
    gatewayPaymentId: null,
    amountPaise,
    capturedAmountPaise: 0,
    refundedAmountPaise: 0,
    currency: "INR",
    paymentMethod: paymentChannel,
    depositMode: capability.depositMode,
    status: "CREATED",
    refundStatus: "NONE",
    createdAt: now,
    updatedAt: now,
  });

  for (const b of targetBookings) {
    const bDeposit = Math.floor(Number(b.pricingSnapshot?.securityDepositPaise || 0));
    await db.collection(SECURITY_DEPOSITS_COLLECTION).doc(b.id).set(
      {
        id: b.id,
        bookingId: b.id,
        checkoutId: checkoutId || b.checkoutId || null,
        takerId: b.takerId,
        ownerId: b.ownerId,
        amountPaise: bDeposit,
        currency: "INR",
        depositMode: capability.depositMode,
        isAuthHoldSupported: capability.isAuthHoldSupported,
        disclosure: capability.disclosure,
        status: "PENDING",
        refundedAmountPaise: 0,
        deductedAmountPaise: 0,
        createdAt: now,
        updatedAt: now,
      },
      { merge: true }
    );
  }

  return {
    success: true,
    paymentId,
    gatewayOrderId: orderRes.gatewayOrderId,
    provider: provider.providerName,
    amountPaise,
    currency: "INR",
    depositMode: capability.depositMode,
    disclosure: capability.disclosure,
    keyId: getRazorpayConfig().keyId,
    status: "CREATED",
  };
});

// =========================================================================
// 2. VERIFY PAYMENT (SERVER SIGNATURE + PROVIDER API FETCH; NEVER TRUST CLIENT)
// =========================================================================
export const verifyPayment = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  if (!request.auth?.uid) throw new HttpsError("unauthenticated", "Authentication required.");
  const callerUid = request.auth.uid;
  const db = getDb();

  const data = request.data || {};
  const paymentId = typeof data.paymentId === "string" ? data.paymentId.trim() : "";
  const gatewayOrderId = typeof data.gatewayOrderId === "string" ? data.gatewayOrderId.trim() : "";
  const gatewayPaymentId = typeof data.gatewayPaymentId === "string" ? data.gatewayPaymentId.trim() : "";
  const gatewaySignature = typeof data.gatewaySignature === "string" ? data.gatewaySignature.trim() : "";

  if (!paymentId || !gatewayOrderId || !gatewayPaymentId || !gatewaySignature) {
    throw new HttpsError(
      "invalid-argument",
      "paymentId, gatewayOrderId, gatewayPaymentId, and gatewaySignature are required."
    );
  }

  const payDoc = await db.collection(PAYMENTS_COLLECTION).doc(paymentId).get();
  if (!payDoc.exists) throw new HttpsError("not-found", "Payment record not found.");
  const payment = payDoc.data()!;

  if (payment.takerId !== callerUid && !(await isPaymentAdmin(callerUid, request.auth.token))) {
    throw new HttpsError("permission-denied", "Unauthorized to verify this payment.");
  }
  if (payment.gatewayOrderId !== gatewayOrderId) {
    throw new HttpsError("invalid-argument", "gatewayOrderId does not match this payment order.");
  }

  const provider = getActivePaymentProvider();
  if (!provider.verifyPaymentSignature({ gatewayOrderId, gatewayPaymentId, signature: gatewaySignature })) {
    throw new HttpsError("permission-denied", "Invalid payment cryptographic signature.");
  }

  // Always verify authoritative state directly from provider REST API
  const live = await provider.fetchPaymentStatus(gatewayPaymentId);
  if (live.gatewayOrderId !== gatewayOrderId) {
    throw new HttpsError("failed-precondition", "Gateway payment order_id mismatch.");
  }
  if (!live.captured && live.status !== "authorized") {
    throw new HttpsError("failed-precondition", `Payment is not captured/authorized (status=${live.status}).`);
  }

  const result = await applyPaymentCaptureAtomic({
    paymentId,
    gatewayPaymentId,
    gatewayOrderId,
    capturedAmountPaise: live.amountPaise,
    providerMethod: live.method,
    providerReference: live.providerReference || gatewayPaymentId,
  });

  return {
    success: true,
    ...result,
    status: "CAPTURED",
  };
});

// =========================================================================
// 3. PROCESS PAYMENT WEBHOOK (RAW BODY HMAC-SHA256 + EVENT DEDUPLICATION)
// =========================================================================
export const processPaymentWebhook = onRequest(async (req, res) => {
  if (req.method !== "POST") {
    res.status(405).json({ error: "Method Not Allowed" });
    return;
  }

  const signature = (req.headers["x-razorpay-signature"] as string) || "";
  const rawBody = getRawBodyBuffer(req);
  const provider = getActivePaymentProvider();

  if (!provider.verifyWebhookSignature(rawBody, signature)) {
    res.status(400).json({ error: "Invalid webhook signature" });
    return;
  }

  const payload = typeof req.body === "object" && req.body ? req.body : JSON.parse(rawBody.toString("utf8"));
  const eventType = String(payload.event || "");
  const headerEventId = (req.headers["x-razorpay-event-id"] as string) || "";
  const eventId =
    headerEventId.trim() ||
    `evt_${crypto.createHash("sha256").update(rawBody).digest("hex")}`;

  const db = getDb();
  const eventRef = db.collection(PAYMENT_EVENTS_COLLECTION).doc(eventId);

  // Atomic webhook deduplication lock
  const alreadyProcessed = await db.runTransaction(async (tx) => {
    const existing = await tx.get(eventRef);
    if (existing.exists) return true;
    tx.set(eventRef, {
      id: eventId,
      eventType,
      provider: provider.providerName,
      receivedAt: Date.now(),
      status: "RECEIVED",
    });
    return false;
  });

  if (alreadyProcessed) {
    res.status(200).json({ ok: true, duplicate: true, eventId });
    return;
  }

  try {
    const paymentEntity = payload?.payload?.payment?.entity;
    const orderId = String(paymentEntity?.order_id || "");
    const gatewayPaymentId = String(paymentEntity?.id || "");

    if (!orderId) {
      await eventRef.update({ status: "IGNORED_NO_ORDER_ID", processedAt: Date.now() });
      res.status(200).json({ ok: true, ignored: true, eventId });
      return;
    }

    const paySnap = await db
      .collection(PAYMENTS_COLLECTION)
      .where("gatewayOrderId", "==", orderId)
      .limit(1)
      .get();

    if (paySnap.empty) {
      await eventRef.update({ status: "PAYMENT_NOT_FOUND", orderId, processedAt: Date.now() });
      res.status(200).json({ ok: true, ignored: true, eventId });
      return;
    }

    const payment = paySnap.docs[0].data();

    if (eventType === "payment.captured" || eventType === "payment.authorized") {
      await applyPaymentCaptureAtomic({
        paymentId: payment.id,
        gatewayPaymentId,
        gatewayOrderId: orderId,
        capturedAmountPaise: Number(paymentEntity.amount || payment.amountPaise),
        providerMethod: String(paymentEntity.method || payment.paymentMethod || "online"),
        providerReference:
          paymentEntity.acquirer_data?.rrn || paymentEntity.acquirer_data?.upi_transaction_id || gatewayPaymentId,
        webhookEventId: eventId,
      });
    } else if (eventType === "payment.failed") {
      const now = Date.now();
      await paySnap.docs[0].ref.update({
        status: "FAILED",
        gatewayPaymentId,
        webhookEventId: eventId,
        failureReason: paymentEntity?.error_description || "Payment failed at gateway",
        updatedAt: now,
      });
      await db.collection(BOOKINGS_COLLECTION).doc(payment.bookingId).update({
        status: "PAYMENT_FAILED",
        paymentStatus: "FAILED",
        updatedAt: now,
      });
    }

    await eventRef.update({ status: "PROCESSED", bookingId: payment.bookingId, processedAt: Date.now() });
    res.status(200).json({ ok: true, duplicate: false, eventId, eventType });
  } catch (err: any) {
    await eventRef.update({ status: "ERROR", errorMessage: err?.message || "Processing failure" });
    res.status(500).json({ error: err?.message || "Webhook failure" });
  }
});

// =========================================================================
// 4. INITIATE REFUND (GATEWAY REFUND WITH IDEMPOTENCY; NEVER FABRICATES SUCCESS)
// =========================================================================
export const initiateRefund = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  if (!request.auth?.uid) throw new HttpsError("unauthenticated", "Authentication required.");
  const callerUid = request.auth.uid;
  const db = getDb();

  const data = request.data || {};
  const paymentId = typeof data.paymentId === "string" ? data.paymentId.trim() : "";
  const bookingIdInput = typeof data.bookingId === "string" ? data.bookingId.trim() : "";
  const idempotencyKey = typeof data.idempotencyKey === "string" && data.idempotencyKey.trim()
    ? data.idempotencyKey.trim()
    : "";
  const reason = typeof data.reason === "string" && data.reason.trim() ? data.reason.trim() : "Security deposit / rental refund";

  const isAdmin = await isPaymentAdmin(callerUid, request.auth.token);
  let payDoc: admin.firestore.DocumentSnapshot | null = null;
  if (paymentId) {
    payDoc = await db.collection(PAYMENTS_COLLECTION).doc(paymentId).get();
  } else if (bookingIdInput) {
    const q = await db.collection(PAYMENTS_COLLECTION)
      .where("bookingId", "==", bookingIdInput)
      .where("status", "in", ["CAPTURED", "PARTIALLY_REFUNDED", "REFUND_PENDING"])
      .limit(1)
      .get();
    if (!q.empty) payDoc = q.docs[0];
  }

  if (!payDoc || !payDoc.exists) {
    throw new HttpsError("not-found", "Captured payment record not found for refund.");
  }
  const payment = payDoc.data()!;
  if (payment.ownerId !== callerUid && !isAdmin) {
    throw new HttpsError("permission-denied", "Only the owner or an active admin can initiate refunds.");
  }
  if (!payment.gatewayPaymentId) {
    throw new HttpsError("failed-precondition", "Payment has no verified gatewayPaymentId.");
  }

  const capturedPaise = Number(payment.capturedAmountPaise || payment.amountPaise || 0);
  const alreadyRefundedPaise = Number(payment.refundedAmountPaise || 0);
  const remainingRefundable = Math.max(0, capturedPaise - alreadyRefundedPaise);
  const requestedRefundPaise = Math.floor(Number(data.amountPaise ?? remainingRefundable));

  if (!Number.isInteger(requestedRefundPaise) || requestedRefundPaise <= 0) {
    throw new HttpsError("invalid-argument", "Refund amountPaise must be a positive integer.");
  }
  if (requestedRefundPaise > remainingRefundable) {
    throw new HttpsError(
      "failed-precondition",
      `Requested refund (${requestedRefundPaise}) exceeds remaining refundable balance (${remainingRefundable}).`
    );
  }

  const effectiveIdemKey = idempotencyKey || `ref_${payment.id}_${alreadyRefundedPaise}_${requestedRefundPaise}`;
  const deterministicRefundId = `ref_${crypto.createHash("sha256").update(`${payment.id}:${effectiveIdemKey}`).digest("hex").slice(0, 24)}`;
  const refundRef = db.collection(REFUNDS_COLLECTION).doc(deterministicRefundId);

  const existingRefund = await refundRef.get();
  if (existingRefund.exists) {
    return {
      success: true,
      refundId: deterministicRefundId,
      refund: existingRefund.data(),
      idempotentReplay: true,
    };
  }

  const provider = getActivePaymentProvider();
  const gwRefund = await provider.createRefund({
    gatewayPaymentId: payment.gatewayPaymentId,
    amountPaise: requestedRefundPaise,
    idempotencyKey: effectiveIdemKey,
    notes: { bookingId: payment.bookingId, reason },
  });

  const isImmediatelyProcessed = gwRefund.status === "processed";
  const now = Date.now();

  await db.runTransaction(async (tx) => {
    const freshRefund = await tx.get(refundRef);
    if (freshRefund.exists) return;

    const freshPay = await tx.get(payDoc!.ref);
    const curPay = freshPay.data()!;
    const newRefundedTotal = Number(curPay.refundedAmountPaise || 0) + (isImmediatelyProcessed ? requestedRefundPaise : 0);
    const nextPayStatus: PaymentLifecycleStatus = isImmediatelyProcessed
      ? (newRefundedTotal >= capturedPaise ? "REFUNDED" : "PARTIALLY_REFUNDED")
      : "REFUND_PENDING";

    if (isImmediatelyProcessed) {
      await postBalancedLedgerGroup(tx, {
        ledgerGroupId: `ledgrp_ref_${deterministicRefundId}`,
        bookingId: payment.bookingId,
        paymentId: payment.id,
        referenceId: gwRefund.gatewayRefundId,
        lines: [
          {
            accountCode: "SECURITY_DEPOSIT_LIABILITY",
            entrySide: "DEBIT",
            type: "DEPOSIT_REFUND",
            amountPaise: requestedRefundPaise,
            actorUid: payment.takerId,
            sourceUid: "DEPOSIT_LIABILITY",
            destinationUid: payment.takerId,
            notes: `Gateway verified refund ${gwRefund.gatewayRefundId}: ${reason}`,
          },
          {
            accountCode: "BORROWER_GATEWAY_CLEARING",
            entrySide: "CREDIT",
            type: "GATEWAY_REFUND_OUTFLOW",
            amountPaise: requestedRefundPaise,
            actorUid: payment.takerId,
            sourceUid: "PLATFORM_GATEWAY",
            destinationUid: payment.takerId,
            notes: `Refund outflow for booking ${payment.bookingId}`,
          },
        ],
      });
    }

    tx.set(refundRef, {
      id: deterministicRefundId,
      paymentId: payment.id,
      bookingId: payment.bookingId,
      takerId: payment.takerId,
      ownerId: payment.ownerId,
      gatewayRefundId: gwRefund.gatewayRefundId,
      gatewayPaymentId: payment.gatewayPaymentId,
      amountPaise: requestedRefundPaise,
      currency: "INR",
      reason,
      idempotencyKey: effectiveIdemKey,
      status: isImmediatelyProcessed ? "PROCESSED" : "PENDING",
      initiatedBy: callerUid,
      createdAt: now,
      processedAt: isImmediatelyProcessed ? now : null,
      updatedAt: now,
    });

    tx.update(payDoc!.ref, {
      status: nextPayStatus,
      refundStatus: isImmediatelyProcessed ? "PROCESSED" : "PENDING",
      refundedAmountPaise: newRefundedTotal,
      updatedAt: now,
    });
  });

  const savedRefund = (await refundRef.get()).data();
  return {
    success: true,
    refundId: deterministicRefundId,
    refund: savedRefund,
    status: savedRefund?.status || "PENDING",
  };
});

// =========================================================================
// 5. PROCESS REFUND WEBHOOK
// =========================================================================
export const processRefundWebhook = onRequest(async (req, res) => {
  if (req.method !== "POST") {
    res.status(405).json({ error: "Method Not Allowed" });
    return;
  }

  const signature = (req.headers["x-razorpay-signature"] as string) || "";
  const rawBody = getRawBodyBuffer(req);
  const provider = getActivePaymentProvider();
  if (!provider.verifyWebhookSignature(rawBody, signature)) {
    res.status(400).json({ error: "Invalid webhook signature" });
    return;
  }

  const payload = typeof req.body === "object" && req.body ? req.body : JSON.parse(rawBody.toString("utf8"));
  const eventType = String(payload.event || "");
  const headerEventId = (req.headers["x-razorpay-event-id"] as string) || "";
  const eventId = headerEventId.trim() || `refevt_${crypto.createHash("sha256").update(rawBody).digest("hex")}`;

  const db = getDb();
  const eventRef = db.collection(PAYMENT_EVENTS_COLLECTION).doc(eventId);
  const alreadyProcessed = await db.runTransaction(async (tx) => {
    const existing = await tx.get(eventRef);
    if (existing.exists) return true;
    tx.set(eventRef, { id: eventId, eventType, provider: provider.providerName, receivedAt: Date.now(), status: "RECEIVED" });
    return false;
  });
  if (alreadyProcessed) {
    res.status(200).json({ ok: true, duplicate: true, eventId });
    return;
  }

  try {
    const refundEntity = payload?.payload?.refund?.entity;
    const gwRefundId = String(refundEntity?.id || "");
    if (!gwRefundId) {
      await eventRef.update({ status: "IGNORED_NO_REFUND_ID", processedAt: Date.now() });
      res.status(200).json({ ok: true, ignored: true });
      return;
    }

    const refSnap = await db.collection(REFUNDS_COLLECTION).where("gatewayRefundId", "==", gwRefundId).limit(1).get();
    if (refSnap.empty) {
      await eventRef.update({ status: "REFUND_NOT_FOUND", gatewayRefundId: gwRefundId, processedAt: Date.now() });
      res.status(200).json({ ok: true, ignored: true });
      return;
    }

    const refundDocRef = refSnap.docs[0].ref;
    await db.runTransaction(async (tx) => {
      const rDoc = await tx.get(refundDocRef);
      const refund = rDoc.data()!;
      const payRef = db.collection(PAYMENTS_COLLECTION).doc(refund.paymentId);
      const depRef = db.collection(SECURITY_DEPOSITS_COLLECTION).doc(refund.bookingId);
      const bRef = db.collection(BOOKINGS_COLLECTION).doc(refund.bookingId);
      const resRef = db.collection(INVENTORY_RESERVATIONS_COLLECTION).doc(refund.bookingId);
      const [pDoc, dDoc, bDoc, resDoc] = await Promise.all([
        tx.get(payRef),
        tx.get(depRef),
        tx.get(bRef),
        tx.get(resRef),
      ]);

      let itemDoc: FirebaseFirestore.DocumentSnapshot | null = null;
      const bData = bDoc.exists ? bDoc.data()! : null;
      if (bData && bData.status === "DEPOSIT_SETTLEMENT_PENDING" && bData.itemId) {
        itemDoc = await tx.get(db.collection(ITEMS_COLLECTION).doc(bData.itemId));
      }

      if (refund.status === "PROCESSED") return;

      const now = Date.now();
      if (eventType === "refund.processed") {
        await postBalancedLedgerGroup(tx, {
          ledgerGroupId: `ledgrp_ref_${refund.id}`,
          bookingId: refund.bookingId,
          paymentId: refund.paymentId,
          referenceId: gwRefundId,
          lines: [
            {
              accountCode: "SECURITY_DEPOSIT_LIABILITY",
              entrySide: "DEBIT",
              type: "DEPOSIT_REFUND",
              amountPaise: refund.amountPaise,
              actorUid: refund.takerId,
              sourceUid: "DEPOSIT_LIABILITY",
              destinationUid: refund.takerId,
              notes: `Webhook confirmed refund ${gwRefundId}`,
            },
            {
              accountCode: "BORROWER_GATEWAY_CLEARING",
              entrySide: "CREDIT",
              type: "GATEWAY_REFUND_OUTFLOW",
              amountPaise: refund.amountPaise,
              actorUid: refund.takerId,
              sourceUid: "PLATFORM_GATEWAY",
              destinationUid: refund.takerId,
              notes: `Refund outflow for booking ${refund.bookingId}`,
            },
          ],
        });
        tx.update(refundDocRef, { status: "PROCESSED", webhookEventId: eventId, processedAt: now, updatedAt: now });
        if (pDoc.exists) {
          const pay = pDoc.data()!;
          const cap = Number(pay.capturedAmountPaise || pay.amountPaise || 0);
          const nextTotal = Number(pay.refundedAmountPaise || 0) + Number(refund.amountPaise || 0);
          tx.update(payRef, {
            refundedAmountPaise: nextTotal,
            refundStatus: "PROCESSED",
            status: nextTotal >= cap ? "REFUNDED" : "PARTIALLY_REFUNDED",
            updatedAt: now,
          });
        }
        if (dDoc.exists) {
          tx.update(depRef, {
            refundedAmountPaise: Number(dDoc.data()!.refundedAmountPaise || 0) + Number(refund.amountPaise || 0),
            status: "REFUNDED",
            updatedAt: now,
          });
        }
        if (bData && bData.status === "DEPOSIT_SETTLEMENT_PENDING") {
          tx.update(bRef, {
            status: "COMPLETED",
            refundedDepositPaise: Number(refund.amountPaise || 0),
            settledAt: now,
            updatedAt: now,
          });
          if (resDoc.exists) {
            tx.update(resRef, { status: "COMPLETED", updatedAt: now });
          }
          if (itemDoc && itemDoc.exists) {
            const item = itemDoc.data()!;
            const qty = typeof bData.quantity === "number" ? bData.quantity : 1;
            const totalStock = typeof item.totalStock === "number" ? item.totalStock : 1;
            const reservedStock = typeof item.reservedStock === "number" ? item.reservedStock : 0;
            const activeRentalStock = Math.max(0, (typeof item.activeRentalStock === "number" ? item.activeRentalStock : qty) - qty);
            const underMaintenanceStock = typeof item.underMaintenanceStock === "number" ? item.underMaintenanceStock : 0;
            const markDamaged = bData.inspectionCondition === "major_damage" || bData.inspectionCondition === "missing_parts";
            const damagedUnavailableStock =
              (typeof item.damagedUnavailableStock === "number" ? item.damagedUnavailableStock : 0) + (markDamaged ? qty : 0);
            const availableStock = Math.max(0, totalStock - reservedStock - activeRentalStock - underMaintenanceStock - damagedUnavailableStock);
            tx.update(itemDoc.ref, { activeRentalStock, damagedUnavailableStock, availableStock, updatedAt: now });
          }
        }
      } else if (eventType === "refund.failed") {
        tx.update(refundDocRef, { status: "FAILED", webhookEventId: eventId, updatedAt: now });
        if (pDoc.exists) {
          tx.update(payRef, { refundStatus: "FAILED", status: "CAPTURED", updatedAt: now });
        }
      }
    });

    await eventRef.update({ status: "PROCESSED", processedAt: Date.now() });
    res.status(200).json({ ok: true, duplicate: false, eventId });
  } catch (err: any) {
    await eventRef.update({ status: "ERROR", errorMessage: err?.message });
    res.status(500).json({ error: err?.message || "Refund webhook failure" });
  }
});

// =========================================================================
// 6 & 7. RECONCILE PAYMENT & RECONCILE REFUND
// =========================================================================
export const reconcilePayment = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  if (!request.auth?.uid) throw new HttpsError("unauthenticated", "Authentication required.");
  const paymentId = typeof request.data?.paymentId === "string" ? request.data.paymentId.trim() : "";
  const gatewayPaymentIdInput = typeof request.data?.gatewayPaymentId === "string" ? request.data.gatewayPaymentId.trim() : "";
  if (!paymentId) throw new HttpsError("invalid-argument", "paymentId is required.");

  const db = getDb();
  const payDoc = await db.collection(PAYMENTS_COLLECTION).doc(paymentId).get();
  if (!payDoc.exists) throw new HttpsError("not-found", "Payment not found.");
  const payment = payDoc.data()!;

  const isAdmin = await isPaymentAdmin(request.auth.uid, request.auth.token);
  if (payment.takerId !== request.auth.uid && payment.ownerId !== request.auth.uid && !isAdmin) {
    throw new HttpsError("permission-denied", "Unauthorized to reconcile this payment.");
  }

  const gwPayId = gatewayPaymentIdInput || payment.gatewayPaymentId;
  if (!gwPayId) {
    return { success: true, reconciled: true, status: payment.status, note: "No gatewayPaymentId recorded yet." };
  }

  const live = await getActivePaymentProvider().fetchPaymentStatus(gwPayId);
  if (live.captured && payment.status !== "CAPTURED" && payment.status !== "REFUNDED" && payment.status !== "PARTIALLY_REFUNDED") {
    await applyPaymentCaptureAtomic({
      paymentId,
      gatewayPaymentId: gwPayId,
      gatewayOrderId: live.gatewayOrderId || payment.gatewayOrderId,
      capturedAmountPaise: live.amountPaise,
      providerMethod: live.method,
      providerReference: live.providerReference || gwPayId,
    });
  }

  return {
    success: true,
    reconciled: true,
    paymentId,
    gatewayStatus: live.status,
    gatewayAmountPaise: live.amountPaise,
    localAmountPaise: payment.amountPaise,
    amountMatches: live.amountPaise === payment.amountPaise,
  };
});

export const reconcileRefund = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  if (!request.auth?.uid) throw new HttpsError("unauthenticated", "Authentication required.");
  const refundId = typeof request.data?.refundId === "string" ? request.data.refundId.trim() : "";
  if (!refundId) throw new HttpsError("invalid-argument", "refundId is required.");

  const db = getDb();
  const refundRef = db.collection(REFUNDS_COLLECTION).doc(refundId);
  const rDoc = await refundRef.get();
  if (!rDoc.exists) throw new HttpsError("not-found", "Refund record not found.");
  const refund = rDoc.data()!;

  const isAdmin = await isPaymentAdmin(request.auth.uid, request.auth.token);
  if (refund.takerId !== request.auth.uid && refund.ownerId !== request.auth.uid && !isAdmin) {
    throw new HttpsError("permission-denied", "Unauthorized.");
  }

  const live = await getActivePaymentProvider().fetchRefundStatus(refund.gatewayPaymentId, refund.gatewayRefundId);
  if (live.status === "processed" && refund.status !== "PROCESSED") {
    await refundRef.update({ status: "PROCESSED", processedAt: Date.now(), updatedAt: Date.now() });
    const payRef = db.collection(PAYMENTS_COLLECTION).doc(refund.paymentId);
    await db.runTransaction(async (tx) => {
      const pDoc = await tx.get(payRef);
      await postBalancedLedgerGroup(tx, {
        ledgerGroupId: `ledgrp_ref_${refund.id}`,
        bookingId: refund.bookingId,
        paymentId: refund.paymentId,
        referenceId: refund.gatewayRefundId,
        lines: [
          {
            accountCode: "SECURITY_DEPOSIT_LIABILITY",
            entrySide: "DEBIT",
            type: "DEPOSIT_REFUND",
            amountPaise: refund.amountPaise,
            actorUid: refund.takerId,
            sourceUid: "DEPOSIT_LIABILITY",
            destinationUid: refund.takerId,
            notes: `Reconciled refund ${refund.gatewayRefundId}`,
          },
          {
            accountCode: "BORROWER_GATEWAY_CLEARING",
            entrySide: "CREDIT",
            type: "GATEWAY_REFUND_OUTFLOW",
            amountPaise: refund.amountPaise,
            actorUid: refund.takerId,
            sourceUid: "PLATFORM_GATEWAY",
            destinationUid: refund.takerId,
            notes: `Refund outflow for booking ${refund.bookingId}`,
          },
        ],
      });
      if (pDoc.exists) {
        const pay = pDoc.data()!;
        const cap = Number(pay.capturedAmountPaise || pay.amountPaise || 0);
        const nextTotal = Number(pay.refundedAmountPaise || 0) + Number(refund.amountPaise || 0);
        tx.update(payRef, {
          refundedAmountPaise: nextTotal,
          refundStatus: "PROCESSED",
          status: nextTotal >= cap ? "REFUNDED" : "PARTIALLY_REFUNDED",
          updatedAt: Date.now(),
        });
      }
    });
  }

  return { success: true, refundId, gatewayStatus: live.status };
});

// =========================================================================
// 8 - 11. OWNER EARNINGS & CONNECTED-ACCOUNT SETTLEMENT ENGINE
// =========================================================================
async function computeOwnerEarningsSummary(ownerUid: string) {
  const db = getDb();
  const ledgerSnap = await db.collection(LEDGER_ENTRIES_COLLECTION).where("destinationUid", "==", ownerUid).get();
  const allOwnerBookings = await db.collection(BOOKINGS_COLLECTION).where("ownerId", "==", ownerUid).get();
  const settlementsSnap = await db.collection(OWNER_SETTLEMENTS_COLLECTION).where("ownerId", "==", ownerUid).get();

  let grossRentalPaise = 0;
  let platformFeesPaise = 0;
  let taxesPaise = 0;
  let completedBookingPayablePaise = 0;

  allOwnerBookings.forEach((doc) => {
    const b = doc.data();
    const status = String(b.status || "");
    if (status === "CANCELLED" || status === "DECLINED" || status === "EXPIRED" || status === "PAYMENT_FAILED") {
      return;
    }
    const p = b.pricingSnapshot || {};
    const rental = Math.max(0, Math.floor(Number(p.rentalChargePaise || 0)));
    const fee = Math.max(0, Math.floor(Number(p.platformCommissionPaise || 0)));
    const tax = Math.max(0, Math.floor(Number(p.taxesPaise || p.taxPaise || 0)));
    grossRentalPaise += rental;
    platformFeesPaise += fee;
    taxesPaise += tax;

    if (status === "COMPLETED" || status === "COMPLETED_RETURNED") {
      completedBookingPayablePaise += Math.max(0, rental - fee);
    }
  });

  // Also include credited OWNER_PAYABLE ledger entries on completed bookings or damage claims
  let ledgerPayablePaise = 0;
  ledgerSnap.forEach((doc) => {
    const l = doc.data();
    if (l.status === "POSTED" && l.entrySide === "CREDIT" && l.accountCode === "OWNER_PAYABLE") {
      ledgerPayablePaise += Math.floor(Number(l.amountPaise || 0));
    }
  });

  const recognizedPayablePaise = Math.max(completedBookingPayablePaise, ledgerPayablePaise);

  let pendingSettlementPaise = 0;
  let completedPayoutsPaise = 0;
  const settlements: any[] = [];
  settlementsSnap.forEach((doc) => {
    const s = doc.data();
    settlements.push(s);
    const amt = Math.floor(Number(s.amountPaise || 0));
    if (s.status === "COMPLETED" || s.status === "SETTLED") {
      completedPayoutsPaise += amt;
    } else if (s.status === "INITIATED" || s.status === "PENDING_PROVIDER_CONFIRMATION") {
      pendingSettlementPaise += amt;
    }
  });

  const eligibleSettlementPaise = Math.max(
    0,
    recognizedPayablePaise - completedPayoutsPaise - pendingSettlementPaise
  );

  return {
    ownerId: ownerUid,
    grossRentalPaise,
    platformFeesPaise,
    taxesPaise,
    recognizedPayablePaise,
    pendingSettlementPaise,
    completedPayoutsPaise,
    eligibleSettlementPaise,
    settlements,
  };
}

export const calculateOwnerEarnings = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  if (!request.auth?.uid) throw new HttpsError("unauthenticated", "Authentication required.");
  const targetOwnerUid = typeof request.data?.ownerUid === "string" && request.data.ownerUid.trim()
    ? request.data.ownerUid.trim()
    : request.auth.uid;

  const isAdmin = await isPaymentAdmin(request.auth.uid, request.auth.token);
  if (targetOwnerUid !== request.auth.uid && !isAdmin) {
    throw new HttpsError("permission-denied", "Unauthorized to view another owner's earnings.");
  }

  const summary = await computeOwnerEarningsSummary(targetOwnerUid);
  return { success: true, ...summary };
});

export const initiateOwnerSettlement = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  if (!request.auth?.uid) throw new HttpsError("unauthenticated", "Authentication required.");
  const callerUid = request.auth.uid;
  const isAdmin = await isPaymentAdmin(callerUid, request.auth.token);

  const data = request.data || {};
  const ownerUid = typeof data.ownerUid === "string" && data.ownerUid.trim() ? data.ownerUid.trim() : callerUid;
  if (ownerUid !== callerUid && !isAdmin) {
    throw new HttpsError("permission-denied", "Unauthorized to initiate settlement for this owner.");
  }

  const db = getDb();
  const ownerDoc = await db.collection(USERS_COLLECTION).doc(ownerUid).get();
  if (!ownerDoc.exists) throw new HttpsError("not-found", "Owner profile not found.");
  const owner = ownerDoc.data()!;
  if (owner.kycVerified !== true || owner.kycStatus !== "VERIFIED") {
    throw new HttpsError("failed-precondition", "Owner KYC must be VERIFIED before payout settlement.");
  }

  // Must use vetted provider connected/linked account stored on user doc — NEVER client bank info
  const linkedAccountId = typeof owner.linkedPayoutAccountId === "string" ? owner.linkedPayoutAccountId.trim() : "";
  if (!linkedAccountId) {
    throw new HttpsError(
      "failed-precondition",
      "Owner connected payout account onboarding is not complete (missing linkedPayoutAccountId)."
    );
  }

  const summary = await computeOwnerEarningsSummary(ownerUid);
  const amountPaise = Math.floor(Number(data.amountPaise ?? summary.eligibleSettlementPaise));
  if (!Number.isInteger(amountPaise) || amountPaise <= 0) {
    throw new HttpsError("failed-precondition", "No eligible settlement balance available for payout.");
  }
  if (amountPaise > summary.eligibleSettlementPaise) {
    throw new HttpsError(
      "failed-precondition",
      `Requested payout (${amountPaise}) exceeds eligible settlement balance (${summary.eligibleSettlementPaise}).`
    );
  }

  const idempotencyKey = typeof data.idempotencyKey === "string" && data.idempotencyKey.trim()
    ? data.idempotencyKey.trim()
    : `stl_${ownerUid}_${Date.now()}`;
  const settlementId = `stl_${crypto.createHash("sha256").update(`${ownerUid}:${idempotencyKey}`).digest("hex").slice(0, 24)}`;
  const settlementRef = db.collection(OWNER_SETTLEMENTS_COLLECTION).doc(settlementId);

  const existing = await settlementRef.get();
  if (existing.exists) {
    return { success: true, settlementId, settlement: existing.data(), idempotentReplay: true };
  }

  const transfer = await getActivePaymentProvider().createSettlementTransfer({
    linkedAccountId,
    amountPaise,
    currency: "INR",
    referenceId: settlementId,
    notes: { ownerUid },
  });

  const now = Date.now();
  const settlementRecord = {
    id: settlementId,
    ownerId: ownerUid,
    linkedAccountId,
    provider: "RAZORPAY",
    providerTransferId: transfer.transferId,
    providerReference: transfer.providerReference || transfer.transferId,
    amountPaise,
    currency: "INR",
    status: "PENDING_PROVIDER_CONFIRMATION",
    idempotencyKey,
    initiatedBy: callerUid,
    createdAt: now,
    updatedAt: now,
  };
  await settlementRef.set(settlementRecord);

  return {
    success: true,
    settlementId,
    settlement: settlementRecord,
    status: "PENDING_PROVIDER_CONFIRMATION",
  };
});

export const processSettlementWebhook = onRequest(async (req, res) => {
  if (req.method !== "POST") {
    res.status(405).json({ error: "Method Not Allowed" });
    return;
  }

  const signature = (req.headers["x-razorpay-signature"] as string) || "";
  const rawBody = getRawBodyBuffer(req);
  const provider = getActivePaymentProvider();
  if (!provider.verifyWebhookSignature(rawBody, signature)) {
    res.status(400).json({ error: "Invalid webhook signature" });
    return;
  }

  const payload = typeof req.body === "object" && req.body ? req.body : JSON.parse(rawBody.toString("utf8"));
  const eventType = String(payload.event || "");
  const headerEventId = (req.headers["x-razorpay-event-id"] as string) || "";
  const eventId = headerEventId.trim() || `stlevt_${crypto.createHash("sha256").update(rawBody).digest("hex")}`;

  const db = getDb();
  const eventRef = db.collection(PAYMENT_EVENTS_COLLECTION).doc(eventId);
  const duplicate = await db.runTransaction(async (tx) => {
    const eDoc = await tx.get(eventRef);
    if (eDoc.exists) return true;
    tx.set(eventRef, { id: eventId, eventType, provider: provider.providerName, receivedAt: Date.now(), status: "RECEIVED" });
    return false;
  });
  if (duplicate) {
    res.status(200).json({ ok: true, duplicate: true, eventId });
    return;
  }

  try {
    const transferEntity = payload?.payload?.transfer?.entity;
    const transferId = String(transferEntity?.id || "");
    if (!transferId) {
      await eventRef.update({ status: "IGNORED_NO_TRANSFER_ID", processedAt: Date.now() });
      res.status(200).json({ ok: true, ignored: true });
      return;
    }

    const stlSnap = await db.collection(OWNER_SETTLEMENTS_COLLECTION)
      .where("providerTransferId", "==", transferId)
      .limit(1)
      .get();
    if (stlSnap.empty) {
      await eventRef.update({ status: "SETTLEMENT_NOT_FOUND", transferId, processedAt: Date.now() });
      res.status(200).json({ ok: true, ignored: true });
      return;
    }

    const stlRef = stlSnap.docs[0].ref;
    await db.runTransaction(async (tx) => {
      const sDoc = await tx.get(stlRef);
      const stl = sDoc.data()!;
      if (stl.status === "COMPLETED") return;

      const now = Date.now();
      if (eventType === "transfer.settled" || eventType === "transfer.processed") {
        await postBalancedLedgerGroup(tx, {
          ledgerGroupId: `ledgrp_stl_${stl.id}`,
          bookingId: stl.id,
          referenceId: transferId,
          lines: [
            {
              accountCode: "OWNER_PAYABLE",
              entrySide: "DEBIT",
              type: "SETTLEMENT_PAYOUT",
              amountPaise: stl.amountPaise,
              actorUid: stl.ownerId,
              sourceUid: "OWNER_PAYABLE",
              destinationUid: stl.ownerId,
              notes: `Provider confirmed payout settlement ${transferId}`,
            },
            {
              accountCode: "SETTLEMENT_PAYOUT_CLEARING",
              entrySide: "CREDIT",
              type: "SETTLEMENT_BANK_OUTFLOW",
              amountPaise: stl.amountPaise,
              actorUid: stl.ownerId,
              sourceUid: "PLATFORM_GATEWAY",
              destinationUid: stl.ownerId,
              notes: `Settled to connected account ${stl.linkedAccountId}`,
            },
          ],
        });
        tx.update(stlRef, {
          status: "COMPLETED",
          providerReference: transferEntity?.recipient_settlement_id || transferId,
          webhookEventId: eventId,
          settledAt: now,
          updatedAt: now,
        });
      } else if (eventType === "transfer.failed") {
        tx.update(stlRef, { status: "FAILED", webhookEventId: eventId, updatedAt: now });
      }
    });

    await eventRef.update({ status: "PROCESSED", processedAt: Date.now() });
    res.status(200).json({ ok: true, duplicate: false, eventId });
  } catch (err: any) {
    await eventRef.update({ status: "ERROR", errorMessage: err?.message });
    res.status(500).json({ error: err?.message || "Settlement webhook error" });
  }
});

export const reconcileSettlement = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  if (!request.auth?.uid) throw new HttpsError("unauthenticated", "Authentication required.");
  const settlementId = typeof request.data?.settlementId === "string" ? request.data.settlementId.trim() : "";
  if (!settlementId) throw new HttpsError("invalid-argument", "settlementId is required.");

  const db = getDb();
  const stlRef = db.collection(OWNER_SETTLEMENTS_COLLECTION).doc(settlementId);
  const sDoc = await stlRef.get();
  if (!sDoc.exists) throw new HttpsError("not-found", "Settlement record not found.");
  const stl = sDoc.data()!;

  const isAdmin = await isPaymentAdmin(request.auth.uid, request.auth.token);
  if (stl.ownerId !== request.auth.uid && !isAdmin) {
    throw new HttpsError("permission-denied", "Unauthorized.");
  }

  const live = await getActivePaymentProvider().fetchSettlementStatus(stl.providerTransferId);
  if ((live.status === "settled" || live.status === "processed") && stl.status !== "COMPLETED") {
    const now = Date.now();
    await db.runTransaction(async (tx) => {
      await postBalancedLedgerGroup(tx, {
        ledgerGroupId: `ledgrp_stl_${stl.id}`,
        bookingId: stl.id,
        referenceId: stl.providerTransferId,
        lines: [
          {
            accountCode: "OWNER_PAYABLE",
            entrySide: "DEBIT",
            type: "SETTLEMENT_PAYOUT",
            amountPaise: stl.amountPaise,
            actorUid: stl.ownerId,
            sourceUid: "OWNER_PAYABLE",
            destinationUid: stl.ownerId,
            notes: `Reconciled payout settlement ${stl.providerTransferId}`,
          },
          {
            accountCode: "SETTLEMENT_PAYOUT_CLEARING",
            entrySide: "CREDIT",
            type: "SETTLEMENT_BANK_OUTFLOW",
            amountPaise: stl.amountPaise,
            actorUid: stl.ownerId,
            sourceUid: "PLATFORM_GATEWAY",
            destinationUid: stl.ownerId,
            notes: `Settled to connected account ${stl.linkedAccountId}`,
          },
        ],
      });
      tx.update(stlRef, {
        status: "COMPLETED",
        providerReference: live.providerReference || stl.providerTransferId,
        settledAt: now,
        updatedAt: now,
      });
    });
  } else if (live.status === "failed" && stl.status !== "FAILED") {
    await stlRef.update({ status: "FAILED", updatedAt: Date.now() });
  }

  return { success: true, settlementId, gatewayStatus: live.status };
});

// =========================================================================
// 12 & 13. OWNER PAYOUT ONBOARDING (NO CLIENT SELF-APPROVAL OR RAW SECRETS)
// =========================================================================
export const submitPayoutOnboarding = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  if (!request.auth?.uid) throw new HttpsError("unauthenticated", "Authentication required.");
  const callerUid = request.auth.uid;
  const db = getDb();

  const data = request.data || {};
  const accountHolderName = typeof data.accountHolderName === "string" ? data.accountHolderName.trim() : "";
  const bankAccountNumber = typeof data.bankAccountNumber === "string" ? data.bankAccountNumber.replace(/\s+/g, "").trim() : "";
  const ifscCode = typeof data.ifscCode === "string" ? data.ifscCode.trim().toUpperCase() : "";
  const upiId = typeof data.upiId === "string" ? data.upiId.trim() : "";

  if (!accountHolderName || accountHolderName.length < 2) {
    throw new HttpsError("invalid-argument", "Account holder name is required.");
  }

  const hasBank = bankAccountNumber.length > 0 || ifscCode.length > 0;
  if (hasBank) {
    if (!/^[0-9]{9,18}$/.test(bankAccountNumber)) {
      throw new HttpsError("invalid-argument", "Bank account number must be 9 to 18 digits.");
    }
    if (!/^[A-Z]{4}0[A-Z0-9]{6}$/.test(ifscCode)) {
      throw new HttpsError("invalid-argument", "IFSC code must match standard 11-character format (e.g. HDFC0001234).");
    }
  }
  if (!hasBank && (!upiId || !/^[a-zA-Z0-9.\-_]{2,}@[a-zA-Z]{2,}$/.test(upiId))) {
    throw new HttpsError("invalid-argument", "Provide valid Bank Account + IFSC or a valid UPI ID.");
  }

  const userRef = db.collection(USERS_COLLECTION).doc(callerUid);
  const userDoc = await userRef.get();
  if (!userDoc.exists) throw new HttpsError("not-found", "User profile not found.");
  const u = userDoc.data()!;
  if (u.isBanned === true || u.status === "SUSPENDED" || u.status === "DELETED") {
    throw new HttpsError("permission-denied", "Suspended or closed accounts cannot onboard for payouts.");
  }
  if (u.kycVerified !== true) {
    throw new HttpsError("failed-precondition", "Complete identity KYC verification before submitting payout onboarding.");
  }

  const maskedSummary = hasBank
    ? `${accountHolderName} • Acct ****${bankAccountNumber.slice(-4)} (${ifscCode})`
    : `${accountHolderName} • UPI ${upiId.slice(0, 2)}****@${upiId.split("@")[1] || "upi"}`;
  const payoutHash = crypto
    .createHash("sha256")
    .update(`${callerUid}:${bankAccountNumber}:${ifscCode}:${upiId}`)
    .digest("hex");

  const now = Date.now();
  await userRef.update({
    payoutOnboardingStatus: "PENDING_PROVIDER_APPROVAL",
    payoutAccountHolderName: accountHolderName,
    payoutBankSummary: maskedSummary,
    payoutAccountHash: payoutHash,
    payoutSubmittedAt: now,
    payoutRejectionReason: "",
    updatedAt: now,
  });

  return {
    success: true,
    payoutOnboardingStatus: "PENDING_PROVIDER_APPROVAL",
    payoutBankSummary: maskedSummary,
  };
});

export const reviewPayoutOnboarding = onCall({ enforceAppCheck: ENFORCE_APP_CHECK }, async (request) => {
  if (!request.auth?.uid) throw new HttpsError("unauthenticated", "Authentication required.");
  const callerUid = request.auth.uid;
  const isAdmin = await isPaymentAdmin(callerUid, request.auth.token);
  if (!isAdmin) {
    throw new HttpsError("permission-denied", "Only authorized platform admins can verify owner payout onboarding.");
  }

  const data = request.data || {};
  const ownerUid = typeof data.ownerUid === "string" ? data.ownerUid.trim() : "";
  const approved = data.approved === true;
  const linkedPayoutAccountId = typeof data.linkedPayoutAccountId === "string" ? data.linkedPayoutAccountId.trim() : "";
  const reason = typeof data.reason === "string" ? data.reason.trim() : "";

  if (!ownerUid) throw new HttpsError("invalid-argument", "ownerUid is required.");
  if (approved && !linkedPayoutAccountId) {
    throw new HttpsError("invalid-argument", "linkedPayoutAccountId is required when approving payout onboarding.");
  }

  const db = getDb();
  const userRef = db.collection(USERS_COLLECTION).doc(ownerUid);
  const userDoc = await userRef.get();
  if (!userDoc.exists) throw new HttpsError("not-found", "Owner profile not found.");

  const now = Date.now();
  if (approved) {
    await userRef.update({
      payoutOnboardingStatus: "VERIFIED",
      linkedPayoutAccountId,
      payoutRejectionReason: "",
      payoutReviewedAt: now,
      payoutReviewedBy: callerUid,
      updatedAt: now,
    });
  } else {
    await userRef.update({
      payoutOnboardingStatus: "REJECTED",
      linkedPayoutAccountId: FieldValue.delete(),
      payoutRejectionReason: reason || "Payout bank/UPI verification declined.",
      payoutReviewedAt: now,
      payoutReviewedBy: callerUid,
      updatedAt: now,
    });
  }

  await db.collection(AUDIT_LOGS_COLLECTION).add({
    adminId: callerUid,
    action: approved ? "APPROVE_PAYOUT_ONBOARDING" : "REJECT_PAYOUT_ONBOARDING",
    targetId: ownerUid,
    targetType: "USER",
    details: approved ? `Linked payout account ${linkedPayoutAccountId}` : `Rejected payout onboarding: ${reason}`,
    timestamp: now,
  });

  return {
    success: true,
    ownerUid,
    payoutOnboardingStatus: approved ? "VERIFIED" : "REJECTED",
  };
});

export { NOTIFICATIONS_COLLECTION, AUDIT_LOGS_COLLECTION };

