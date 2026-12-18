# RentSphere — Super Admin & Admin Console Audit & Architecture Report (Phase 1)

**Date:** 2026-12-18  
**Project:** RentSphere (`com.rentsphere.app`, Firebase Project: `rentsphere-9a9a2`)  
**Scope:** Complete audit of existing Super Admin & Admin UI, authentication, RBAC models, Firestore collections/rules, Cloud Functions, financial reporting, and audit logging.

---

## 1. Existing Architecture Inventory

### A. Android UI Layer
| Component | Location | Current State |
| :--- | :--- | :--- |
| `AdminCommandScreen` | `app/src/main/java/com/rentsphere/app/ui/roles/RoleScreens.kt` | Mobile-only `ScrollableTabRow` (Products, Users/Moderation, KYC, Disputes). Missing permission-based section gating, assigned-task workspace, responsive desktop/tablet sidebar, booking investigation, and real financial/audit scoping. |
| `SuperAdminCommandScreen` | `app/src/main/java/com/rentsphere/app/ui/roles/RoleScreens.kt` | Mobile-only `ScrollableTabRow` (Dashboard, Admins, Users, Listings, Disputes, Audit). Missing collapsible SaaS sidebar, breadcrumbs, date-range filters, 12-category RBAC permission matrix editor, admin invitations, session revocation, store directory, and security alerts. |
| `AdminGovernanceDialogs.kt` | `app/src/main/java/com/rentsphere/app/ui/roles/AdminGovernanceDialogs.kt` | Hosts `AdminSupportTicketsDialog`, `AdminFinancialReportDialog`, and `SuperAdminPlatformConfigDialog`. Functional backend hooks, needs Premium Light SaaS polish, date-range filters, CSV/report summary, internal ticket notes, and delivery zone / policy fields. |
| `AdminDisputeArbitrationDialog` | `app/src/main/java/com/rentsphere/app/ui/common/ReturnAndDisputeScreens.kt` | Connected to `resolveDispute` and `settleSecurityDeposit`. |
| Navigation & State Wiring | `app/src/main/java/com/rentsphere/app/MainActivity.kt` | Routes `UserRole.ADMIN` -> `AdminCommandScreen` and `UserRole.SUPER_ADMIN` -> `SuperAdminCommandScreen`, feeding real Firestore snapshots (`allUsers`, `allAdminItems`, `bookings`, `adminDisputes`, `supportTickets`, `adminUserRecords`, `adminLogs`, `adminDashboardStats`). |

### B. Android Data Models & Repository
- **Models (`RentalModels.kt`):** `AdminUserRecord`, `AdminDashboardStats`, `AdminActivityLog`, `SupportTicket`, `PlatformConfigRecord`, `AdminFinancialReport`, `DisputeRecord`, `PaymentRecord`, `RefundRecord`, `OwnerSettlementRecord`.
- **Repository (`RentalRepository.kt` & `AuthRepository.kt`):** Wraps Firebase Auth custom claims verification (`verifyAdminAccess`) and live Cloud Function callables (`getAdminDashboard`, `createAdmin`, `suspendAdmin`, `assignAdminRole`, `demoteAdmin`, `deleteAdminAccount`, `reviewKyc`, `approveListing`, `rejectListing`, `suspendListing`, `resolveDispute`, `adminOverrideBookingStatus`, `updateSupportTicket`, `getPlatformConfig`, `updatePlatformConfig`, `getAdminFinancialReport`, `getAdminAuditLogs`, `banPlatformAccount`, `suspendPlatformAccount`, `reactivatePlatformAccount`).

### C. Firebase Backend (`functions/src/`) & Security Rules (`firestore.rules`)
- **Authorization Helpers (`index.ts`):** `verifyCallerAdmin()` and `verifySuperAdminCaller()` enforce Firebase Auth custom claims (`admin`, `superAdmin`, `role`) AND live `adminUsers/{uid}.status == "ACTIVE"` checks — preventing client-forged Firestore fields or suspended admin tokens from executing privileged operations.
- **Firestore Rules (`firestore.rules`):** Strictly deny direct client writes (`allow write: if false`) on `adminUsers`, `roles`, `departments`, `platformSettings`, `adminConfigurations`, `adminAuditLogs`, `auditLogs`, `items`, `bookings`, `payments`, `refunds`, `ledgerEntries`, `ownerSettlements`, and `disputes`.

---

## 2. Critical Security, RBAC & Data Gaps Identified

| # | Area | Exact Finding in Current Codebase | Remediation Plan |
| :--- | :--- | :--- | :--- |
| 1 | **Finance RBAC Gap** | `getAdminFinancialReport` (`index.ts:8551`) only checks `VIEW_DASHBOARD` instead of finance/reporting permissions. | Enforce `REPORTS_VIEW` / `MANAGE_FINANCE` (or `PAYMENTS_VIEW`), plus support `startDateMs` / `endDateMs` date filters and verified gross vs platform revenue vs refunds vs pending breakdown from `payments`, `refunds`, `ledgerEntries`, and `ownerSettlements`. |
| 2 | **Audit Log RBAC Gap** | `getAdminAuditLogs` (`index.ts:8635`) only checks `VIEW_DASHBOARD` instead of `VIEW_AUDIT_LOGS` / `SECURITY_AUDIT`. | Enforce `VIEW_AUDIT_LOGS` / `SECURITY_AUDIT` and support action/date filtering. |
| 3 | **Support Ticket RBAC Gap** | `updateSupportTicket` (`index.ts:8418`) requires `RESOLVE_DISPUTES`, blocking `support_agent` who holds `SUPPORT_TICKETS`. | Accept `SUPPORT_TICKETS` or `SUPPORT_MANAGE` (and `RESOLVE_DISPUTES`), add admin assignment and protected `supportTicketInternalNotes` collection (admin-only read, zero client write). |
| 4 | **Dashboard Legacy Metrics** | `getAdminDashboard` (`index.ts:510`) approximates commissions via `damageShieldInr + 0.2 * logisticsFeeInr` and only checks legacy `COMPLETED_RETURNED`. | Compute real platform overview directly from `users`, `items`, `bookings` (full status breakdown), `payments`, `refunds`, `ledgerEntries`, `support_tickets`, `disputes`, and `adminAuditLogs` security alerts with reporting period date filters (`startDateMs`, `endDateMs`). |
| 5 | **12-Category Permission Matrix & Admin Lifecycle** | Missing explicit `updateAdminPermissions`, `revokeAdminSession`, and `inviteAdmin` callables; missing active Super Admin count guard in `suspendAdmin`/`demoteAdmin`/`deleteAdminAccount`. | Define canonical 12-category permission codes mapped compatibly with existing roles; add `updateAdminPermissions`, `revokeAdminSession`, `inviteAdmin`; enforce **Last Active Super Admin Protection** across all admin mutation callables; upgrade `recordAuditLog` with `previousState`, `newState`, `result`, `correlationId`, and sensitive-field redaction. |
| 6 | **Platform Configuration Completeness** | `globalConfig` supports fee %, tax %, COD limit, categories, cities, maintenance mode, but lacks `serviceablePinCodes`, `deliveryZones`, `platformPolicies`, and `notificationTemplates`. | Extend `getPlatformConfig` & `updatePlatformConfig` (Super Admin only, audited with previous/new state) to persist and validate those real fields. |
| 7 | **SaaS UI & Responsive Layout** | Existing Admin/SuperAdmin screens lack responsive desktop/tablet collapsible left sidebar, breadcrumbs, global search, notification drawer, date filters, permission matrix UI, and permission-scoped Admin views. | Build a clean modular `ui/admin/` package (`AdminSaasShell.kt`, `SuperAdminConsoleScreen.kt`, `AdminOperatorConsoleScreen.kt`) using the Premium Light Design System (`#F7F9FC`, `#FFFFFF`, `#2563EB`, `#0EA5E9`, `#E2E8F0`) and connecting every control to live backend callables and Firestore streams. |

---

## 3. Target Module & Permission Architecture (12 Categories)

| Category | Canonical Permissions | Legacy Compatible Codes |
| :--- | :--- | :--- |
| **Users** | `USERS_VIEW`, `USERS_MANAGE` | `BAN_USERS` |
| **Owners** | `OWNERS_VIEW`, `OWNERS_VERIFY` | `MANAGE_VENDORS`, `APPROVE_KYC`, `REQUEST_RE_KYC` |
| **Listings** | `LISTINGS_VIEW`, `LISTINGS_MODERATE` | `MODERATE_INVENTORY`, `MODERATE_ITEMS` |
| **Stores** | `STORES_VIEW`, `STORES_MANAGE` | `MANAGE_VENDORS` |
| **Bookings** | `BOOKINGS_VIEW`, `BOOKINGS_MANAGE` | `MANAGE_BOOKINGS`, `OVERRIDE_BOOKING` |
| **Payments** | `PAYMENTS_VIEW` | `MANAGE_FINANCE` |
| **Refunds** | `REFUNDS_MANAGE` | `MANAGE_FINANCE`, `PROCESS_PAYOUTS` |
| **Support** | `SUPPORT_VIEW`, `SUPPORT_MANAGE` | `SUPPORT_TICKETS`, `RESOLVE_DISPUTES` |
| **Reports** | `REPORTS_VIEW`, `REPORTS_EXPORT` | `MANAGE_FINANCE`, `VIEW_COMMISSIONS` |
| **Configuration** | `CONFIG_VIEW`, `CONFIG_MANAGE` | `ALL_ACCESS` (Super Admin) |
| **Administrators** | `ADMINS_VIEW`, `ADMINS_MANAGE` | `MANAGE_ADMINS`, `ASSIGN_ROLES`, `SUSPEND_ADMINS` |
| **Security** | `SECURITY_AUDIT`, `SECURITY_SESSIONS` | `VIEW_AUDIT_LOGS` |

All backend authorization checks validate BOTH canonical permissions and their backward-compatible legacy aliases so zero existing admin accounts lose access while strict least-privilege is enforced.
