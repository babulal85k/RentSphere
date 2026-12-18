# RentSphere — Phase 1 UI/UX Redesign Audit & Implementation Plan

## 1. Module & Source Inventory

- **Android Module (`:app`, package `com.rentsphere.app`, `minSdk 26`, `targetSdk 36`, `compileSdk 36`):**
  - **Entry & App:** `RentSphereApplication.kt` (Firebase + App Check debug/release), `MainActivity.kt` (Compose root, Razorpay `PaymentResultWithDataListener`, FCM sync, role routing).
  - **Theme (`ui/theme/`):** `Color.kt`, `Theme.kt`, `Type.kt` (no `Shapes.kt`, no spacing/elevation tokens, no shared component library).
  - **Auth (`ui/auth/`):** `AuthScreen.kt` (Login, Register, Phone OTP, Google Credential Manager, Forgot Password, Guest Browsing).
  - **Borrower (`ui/taker/`):** `TakerHomeScreen.kt` (Discover, Browse by Store, My Bookings), `ItemDetailScreen.kt` (gallery, dates, server pricing, cart/booking), `BorrowerCommerceScreens.kt` (Cart & Razorpay Checkout, Booking Details & Timeline, Payments & Refunds History), `NearbyRentersMapScreen.kt` (Browse by Store — All Stores + Nearby GPS).
  - **Owner & Admin (`ui/roles/`):** `RoleScreens.kt` (Renter Studio, Admin Command, Super Admin Command, Account Suspended), `OwnerStudioExtensions.kt` (Dashboard & Calendar, Inventory Editor, Manual Delivery Tracking, Earnings & Payouts, Disputes), `AdminGovernanceDialogs.kt` (Financial Report, Platform Config, Audit Logs, Support Tickets).
  - **Shared (`ui/common/`):** `WorkspaceRoleSwitcher.kt`, `AppSettingsDialog.kt`, `NotificationHistoryDialog.kt`, `HelpSupportDialog.kt`, `ReturnAndDisputeScreens.kt`, `ItemReviewsDialog.kt`, `ImageUploadHelper.kt`, `RentSphereLogo.kt`, `Localization.kt`.
  - **Data & Utils:** `RentalModels.kt`, `AuthRepository.kt`, `RentalRepository.kt`, `RazorpayCheckoutManager.kt`, `LocationServiceHelper.kt`, `NetworkRetryHelper.kt`, `RentSphereErrorHandler.kt`, `DeviceNotificationHelper.kt`, `RentSphereFirebaseMessagingService.kt`.
- **Backend (`functions/`, Node.js 22, 101 deployed Cloud Functions v2 on `rentsphere-9a9a2`):**
  - `functions/src/index.ts`, `payments.ts`, `notifications.ts`, `appCheckConfig.ts`, `types.ts`, `migrations/migrateSchemaV2.ts`.
  - `firestore.rules` (deployed, 15/15 emulator tests), `storage.rules` (deployed), `firestore.indexes.json` (deployed).
- **Existing Automated Tests:** 5 Android JVM/Robolectric suites (23 tests) + 17 Firebase Emulator suites (127 tests) = **150 passing tests**.

---

## 2. Screen-to-Backend Operation Map

| Screen / Flow | Authoritative Backend / SDK Operations |
| :--- | :--- |
| **Auth & Onboarding** | Firebase Auth (Email, Phone OTP, Google Credential Manager), `completeUserProfile`, `switchActiveRole`, `registerFcmToken` / `unregisterFcmToken` |
| **Borrower Discover & Search** | Firestore `items` (`whereEqualTo("approvedByAdmin", true)`), `ProductServiceabilityEngine`, `IndianPinCodeDirectory`, `LocationServiceHelper` (GPS) |
| **Browse by Store & Store Profile** | Aggregated from live approved `items` by `ownerId`, real Haversine distance (`GeoAvailabilityEngine.distanceKm`) |
| **Item Detail & Cart / Checkout** | `calculateBookingPrice`, `addToCart`/`cartItems`, `validateCart`, `createCheckout`, `createRentalBooking`, `createPaymentOrder` + Razorpay Android Checkout `1.6.41` + `verifyPayment`, `expireCheckout` |
| **Bookings, Handover, Return & Disputes** | `getBookingTimeline`, `cancelRentalBooking`, `extendRental`, `generateHandoverChallenge`, `verifyHandoverOTP`, `confirmHandover`, `requestReturn`, `approveReturnRequest`, `scheduleReturn`, `generateReturnChallenge`, `verifyReturnOTP`, `confirmReturnReceipt`, `submitReturnInspection`, `respondToReturnInspection`, `settleSecurityDeposit`, `createDispute`, `submitDisputeEvidence`, `respondToDispute`, `resolveDispute` |
| **Owner Studio** | `createRentalItem`, `updateRentalItem`, `deleteRentalItem`, `submitListingForReview`, `updateInventory`, `approveRentalBooking`, `declineRentalBooking`, `updateDeliveryTracking`, `calculateOwnerEarnings`, `submitPayoutOnboarding`, Firebase Storage image upload |
| **Shared & Account** | `updateUserProfile`, `submitKyc`, `requestAccountDeletion`, `processAccountDeletion`, `createSupportTicket`, Firestore `notifications` + FCM push |

---

## 3. UI/UX Gaps Identified for Premium Light Redesign

1. **Color & Surface Drift:** Current `Color.kt` uses `#0284C7` / `#0D9488` / `#F8FAFC` / `#CBD5E1` / `#10B981` instead of the Premium Light Marketplace spec (`#2563EB`, `#0EA5E9`, `#F7F9FC`, `#FFFFFF`, `#111827`, `#64748B`, `#E2E8F0`, `#16A34A`, `#D97706`, `#DC2626`).
2. **Default Theme Mode & System Bars:** `MainActivity.kt` defaults to `AppThemeMode.SYSTEM` instead of `AppThemeMode.LIGHT`, and `Theme.kt` uses deprecated `statusBarColor` without `enableEdgeToEdge()` and light navigation bar icons.
3. **Missing Reusable Design System:** No centralized `Shapes`, `RentSphereSpacing`, `RentSphereElevation`, or reusable Material 3 buttons, inputs, bordered white cards, status pills, empty/loading/error states, or booking lifecycle stepper.
4. **Screen Polish Opportunities:**
   - **Splash & Auth:** Upgrade splash layout and restyle `AuthScreen.kt` onto clean `#F7F9FC` canvas with `#FFFFFF` bordered cards and Royal Blue primary buttons.
   - **Borrower Discover & Browse by Store:** Crisp white product cards with `#E2E8F0` border, subtle elevation, clean photography framing, availability pills, and an interactive **Store Profile Sheet** inside Browse by Store.
   - **Owner Studio:** Crisp white KPI cards, visual stock allocation bar, and clean section framing for listing/inventory forms.
   - **Booking Lifecycle Visuals:** Add an authoritative `BookingLifecycleStepper` component rendered on Borrower & Owner booking cards and detail timelines.
   - **Shared Dialogs & Accessibility:** Unify Settings, Notifications, Help, and Role Switcher on the new tokens, enforce `48.dp` touch targets, TalkBack descriptions, and font-scaling safety.

---

## 4. Sequential Execution Plan (Phases 2–11)

- **Phase 2:** Upgrade `Color.kt`, `Type.kt`, `Theme.kt` + create `DesignTokens.kt` (`Shapes`, `Spacing`, `Elevation`) and `RentSphereComponents.kt` (reusable buttons, text fields, cards, status pills, loading/empty/error states, dialogs/sheets headers, `BookingLifecycleStepper`).
- **Phase 3:** Enable `enableEdgeToEdge()` + light default theme in `MainActivity.kt`; polish Splash, `AuthScreen.kt`, `RentSphereLogo.kt`, and `WorkspaceRoleSwitcher.kt`.
- **Phase 4:** Polish `TakerHomeScreen.kt` (Discover hero/search/categories/product cards), `NearbyRentersMapScreen.kt` (Browse by Store + Store Profile Modal Sheet), `ItemDetailScreen.kt`, and `BorrowerCommerceScreens.kt`.
- **Phase 5:** Polish `RoleScreens.kt` (Renter Studio header & cards) and `OwnerStudioExtensions.kt` (Dashboard KPIs, inventory bar, guided editors).
- **Phase 6:** Integrate `BookingLifecycleStepper` across Borrower & Owner booking cards and `BookingDetailsAndTimelineDialog` (strictly driven by backend `BookingStatus`).
- **Phase 7–8:** Polish `AppSettingsDialog.kt`, `NotificationHistoryDialog.kt`, `HelpSupportDialog.kt`, `ReturnAndDisputeScreens.kt`, and verify edge-to-edge, TalkBack semantics, and touch targets.
- **Phase 9–11:** Run full security/backend verification, expand Android UI/unit tests for the new design system & store profile/lifecycle components, build `:app:testDebugUnitTest`, `:app:assembleDebug`, and `:app:bundleRelease`, and deliver the final report.
