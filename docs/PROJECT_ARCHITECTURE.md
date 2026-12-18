# RentSphere — System Architecture, Security Audit & Contract Alignment

## 1. High-Level Architecture

RentSphere is a multi-role peer-to-peer and vendor equipment rental marketplace composed of:
- **Android Client (`app/`, Kotlin + Jetpack Compose Material 3):** Single-activity architecture (`MainActivity.kt`) targeting `com.rentsphere.app` (`minSdk 26`, `compileSdk/targetSdk 36`).
- **Firebase Cloud Functions v2 (`functions/src/`, TypeScript / Node.js 20):** Authoritative backend runtime deployed to region `us-central1` on Firebase project `rentsphere-9a9a2`.
- **Cloud Firestore & Firebase Storage:** Real-time state streams for UI presentation (`firestore.rules` + `firestore.indexes.json`), with backend-only writes for sensitive transactional state.

```mermaid
flowchart LR
    UI["Android Compose UI (TakerHomeScreen, ItemDetailScreen, RoleScreens)"] --> Repo["Repository Layer (AuthRepository, RentalRepository)"]
    Repo -->|"Public/Authorized Reads"| FS["Cloud Firestore"]
    Repo -->|"Authorized Media Uploads"| ST["Firebase Storage"]
    Repo -->|"All Mutations & Transactions (HTTPS Callable)"| CF["Cloud Functions v2 (us-central1)"]
    CF -->|"Admin SDK Transactions"| FS
    PG["Payment Gateway (Webhooks + Server API)"] -->|"Signed Webhooks"| CF
```

---

## 2. Current Module & Dependency Map

### Android Modules (`app/src/main/java/com/rentsphere/app/`)
- `MainActivity.kt`: Root session/navigation orchestrator observing `AuthRepository` (`authState`, `currentUserFlow`) and `RentalRepository` (`observeItems`, `observeBookingsForUser`, `observeItemsForOwner`, `observeNotificationsForUser`, admin streams).
- `data/model/RentalModels.kt`: Domain models (`UserProfile`, `UserRole`, `RentalItem`, `BookingRequest`, `BookingStatus`, `BookingPricingSnapshot`, `HandoverRecord`, `ReturnRequest`, `ReturnInspection`, `DamageClaim`, `IndianPinCodeDirectory`, `ProductServiceabilityEngine`).
- `data/repository/AuthRepository.kt`: Firebase Auth (Email/Password, Phone OTP, Google Credential Manager), admin gate (`verifyAdminAccess`).
- `data/repository/RentalRepository.kt`: Firestore listeners, Storage image upload, legacy direct-write rental mutations, admin Cloud Function callers, and disconnected rental-engine Cloud Function wrappers (lines 2872–3085).
- `ui/auth/AuthScreen.kt`: Auth and registration UI (`TAKER` / `RENTER` selection, admin login).
- `ui/taker/TakerHomeScreen.kt` & `ItemDetailScreen.kt`: Borrower discovery, PIN selector, serviceability grouping, rental configuration, booking tracking, extensions, early returns, and reviews.
- `ui/roles/RoleScreens.kt`: `RenterStudioScreen`, `AdminCommandScreen`, `SuperAdminCommandScreen`, `AccountSuspendedScreen`, `CreateUserAccountDialog`.
- `ui/common/`: `AppSettingsDialog.kt`, `HelpSupportDialog.kt`, `ImageUploadHelper.kt`, `ItemReviewsDialog.kt`, `NotificationHistoryDialog.kt`, `Localization.kt`, `RentSphereLogo.kt`.
- `util/`: `RentSphereErrorHandler.kt`, `DeviceNotificationHelper.kt`.

### Backend (`functions/src/`)
- `index.ts`: 34 exported Cloud Functions (`initializeSuperAdmin`, `verifyAdminAccess`, `getAdminDashboard`, `createAdmin`, `createPlatformUserAccount`, `suspendAdmin`, `assignAdminRole`, `deleteAdminAccount`, `listPlatformAccounts`, `getPlatformAccountDetails`, `suspendPlatformAccount`, `banPlatformAccount`, `reactivatePlatformAccount`, `calculateBookingPrice`, `evaluateItemServiceability`, `createRentalBooking`, `updateVendorItemInventoryAndCoverage`, `generateHandoverChallenge`, `scanHandoverQR`, `verifyHandoverOTP`, `confirmHandover`, `requestReturn`, `approveReturnRequest`, `scheduleReturn`, `assignReturnPickup`, `generateReturnChallenge`, `scanReturnQR`, `verifyReturnOTP`, `confirmReturnReceipt`, `submitReturnInspection`, `processDepositRefund`).
- `bootstrap.ts`: First-time Super Admin bootstrapper (`platformSettings/bootstrap`).
- `types.ts`: Shared TypeScript interfaces and role/permission definitions.

---

## 3. Target Account & Role Architecture (Phase 4 Target)

- **Unified Account Model:** One Firebase Auth UID and `users/{uid}` document per person supporting independent `borrowerEnabled` and `renterEnabled` capabilities plus `activeRole` (`TAKER` or `RENTER`) switching without creating duplicate accounts.
- **Privileged Roles:** `ADMIN` and `SUPER_ADMIN` remain strictly isolated in `adminUsers/{uid}` + Firebase Custom Claims (`admin: true`, `superAdmin: true`, `role`), never self-assignable from the client.
- **Public Catalog Browsing:** Approved, active listings (`approvedByAdmin == true && isAvailable == true && inventoryStatus == "ACTIVE"`) are readable without login; booking, cart, checkout, payment, listing, KYC, and account mutations require Firebase Authentication.

---

## 4. Phase 1 Security & Architecture Audit Findings

| Severity | Finding | Current Location | Required Remediation |
| :--- | :--- | :--- | :--- |
| **CRITICAL** | Permissive Firestore rules allow any authenticated user to read/create/update/delete `items`, `bookings`, `notifications`, `reviews`, `support_tickets` | `firestore.rules` L107–L130 | Lock down client writes on `bookings`, `items` moderation fields, and financial/challenge collections; restrict reads by ownership/participation (Phase 3) |
| **CRITICAL** | Missing Firebase Storage rules (`storage.rules` absent) & Base64 Firestore fallback in `uploadImage` | `RentalRepository.kt` L2569–L2576 | Add strict `storage.rules` enforcing auth, MIME type, size, and private `kyc/{uid}/` access; remove silent Base64 fallback for KYC/sensitive uploads (Phase 3/4) |
| **CRITICAL** | Plaintext 4-digit `pickupOtp` & `returnOtp` stored directly on `bookings` docs readable by owners/any auth user | `RentalModels.kt` L574–L575; `RentalRepository.kt` L2000+ | Remove plaintext OTP fields from `bookings`; use salted SHA-256 hashes in backend-only `handoverChallenges` / `returnChallenges` (Phase 5/10) |
| **CRITICAL** | Missing `request.auth` & participant checks on backend return/settlement callables (`approveReturnRequest`, `scheduleReturn`, `assignReturnPickup`, `scanReturnQR`, `verifyReturnOTP`, `processDepositRefund`) | `functions/src/index.ts` L2548–L2840 | Enforce `request.auth`, participant/admin role checks, and valid state transitions on every callable (Phase 5/10/11) |
| **HIGH** | Split-brain architecture: `MainActivity.kt` calls legacy client-side Firestore methods instead of Cloud Functions Rental Engine | `MainActivity.kt` L387–L658; `RentalRepository.kt` L1914–L2452 | Migrate all booking, approval, handover, extension, return, inspection, and settlement flows to Cloud Functions (Phase 5–11) |
| **HIGH** | Zero server-side payment gateway integration; `ONLINE_ESCROW` and `CASH_ON_DELIVERY` are simulated via notification strings | `RentalRepository.kt` L2010–L2192; `ItemDetailScreen.kt` L950–L995 | Implement backend `PaymentProvider` adapter (Razorpay + verified webhooks + COD tracking + deposit capability adapter + immutable ledger) (Phase 7) |
| **HIGH** | Unenforced stock, overlap, KYC, and serviceability checks on client `createBooking`; no reservation expiry | `RentalRepository.kt` L1914–L2081; `ItemDetailScreen.kt` | Enforce atomic reservations (`inventoryReservations`) with TTL expiration and server-side checks in `createRentalBooking` & `createCheckout` (Phase 5/6) |
| **HIGH** | Missing backend endpoints for owner item creation/editing, booking approval/decline, extensions, disputes, and settlements | `functions/src/index.ts` | Implement complete callable surface listed in Section 5 below (Phase 5–12) |
| **MEDIUM** | Hardcoded default PIN `"560001"` in `TakerHomeScreen` | `TakerHomeScreen.kt` L88 | Initialize from user profile PIN / GPS lookup with explicit "Select Location" prompt (Phase 8) |
| **MEDIUM** | Pricing mismatch: UI shows 5% `damageShield` while `BookingPricingSnapshot` computes 18% `taxesPaise` and omits `damageShield` | `ItemDetailScreen.kt` L81–L87; `RentalModels.kt` L615–L620 | Single authoritative server-calculated `BookingPricingSnapshot` displayed identically across detail, cart, and checkout (Phase 5/8) |
| **MEDIUM** | UI-only checklists (`showHandoverInspection`, `showReturnInspectionDialog`) never persist data; `BookingEscrowBottomSheet` (`itemToBook`) is dead code; no Cart or Dispute UI | `RoleScreens.kt` L1747–L1856; `TakerHomeScreen.kt` L77 | Wire real inspection submissions, Cart, and Dispute Centre; remove dead bottom sheet (Phase 8–11) |
| **MEDIUM** | `enforceAppCheck: false` across Cloud Functions and no FCM dependency in `app/build.gradle.kts` | `functions/src/index.ts`; `app/build.gradle.kts` | Enable Firebase App Check (`firebase-appcheck-playintegrity`) and FCM (`firebase-messaging`) prior to staging/prod (Phase 12/14/15) |

---

## 5. Callable Function Parameter & Schema Contract Alignment Matrix

All known mismatches between `RentalRepository.kt` (lines 2872–3085) and `functions/src/index.ts` are standardized below as the canonical contract for Phase 5+:

| Callable Function | Current Kotlin Wrapper (`RentalRepository.kt`) | Current TypeScript (`functions/src/index.ts`) | Canonical Target Contract (Phase 5+) |
| :--- | :--- | :--- | :--- |
| `calculateBookingPrice` | Sends `productId`, `mode`, `requestedStartTimestamp`, `requestedEndTimestamp`, `numberOfPeriods`; expects `taxPaise`, `discountPaise`, `totalAmountPaise` | Expects `itemId`, `durationMode`, `requestedStartAt`, `requestedEndAt`, `numberOfPeriods`, `deliveryFeePaise`; returns `taxesPaise`, `discountsPaise`, `grandTotalPaise` | Request: `{ itemId, durationMode, quantity, requestedStartAt, requestedEndAt, numberOfPeriods, deliveryMethod, destinationPinCode }` → Returns canonical `BookingPricingSnapshot` (`taxesPaise`, `discountsPaise`, `grandTotalPaise`, `securityDepositPaise`, `deliveryFeePaise`, `platformCommissionPaise`, `rentalChargePaise`) |
| `createRentalBooking` | Sends `productId`, `mode`, `requestedStartTimestamp`, `requestedEndTimestamp`, `deliveryScope`; expects `bookingId` | Expects `itemId`, `durationMode`, `requestedStartAt`, `requestedEndAt`, `selectedScope`, `deliveryMethod`, `destinationPinCode`, `quantity`; returns `{ success, booking }` | Request: `{ itemId, durationMode, quantity, requestedStartAt, requestedEndAt, numberOfPeriods, selectedScope, deliveryMethod, deliveryPartner, destinationPinCode, customerLat, customerLon, customerDistrict, customerState, returnMethod, paymentMethod, idempotencyKey }` → Returns `{ success, bookingId, booking, reservationExpiresAt }` |
| `generateHandoverChallenge` | `{ bookingId }` | `{ bookingId }` → `{ success, bookingId, qrToken, customerOtp, expiresAt }` | Keep `{ bookingId }` (authorized: `takerId` only for reading `customerOtp`, or `ownerId`/`takerId` to initiate); **never** store plaintext OTP in `bookings` |
| `scanHandoverQR` | Sends `challengeToken` | Expects `qrToken` | Canonicalize on `{ bookingId, qrToken }` |
| `verifyHandoverOTP` | `{ bookingId, enteredOtp }` | `{ bookingId, enteredOtp }` | Enforce caller is `ownerId` or assigned delivery/admin actor |
| `confirmHandover` | Sends `{ bookingId, conditionNotes, accessoriesConfirmed, handoverProofPhotoUrl }` (missing `qrToken`, `enteredOtp`) | Expects `{ bookingId, qrToken, enteredOtp, condition, accessories, evidenceImages }` | Request: `{ bookingId, qrToken, enteredOtp, conditionNotes, accessoriesConfirmed, evidenceImages, serialNumber }` (enforce caller is `ownerId`/authorized staff) |
| `requestReturn` | Sends `{ bookingId, method, scheduledTime, pickupAddress, returnHubId }` | Expects `{ bookingId, returnMethod, requestedDate, requestedTimeSlot, pickupLocation, customerNotes }` | Canonicalize on `{ bookingId, returnMethod, scheduledTime, requestedDate, requestedTimeSlot, pickupLocation, customerNotes }` → returns `{ success, returnRequestId, returnRequest }` |
| `generateReturnChallenge` | Sends `bookingId` | Expects `returnRequestId` | Canonicalize on `{ returnRequestId }` (also support lookup by `bookingId` if unique active request) |
| `scanReturnQR` | Sends `{ bookingId, challengeToken }` | Expects `{ returnRequestId, qrToken }` | Canonicalize on `{ returnRequestId, qrToken }` with `request.auth` & owner/staff check |
| `verifyReturnOTP` | Sends `{ bookingId, enteredOtp }` | Expects `{ returnRequestId, enteredOtp }` | Canonicalize on `{ returnRequestId, enteredOtp }` with `request.auth` & owner/staff check |
| `confirmReturnReceipt` | Sends `{ bookingId, returnMethod, notes }` (missing `qrToken`, `enteredOtp`) | Expects `{ returnRequestId, qrToken, enteredOtp }` | Canonicalize on `{ returnRequestId, qrToken, enteredOtp, notes }` with `request.auth` & owner/staff check |
| `submitReturnInspection` | Sends `{ bookingId, condition, damageNotes, evidencePhotoUrls, claimedDeductionPaise }` | Expects `{ returnRequestId, condition, missingAccessories, evidenceImages, vendorNotes, claimAmountPaise }` | Canonicalize on `{ returnRequestId, condition, missingAccessories, evidenceImages, vendorNotes, claimAmountPaise }` with caller == `ownerId`/authorized inspector |
| `processDepositRefund` | Sends `{ bookingId, damageDeductionPaise, deductionReason }` | Reads only `{ bookingId }` (ignores deduction params) | Enforce `request.auth` (`ownerId` or `admin`), validate inspection/dispute status, use provider refund abstraction, and settle via ledger |

### Status Enum Alignment
Kotlin `BookingStatus` currently defines only 6 values (`PENDING_APPROVAL`, `APPROVED_AWAITING_PICKUP`, `ACTIVE_IN_USE`, `COMPLETED_RETURNED`, `DISPUTED`, `DECLINED`), while Cloud Functions write `RETURN_REQUESTED`, `RETURN_INSPECTED`, and `COMPLETED`. Phase 2 & Phase 5 standardize a single unified `BookingStatus` state machine across Firestore, TypeScript, and Kotlin.
