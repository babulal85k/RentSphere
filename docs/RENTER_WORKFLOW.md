# RentSphere Owner / Renter Studio Workflow

**Project ID:** `rentsphere-9a9a2`  
**Phase:** Phase 10 — Owner / Renter Studio (`P10-01`)

---

## 1. Studio Workspace Tabs (`RenterStudioScreen` & `OwnerStudioExtensions.kt`)

1. **Dashboard & Rental Calendar (`OwnerDashboardAndCalendarTab`)**
   - Displays server-backed operational counts across `totalStock`/listings (`Approved Live`, `Pending Review`), `New Requests`, `Ready Handover`, `Active Rentals`, `Overdue`, `Returns`, and `Disputes / Damage Claims`.
   - Surfaces KYC verification and payout onboarding status banners when prerequisites are incomplete.
   - Renders a chronological **Rental Calendar** of upcoming handovers, active return due dates, and overdue warnings with one-tap drilldown into booking workflows.

2. **My Assets & Inventory Management (`OwnerItemRow` + `OwnerInventoryAdjustmentDialog`)**
   - Every asset displays its real 6-field inventory summary: `totalStock`, `reservedStock`, `activeRentalStock`, `underMaintenanceStock`, `damagedUnavailableStock`, and server-computed `availableStock`, along with moderation state (`APPROVED`, `PENDING_REVIEW`, `CHANGES_REQUESTED`, `REJECTED`, `SUSPENDED`) and operational `inventoryStatus`.
   - Stock changes invoke `updateInventory` (Cloud Function) with an immutable adjustment reason recorded in `inventoryAuditLogs`. Server validation prevents lowering usable stock below committed active or reserved bookings.
   - Listings in `DRAFT` or `CHANGES_REQUESTED` can be re-submitted for moderation via `submitListingForReview`.

3. **Bookings, Approvals & Genuine Delivery Tracking (`RenterBookingCard` + `OwnerDeliveryTrackingDialog`)**
   - Owners filter by status (`PENDING_APPROVAL`, `APPROVED_AWAITING_PICKUP`, `ACTIVE_IN_USE`, `COMPLETED`, `COMPLETED_RETURNED`, `DECLINED`) and sort FIFO or LIFO.
   - Booking approval (`approveRentalBooking`) and decline (`declineRentalBooking`) execute as backend atomic state transitions.
   - **No Fictional Tracking:** Random tracking number generation has been permanently removed. Owners update logistics via `updateDeliveryTracking`:
     - Leaving `trackingId` empty records `trackingSource = "MANUAL_STATUS_ONLY"` across stages (`PICKUP_SCHEDULED`, `DISPATCHED`, `IN_TRANSIT`, `DELIVERED`, `RETURN_PICKUP_SCHEDULED`, `RETURN_IN_TRANSIT`, `RETURN_DELIVERED`, `DELIVERY_FAILED`).
     - Providing an authentic external AWB/courier reference sets `trackingSource = "MANUAL_OR_CARRIER_ENTRY"` alongside optional notes and proof URLs, appending an immutable `bookingEvents` audit entry.
   - Handover and return OTP verifications delegate to backend challenge verifiers (`verifyHandoverOTP` / `verifyReturnOTP`) without direct client writes to `bookings`.

4. **Ledger Earnings, Connected-Account Onboarding & Payouts (`OwnerEarningsAndPayoutsTab`)**
   - Earnings metrics (`Gross Rental`, `Platform Fees`, `Taxes`, `Recognized Owner Payable`, `Pending Provider Payouts`, `Completed Payouts`, `Eligible Settlement`) are calculated directly from immutable double-entry `ledgerEntries` via `calculateOwnerEarnings`.
   - Owners submit bank account / UPI onboarding applications via `submitPayoutOnboarding` (masked to last 4 digits + SHA-256 hash; raw bank numbers are never stored in readable profiles; KYC verified gate enforced).
   - Connected-account activation (`linkedPayoutAccountId`) requires backend admin approval via `reviewPayoutOnboarding`. Owners cannot self-assign connected accounts or alter balances.
   - Settlements initiated via `initiateOwnerSettlement` start in `PENDING_PROVIDER_CONFIRMATION` and transition to `COMPLETED` only upon verified provider webhook (`processSettlementWebhook`) or `reconcileSettlement`.
