# RentSphere Return, Inspection, Deposit Settlement & Dispute Arbitration

> Covers Phase 12 end-to-end return verification, persistent inspection evidence, dispute lifecycle, admin arbitration, and gateway-verified deposit settlement.

---

## 1. End-to-End Return State Flow

```
ACTIVE_IN_USE
  │ requestReturn (Borrower)
  ▼
RETURN_REQUESTED ─► approveReturnRequest (Owner) ─► RETURN_SCHEDULED ─► assignReturnPickup (optional)
  │ Borrower calls generateReturnChallenge(returnRequestId) -> 6-digit OTP + QR token
  ▼
confirmReturnReceipt (Owner / Assigned Staff, OTP+QR constant-time check + lockout)
  ├─ stops rental clock on server timestamps, calculates overdueDurationMs & lateFeePaise
  ├─ waives borrower late fee if requested before due date for vendor/platform pickup delays
  └─ booking -> RETURN_RECEIVED, inventoryReservation -> RETURN_RECEIVED
  ▼
submitReturnInspection (Owner)
  ├─ links handoverRecords.productCondition -> beforeCondition
  ├─ persists condition, missingAccessories, evidenceImages, vendorNotes, claimAmountPaise
  ├─ populates participant UIDs (takerId/customerId/ownerId/vendorId) for private reads
  └─ optionally opens damageClaims doc; booking -> RETURN_INSPECTED
  ▼
Borrower Decision: respondToReturnInspection("ACCEPTED" | "CONTESTED")
  ├─ ACCEPTED -> DEPOSIT_SETTLEMENT_PENDING
  └─ CONTESTED -> createDispute(...) ─► DISPUTED (pauses automatic deduction!)
  ▼
resolveDispute (Active Admin ONLY) ─► DEPOSIT_SETTLEMENT_PENDING (writes adminAuditLogs)
  ▼
settleSecurityDeposit (Owner / Admin; rejected if any dispute is OPEN/UNDER_REVIEW)
  ├─ Online captured payment + refundable > 0 ─► RazorpayProviderAdapter.createRefund()
  │    ├─ gateway processed ─► balanced ledger entries, stock released ─► COMPLETED
  │    └─ gateway pending ─► stays DEPOSIT_SETTLEMENT_PENDING until processRefundWebhook confirms
  └─ Zero refund / COD ─► balanced ledger entries & stock released ─► COMPLETED
```

---

## 2. Backend Cloud Functions (Phase 12)

| Callable / Trigger | Caller Auth | Responsibilities |
| :--- | :--- | :--- |
| `confirmReturnReceipt` | Owner / Staff / Admin | Verifies hashed Return OTP/QR (`timingSafeEqual`, max 5 attempts), computes overdue attribution, updates `bookingEvents` & `inventoryReservations` |
| `submitReturnInspection` | Owner / Admin | Links `handoverRecords` `beforeCondition`, stores `returnInspections` + `damageClaims`, sends borrower notice |
| `respondToReturnInspection` | Borrower / Admin | Records borrower acknowledgment (`ACCEPTED` -> `DEPOSIT_SETTLEMENT_PENDING`) or contestation |
| `settleSecurityDeposit` | Owner / Admin | Blocks unresolved disputes, computes net refund vs deductions, invokes `createRefund` when online captured payment exists, only marks `COMPLETED` when refund is confirmed |
| `createDispute` | Borrower / Owner / Admin | Locks `securityDeposits`, `returnInspections`, and booking in `DISPUTED`; prevents duplicate open disputes |
| `submitDisputeEvidence` | Participants / Admin | Appends immutable timestamped `DisputeEvidenceEntry` and photo URLs |
| `respondToDispute` | Opposing Participant | Records formal borrower/owner response + evidence & logs `DISPUTE_RESPONDED` |
| `resolveDispute` | **Active Admin Only** | Enforces claim caps, updates `disputes`, `damageClaims`, `returnInspections`, unlocks deposit, writes immutable `adminAuditLogs` |

---

## 3. Android Components Added / Updated

- **Models:** [RentalModels.kt](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/app/src/main/java/com/rentsphere/app/data/model/RentalModels.kt) (`ReturnInspectionRecord` expanded with `beforeCondition`, `evidenceImages`, `missingAccessories`, `borrowerResponse`; added `DisputeEvidenceEntry`; expanded `DisputeRecord`).
- **Repository:** [RentalRepository.kt](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/app/src/main/java/com/rentsphere/app/data/repository/RentalRepository.kt) (`respondToReturnInspectionBackend`, `settleSecurityDepositBackend`, `createDisputeBackend`, `submitDisputeEvidenceBackend`, `respondToDisputeBackend`, `resolveDisputeBackend`, repaired `resolveDispute` to execute server-side arbitration instead of client-side Firestore writes).
- **UI Dialogs:** [ReturnAndDisputeScreens.kt](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/app/src/main/java/com/rentsphere/app/ui/common/ReturnAndDisputeScreens.kt) (`DisputeCentreDialog`, `CreateDisputeDialog`, `OwnerReturnWorkflowDialog`, `AdminDisputeArbitrationDialog`), integrated into [BorrowerCommerceScreens.kt](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/app/src/main/java/com/rentsphere/app/ui/taker/BorrowerCommerceScreens.kt), [TakerHomeScreen.kt](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/app/src/main/java/com/rentsphere/app/ui/taker/TakerHomeScreen.kt), [RoleScreens.kt](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/app/src/main/java/com/rentsphere/app/ui/roles/RoleScreens.kt), [OwnerStudioExtensions.kt](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/app/src/main/java/com/rentsphere/app/ui/roles/OwnerStudioExtensions.kt), and [MainActivity.kt](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/app/src/main/java/com/rentsphere/app/MainActivity.kt).
