# RentSphere — Canonical Cloud Functions API Contract

**Region:** `us-central1`  
**Monetary Unit:** Integer `paise` (`1 INR = 100 paise`)  
**Enums:**  
- `durationMode`: `"fixed_date_time"` | `"twenty_four_hour_periods"` (backend also normalizes uppercase Kotlin enum `.name`)  
- `returnMethod`: `"vendor_pickup"` | `"rentsphere_pickup"` | `"customer_drop_off"` (backend also normalizes uppercase Kotlin enum `.name`)  
- `condition` (Return Inspection): `"same_condition"` | `"normal_wear"` | `"minor_damage"` | `"major_damage"` | `"missing_parts"`

---

## 1. Pricing & Serviceability

### `calculateBookingPrice`
- **Auth:** Public / Authenticated
- **Request:** `{ itemId: string, durationMode: string, numberOfPeriods?: number, requestedStartAt?: number, requestedEndAt?: number, deliveryFeePaise?: number, quantity?: number }`
- **Response (`BookingPricingSnapshot`):**
  `{ durationMode, agreedDurationMs, numberOfPeriods?, rentalChargePaise, securityDepositPaise, deliveryFeePaise, taxesPaise, platformCommissionPaise, discountsPaise, grandTotalPaise, currency: "INR", calculatedAt }`

### `evaluateItemServiceability`
- **Auth:** Public / Authenticated
- **Request:** `{ itemId: string, customerPin?: string, customerLat?: number, customerLon?: number, customerDistrict?: string, customerState?: string }`
- **Response:** `{ status, reason, straightLineDistanceKm, isDistanceEstimated, availableQuantity, isDeliverable, isPickupAvailable, estimatedDeliveryHours?, deliveryFeePaise? }`

---

## 2. Booking & Inventory

### `createRentalBooking`
- **Auth:** Authenticated active non-owner user (`callerUid != item.ownerId`)
- **Request:** `{ itemId: string, durationMode: string, numberOfPeriods?: number, requestedStartAt?: number, requestedEndAt?: number, selectedScope?: string, deliveryMethod?: string, returnMethod?: string, deliveryPartner?: string, destinationPinCode?: string, customerLat?: number, customerLon?: number, customerDistrict?: string, customerState?: string, quantity?: number, idempotencyKey?: string }`
- **Response:** `{ success: true, bookingId: string, booking: object, idempotentReplay?: boolean }`

### `updateVendorItemInventoryAndCoverage`
- **Auth:** Item owner (`item.ownerId == callerUid`) or active admin
- **Request:** `{ itemId: string, totalStock?: number, underMaintenanceStock?: number, damagedUnavailableStock?: number, ...coverageFields }` (enforces `underMaintenanceStock + damagedUnavailableStock <= totalStock` and `usableStock >= maxCommittedUnits`)
- **Response:** `{ success: true, updated: object }`

---

## 3. Handover Verification (QR + Hashed OTP)

### `generateHandoverChallenge`
- **Auth:** `booking.takerId`, `booking.ownerId`, or active admin (`status in [APPROVED_AWAITING_PICKUP, READY_FOR_HANDOVER]`)
- **Request:** `{ bookingId: string }`
- **Response:** `{ success: true, bookingId, qrToken, expiresAt, customerOtp?: string }`
  - `customerOtp` is returned **strictly** when `callerUid == booking.takerId`.

### `scanHandoverQR`
- **Auth:** `booking.ownerId`, `booking.takerId`, or active admin
- **Request:** `{ bookingId: string, qrToken: string }`
- **Response:** `{ valid: true, bookingId, itemTitle, takerName, agreedDurationMs }`

### `verifyHandoverOTP`
- **Auth:** `booking.ownerId` or active admin
- **Request:** `{ bookingId: string, enteredOtp: string }`
- **Response:** `{ verified: boolean, remainingAttempts?: number }`

### `confirmHandover`
- **Auth:** `booking.ownerId` or active admin (transactional, idempotent if already `ACTIVE_IN_USE`)
- **Request:** `{ bookingId: string, qrToken: string, enteredOtp: string, condition?: string, accessories?: string[], evidenceImages?: string[] }`
- **Response:** `{ success: true, handoverRecord }`

---

## 4. Return Workflow, Inspection & Settlement

### `requestReturn`
- **Auth:** `booking.takerId` (`booking.status in [ACTIVE_IN_USE, RETURN_REQUESTED]`)
- **Request:** `{ bookingId: string, returnMethod: string, requestedDate?: string, requestedTimeSlot?: string, pickupLocation?: string, customerNotes?: string }`
- **Response:** `{ success: true, returnRequestId: string, returnRequest }`

### `approveReturnRequest`
- **Auth:** `returnReq.vendorId` or active admin (`returnReq.status == PENDING`)
- **Request:** `{ returnRequestId: string }`
- **Response:** `{ success: true, returnRequestId, status: "APPROVED" }`

### `scheduleReturn`
- **Auth:** `returnReq.vendorId`, `returnReq.customerId`, or active admin (`returnReq.status in [PENDING, APPROVED]`)
- **Request:** `{ returnRequestId: string, scheduledTimestamp?: number }`
- **Response:** `{ success: true, returnRequestId, scheduledAt, status: "SCHEDULED" }`

### `assignReturnPickup`
- **Auth:** `returnReq.vendorId` or active admin (`returnReq.status in [PENDING, APPROVED, SCHEDULED]`)
- **Request:** `{ returnRequestId: string, staffId: string, staffName: string }`
- **Response:** `{ success: true, returnRequestId, status: "IN_TRANSIT" }`

### `generateReturnChallenge`
- **Auth:** `returnReq.customerId`, `returnReq.vendorId`, `returnReq.assignedStaffId`, or active admin
- **Request:** `{ returnRequestId: string }`
- **Response:** `{ success: true, returnRequestId, qrToken, expiresAt, customerReturnOtp?: string }`
  - `customerReturnOtp` is returned **strictly** when `callerUid == returnReq.customerId`.

### `scanReturnQR`
- **Auth:** `returnReq.vendorId`, `returnReq.assignedStaffId`, or active admin
- **Request:** `{ returnRequestId: string, qrToken: string }`
- **Response:** `{ valid: true, bookingId, returnRequestId }`

### `verifyReturnOTP`
- **Auth:** `returnReq.vendorId`, `returnReq.assignedStaffId`, or active admin
- **Request:** `{ returnRequestId: string, enteredOtp: string }`
- **Response:** `{ verified: boolean, remainingAttempts: number }`

### `confirmReturnReceipt`
- **Auth:** `returnReq.vendorId`, `returnReq.assignedStaffId`, or active admin (transactional)
- **Request:** `{ returnRequestId: string, qrToken: string, enteredOtp: string }`
- **Response:** `{ success: true, bookingId, returnReceivedAt, actualRentalDurationMs, overdueDurationMs, lateFeePaise, responsibleDelayParty }`

### `submitReturnInspection`
- **Auth:** `booking.ownerId` or active admin (`returnReq.status == RECEIVED`; prevents duplicate inspection)
- **Request:** `{ returnRequestId: string, condition: string, missingAccessories?: string[], evidenceImages?: string[], vendorNotes?: string, claimAmountPaise?: number }`
- **Response:** `{ success: true, inspection }`

### `processDepositRefund`
- **Auth:** `booking.ownerId` or active admin (`booking.status in [RETURN_INSPECTED, DEPOSIT_SETTLEMENT_PENDING]`, or `DISPUTED` for admin only; atomic deterministic ledger `led_{bookingId}_DEPOSIT_REFUND`)
- **Request:** `{ bookingId: string }`
- **Response:** `{ success: true, bookingId, refundedDepositPaise, vendorEarningsPaise, status: "COMPLETED" }`
