# RentSphere — Incident Response & Recovery Playbook

## 1. Severity Classification

| Severity | Definition | Target Response |
| :--- | :--- | :--- |
| **SEV-1 (Critical)** | Payment/webhook failures, security breach, unauthorized admin access, data corruption, or app crash loop on launch. | Immediate (`< 15 min`) |
| **SEV-2 (High)** | Handover/return verification outage, FCM push outage, Cloud Scheduler stall, or delayed refund processing. | `< 1 hour` |
| **SEV-3 (Medium)** | Non-blocking UI defect, single listing/dispute edge case, or slow query latency. | `< 1 business day` |

---

## 2. Incident Playbooks

### A. Payment or Refund Webhook Outage (SEV-1)
1. Check Razorpay Dashboard → **Settings → Webhooks → Delivery Logs** and Cloud Functions logs for `processPaymentWebhook` / `processRefundWebhook`.
2. Verify `RAZORPAY_WEBHOOK_SECRET` in Secret Manager matches the Razorpay Dashboard secret (signature mismatch causes `401`).
3. Once resolved, replay failed webhook events from Razorpay Dashboard — `paymentEvents` deduplication guarantees safe idempotent replay.
4. For any booking still stuck in `PENDING_PAYMENT` or `DEPOSIT_SETTLEMENT_PENDING`, run `reconcilePayment` or `reconcileRefund` as an active admin.

### B. Suspected Security Breach or Admin Account Compromise (SEV-1)
1. Immediately suspend the compromised account using Super Admin `suspendAdmin` or `suspendPlatformAccount` (revokes refresh tokens and clears custom claims immediately).
2. Inspect `adminAuditLogs` (`getAdminAuditLogs`) for all actions performed by the affected UID.
3. Rotate compromised secrets in Secret Manager and redeploy functions.
4. Preserve all logs and Firestore evidence before remediating affected records.

### C. Inventory / Reservation Stock Drift (SEV-2)
1. Confirm `expireUnpaidReservations` scheduler job is active and succeeding.
2. Run `expireStaleReservationsNow` (admin callable) to release any expired unpaid reservations immediately.
3. Inspect `inventoryReservations` vs. `items.{reservedStock, activeRentalStock}` and audit via `inventoryAuditLogs`.

### D. Faulty Release or Security Rule Regression (SEV-1)
1. Follow [ROLLBACK_GUIDE.md](./ROLLBACK_GUIDE.md) immediately:
   - Halt Google Play staged rollout.
   - Route Cloud Run function traffic back to the last known healthy revision.
   - Restore previous Firestore/Storage rules from Firebase Console Edit History.

---

## 3. Post-Incident Review Template

Every SEV-1 / SEV-2 incident must produce a short written record containing:
1. Incident timeline (detection, containment, resolution timestamps in UTC/IST).
2. Root cause and affected bookings/users/financial records.
3. Financial reconciliation confirmation (`payments`, `refunds`, `ledgerEntries` balanced).
4. Automated regression test added to prevent recurrence.
