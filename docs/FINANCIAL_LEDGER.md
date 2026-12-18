# RentSphere — Balanced Double-Entry Financial Ledger

**Last Updated:** Phase 8 Implementation  
**Collection:** `ledgerEntries` (writes restricted strictly to Cloud Functions Admin SDK)

---

## 1. Accounting Principles

RentSphere maintains an **immutable, formally balanced double-entry financial ledger**:
- Every monetary value is stored in **integer paise** (`amountPaise > 0`, `currency: "INR"`).
- Every transaction group (`ledgerGroupId`) enforces `SUM(DEBIT.amountPaise) == SUM(CREDIT.amountPaise)` inside a single Firestore transaction via `postBalancedLedgerGroup()`.
- Idempotent deterministic document IDs (`${ledgerGroupId}_L0`, `${ledgerGroupId}_L1`, ...) guarantee duplicate webhook deliveries or retries never create duplicate entries.
- Previous entries are **never updated or deleted**; corrections must be posted as reversing paired entries.

---

## 2. Chart of Accounts (`accountCode`)

| Account Code | Normal Side | Tracks |
| :--- | :--- | :--- |
| `BORROWER_GATEWAY_CLEARING` | Debit / Asset | Funds authorized/captured via payment gateway (and outflows on refund) |
| `OWNER_PAYABLE` | Credit / Liability | Net rental earnings owed to equipment owners after platform commission |
| `PLATFORM_FEE_REVENUE` | Credit / Revenue | Platform service commission earned (excluding security deposits) |
| `SECURITY_DEPOSIT_LIABILITY` | Credit / Liability | Refundable security deposits owed back to borrowers (or applied to verified claims) |
| `DELIVERY_FEE_CLEARING` | Credit / Clearing | Logistics and delivery charges allocated to fulfillment |
| `TAX_GST_PAYABLE` | Credit / Liability | Taxes separated cleanly from platform/owner net earnings |
| `SETTLEMENT_PAYOUT_CLEARING` | Credit / Outflow | Verified connected-account transfers settled to owners |

---

## 3. Balanced Transaction Templates

### A. Payment Capture (`ledgrp_cap_${paymentId}`)
- **DEBIT** `BORROWER_GATEWAY_CLEARING`: `grandTotalPaise`
- **CREDIT** `OWNER_PAYABLE`: `rentalChargePaise - platformCommissionPaise`
- **CREDIT** `PLATFORM_FEE_REVENUE`: `platformCommissionPaise`
- **CREDIT** `SECURITY_DEPOSIT_LIABILITY`: `securityDepositPaise`
- **CREDIT** `DELIVERY_FEE_CLEARING`: `deliveryFeePaise`
- **CREDIT** `TAX_GST_PAYABLE`: `taxesPaise`

### B. Gateway Refund Settlement (`ledgrp_ref_${refundId}`)
- **DEBIT** `SECURITY_DEPOSIT_LIABILITY`: `refundAmountPaise`
- **CREDIT** `BORROWER_GATEWAY_CLEARING`: `refundAmountPaise`

### C. Connected-Account Owner Payout (`ledgrp_stl_${settlementId}`)
- **DEBIT** `OWNER_PAYABLE`: `settlementAmountPaise`
- **CREDIT** `SETTLEMENT_PAYOUT_CLEARING`: `settlementAmountPaise`

---

## 4. Operational Reconciliation

Administrators and owners can reconcile gateway vs ledger state using:
- `reconcilePayment({ paymentId })`: Fetches provider payment state, catches missed captures, and compares `gatewayAmountPaise === localAmountPaise`.
- `reconcileRefund({ refundId })`: Verifies `REFUND_PENDING` status against gateway refund API and posts settlement ledger entries upon confirmation.
- `reconcileSettlement({ settlementId })`: Verifies `PENDING_PROVIDER_CONFIRMATION` transfer state against provider API and posts `OWNER_PAYABLE` debit upon confirmation.
- `calculateOwnerEarnings({ ownerUid })`: Computes `grossRentalPaise`, `platformFeesPaise`, `taxesPaise`, `recognizedPayablePaise`, `pendingSettlementPaise`, `completedPayoutsPaise`, and `eligibleSettlementPaise` (`>= 0`).
