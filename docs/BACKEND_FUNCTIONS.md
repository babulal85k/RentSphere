# RentSphere — Backend Cloud Functions Reference

## 1. Repaired Authorization & Validation Matrix (Phase 3)

Every rental engine callable in [functions/src/index.ts](../functions/src/index.ts) enforces:
1. **Authentication (`requireAuthUid`):** Rejects unauthenticated calls with `unauthenticated` (except public read-only catalog helpers `calculateBookingPrice` and `evaluateItemServiceability`).
2. **Input Validation (`requireNonEmptyString`, `normalizeDurationMode`, `normalizeReturnMethod`):** Rejects missing IDs, invalid enums, negative/out-of-bounds quantities (`1..50`), invalid timestamps, and claims exceeding security deposit.
3. **Participant & Role Authorization:**
   - Borrower-only: `requestReturn`, reading `customerOtp` / `customerReturnOtp`.
   - Owner or Admin-only: `verifyHandoverOTP`, `confirmHandover`, `approveReturnRequest`, `assignReturnPickup`, `submitReturnInspection`, `processDepositRefund`, `updateVendorItemInventoryAndCoverage`.
   - Owner, Assigned Pickup Staff, or Admin: `scanReturnQR`, `verifyReturnOTP`, `confirmReturnReceipt`.
   - Active Non-Owner Borrower: `createRentalBooking` (owner self-booking rejected).
4. **State & Idempotency Guards:**
   - Every transition validates the current `booking.status` or `returnReq.status`.
   - `createRentalBooking` supports `idempotencyKey`.
   - `confirmHandover` is idempotent when already `ACTIVE_IN_USE` and writes deterministic ledger `led_{bookingId}_RENTAL_ESCROW_HOLD`.
   - `processDepositRefund` checks `led_{bookingId}_DEPOSIT_REFUND` inside the Firestore transaction so duplicate settlement attempts fail atomically with `already-exists`.
5. **Audit Logging:** Admin-triggered `processDepositRefund` writes an immutable `adminAuditLogs` record.

---

## 2. Kotlin Wrapper Synchronization

Matching wrappers in [RentalRepository.kt](../app/src/main/java/com/rentsphere/app/data/repository/RentalRepository.kt#L2872-L3125) and models in [RentalModels.kt](../app/src/main/java/com/rentsphere/app/data/model/RentalModels.kt#L158-L295) are aligned 1:1 with the TypeScript contracts above (`itemId`, `durationMode`, `requestedStartAt`, `requestedEndAt`, `qrToken`, `returnRequestId`, `enteredOtp`, `taxesPaise`, `discountsPaise`, `grandTotalPaise`, and unified `BookingStatus` enum).
