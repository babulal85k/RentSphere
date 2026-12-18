# RentSphere — Automated Testing & Security Hardening Checklist

## 1. Automated Test Coverage Matrix

| Scenario | Test Suite(s) | Layer |
| :--- | :--- | :--- |
| Guest browsing (approved listings only, blocked private reads) | `rules.test.ts`, `ComposeUiFlowsTest.kt` | Firestore Rules + Compose UI |
| New account registration & profile completion | `auth_roles.test.ts`, `ComposeUiFlowsTest.kt` | Backend Emulator + Compose UI |
| Dual-role single-UID account & role switching | `auth_roles.test.ts`, `RentalModelsAndDomainTest.kt`, `AuthAndNavigationStateTest.kt` | Backend + Android Unit |
| KYC approval, rejection, masked IDs & private Storage | `kyc_deletion.test.ts`, `rules.test.ts`, `RentalModelsAndDomainTest.kt` | Backend + Rules + Android Unit |
| Listing submission, moderation & approval | `listings_inventory.test.ts`, `rules.test.ts` | Backend + Firestore Rules |
| Out-of-stock booking & concurrent double-booking prevention | `booking_reservations.test.ts`, `RentalModelsAndDomainTest.kt` | Backend Atomic Tx + Unit |
| Multi-owner cart & atomic multi-owner checkout | `borrower_commerce.test.ts`, `ComposeUiFlowsTest.kt` | Backend + Compose UI |
| Online payment success, failure, signature & duplicate webhook | `payments_ledger.test.ts` | Backend Sandbox + HMAC |
| Security deposit refund & COD tracking | `payments_ledger.test.ts`, `return_disputes.test.ts` | Backend + Ledger |
| Handover challenge, invalid OTP, expiry & replay protection | `handover_security.test.ts`, `rental_engine.test.ts` | Backend Emulator |
| Rental extension | `borrower_commerce.test.ts` | Backend Emulator |
| Early return (zero overdue, stock restored) | `hardening_e2e.test.ts`, `rental_engine.test.ts` | Backend Emulator |
| Normal return, damage claim, dispute & admin arbitration | `return_disputes.test.ts` | Backend Emulator |
| Owner earnings & payout onboarding / settlements | `payments_ledger.test.ts`, `owner_studio.test.ts` | Backend Emulator |
| Account deletion & lawful retention | `kyc_deletion.test.ts`, `security.test.ts` | Backend Emulator |
| Unauthorized admin access & privilege escalation | `admin_governance.test.ts`, `rules.test.ts`, `security.test.ts` | Backend + Firestore Rules |
| FCM token lifecycle, OTP/ID/secret redaction & scheduler | `notifications_scheduler.test.ts` | Backend + Firestore Trigger |
| Offline, slow network, retry & idempotent booking retry | `NetworkRetryAndErrorHandlerTest.kt`, `hardening_e2e.test.ts` | Android Coroutines + Backend |
| App restart state restoration | `AuthAndNavigationStateTest.kt` | Android Unit |

---

## 2. Firebase App Check & Client Security Hardening

- **Android Client (`RentSphereApplication`):**
  - **Debug builds (`app/src/debug/.../AppCheckInitializer.kt`):** Installs `DebugAppCheckProviderFactory` (strictly excluded from release builds).
  - **Release builds (`app/src/release/.../AppCheckInitializer.kt`):** Installs `PlayIntegrityAppCheckProviderFactory` backed by Google Play Integrity.
- **Android Backup & Data Extraction (`AndroidManifest.xml` + `res/xml/data_extraction_rules.xml`):**
  - `android:allowBackup="false"`, `android:fullBackupContent="false"`, and `data_extraction_rules.xml` exclude all app files, databases, and shared preferences from cloud backup and device transfer.
- **Backend Enforcement (`functions/src/appCheckConfig.ts`):**
  - All Cloud Functions v2 callables reference `ENFORCE_APP_CHECK = process.env.ENFORCE_APP_CHECK === "true" && process.env.FUNCTIONS_EMULATOR !== "true"`.
  - **Activation Gate:** Enable `ENFORCE_APP_CHECK=true` in staging/production runtime config ONLY AFTER registering the app's SHA-256 certificate fingerprint in Firebase Console → App Check → Play Integrity and validating client attestation on staging builds (Phase 16).

---

## 3. Exact Verification Commands

### Backend Build
```powershell
cd functions
npm.cmd run build
```

### Android Unit, Retry, Auth & Compose UI Tests
```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat :app:testDebugUnitTest --console=plain
.\gradlew.bat :app:assembleDebug --console=plain
```

### Backend Emulator Verification Batches (All 16 Suites)
```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

# 1. Firestore & Storage Security Rules
.\functions\node_modules\.bin\firebase.cmd emulators:exec --only firestore,storage --project rentsphere-9a9a2 "functions\node_modules\.bin\mocha.cmd --timeout 60000 functions/lib/test/rules.test.js"

# 2. Core Governance, Auth, KYC, Listings, Bookings, Notifications & Hardening Batch
.\functions\node_modules\.bin\firebase.cmd emulators:exec --only auth,firestore,functions --project rentsphere-9a9a2 "functions\node_modules\.bin\mocha.cmd --timeout 90000 functions/lib/test/hardening_e2e.test.js functions/lib/test/security.test.js functions/lib/test/notifications_scheduler.test.js functions/lib/test/admin_governance.test.js functions/lib/test/auth_roles.test.js functions/lib/test/kyc_deletion.test.js functions/lib/test/listings_inventory.test.js functions/lib/test/booking_reservations.test.js functions/lib/test/owner_studio.test.js"

# 3. Commerce, Payments, Handover, Returns, Disputes & Engine Batch
$env:RAZORPAY_KEY_ID = "rzp_test_key_123"
$env:RAZORPAY_KEY_SECRET = "rzp_test_sandbox_secret_123"
$env:RAZORPAY_WEBHOOK_SECRET = "rzp_test_sandbox_secret_123"
$env:RAZORPAY_API_BASE_URL = "http://127.0.0.1:5919/v1"
.\functions\node_modules\.bin\firebase.cmd emulators:exec --only auth,firestore,functions --project rentsphere-9a9a2 "functions\node_modules\.bin\mocha.cmd --timeout 90000 functions/lib/test/backend_contracts.test.js functions/lib/test/payments_ledger.test.js functions/lib/test/borrower_commerce.test.js functions/lib/test/handover_security.test.js functions/lib/test/return_disputes.test.js functions/lib/test/rental_engine.test.js"
```
