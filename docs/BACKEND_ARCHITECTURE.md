# RentSphere — Backend Architecture (Cloud Functions v2 & Firestore)

## 1. Runtime & Module Structure

- **Runtime:** Firebase Cloud Functions 2nd Generation (`firebase-functions ^6.0.1`), `firebase-admin ^12.7.0`, Node.js `22`, TypeScript `5.5.2`, region `us-central1`.
- **Entrypoint:** `functions/lib/src/index.js` (compiled from `functions/src/index.ts` via `npm.cmd run build`).
- **Supporting Modules:**
  - `functions/src/types.ts`: Shared domain interfaces, admin RBAC roles & permission matrices, and rental engine types.
  - `functions/src/bootstrap.ts`: Privileged CLI tool for one-time Super Admin provisioning (`platformSettings/bootstrap`).
  - `functions/test/`: Automated Mocha test suites (`rules.test.ts`, `rental_engine.test.ts`, `security.test.ts`) compiled to `functions/lib/test/`.

---

## 2. Exported Cloud Functions Inventory (33 Active Exports)

### Admin & Account Governance (15 exports)
- `initializeSuperAdmin`, `verifyAdminAccess`, `getAdminDashboard`, `createAdmin`, `createPlatformUserAccount`, `suspendAdmin`, `assignAdminRole`, `promoteUserToAdmin` (alias), `deleteAdminAccount`, `deletePlatformAccount` (alias), `listPlatformAccounts`, `getPlatformAccountDetails`, `suspendPlatformAccount`, `banPlatformAccount`, `reactivatePlatformAccount`.

### Rental Engine v2 (18 exports — Auth Hardening & Contract Alignment Scheduled in Phase 3)
- Pricing & Serviceability: `calculateBookingPrice`, `evaluateItemServiceability`.
- Booking & Inventory: `createRentalBooking`, `updateVendorItemInventoryAndCoverage`.
- Handover: `generateHandoverChallenge`, `scanHandoverQR`, `verifyHandoverOTP`, `confirmHandover`.
- Return, Inspection & Settlement: `requestReturn`, `approveReturnRequest`, `scheduleReturn`, `assignReturnPickup`, `generateReturnChallenge`, `scanReturnQR`, `verifyReturnOTP`, `confirmReturnReceipt`, `submitReturnInspection`, `processDepositRefund`.

---

## 3. Core Architectural Rules Enforced Across Phases 2–14

1. **Authoritative Backend Mutations:** All booking state changes, pricing calculations, stock reservations, OTP challenge generation/verification, inspections, disputes, refunds, settlements, KYC approvals, and admin actions run inside authenticated Cloud Functions using Admin SDK transactions.
2. **Idempotency & Concurrency:** Critical operations use Firestore transactions and deterministic document IDs (`inventoryReservations/res_{bookingId}`, `paymentEvents/{provider}_{eventId}`, `securityDeposits/dep_{bookingId}`).
3. **Secret Isolation:** Payment keys, webhook secrets, and OTP challenge salts/hashes never leave backend collections or Secret Manager.
4. **Scheduled Automation (Planned in Phase 7 & 14):** Cloud Scheduler jobs (`expireUnpaidReservations`, `processScheduledRentalTasks`) handle unpaid reservation expiry, due/overdue reminders, and reconciliation.
