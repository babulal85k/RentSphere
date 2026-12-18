# RentSphere — Production Operations Runbook

## 1. Daily Operational Monitoring

| System | Signal to Check | Target Health | Where to Inspect |
| :--- | :--- | :--- | :--- |
| **Cloud Functions** | 5xx error rate, timeout spikes, cold-start latency | `< 0.5%` error rate | Google Cloud Console → Cloud Run / Cloud Functions Logs |
| **Cloud Scheduler** | `expireUnpaidReservations` (10m) & `processScheduledRentalTasks` (15m) | `200 OK` every tick | Google Cloud Console → Cloud Scheduler |
| **Payments & Webhooks** | `processPaymentWebhook`, `processRefundWebhook`, `processSettlementWebhook` | `100%` verified signatures, `0` unprocessed failures | Razorpay Dashboard → Webhooks + Firestore `paymentEvents` |
| **Financial Ledger** | Balanced debits/credits (`getAdminFinancialReport`) | `totalDebitsPaise == totalCreditsPaise` | Admin Command → Financial Report |
| **App Check** | Play Integrity attestation pass rate | `> 99%` verified | Firebase Console → App Check |
| **FCM Notifications** | `onNotificationCreated` dispatch & stale token pruning | `0` uncaught trigger failures | Cloud Functions Logs |

---

## 2. Moderation, KYC & Dispute SLAs

1. **KYC Review (`reviewKyc`):** Target review within 24 hours. Verify document clarity and identity match; never copy or export private KYC images outside approved review sessions. Always supply an explicit rejection reason on rejection.
2. **Listing Moderation (`approveListing` / `rejectListing`):** Verify photographs, realistic pricing/deposit, clear condition description, and valid pickup/serviceability area before approval.
3. **Dispute Arbitration (`resolveDispute`):** Review before-rental `handoverRecords` photos alongside after-rental `returnInspections` photos and both parties' evidence before setting `approvedDeductionPaise`. Disputed deposits remain frozen until resolved.
4. **Support Tickets (`updateSupportTicket`):** Triage high-priority active rental or payment issues within 4 hours.

---

## 3. Financial Reconciliation Routine (Weekly)

1. Run `getAdminFinancialReport` as an active verified admin.
2. Compare captured totals in `payments` against Razorpay Settlement reports for the same period.
3. Review any `refunds` or `ownerSettlements` flagged as `PENDING` for > 24 hours (automatically alerted by `processScheduledRentalTasks`) and invoke `reconcilePayment`, `reconcileRefund`, or `reconcileSettlement`.
4. Never manually edit documents in `ledgerEntries`; create reversal/adjustment entries only through server functions.

---

## 4. Backup, Secret Rotation & Access Hygiene

- **Automated Backups:** Schedule daily Cloud Scheduler Firestore exports to a versioned Cloud Storage bucket (`gs://<PROJECT_ID>-firestore-backups/`) with 30-day retention plus Firestore PITR enabled.
- **Secret Rotation:** Rotate Razorpay webhook secrets and API keys quarterly via `firebase functions:secrets:set` followed by a zero-downtime function redeploy.
- **Admin Governance:** Periodically audit `adminUsers` and `adminAuditLogs` (`getAdminAuditLogs`). Immediately suspend departing staff via `suspendAdmin` (revokes refresh tokens + custom claims).
