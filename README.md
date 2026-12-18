# 🌐 RentSphere — Peer-to-Peer & Studio Equipment Rental Marketplace

[![Android](https://img.shields.io/badge/Platform-Android%20(API%2026–36)-3DDC84.svg?style=flat&logo=android)](https://www.android.com/)
[![Kotlin](https://img.shields.io/badge/Language-Kotlin%202.x-7F52FF.svg?style=flat&logo=kotlin)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20Material%203-4285F4.svg?style=flat&logo=jetpackcompose)](https://developer.android.com/jetpack/compose)
[![Firebase](https://img.shields.io/badge/Backend-Firebase%20Auth%20%7C%20Firestore%20%7C%20Storage%20%7C%20Functions%20v2-FFCA28.svg?style=flat&logo=firebase)](https://firebase.google.com/)

**RentSphere** is a production-grade peer-to-peer and studio equipment rental marketplace built with **Native Android (Kotlin + Jetpack Compose Material 3)** and **Firebase Cloud Services** (`rentsphere-9a9a2`, `us-central1`).

A single user account seamlessly supports both **Borrower (Taker)** and **Owner (Renter Studio)** modes alongside granular **Admin** and **Super Admin** SaaS governance consoles—backed by server-authoritative pricing, atomic inventory reservations, Razorpay payments, salted handover/return OTP verification, automated AI content moderation, and least-privilege Firestore/Storage security rules.

---

## ✨ Core Features

### 1. 👤 Unified Single Account & Dual-Role Architecture
- **Borrower + Owner in One Account**: Switch seamlessly between **Borrower** and **Owner Studio** from Profile/Account Settings without creating duplicate accounts.
- **Public Marketplace Browsing**: Browse approved listings without forced login; authentication is enforced before cart, booking, payment, listing, or account actions.
- **Authentication**: Email/Password, Phone OTP, Google Sign-In (Android Credential Manager), email verification, password reset, and self-service account deletion workflows.
- **Private KYC Verification**: Upload Aadhaar, PAN, Passport, or Driving Licence strictly to private UID-scoped Cloud Storage (`/kyc_documents/{uid}/...`) with server-authorized Admin review and zero public download URLs.

### 2. 🛍️ Premium Minimal Borrower Experience
- **Editorial Marketplace Home**: Midnight Navy (`#17243A`), Champagne Gold (`#C6A56A`), and Warm Ivory (`#F8F8F5`) Material 3 design with compact header, debounced search + suggestions, dismissible editorial banner, category tiles, horizontal discovery shelves, and 2-column cursor-paginated `LazyVerticalGrid`.
- **Browse by Store & Nearby Discovery**: Explore verified owner storefronts and nearby rentals with accurate PIN-code and GPS serviceability (`Deliverable`, `Pickup Only`, `Unavailable`) and zero hardcoded default PINs.
- **Interactive Product Photo Gallery**: Full-screen pinch-to-zoom, double-tap zoom, pan, swipe navigation, thumbnail strip, and dedicated **Product Inspection Mode** rendering original-resolution photos.
- **Multi-Owner Cart & Checkout**: Persistent UID-scoped cart supporting multi-owner grouping, server-recalculated totals, **Razorpay Android Checkout SDK** (with server HMAC-SHA256 verification and webhook reconciliation), and eligible Cash-on-Delivery (COD) bookings.

### 3. 🏪 Owner Studio & Booking Auto-Accept
- **Guided Asset Management**: Publish/edit listings with automatic WebP compression (`1400px` detail + `360px` thumbnail variants), stock management (`totalStock`, `underMaintenanceStock`, `damagedUnavailableStock`), and delivery coverage controls.
- **Owner Booking Auto-Accept (Default: OFF)**: Configurable per-owner rules (rental duration bounds, notice window, stock buffer, fulfillment methods, eligible categories) evaluated inside the **same atomic Firestore transaction** as inventory reservation (and post-payment capture for online orders) to prevent double bookings.
- **Earnings, Deposits & Settlements**: Server-tracked financial ledger, security deposits, return inspections, damage claims, disputes, and owner payout settlements.

### 4. 🔐 Handover & Return Security
- **Salted One-Time Handover & Return Challenges**: Plaintext OTPs are never stored in readable booking documents; backend functions issue and verify salted, expiring, attempt-limited `handoverChallenges` and `returnChallenges` (supporting QR & OTP verification).

### 5. 🤖 Automated Approval, Content Moderation & Listing Lifecycle
- **Super Admin Automation & Moderation Panel**: Global toggles for Product Auto-Approval, Booking Auto-Accept availability, Explicit Content Detection, Automatic Rejection, Manual Review Queue, confidence threshold slider, and immutable audit history.
- **Multi-Provider Content Moderation**: Integrates **Google Cloud Vision SafeSearch** (photo bytes) and **Google Cloud Natural Language `moderateText`** (title/description/metadata) via ADC, with optional OpenAI Moderation support and fail-closed routing to Manual Review on uncertainty or provider outage. Single rejections never auto-ban accounts; owners can submit audited appeals.
- **Admin Moderation Queue**: Filterable buckets (`All Open`, `Pending`, `Flagged Explicit`, `Uncertain AI`, `Rejected`, `Appeals`) with masked explicit photo previews requiring an explicit moderator reveal tap and audited Approve / Request Changes / Reject overrides.
- **Full Listing Lifecycle Management**: Explicit **Suspend**, **Archive**, **Reactivate**, and server-validated **Permanent Delete** workflows with mandatory audit reasons and privacy-safe blocker counts (active bookings, pending requests, open disputes, outstanding settlements/payments/deposits, and legal/financial retention records).

### 6. 🔔 Notification Centre & Deep Navigation
- **End-to-End Push + In-App Pipeline**: UID-scoped Firestore notifications + Firebase Cloud Messaging (`RentSphereFirebaseMessagingService`) with multi-device token sync and cleanup on logout.
- **Structured Deep Routing**: Event-based filters (`All`, `Bookings`, `Listings`, `Account`, `Support`), swipe-to-dismiss with Undo, and role-authorized deep navigation directly to bookings, listings, KYC status, or support tickets.

### 7. ⚡ Performance & App Size Engineering
- **Coil 3 Tiered Image Pipeline**: Lazily initialized `SingletonImageLoader` (18% heap memory cache, 50 MB LRU disk cache, pooled OkHttp) serving `360×270 RGB_565` thumbnails on grids, `1200×900` images on detail carousels, and `Size.ORIGINAL ARGB_8888` in the zoom inspection gallery.
- **Smooth Scrolling & Low Memory**: `LazyVerticalGrid` / `LazyRow` `contentType` slot reuse, isolated wishlist state reads, cursor-based pagination (16 items/page + 60s page-1 cache), role-scoped & lifecycle-aware (`collectAsStateWithLifecycle`) Firestore listeners, and lazy Razorpay SDK preloading.
- **Optimized Release Delivery**: R8 Full Mode code & resource shrinking, locale scoping (`en`, `hi`), protobuf/metadata packaging exclusions, and Android App Bundle (`ABI` / `density` / `language`) splits (**~3.78 MB Release APK**).

---

## 🛠️ Tech Stack

| Layer | Technology |
| --- | --- |
| **Android** | Kotlin `2.4.21`, Jetpack Compose (Material 3, BOM `2024.12.01`), `minSdk 26`, `compileSdk / targetSdk 36`, AGP `8.7.3` |
| **Media & Location** | Coil 3 (`3.1.0`, OkHttp), WebP upload variants, Google Play Services Location (`21.3.0`) |
| **Payments & Auth** | Razorpay Android Checkout (`1.6.41`), Android Credential Manager + Google ID, Firebase App Check (Play Integrity / Debug) |
| **Backend** | Firebase Cloud Functions v2 (TypeScript, Node.js 22, `us-central1`), Cloud Firestore, Firebase Storage, Firebase Cloud Messaging |
| **AI Moderation** | Google Cloud Vision API (SafeSearch), Google Cloud Natural Language API (`moderateText`), optional OpenAI Moderation |
| **Testing** | JUnit 4, Robolectric (`4.18.1`), Compose UI Test (`70` Android tests), Firebase Emulator Suite + Mocha (`rules`, `automation`, `listing_lifecycle`, etc.) |

---

## 📂 Project Structure

```text
RentSphere/
├── app/
│   ├── src/main/java/com/rentsphere/app/
│   │   ├── RentSphereApplication.kt          # Firebase, App Check & Coil 3 SingletonImageLoader
│   │   ├── MainActivity.kt                   # Role-scoped lifecycle flows & root orchestrator
│   │   ├── data/
│   │   │   ├── model/RentalModels.kt         # Domain, booking, payment, moderation & lifecycle models
│   │   │   └── repository/
│   │   │       ├── AuthRepository.kt         # Auth, Google Sign-In, dual-role activation & FCM sync
│   │   │       └── RentalRepository.kt       # Paginated Firestore queries, WebP uploads & callables
│   │   ├── ui/
│   │   │   ├── auth/AuthScreen.kt            # Login, registration, phone OTP & password recovery
│   │   │   ├── taker/
│   │   │   │   ├── BorrowerHomeScreen.kt     # Editorial discovery grid, pagination & navigation
│   │   │   │   ├── BorrowerHomeComponents.kt # Header, search, shelves, product cards & filters
│   │   │   │   ├── ItemDetailScreen.kt       # Product showcase, pricing, cart & booking sheet
│   │   │   │   ├── ProductPhotoGalleryViewer.kt # Pinch/double-tap zoom & inspection gallery
│   │   │   │   ├── BorrowerCommerceScreens.kt # Multi-owner cart, Razorpay checkout & history
│   │   │   │   └── NearbyRentersMapScreen.kt # Browse by Store & nearby discovery
│   │   │   ├── roles/
│   │   │   │   ├── RoleScreens.kt            # Owner Studio, handover/return & asset controls
│   │   │   │   └── OwnerStudioExtensions.kt  # Owner analytics, settlements & inventory controls
│   │   │   ├── admin/
│   │   │   │   ├── SuperAdminConsoleScreen.kt # Platform governance, RBAC & Listing Lifecycle UI
│   │   │   │   ├── AdminOperatorConsoleScreen.kt # Scoped Admin queues & moderation workspace
│   │   │   │   ├── AdminSaasShell.kt         # Responsive Light SaaS navigation shell
│   │   │   │   └── AutomationAndModerationPanels.kt # Automation controls, AI queue & appeals
│   │   │   ├── common/
│   │   │   │   ├── NotificationHistoryDialog.kt # Redesigned Notification Centre
│   │   │   │   ├── NotificationNavigationRouter.kt # Structured role-aware deep router
│   │   │   │   ├── AppSettingsDialog.kt      # Profile, KYC upload, role switcher & privacy
│   │   │   │   ├── HelpSupportDialog.kt      # SphereBot assistant & support tickets
│   │   │   │   └── WorkspaceRoleSwitcher.kt  # Single-account Borrower/Owner switcher
│   │   │   └── theme/                        # Centralized Material 3 design tokens
│   │   └── util/
│   │       ├── RentSphereImageLoader.kt      # Coil 3 cache config & tiered ImageRequest builders
│   │       ├── RazorpayCheckoutManager.kt    # Lazy-preloaded Razorpay Checkout coordinator
│   │       ├── RentSphereFirebaseMessagingService.kt # FCM push delivery & token sync
│   │       └── AppCheckInitializer.kt        # Play Integrity (release) / Debug provider
│   ├── src/test/java/com/rentsphere/app/     # 15 unit & Robolectric Compose UI test suites (70 tests)
│   ├── proguard-rules.pro                    # R8 Full Mode keep rules
│   └── build.gradle.kts
├── functions/
│   ├── src/
│   │   ├── index.ts                          # Authoritative rental, lifecycle, RBAC & cart functions
│   │   ├── automation.ts                     # Auto-approval, Vision/NL moderation & booking auto-accept
│   │   ├── payments.ts                       # Razorpay orders, HMAC verify, webhooks, refunds & ledger
│   │   ├── notifications.ts                  # Structured notification & FCM dispatch pipeline
│   │   ├── appCheckConfig.ts                 # App Check enforcement configuration
│   │   └── migrations/migrateSchemaV2.ts     # Safe non-destructive schema migration tooling
│   └── test/                                 # Firebase Emulator integration & security rules suites
├── firestore.rules                           # Least-privilege Firestore security rules
├── storage.rules                             # UID-scoped Storage & private KYC rules
├── firestore.indexes.json                    # Composite query indexes
└── firebase.json
```

---

## ⚙️ Setup, Build & Test

### Prerequisites
- **Android Studio** (JDK 17+ / bundled Android Studio JBR)
- **Node.js 22+** & npm (for Firebase Cloud Functions v2)
- **Firebase CLI** (`firebase-tools`)

### Android Build & Unit / Compose UI Tests
```powershell
# Run all 70 Android unit & Robolectric Compose UI tests
.\gradlew.bat :app:testDebugUnitTest

# Build debug APK
.\gradlew.bat :app:assembleDebug

# Build R8-minified Release APK & Play Store App Bundle (AAB)
.\gradlew.bat :app:assembleRelease :app:bundleRelease
```
> For signed release builds, provide a local (git-ignored) `keystore.properties` file containing `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`.

### Backend Build & Firebase Emulator Tests
```powershell
cd functions
npm install
npm run build
cd ..

# Run Firestore/Storage security rules + backend lifecycle tests on local Emulators
firebase emulators:exec --project rentsphere-9a9a2 --only "auth,firestore,storage,functions" `
  "npx --prefix functions mocha --exit --timeout 60000 functions/lib/test/rules.test.js functions/lib/test/listing_lifecycle.test.js functions/lib/test/automation_and_moderation.test.js"
```

### Deploy Backend to Firebase (`rentsphere-9a9a2`)
```powershell
cd functions; npm run build; cd ..
firebase deploy --project rentsphere-9a9a2 --only firestore:rules,storage,functions
```
> For live photo & text moderation with `GOOGLE_CLOUD_VISION_NL`, ensure **Cloud Vision API** (`vision.googleapis.com`) and **Cloud Natural Language API** (`language.googleapis.com`) are enabled in Google Cloud Console.

---

## 🔒 Security Principles
- **Server Authority**: Pricing, inventory reservations, booking approvals/auto-accept, payment verification, deposit settlement, KYC verification, listing moderation/deletion, and admin RBAC execute strictly in authenticated Cloud Functions.
- **Zero Client Secrets**: No Firebase Admin SDK credentials, Razorpay secrets, or moderation API keys exist in the Android codebase or version control.
- **Strict Rules & Data Integrity**: Client writes to privileged collections (`items`, `bookings`, `payments`, `securityDeposits`, `moderationRecords`, `adminAuditLogs`, `platformSettings`) are denied in [firestore.rules](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/firestore.rules); private KYC documents in [storage.rules](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/storage.rules) are create-only, UID-scoped, and never publicly readable.

---

## 📄 License
This project is licensed under the [MIT License](LICENSE).
