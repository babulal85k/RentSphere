# RentSphere — Non-Destructive Schema v2 Data Migration Guide

## 1. Migration Engine & Guardrails

The migration script lives at [functions/src/migrations/migrateSchemaV2.ts](../functions/src/migrations/migrateSchemaV2.ts) and is exposed via `functions/package.json`:

- **Dry-Run Default:** Defaults to `--dry-run` (zero writes) unless `--apply` is explicitly supplied.
- **Zero Silent Data Loss:** Never deletes existing `users`, `items`, `bookings`, `payments`, `reviews`, `notifications`, or `adminAuditLogs` documents. Never marks active legacy bookings as `COMPLETED` or `CANCELLED`.
- **Idempotency:** Every upgraded document is stamped with `schemaVersion: 2` and `migratedAt`; re-running `--apply` performs `0` duplicate writes.
- **Batched Commits:** Writes in chunks of `<= 350` documents per Firestore batch and persists an immutable audit record under `migrationRuns/{runId}` on `--apply`.

---

## 2. Collection-by-Collection Transformations

| Collection | Preserved Fields | Schema v2 Additions / Safe Normalizations |
| :--- | :--- | :--- |
| **`users`** | `uid`, `fullName`, `role`, `kycStatus`, `kycVerified`, timestamps | Backfills `email`/`phoneNumber` from `phoneOrEmail`, `borrowerEnabled`, `renterEnabled`, `activeRole`, `status`. Masks plaintext `kycDocumentNumber` into `kycDocumentNumberMasked` + SHA-256 `kycDocumentNumberHash`, then removes plaintext `kycDocumentNumber`. |
| **`items`** | `ownerId`, `title`, images, pricing, location | Backfills `moderationStatus` (`APPROVED` if `approvedByAdmin`/`isApprovedByAdmin`, else `PENDING_REVIEW`), `dailyRatePaise`, `securityDepositPaise`, and reconciles 6-field inventory (`totalStock`, `reservedStock`, `activeRentalStock`, `underMaintenanceStock`, `damagedUnavailableStock`, `availableStock`). |
| **`bookings`** | All participant, item, date, payment & financial fields | Maps legacy statuses safely while retaining `legacyStatus`: `COMPLETED_RETURNED -> COMPLETED`, `PENDING -> PENDING_APPROVAL`, `APPROVED -> APPROVED_AWAITING_PICKUP`, `ACTIVE -> ACTIVE_IN_USE`. Removes plaintext `pickupOtp`/`returnOtp` strictly from terminal bookings (`COMPLETED`, `DECLINED`, `CANCELLED`, `PAYMENT_FAILED`, `EXPIRED`). Normalizes `pricingSnapshot` in integer paise. |
| **`inventoryReservations`** | Existing reservations | Backfills missing `RESERVED` / `ACTIVE` reservation records for live legacy bookings so concurrent booking transactions cannot oversell stock. |
| **`notifications`** | Existing subjects, bodies, timestamps | Backfills `recipientUid` from `recipientEmail` matching `users` so strict Firestore rules allow users to read historical notifications. |
| **`payments` / `reviews` / `adminAuditLogs`** | Complete financial, review, and governance history | Stamps `schemaVersion: 2` non-destructively and reports referential anomalies in the dry-run report. |

---

## 3. Mandatory Pre-Migration Backup

Always export Firestore to a dedicated Cloud Storage backup bucket before running `--apply` against staging or production:

```powershell
$ts = Get-Date -Format "yyyyMMdd-HHmmss"
gcloud firestore export "gs://<PROJECT_ID>-firestore-backups/pre-v2-$ts" --project=<PROJECT_ID>
```

Enable **Firestore Point-in-Time Recovery (PITR)** in Google Cloud Console → Firestore → Disaster Recovery before production migration.

---

## 4. Exact Execution Commands

### Step 1 — Compile Migration Script
```powershell
cd functions
npm.cmd run build
```

### Step 2 — Run Dry-Run Against Target Environment (Zero Mutations)
```powershell
# Local Emulator Dry-Run Validation
cd ..
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\functions\node_modules\.bin\firebase.cmd emulators:exec --only firestore --project rentsphere-9a9a2 "functions\node_modules\.bin\mocha.cmd --timeout 60000 functions/lib/test/migration_v2.test.js && node functions/lib/src/migrations/migrateSchemaV2.js --dry-run --project=rentsphere-9a9a2"

# Staging / Production Dry-Run (requires GOOGLE_APPLICATION_CREDENTIALS or gcloud ADC)
cd functions
node lib/src/migrations/migrateSchemaV2.js --dry-run --project=<TARGET_PROJECT_ID> > ../migration-dry-run-report.json
```

Inspect `migration-dry-run-report.json`:
- Confirm `collections.*.anomalies` has no unexplained items.
- Verify `legacyBookingStatusMappings`, `plaintextKycMaskedCount`, and `plaintextOtpRemovedCount` match expectations.

### Step 3 — Apply Migration (After Backup + Explicit Approval)
```powershell
cd functions
node lib/src/migrations/migrateSchemaV2.js --apply --project=<TARGET_PROJECT_ID> > ../migration-apply-report.json
```

### Step 4 — Verify Idempotency
```powershell
node lib/src/migrations/migrateSchemaV2.js --dry-run --project=<TARGET_PROJECT_ID>
# Expected: totalPlannedWrites: 0, totalAppliedWrites: 0
```
