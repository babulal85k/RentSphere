# RentSphere — Database Security Rebuild Deployment Guide

- **Firebase Project:** `rentsphere-9a9a2`
- **Functions Region:** `us-central1`
- **Pre-Rebuild Backup Directory:** `backups/security_rebuild_pre/`
  - `backups/security_rebuild_pre/firestore.rules`
  - `backups/security_rebuild_pre/storage.rules`
  - `backups/security_rebuild_pre/firebase.json`
  - `backups/security_rebuild_pre/firestore.indexes.json`

> [!CAUTION]
> **Deployment Order Matters.** Deploy updated **Cloud Functions FIRST**, run the **Security Hardening Data Migration SECOND**, and deploy the stricter **`firestore.rules` and `storage.rules` THIRD**. Deploying rules before running the data migration can temporarily hide legacy `reviews` lacking a `status` field or block legacy `adminUsers` lacking an explicit `permissions` array.

---

## Step 1 — Pre-Deployment Firestore Export Backup

Create a managed Firestore backup in Google Cloud Storage before mutating any production documents or security rules:

```bash
gcloud config set project rentsphere-9a9a2
gcloud firestore export gs://rentsphere-9a9a2-backups/pre-security-rebuild-$(date +%Y%m%d-%H%M%S)
```

Verify the export operation completes cleanly before continuing:

```bash
gcloud firestore operations list
```

---

## Step 2 — Local Emulator Gate Verification

Ensure all local builds and Firebase Emulator security tests pass cleanly on your machine:

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

# 1. Build TypeScript Cloud Functions
cd functions
npm.cmd run build
cd ..

# 2. Run 56 Firestore/Storage rules tests + 8 RBAC/Governance callable tests
.\functions\node_modules\.bin\firebase.cmd emulators:exec --only auth,firestore,functions,storage --project rentsphere-9a9a2 `
  "cd functions && npx mocha lib/test/rules.test.js --timeout 90000 --exit && npx mocha lib/test/admin_rbac_console.test.js lib/test/admin_governance.test.js --timeout 90000 --exit"

# 3. Run Phase 14 security migration dry-run & apply verification
.\functions\node_modules\.bin\firebase.cmd emulators:exec --only firestore --project rentsphere-9a9a2 `
  "cd functions && npx mocha lib/test/security_migration.test.js --timeout 60000 --exit"

# 4. Verify Android unit tests & debug APK build
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain
```

---

## Step 3 — Deploy Hardened Cloud Functions First

Deploy the updated Cloud Functions (including `dismissNotifications`, `verifyUserAccountActive` guards on return/review callables, and `status: "APPROVED"` on `submitReview`):

```powershell
cd C:\Users\babul\AndroidStudioProjects\RentSphere
.\functions\node_modules\.bin\firebase.cmd use rentsphere-9a9a2
.\functions\node_modules\.bin\firebase.cmd deploy --only functions --project rentsphere-9a9a2
```

Verify all 105 functions deploy cleanly without runtime errors in Google Cloud Console / Firebase Functions logs:

```powershell
.\functions\node_modules\.bin\firebase.cmd functions:log --only dismissNotifications,submitReview,verifyReturnOTP --project rentsphere-9a9a2
```

---

## Step 4 — Execute Security Hardening Data Migration (Dry-Run -> Review -> Apply)

### Option A (Recommended — Zero Local Credentials): Super Admin Console Callable
The Super-Admin-only Cloud Function `runSecurityHardeningMigration` (`us-central1`) executes inside Google Cloud using Firebase Admin SDK's built-in service account — no `gcloud` CLI or downloadable service-account JSON key is required:

1. Sign into the RentSphere Android app as an active **Super Admin**.
2. Open **Governance -> Audit Logs & Security**.
3. Tap **Run Dry-Run Audit** (`dryRun = true`) and review the reported counts (`plaintextOtpFieldsRemoved`, `reviewsStatusBackfill`, `unauthorizedAdminFlagsDetected`, `itemsStockAudit.anomalies`).
4. Tap **Apply Hardening** (`dryRun = false`) and confirm. An immutable `SECURITY_HARDENING_MIGRATION_APPLY` entry is logged automatically in `adminAuditLogs`.
5. Tap **Run Dry-Run Audit** a second time to verify `Planned Writes: 0` (idempotency confirmed).

### Option B (Operator CLI): Standalone Script with ADC
Authenticate Application Default Credentials (`gcloud auth application-default login` or `GOOGLE_APPLICATION_CREDENTIALS` pointing to an operator service account with Firestore Datastore User role — **never commit credentials to Git**).

### 4A. Mandatory Dry-Run Inspection
```powershell
cd C:\Users\babul\AndroidStudioProjects\RentSphere\functions
npm.cmd run build
npm.cmd run migrate:security:dry-run -- --project=rentsphere-9a9a2
```

Inspect the printed JSON report:
- `plaintextOtpFieldsRemoved`: count of legacy plaintext `pickupOtp`/`returnOtp`/`handoverOtp` fields scheduled for removal.
- `reviewsStatusBackfill.plannedUpdates`: count of legacy reviews scheduled to receive `status: "APPROVED"`.
- `adminUsersPermissionBackfill.plannedUpdates`: count of legacy `adminUsers` docs scheduled to receive canonical `permissions` and `status`.
- `unauthorizedAdminFlagsDetected`: any `users/{uid}` docs with spoofed `isAdmin`/`role: ADMIN` lacking a valid `adminUsers/{uid}` record.
- `itemsStockAudit.anomalies`: any listings with negative or inconsistent stock counters for manual review.

### 4B. Apply Non-Destructive Hardening Migration
```powershell
npm.cmd run migrate:security:apply -- --project=rentsphere-9a9a2
```

### 4C. Confirm Idempotency
Re-run `npm.cmd run migrate:security:dry-run -- --project=rentsphere-9a9a2` and confirm `totalPlannedWrites` is `0`.

---

## Step 5 — Deploy Firestore Indexes, Firestore Rules, and Storage Rules

```powershell
cd C:\Users\babul\AndroidStudioProjects\RentSphere
.\functions\node_modules\.bin\firebase.cmd deploy --only firestore:indexes,firestore:rules,storage --project rentsphere-9a9a2
```

---

## Step 6 — Post-Deployment Production Smoke Checks

1. **Public Guest Discovery:** Open Android app logged out -> verify approved listings load, pending listings do NOT appear, and reviews load.
2. **Borrower Lifecycle:** Sign in as Borrower -> verify profile read/update, cart add/update/delete, booking creation via `createRentalBooking`, notification mark-as-read, and notification dismissal via `dismissNotifications`.
3. **Owner Lifecycle:** Switch to Owner workspace -> verify uploading a listing photo to `/items/{ownerUid}/...`, viewing own bookings, and verifying handover/return via OTP/QR callables.
4. **KYC Privacy Check:** Upload KYC photo -> confirm uploader and KYC-permitted Admin can view it; confirm another user receives `403 / permission-denied`.
5. **Admin RBAC Check:** Sign in as `support_agent` -> verify support tickets work while financial reports, audit logs, and platform config are denied at both Rules and Cloud Functions layers.
6. **Super Admin Check:** Sign in as `super_admin` -> verify `adminUsers`, `adminAuditLogs`, `platformSettings`, and `adminInvitations` operate normally.

---

## Step 7 — Instant Rollback Procedure

If an unexpected production compatibility issue occurs after rules deployment:

```powershell
# 1. Restore pre-rebuild rules from verified backup snapshot
Copy-Item backups\security_rebuild_pre\firestore.rules .\firestore.rules -Force
Copy-Item backups\security_rebuild_pre\storage.rules .\storage.rules -Force

# 2. Redeploy previous rules immediately
.\functions\node_modules\.bin\firebase.cmd deploy --only firestore:rules,storage --project rentsphere-9a9a2
```

To restore Firestore data if needed (only in a catastrophic event):

```bash
gcloud firestore import gs://rentsphere-9a9a2-backups/<export-folder-name>
```
