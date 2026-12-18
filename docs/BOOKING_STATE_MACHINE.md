# RentSphere — Booking, Payment & Settlement State Machines

## 1. Authoritative Booking State Machine

All booking status transitions execute **exclusively inside Cloud Functions transactions**. Client apps never write `bookings.status` directly.

```mermaid
stateDiagram-v2
    [*] --> PENDING_PAYMENT: Online checkout created (stock HELD with TTL)
    [*] --> PENDING_APPROVAL: COD checkout created (policy eligible)
    PENDING_PAYMENT --> PENDING_APPROVAL: Verified payment webhook/capture
    PENDING_PAYMENT --> PAYMENT_FAILED: Payment failed
    PENDING_PAYMENT --> EXPIRED: Reservation TTL elapsed (stock RELEASED)
    PENDING_PAYMENT --> CANCELLED: Borrower cancels before payment

    PENDING_APPROVAL --> APPROVED_AWAITING_PICKUP: Owner approves
    PENDING_APPROVAL --> DECLINED: Owner declines (refund initiated)
    PENDING_APPROVAL --> CANCELLED: Borrower cancels (refund initiated)

    APPROVED_AWAITING_PICKUP --> READY_FOR_HANDOVER: Handover challenge generated
    APPROVED_AWAITING_PICKUP --> CANCELLED: Cancelled before handover
    READY_FOR_HANDOVER --> ACTIVE_IN_USE: QR + OTP verified (clock starts)
    READY_FOR_HANDOVER --> CANCELLED: Cancelled before handover

    ACTIVE_IN_USE --> RETURN_REQUESTED: Borrower requests return
    ACTIVE_IN_USE --> DISPUTED: Either party raises dispute

    RETURN_REQUESTED --> RETURN_SCHEDULED: Owner/ops schedules return
    RETURN_SCHEDULED --> RETURN_IN_TRANSIT: Pickup rider dispatched
    RETURN_REQUESTED --> RETURN_RECEIVED: Drop-off/pickup OTP+QR verified
    RETURN_SCHEDULED --> RETURN_RECEIVED: Return OTP+QR verified
    RETURN_IN_TRANSIT --> RETURN_RECEIVED: Return OTP+QR verified

    RETURN_RECEIVED --> RETURN_INSPECTION_PENDING: Return clock stopped
    RETURN_INSPECTION_PENDING --> DEPOSIT_SETTLEMENT_PENDING: Inspection passed (no damage)
    RETURN_INSPECTION_PENDING --> DISPUTED: Damage claim disputed / opened
    DISPUTED --> DEPOSIT_SETTLEMENT_PENDING: Admin resolves dispute

    DEPOSIT_SETTLEMENT_PENDING --> COMPLETED: Deposit refund verified & ledger settled
```

---

## 2. Valid Transitions & Authorized Actors

| From State | To State | Authorized Actor | Server Action & Side Effects |
| :--- | :--- | :--- | :--- |
| `(none)` | `PENDING_PAYMENT` / `PENDING_APPROVAL` | Authenticated Borrower (`takerId`) | `createRentalBooking` / `createCheckout`: validates KYC, stock, overlap, serviceability; creates `inventoryReservations` (`HELD` with `expiresAt`); calculates pricing snapshot |
| `PENDING_PAYMENT` | `PENDING_APPROVAL` | Payment Webhook / `verifyPayment` | Verifies gateway signature & status; records `CAPTURED` payment + ledger hold |
| `PENDING_PAYMENT` | `PAYMENT_FAILED` / `EXPIRED` | Webhook / Scheduler (`expireUnpaidReservations`) | Marks reservation `EXPIRED` and releases held stock atomically |
| `PENDING_APPROVAL` | `APPROVED_AWAITING_PICKUP` | Owner (`ownerId`) | `approveRentalBooking`: verifies owner is active & KYC verified |
| `PENDING_APPROVAL` | `DECLINED` | Owner (`ownerId`) | `declineRentalBooking`: requires reason; releases reservation; triggers gateway refund if paid |
| `PENDING_APPROVAL`, `APPROVED_AWAITING_PICKUP`, `READY_FOR_HANDOVER` | `CANCELLED` | Borrower (`takerId`) or Owner (`ownerId`) | `cancelRentalBooking`: applies cancellation policy, releases reservation, triggers refund |
| `APPROVED_AWAITING_PICKUP` | `READY_FOR_HANDOVER` | Borrower or Owner | `generateHandoverChallenge`: generates salted SHA-256 OTP + QR token; OTP returned only to `takerId` |
| `APPROVED_AWAITING_PICKUP`, `READY_FOR_HANDOVER` | `ACTIVE_IN_USE` | Owner (`ownerId`) / Assigned Courier | `confirmHandover`: verifies QR + OTP, records condition/accessories/photos, starts server clock (`actualHandoverAt`, `rentalDueAt`), marks reservation `ACTIVE` |
| `ACTIVE_IN_USE` | `RETURN_REQUESTED` | Borrower (`takerId`) | `requestReturn`: creates `returnRequests` record; notifies owner |
| `RETURN_REQUESTED` | `RETURN_SCHEDULED` | Owner (`ownerId`) / Ops Admin | `scheduleReturn`: sets scheduled pickup window |
| `RETURN_SCHEDULED` | `RETURN_IN_TRANSIT` | Owner (`ownerId`) / Ops Admin | `assignReturnPickup`: sets courier/tracking metadata |
| `RETURN_REQUESTED`, `RETURN_SCHEDULED`, `RETURN_IN_TRANSIT` | `RETURN_RECEIVED` | Owner (`ownerId`) / Assigned Courier | `confirmReturnReceipt`: verifies return QR + OTP, stops rental clock (`returnReceivedAt`), computes overdue & delay party responsibility |
| `RETURN_RECEIVED` | `RETURN_INSPECTION_PENDING` | System (atomic with receipt) | Awaits `submitReturnInspection` |
| `RETURN_INSPECTION_PENDING` | `DEPOSIT_SETTLEMENT_PENDING` | Owner (`ownerId`) | `submitReturnInspection` with `same_condition` or `normal_wear` (zero deduction) |
| `RETURN_INSPECTION_PENDING` | `DISPUTED` | Owner (`ownerId`) or Borrower (`takerId`) | Damage claim opened or deduction disputed |
| `ACTIVE_IN_USE` | `DISPUTED` | Borrower (`takerId`) or Owner (`ownerId`) | `createDispute` with evidence |
| `DISPUTED` | `DEPOSIT_SETTLEMENT_PENDING` | Authorized Admin | `resolveDispute`: records immutable audit log + approved deduction |
| `DEPOSIT_SETTLEMENT_PENDING` | `COMPLETED` | Backend Settlement / Refund Webhook | `settleSecurityDeposit` / `processDepositRefund`: triggers gateway refund, records `DEPOSIT_REFUND` + `VENDOR_PAYOUT` ledger entries, marks reservation `RELEASED` only after verified refund status |

### Legacy Compatibility Mapping
Existing bookings with legacy `status == "COMPLETED_RETURNED"` are treated in read models and Kotlin UI as equivalent to `COMPLETED` (and preserved untouched in Firestore until migrated).

---

## 3. Payment Lifecycle (Decoupled from Booking Status)

`CREATED` → `PENDING` → `AUTHORIZED` → `CAPTURED` → `REFUND_PENDING` → `PARTIALLY_REFUNDED` / `REFUNDED` (or `FAILED`).

- COD orders track `codStatus`: `AWAITING_COLLECTION` → `COLLECTED_AT_HANDOVER` → `SETTLED` (separate from online `CAPTURED`).
