# RentSphere — Staging & Production Deployment Guide

> **Policy:** Never deploy directly to production (`rentsphere-9a9a2`) without first validating on a dedicated staging Firebase project and obtaining explicit owner approval. Never commit API keys, service accounts, or signing keystores to Git.

---

## 1. Environment Topology

| Environment | Purpose | Firebase Project ID | Payment Mode | App Check |
| :--- | :--- | :--- | :--- | :--- |
| **DEVELOPMENT** | Local Emulator Suite & automated CI tests | `rentsphere-9a9a2` (emulated) | Local mock sandbox | `ENFORCE_APP_CHECK=false` (emulator bypass) |
| **STAGING** | Pre-release QA, live Razorpay Test Mode, Play Integrity test | `rentsphere-staging` *(create in Firebase Console)* | Razorpay **Test Mode** | `ENFORCE_APP_CHECK=false` -> validate client -> `true` |
| **PRODUCTION** | Public Google Play users | `rentsphere-9a9a2` | Razorpay **Live Mode** (post-KYC approval) | `ENFORCE_APP_CHECK=true` (Play Integrity enforced) |

> **Current CLI Status:** `firebase projects:list` currently shows only `rentsphere-9a9a2`. Create `rentsphere-staging` in Firebase Console (Blaze plan) before executing staging deployment.

---

## 2. One-Time Environment Provisioning (Staging & Production)

### A. Link Staging Alias in `.firebaserc`
```powershell
.\functions\node_modules\.bin\firebase.cmd use --add
# Select your newly created staging project and enter alias: staging
# Optionally map production alias to rentsphere-9a9a2: production
```

### B. Enable Required Google Cloud APIs
```powershell
gcloud services enable `
  cloudfunctions.googleapis.com `
  run.googleapis.com `
  cloudbuild.googleapis.com `
  cloudscheduler.googleapis.com `
  firestore.googleapis.com `
  firebasestorage.googleapis.com `
  fcm.googleapis.com `
  firebaseappcheck.googleapis.com `
  secretmanager.googleapis.com `
  --project=<TARGET_PROJECT_ID>
```

### C. Configure Backend Secrets (Never Put Secrets in Android or Git)
Use Firebase Functions Secrets / Google Cloud Secret Manager:
```powershell
.\functions\node_modules\.bin\firebase.cmd functions:secrets:set RAZORPAY_KEY_ID --project=<TARGET_PROJECT_ID>
.\functions\node_modules\.bin\firebase.cmd functions:secrets:set RAZORPAY_KEY_SECRET --project=<TARGET_PROJECT_ID>
.\functions\node_modules\.bin\firebase.cmd functions:secrets:set RAZORPAY_WEBHOOK_SECRET --project=<TARGET_PROJECT_ID>
```
Configure Razorpay Webhooks in Razorpay Dashboard → **Settings → Webhooks**:
- **Payment Webhook URL:** `https://us-central1-<TARGET_PROJECT_ID>.cloudfunctions.net/processPaymentWebhook`
  - Events: `payment.authorized`, `payment.captured`, `payment.failed`
- **Refund Webhook URL:** `https://us-central1-<TARGET_PROJECT_ID>.cloudfunctions.net/processRefundWebhook`
  - Events: `refund.created`, `refund.processed`, `refund.failed`
- **Settlement Webhook URL (after Route/marketplace approval):** `https://us-central1-<TARGET_PROJECT_ID>.cloudfunctions.net/processSettlementWebhook`

### D. Configure Firebase Console Services
1. **Authentication:** Enable Email/Password, Phone, and Google Sign-In; add SHA-1 and SHA-256 fingerprints of your debug/staging/release signing keys.
2. **Firestore:** Provision database in `asia-south1` (Mumbai) or matching project region; enable Point-in-Time Recovery (PITR).
3. **Storage:** Enable default Cloud Storage bucket.
4. **App Check:** Register Android app `com.rentsphere.app` with **Play Integrity** (release/staging SHA-256) and register internal QA debug tokens.

---

## 3. Ordered Deployment Procedure (Staging First, Then Production)

Always deploy backend infrastructure **before** releasing any Android client build that calls new functions.

### Step 1 — Pre-Flight Automated Verification
```powershell
cd functions
npm.cmd run build
cd ..
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain
```
Run all 17 backend emulator suites (see [TESTING_CHECKLIST.md](./TESTING_CHECKLIST.md)).

### Step 2 — Take Pre-Deployment Firestore Backup
```powershell
$ts = Get-Date -Format "yyyyMMdd-HHmmss"
gcloud firestore export "gs://<TARGET_PROJECT_ID>-firestore-backups/pre-deploy-$ts" --project=<TARGET_PROJECT_ID>
```

### Step 3 — Deploy Firestore Indexes, Firestore Rules, and Storage Rules
```powershell
.\functions\node_modules\.bin\firebase.cmd deploy --only firestore:indexes,firestore:rules,storage --project=<TARGET_PROJECT_ID>
```
Wait for composite indexes to reach **Enabled** in Firebase Console → Firestore → Indexes.

### Step 4 — Deploy Cloud Functions & Cloud Scheduler Jobs
```powershell
.\functions\node_modules\.bin\firebase.cmd deploy --only functions --project=<TARGET_PROJECT_ID>
```
Verify deployed function list and Cloud Scheduler jobs (`expireUnpaidReservations`, `processScheduledRentalTasks`):
```powershell
.\functions\node_modules\.bin\firebase.cmd functions:list --project=<TARGET_PROJECT_ID>
gcloud scheduler jobs list --location=us-central1 --project=<TARGET_PROJECT_ID>
```

### Step 5 — Execute Schema v2 Migration (Dry-Run -> Review -> Apply)
Follow [DATA_MIGRATION.md](./DATA_MIGRATION.md):
```powershell
cd functions
node lib/src/migrations/migrateSchemaV2.js --dry-run --project=<TARGET_PROJECT_ID>
# Inspect output carefully, then apply:
node lib/src/migrations/migrateSchemaV2.js --apply --project=<TARGET_PROJECT_ID>
```

### Step 6 — Bootstrap Root Super Admin (Fresh Project Only)
```powershell
cd functions
npm.cmd run bootstrap:check
# Only if not initialized yet:
npm.cmd run bootstrap
```

### Step 7 — Staging End-to-End Smoke Verification
Validate on a clean Android installation connected to staging:
1. Guest browsing shows only approved listings; private collections denied.
2. Sign-up, email verification, dual-role switching (`TAKER` <-> `RENTER`).
3. KYC upload (private Storage) & admin approval.
4. Listing submission (`PENDING_REVIEW`) & admin approval.
5. Multi-owner cart checkout + Razorpay Test Mode payment + verified webhook capture.
6. Handover QR/OTP verification, active rental, return request, inspection, and verified refund.
7. Push notification delivery via FCM and logout token cleanup.
8. Verify App Check metrics in Firebase Console show verified Play Integrity requests; once `100%` of active staging builds pass attestation, set `ENFORCE_APP_CHECK=true` and redeploy functions.

### Step 8 — Production Approval Gate
Before running Steps 2–7 against `rentsphere-9a9a2`:
- Staging smoke checklist is 100% signed off.
- Rollback snapshot tag and Firestore backup path are recorded (see [ROLLBACK_GUIDE.md](./ROLLBACK_GUIDE.md)).
- Explicit owner approval is documented.
