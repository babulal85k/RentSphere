# RentSphere — Emergency Rollback & Recovery Guide

## 1. Rollback Principles

1. **Stabilize First, Investigate Second:** Stop user-facing impact immediately (halt Play rollout, disable App Check enforcement if attestation misconfigured, or revert faulty rules/functions).
2. **Protect Financial Integrity:** Never delete `payments`, `refunds`, `securityDeposits`, `ledgerEntries`, or `ownerSettlements` documents during rollback. Reconcile any in-flight Razorpay events via `reconcilePayment` / `reconcileRefund`.
3. **Use Verified Git Checkpoints:** Every verified phase has a local recoverable Git tag (`phase-11-gate-snapshot` through `phase-16-gate-snapshot`).

---

## 2. Cloud Functions Rollback

### Option A — Roll Back Specific Function Revision (Fastest — < 2 Minutes)
Cloud Functions v2 runs on Cloud Run revisions. Route 100% traffic back to the previous healthy revision:

```powershell
# List recent revisions for a function (lowercase service name)
gcloud run revisions list --service=<function-name> --region=us-central1 --project=<TARGET_PROJECT_ID>

# Shift 100% traffic back to last known good revision
gcloud run services update-traffic <function-name> `
  --to-revisions=<PREVIOUS_REVISION_NAME>=100 `
  --region=us-central1 `
  --project=<TARGET_PROJECT_ID>
```

### Option B — Redeploy Previous Git Tag
```powershell
git checkout <LAST_KNOWN_GOOD_TAG> -- functions/
cd functions
npm.cmd ci
npm.cmd run build
cd ..
.\functions\node_modules\.bin\firebase.cmd deploy --only functions --project=<TARGET_PROJECT_ID>
```

### Option C — Emergency App Check Enforcement Rollback
If legitimate Play Store users fail App Check due to a missing SHA-256 fingerprint:
1. Set `ENFORCE_APP_CHECK=false` in the Functions runtime environment and redeploy, **or** disable enforcement temporarily in Firebase Console → **App Check → APIs**.
2. Register the missing Google Play App Signing SHA-256 certificate in Firebase Console → **Project Settings** & **App Check**.
3. Re-enable enforcement only after metrics confirm valid attestation.

---

## 3. Firestore & Storage Security Rules Rollback

### Via Firebase Console (Instant)
1. Open Firebase Console → **Firestore Database → Rules** (or **Storage → Rules**).
2. Open the **Edit History** sidebar.
3. Select the last verified release timestamp and click **Restore** → **Publish**.

### Via CLI from Git Tag
```powershell
git checkout <LAST_KNOWN_GOOD_TAG> -- firestore.rules storage.rules
.\functions\node_modules\.bin\firebase.cmd deploy --only firestore:rules,storage --project=<TARGET_PROJECT_ID>
```

---

## 4. Firestore Database & Schema v2 Migration Rollback

### When Rollback Is Needed
- Schema v2 migration is additive and backward-compatible (`RentalModels.kt` reads both `*Paise` and legacy `*Inr`, and both `COMPLETED` and `COMPLETED_RETURNED`), so code rollback rarely requires database restoration.
- Only restore Firestore if document corruption occurred.

### Restore from Pre-Migration Backup Export
```powershell
# 1. Pause Cloud Scheduler jobs to stop background writes during restore
gcloud scheduler jobs pause expireUnpaidReservations --location=us-central1 --project=<TARGET_PROJECT_ID>
gcloud scheduler jobs pause processScheduledRentalTasks --location=us-central1 --project=<TARGET_PROJECT_ID>

# 2. Import pre-migration snapshot (restore specific collections or full database)
gcloud firestore import "gs://<TARGET_PROJECT_ID>-firestore-backups/pre-deploy-<TIMESTAMP>" `
  --collection-ids=users,items,bookings,inventoryReservations,notifications `
  --project=<TARGET_PROJECT_ID>

# 3. Reconcile any Razorpay payments/refunds captured during the outage window
#    using reconcilePayment / reconcileRefund callables as an active admin.

# 4. Resume Cloud Scheduler jobs
gcloud scheduler jobs resume expireUnpaidReservations --location=us-central1 --project=<TARGET_PROJECT_ID>
gcloud scheduler jobs resume processScheduledRentalTasks --location=us-central1 --project=<TARGET_PROJECT_ID>
```

---

## 5. Android Play Store Rollout Halt

1. Open **Google Play Console → Release → Production**.
2. Click **Halt rollout** immediately to stop further installs/updates while keeping the previous healthy version active for new installs.
3. Ship a patched higher `versionCode` release (Play Console never allows downgrading `versionCode` directly).

---

## 6. Post-Rollback Verification Checklist

- [ ] `firebase functions:log --project=<TARGET_PROJECT_ID>` shows zero elevated 5xx or permission-error spikes.
- [ ] Razorpay Dashboard webhook delivery log shows `200 OK` (replay any failed webhook events after recovery; `paymentEvents` deduplication makes replays safe).
- [ ] Run `getAdminFinancialReport` and verify `ledgerEntries` balance (`totalDebitsPaise == totalCreditsPaise`).
- [ ] Document root cause and corrective actions before attempting re-deployment.
