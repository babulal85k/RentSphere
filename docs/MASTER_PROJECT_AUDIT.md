# RentSphere — Master Project Audit (Phase 0 Baseline)

**Project:** RentSphere (`com.rentsphere.app`)  
**Firebase Project:** `rentsphere-9a9a2` (Project Number `668215929537`, Functions region `us-central1`)  
**Base Commit Checkpoint:** `9dccf66` (`backup/pre-repair-phase0`, tag `phase-0-checkpoint`)  

---

## 1. Repository & Current Working-Tree State

- **Git `HEAD`:** `9dccf66` on `main` (matches `origin/main` and `backup/pre-repair-phase0`).
- **Pre-Phase-0-Gate Local Changes Present in Working Tree:**
  - Modified: `app/src/main/java/com/rentsphere/app/data/repository/RentalRepository.kt` (`observeItems()` filtered by `approvedByAdmin == true`; `uploadImage()` UID-scoped Storage paths + sensitive Base64 fallback blocked)
  - Modified: `firestore.rules`, `firebase.json`, `functions/package.json`, `functions/package-lock.json`, `functions/src/index.ts` (line 100 `AdminUserRecord` type fix)
  - Untracked: `.firebaserc`, `storage.rules`, `firestore.indexes.json`, `functions/test/rules.test.ts`, `gradle/gradle-daemon-jvm.properties`, `docs/` (`PROJECT_ARCHITECTURE.md`, `FIREBASE_CONFIGURATION.md`, `BACKEND_SETUP.md`, `DATABASE_SCHEMA.md`, `BOOKING_STATE_MACHINE.md`, `DATA_MIGRATION.md`, `SECURITY_RULES.md`).

---

## 2. Existing Functionality (Preserved & Observed)

### Android Client (`app/src/main/java/com/rentsphere/app/`)
- **Single-Activity Compose Architecture:** `MainActivity.kt` (1266 lines) wires `AuthRepository` and `RentalRepository` StateFlows/Flows to Compose screens.
- **Authentication UI & Repository (`AuthScreen.kt`, `AuthRepository.kt`):** Email/password login & registration, Phone OTP verification (`PhoneAuthProvider`), Google Sign-In UI, password reset email, Admin Security Gateway (`verifyAdminAccess`).
- **Borrower UI (`TakerHomeScreen.kt`, `ItemDetailScreen.kt`):**
  - Search, category filter, price sorting, `GeoScope` selector (`HYPER_LOCAL`, `CITY_WIDE`, `STATE_LEVEL`, `NATIONAL`), `IndianPinCodeDirectory` lookup, `ProductServiceabilityEngine` grouping (`Deliverable`, `Store Pickup`, `Not Deliverable`).
  - Item detail view with multi-photo gallery, 24h-period vs fixed-hour configurator, return method & delivery partner selectors, reviews list/dialog (`ItemReviewsDialog.kt`).
  - `TakerBookingCard` with remaining-time countdown, extend dialog, early return dialog + photo upload, pre-handover photo request.
- **Owner / Renter UI (`RoleScreens.kt` — `RenterStudioScreen`):**
  - Publish item form (`publishItem`), full edit dialog (`updateRentalItem` with stock, maintenance, damaged stock, delivery coverage, PINs, districts, duration settings), FIFO/LIFO booking queue & status filter chips, approve/decline, OTP entry, return partner assignment, recent condition photo upload.
- **Admin & Super Admin UI (`RoleScreens.kt`):**
  - `AdminCommandScreen` (KYC queue, item moderation, user management, dispute resolution, support) and `SuperAdminCommandScreen` (admin provisioning via Cloud Functions, role/department assignment, dashboard metrics, account suspension/ban/reactivation, audit logs).
- **Common Utilities:** Bilingual English/Hindi `Localization.kt`, `AppSettingsDialog.kt`, `HelpSupportDialog.kt` (SphereBot FAQ + support tickets), `ImageUploadHelper.kt` (camera via `FileProvider` + gallery + image compression), `NotificationHistoryDialog.kt`, `DeviceNotificationHelper.kt`, `RentSphereErrorHandler.kt`.

### Backend (`functions/src/`)
- **`index.ts` (2916 lines, 34 exports):**
  - Admin & Account Governance: `initializeSuperAdmin`, `verifyAdminAccess`, `getAdminDashboard`, `createAdmin`, `createPlatformUserAccount`, `suspendAdmin`, `assignAdminRole`/`promoteUserToAdmin`, `deleteAdminAccount`/`deletePlatformAccount`, `listPlatformAccounts`, `getPlatformAccountDetails`, `suspendPlatformAccount`, `banPlatformAccount`, `reactivatePlatformAccount`.
  - Rental Engine v2 (mostly disconnected from Android UI): `calculateBookingPrice`, `evaluateItemServiceability`, `createRentalBooking`, `updateVendorItemInventoryAndCoverage`, `generateHandoverChallenge`, `scanHandoverQR`, `verifyHandoverOTP`, `confirmHandover`, `requestReturn`, `approveReturnRequest`, `scheduleReturn`, `assignReturnPickup`, `generateReturnChallenge`, `scanReturnQR`, `verifyReturnOTP`, `confirmReturnReceipt`, `submitReturnInspection`, `processDepositRefund`.
- **`bootstrap.ts`:** CLI Super Admin bootstrapper writing `platformSettings/bootstrap`, `adminUsers`, `roles`, `departments`, `adminAuditLogs`, and Auth custom claims.
- **`types.ts`:** TypeScript domain types and permission matrix (`ALL_ROLES`, `ROLE_PERMISSIONS`, `ROLE_DEPARTMENTS`).

---

## 3. Broken, Disconnected & Duplicate Implementations

1. **Split-Brain Rental Engine (Critical):**
   - `MainActivity.kt` calls legacy client-direct Firestore methods (`createBooking`, `approveBooking`, `declineBooking`, `verifyHandoverOtp`, `extendRentalDuration`, `requestEarlyReturn`, `assignReturnDeliveryPartner`, `publishItem`, `updateRentalItem`, `submitReview`, `submitUserKyc`, `deleteOwnAccount`, `approveUserKyc`, `rejectUserKyc`, `approveRentalItem`, `rejectRentalItem`, `banUser`, `unbanUser`, `resolveDispute`).
   - Meanwhile, `RentalRepository.kt` lines 2872–3085 contain disconnected Cloud Functions wrappers (`calculateBookingPrice`, `createRentalBookingBackend`, `generateHandoverChallenge`, `scanHandoverQR`, `verifyHandoverOtpBackend`, `confirmHandoverBackend`, `requestReturnBackend`, `generateReturnChallenge`, `scanReturnQR`, `verifyReturnOtpBackend`, `confirmReturnReceiptBackend`, `submitReturnInspectionBackend`, `processDepositRefundBackend`) that are **never invoked** anywhere in the UI.
   - Under the new strict `firestore.rules`, all legacy client-direct writes will fail with `PERMISSION_DENIED` until migrated to Cloud Functions.
2. **Client ↔ Backend Contract Mismatches:**
   - `calculateBookingPrice` / `createRentalBooking`: Kotlin sends `productId`, `mode`, `requestedStartTimestamp`, `requestedEndTimestamp`, `deliveryScope`; TypeScript expects `itemId`, `durationMode`, `requestedStartAt`, `requestedEndAt`, `selectedScope`.
   - `BookingPricingSnapshot`: Kotlin expects `taxPaise`, `discountPaise`, `totalAmountPaise`; TypeScript returns `taxesPaise`, `discountsPaise`, `grandTotalPaise`.
   - `scanHandoverQR` / `scanReturnQR`: Kotlin sends `challengeToken`; TypeScript expects `qrToken`.
   - `confirmHandover`: Kotlin omits required `qrToken` and `enteredOtp`.
   - `generateReturnChallenge`, `scanReturnQR`, `verifyReturnOTP`, `confirmReturnReceipt`, `submitReturnInspection`: Kotlin sends `bookingId` (and omits `qrToken`/`enteredOtp` in `confirmReturnReceipt`); TypeScript expects `returnRequestId` (and `qrToken` + `enteredOtp`).
   - `processDepositRefund`: Kotlin sends `damageDeductionPaise` and `deductionReason`; TypeScript ignores them and reads only `{ bookingId }`.
   - `BookingStatus` enum: Kotlin defines 6 values (`PENDING_APPROVAL`, `APPROVED_AWAITING_PICKUP`, `ACTIVE_IN_USE`, `COMPLETED_RETURNED`, `DISPUTED`, `DECLINED`), missing `PENDING_PAYMENT`, `READY_FOR_HANDOVER`, `RETURN_REQUESTED`, `RETURN_SCHEDULED`, `RETURN_IN_TRANSIT`, `RETURN_RECEIVED`, `RETURN_INSPECTION_PENDING`, `DEPOSIT_SETTLEMENT_PENDING`, `COMPLETED`, `CANCELLED`, `PAYMENT_FAILED`, `EXPIRED`.
3. **Pricing Discrepancy:**
   - `ItemDetailScreen.kt` displays `damageShield` (5%) + `taxPaise` (18% GST), while `BookingRequest.grandTotalInr` uses `pricingSnapshot.totalAmountPaise` (excludes `damageShield`) when present, and falls back to `rentalSubtotalInr + damageShieldInr + logisticsFeeInr + refundableDepositInr` (excludes tax) when absent.
4. **UI-Only / Dead Controls:**
   - `RenterBookingCard` (`RoleScreens.kt` L1747–1856): "Physical Handover & Accessories Checklist" (`conditionNotes`, `accessoriesChecked`) and "Conduct Return Condition Inspection" (`selectedCondition`) store state in local `remember` variables and are never persisted or sent to the backend.
   - `TakerHomeScreen.kt`: `BookingEscrowBottomSheet` and `itemToBook` state are dead code (`itemToBook` is never assigned).
   - `TakerHomeScreen.kt` L88 hardcodes default `customerPinCode = "560001"`.
   - `RentalModels.kt` / `RentalRepository.kt` generates fake random courier tracking numbers (`"${partner.trackingPrefix}-${Random.nextInt(100000, 999999)}"`).

---

## 4. Security Vulnerabilities

1. **Plaintext OTPs in `bookings` Docs (Critical):** `BookingRequest` generates and persists `pickupOtp` and `returnOtp` directly on `bookings` documents, allowing an owner to read the borrower's secret OTP from Firestore without physical handover.
2. **Missing Auth & Ownership Checks in Backend Functions (Critical):**
   - `approveReturnRequest` checks `request.auth` only (does not check `vendorId == request.auth.uid` or admin).
   - `scheduleReturn`, `assignReturnPickup`, `scanReturnQR`, `verifyReturnOTP`, and `processDepositRefund` lack `if (!request.auth)` AND caller authorization checks completely.
   - `generateHandoverChallenge`, `scanHandoverQR`, `verifyHandoverOTP`, `confirmHandover`, `generateReturnChallenge`, `confirmReturnReceipt`, and `submitReturnInspection` check `request.auth` exists, but do not verify `request.auth.uid` is the booking's `takerId`, `ownerId`, assigned staff, or admin.
3. **Auth Shortcuts & Weaknesses (High):**
   - `AuthRepository.DEFAULT_MASTER_PIN = "998877"` exists as a constant in client code (`AuthRepository.kt` L77).
   - `sendEmailVerificationOtp` generates OTPs client-side in `pendingEmailOtps` and writes in-app notifications instead of backend/Firebase verification.
   - `AuthScreen` Google Sign-In dialog currently accepts typed email/role and hardcoded `"Bengaluru", "Karnataka"` (`AuthScreen.kt` L1055) rather than genuine Credential Manager Google ID token flow.
   - `RentalRepository.deleteOwnAccount` only soft-marks `users/{uid}.status = "INACTIVE"` from the client without deleting Firebase Auth or running lawful server-side deletion/retention processing.
4. **App Check Disabled & Missing FCM (Medium):**
   - Every Cloud Function sets `{ enforceAppCheck: false }`.
   - `firebase-appcheck-playintegrity` and `firebase-messaging` are absent from `app/build.gradle.kts`.
5. **Release Build Hygiene (Medium):**
   - `app/build.gradle.kts` disables release lint checks (`lint { checkReleaseBuilds = false; abortOnError = false }`), lacks production release signing config (`signingConfigs.release`), and defaults `isApprovedByAdmin = true` in `RentalItem` Kotlin data class constructor.

---

## 5. Missing Functionality Required for Public Launch

- **Single Account Dual Roles:** No `activeRole`, `borrowerEnabled`, `renterEnabled`, `switchActiveRole` backend function, or in-app role switcher; single-role signup only.
- **Guest Browsing:** Unauthenticated users are trapped on `AuthScreen` in `MainActivity.kt` instead of browsing public approved listings.
- **Cart & Multi-Owner Checkout:** No `cartItems`, multi-item cart UI, parent `checkouts` document, or multi-owner atomic reservation rollback.
- **Inventory Reservations & TTL Cleanup:** No `inventoryReservations` collection, `reservedStock`/`activeRentalStock` counters, or Cloud Scheduler job (`expireUnpaidReservations`) to release expired unpaid holds.
- **Real Payment Gateway & Financial Ledger:** Zero Razorpay (or any gateway) server SDK, order creation, signature verification, raw-body webhook handler, webhook deduplication (`paymentEvents`), `AUTH_HOLD` vs `COLLECTED_DEPOSIT` vs `COD` capability adapter, double-entry `ledgerEntries`, or `ownerSettlements` payout reconciliation.
- **Missing Backend Rental & Moderation Callables:** `createRentalItem`, `updateRentalItem`, `deleteRentalItem`, `submitListingForReview`, `approveListing`, `rejectListing`, `suspendListing`, `approveRentalBooking`, `declineRentalBooking`, `cancelRentalBooking`, `extendRental`, `getBookingDetails`, `getBookingTimeline`, `createDispute`, `submitDisputeEvidence`, `respondToDispute`, `resolveDispute`, `createSupportTicket`, `updateSupportTicket`, `submitReview`.
- **Dispute Centre, Rental Calendar, Owner Earnings Dashboard, Payment/Refund Receipts, Booking Timeline UI:** Not implemented in Android UI.
- **Automated Tests:** Zero Kotlin unit tests (`app/src/test` absent), zero Android UI tests (`app/src/androidTest` absent), and `functions/test/rental_engine.test.ts` / `security.test.ts` have not been verified against running Functions/Auth emulators yet.

---

## 6. Dependency & Environment Findings

- **Java / Gradle:** System `JAVA_HOME` is unset in shell; builds require Android Studio JBR (`C:\Program Files\Android\Android Studio\jbr`, OpenJDK `25.0.4.1`). `gradle/gradle-daemon-jvm.properties` sets `toolchainVersion=25`.
- **Node / Functions:** Local Node is `v22.24.0` while `functions/package.json` specifies `engines.node >= 20`. PowerShell blocks `npm.ps1`, so `npm.cmd` / `npx.cmd` must be used on Windows.
- **Dependencies:** `firebase-admin ^12.7.0`, `firebase-functions ^6.0.1`, `mocha ^10.7.0`, `@firebase/rules-unit-testing ^5.0.2` are installed and building cleanly.
- **Missing Play Release Assets/Links:** Signed release keystore configuration, external public account deletion URL (Privacy Policy currently points to email only), Play Store Data Safety / Financial Features declarations, and missing docs (`API_CONTRACT.md`, `BACKEND_FUNCTIONS.md`, `PAYMENT_GATEWAY_SETUP.md`, `FINANCIAL_LEDGER.md`, `BORROWER_WORKFLOW.md`, `RENTER_WORKFLOW.md`, `ADMIN_WORKFLOW.md`, `DEPLOYMENT_GUIDE.md`, `ROLLBACK_GUIDE.md`, `PLAY_STORE_RELEASE.md`, `TESTING_CHECKLIST.md`, `PRODUCTION_OPERATIONS.md`, `INCIDENT_RECOVERY.md`).

---

## 7. Migration & Production Blockers Summary

1. **Data Migration Needed Before Deployment:** Existing `users`, `items`, `bookings` (preserving `COMPLETED_RETURNED` and active rentals), `notifications` (backfilling `recipientUid`), and legacy `admin_audit_logs` must be non-destructively migrated (`schemaVersion: 2`) without breaking active bookings or deleting user records.
2. **Production Launch Blockers:**
   - All client-direct Firestore writes must be migrated to Cloud Functions before deploying strict `firestore.rules`.
   - Real payment gateway + webhook verification + ledger reconciliation must replace simulated escrow/COD notifications.
   - Plaintext OTPs must be removed from `bookings`.
   - Full emulator, unit, UI, and staging tests must pass before production deployment and Play Store submission.
