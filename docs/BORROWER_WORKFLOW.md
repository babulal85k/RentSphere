# RentSphere Borrower Application Workflow

**Project ID:** `rentsphere-9a9a2`  
**Phase:** Phase 9 — Borrower Application (`P9-01`)

---

## 1. End-to-End Borrower Lifecycle

1. **Public Guest Discovery (`TakerHomeScreen` + `MainActivity`)**
   - Unauthenticated visitors browse approved, active, in-stock listings without mandatory account creation.
   - Multi-field search filters across `title`, `category`, `brand`, `model`, `description`, `city`, `state`, `pinCode`, and `ownerName`.
   - Serviceability is dynamically evaluated against the borrower's selected or profile 6-digit Indian PIN code (no hardcoded `560001` default).
   - Actions requiring identity or persisted user state (Booking, Persistent Cart, Notification tray, Reviews, Account Settings) prompt authentication cleanly via `onRequireAuth`.

2. **Item Configuration & Server Pricing (`ItemDetailScreen`)**
   - Displays multi-image zoomable gallery, Brand/Model/Condition specs, live `usableStock`, Min/Max durations, owner details, cancellation policy, damage policy, and Report Listing trigger.
   - Lets borrowers configure quantity (`1..usableStock`), Calendar Start Date + preset schedules, Delivery/Pickup method (`VENDOR_DELIVERY`, `COURIER_DELIVERY`, `CUSTOMER_PICKUP`), delivery address/PIN, instructions, duration mode (`TWENTY_FOUR_HOUR_PERIODS` or `FIXED_DATE_TIME`), return method, and payment mode (`ONLINE_ESCROW` or Hyper-Local `CASH_ON_DELIVERY`).
   - Invokes backend `calculateBookingPrice` so the displayed total matches the authoritative integer-paise server calculation (with `10%` weekly `>=7d` and `20%` monthly `>=30d` volume discounts and `18%` GST on billable rental + delivery; zero misleading `damageShield` charges).

3. **Persistent Cart & Multi-Owner Checkout (`CartAndCheckoutDialog` + `validateCart` + `createCheckout`)**
   - Persistent `cartItems` stored in Firestore under `{uid}_{itemId}` survive app restarts.
   - `validateCart` re-verifies every line item on the backend (stock, overlapping dates, owner status, item moderation status, KYC rules, and PIN serviceability), computes authoritative integer-paise line pricing, and groups lines by `ownerId`.
   - `createCheckout` atomically reserves stock across all items in one Firestore transaction:
     - If any single line fails validation or date-overlap availability, zero reservations or bookings are created.
     - Creates one parent `checkouts/{checkoutId}` order linking independent `bookings/{bookingId}` and `inventoryReservations/{bookingId}` records (`schemaVersion: 2`, zero plaintext OTPs).
     - Clears checked-out `cartItems` inside the same transaction.
   - Owners approve or decline their respective child booking independently without affecting sibling bookings in the same multi-owner checkout.

4. **Payment Verification, Receipts & Refund Tracking (`PaymentsAndRefundsDialog`)**
   - Multi-item online checkouts invoke `createPaymentOrder` (`checkoutId` or single `bookingId`), verify HMAC signatures + live gateway capture via `verifyPayment`, and record balanced `ledgerEntries` per booking.
   - Real-time `payments`, `refunds`, and `checkouts` receipts display payment/refund status, `COLLECTED_DEPOSIT` vs `AUTH_HOLD` vs `COD` disclosures, manual gateway reconciliation (`reconcilePayment`, `reconcileRefund`), and unpaid checkout expiration (`expireCheckout`).

5. **Active Rental, Timeline, Extensions, Returns & Reviews (`BookingDetailsAndTimelineDialog`)**
   - Every booking opens a full Details & Timeline screen showing `getBookingTimeline` (`bookingEvents`), `securityDeposits`, `returnRequests`, `returnInspections`, genuine tracking status, cancellation (`cancelRentalBooking`), and support.
   - **Rental Extensions (`extendRental`)**: Validated transactionally on the server against overlapping reservations before updating end date and pricing.
   - **Return Requests (`requestReturn`)**: Submitted to the backend without exposing plaintext OTPs in client notifications or booking summaries.
   - **Verified Reviews (`submitReview`)**: Backend-enforced so only borrowers with at least one `COMPLETED` / `COMPLETED_RETURNED` booking for the listing can review once, blocking owner self-reviews and duplicate submissions.
