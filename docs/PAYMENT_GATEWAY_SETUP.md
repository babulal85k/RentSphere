# RentSphere — Payment Gateway Setup & Integration Guide

**Last Updated:** Phase 8 Implementation  
**Backend Module:** `functions/src/payments.ts` (exported via `functions/src/index.ts`)

---

## 1. Architecture Overview

RentSphere isolates rental business logic from payment gateway specifics via the `PaymentProviderAdapter` interface (`functions/src/payments.ts`):

- `RazorpayProviderAdapter`: Integrates official Razorpay REST API v1 (`https://api.razorpay.com/v1`) using Node server-side HTTPS + HTTP Basic Auth.
- `COD_OFFLINE`: Dedicated Cash on Delivery flow tracking expected/collected cash and deposits separately in `codCollections` and `securityDeposits`.

**Non-Negotiable Rules:**
1. Android never initializes Razorpay API secrets, Key Secrets, or Webhook Secrets.
2. Client callbacks never mark a booking or payment successful — `verifyPayment` validates HMAC-SHA256 signature (`orderId|paymentId`) **and** queries Razorpay `GET /v1/payments/{id}` directly.
3. Server-computed integer paise amounts from `bookings/{bookingId}.pricingSnapshot.grandTotalPaise` are authoritative.

---

## 2. Deposit Handling & Capability Matrix

| Payment Channel | `depositMode` | `isAuthHoldSupported` | Legal & UX Disclosure |
| :--- | :--- | :--- | :--- |
| `CARD_AUTH_HOLD` (Pre-auth supported) | `AUTH_HOLD` | `true` | Authorization hold on card limit; captured only for verified deductions |
| `UPI`, `CARD`, `NETBANKING`, `WALLET` | `COLLECTED_DEPOSIT` | `false` | Refundable deposit collected upfront (not a bank hold or escrow); refunded after inspection |
| `CASH_ON_DELIVERY` | `COD` | `false` | Collected directly at handover with physical collection confirmation |

---

## 3. Required Backend Secrets (Firebase Secret Manager / Runtime Env)

Configure separate secrets per environment (`DEVELOPMENT` / `STAGING` vs `PRODUCTION`):

- `RAZORPAY_KEY_ID` — Razorpay Key ID (Test Key `rzp_test_...` for staging; Live Key `rzp_live_...` for production)
- `RAZORPAY_KEY_SECRET` — Razorpay Key Secret (never committed to Git or placed in Android)
- `RAZORPAY_WEBHOOK_SECRET` — Dedicated webhook signing secret configured in Razorpay Dashboard

### Setting Secrets via Firebase CLI
```bash
firebase use staging   # or production
firebase functions:secrets:set RAZORPAY_KEY_ID
firebase functions:secrets:set RAZORPAY_KEY_SECRET
firebase functions:secrets:set RAZORPAY_WEBHOOK_SECRET
```

---

## 4. Webhook Endpoints & Raw-Body Signature Verification

Configure the following Cloud Functions HTTPS endpoints in the Razorpay Dashboard:

1. `processPaymentWebhook` (`payment.captured`, `payment.authorized`, `payment.failed`)
2. `processRefundWebhook` (`refund.processed`, `refund.failed`)
3. `processSettlementWebhook` (`transfer.settled`, `transfer.processed`, `transfer.failed`)

Every webhook handler:
- Verifies `x-razorpay-signature` via `HMAC-SHA256(webhookSecret, rawBody)` using constant-time `crypto.timingSafeEqual`.
- Deduplicates events atomically inside `paymentEvents/{eventId}` before updating `payments`, `refunds`, `ownerSettlements`, `bookings`, or `ledgerEntries`.

---

## 5. Marketplace Settlements & Connected Accounts

Owner settlements (`initiateOwnerSettlement`) use provider-approved connected/linked merchant accounts (`users/{ownerId}.linkedPayoutAccountId`):
- Owners must pass KYC verification (`kycVerified == true`).
- Eligible payout amount is computed strictly from backend `ledgerEntries` (`calculateOwnerEarnings`).
- Client apps cannot pass bank account numbers or IFSC codes at settlement time.
- Settlement stays `PENDING_PROVIDER_CONFIRMATION` until confirmed by `processSettlementWebhook` or `reconcileSettlement`.

---

## 6. Payment Test Checklist

- [ ] Online order creation uses server `grandTotalPaise` and rejects unauthorized/expired bookings.
- [ ] `verifyPayment` rejects invalid HMAC signature (`permission-denied`) and gateway amount mismatches.
- [ ] `processPaymentWebhook` rejects tampered raw-body signatures with HTTP `400`.
- [ ] Duplicate delivery of the same webhook `eventId` returns `duplicate: true` with zero duplicate `ledgerEntries`.
- [ ] Delayed payment response caught and reconciled via `reconcilePayment`.
- [ ] `payment.failed` webhook transitions booking to `PAYMENT_FAILED` cleanly.
- [ ] UPI/standard online deposits record `COLLECTED_DEPOSIT` (`isAuthHoldSupported: false`).
- [ ] COD orders create `codCollections/{bookingId}` and `securityDeposits/{bookingId}` (`depositMode: "COD"`).
- [ ] `initiateRefund` enforces remaining refundable bounds and idempotency keys, transitioning `REFUND_PENDING` -> `PROCESSED`.
- [ ] `initiateOwnerSettlement` rejects negative/unverified/over-limit payouts and awaits `transfer.settled` webhook.
