# RentSphere — Phase 1 Borrower Home Screen Redesign Audit

## 1. Existing Architecture Inventory
- **Package:** `com.rentsphere.app`
- **Primary Borrower Screen:** `app/src/main/java/com/rentsphere/app/ui/taker/TakerHomeScreen.kt` (2,535 lines)
- **Supporting Borrower Screens:**
  - `ItemDetailScreen.kt` — full product detail, date/duration configurator, server pricing, checkout/add-to-cart
  - `NearbyRentersMapScreen.kt` — `NearbyRentersTab` (Browse by Store) + `NearbyRentersEngine` + `StoreProfileSheetContent`
  - `BorrowerCommerceScreens.kt` — `CartAndCheckoutDialog`, `ReceiptsAndPaymentsDialog`, `BookingTimelineDialog`
- **Shared Components:** `RentSphereLogo.kt`, `RentSphereComponents.kt`, `WorkspaceRoleSwitcher.kt`, `AppSettingsDialog.kt`, `NotificationHistoryDialog.kt`, `HelpSupportDialog.kt`, `ReturnAndDisputeScreens.kt`
- **Repository & Models:** `RentalRepository.kt`, `RentalModels.kt`, `AuthRepository.kt`
- **Navigation Host:** `MainActivity.kt` (renders `TakerHomeScreen` for both Guest and `UserRole.TAKER` sessions).

## 2. Specific UX, Layout & Performance Gaps Identified
1. **Design Palette:** `Color.kt` uses saturated Royal Blue `#2563EB` / Sky Blue `#0EA5E9` / `#F7F9FC` rather than the target Premium Minimal Marketplace palette (`#17243A` Midnight Navy, `#526783` Slate Blue, `#C6A56A` Champagne Gold, `#F8F8F5` Warm Ivory, `#FFFFFF` Pure White, `#1D2735` Primary Text, `#788392` Secondary Text, `#E8E9E7` Border, `#25845A` Success).
2. **Cluttered Top Area:** Large `WorkspaceRoleSwitcherBar` and `PrimaryTabRow` sit above the search bar and location row, pushing actual product discovery far below the fold.
3. **Permanent Filter Bars:** Inline category chips, scope chips, and sort buttons occupy multiple persistent rows instead of a single Material 3 `ModalBottomSheet`.
4. **Single-Column Feed & Missing Discovery Sections:** Products render in a single-column `LazyColumn` without curated editorial discovery shelves (`Curated for you`, `Popular rentals nearby`, `Recently listed`, `Available today`, `Nearby stores`) or a two-column `LazyVerticalGrid`.
5. **No Editorial Banner or Wishlist:** Missing compact dismissible editorial banner (`"Own less. Experience more."`) and card-level wishlist action.
6. **Unbounded Firestore Query:** `MainActivity` loads all approved listings at once via `observeItems()` with no cursor-based pagination (`startAfter`), pull-to-refresh, loading skeletons, or network retry state.
7. **Navigation Structure:** Uses top `PrimaryTabRow` (3 tabs) instead of fixed bottom navigation (`Home`, `Stores`, `Bookings`, `Profile`) with role switching moved into `Profile`.

## 3. Preservation & Compatibility Plan
- Preserve all existing backend callables, Firestore security rules, Storage rules, Razorpay checkout, multi-owner cart, bookings, handover/return OTP & QR flows, disputes, reviews, and Owner/Admin consoles.
- Preserve existing `Color.kt` symbol names so Owner, Admin, and Auth screens continue compiling cleanly while adopting the refined Premium Minimal Marketplace palette.
- Add cursor-paginated `fetchApprovedItemsPage(...)` to `RentalRepository.kt` backed by the already-deployed Firestore composite index `(approvedByAdmin ASC, isAvailable ASC, createdAt DESC)` with safe document-ID fallback for legacy documents.
