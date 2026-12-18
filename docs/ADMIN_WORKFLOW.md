# RentSphere Admin & Super Admin Governance Workflow

> Covers Phase 13 server-enforced administrative authorization, separation of Normal Admin vs. Super Admin privileges, immutable audit trails, and zero client-side privileged writes.

---

## 1. Zero-Trust Server Authorization Model

1. **Custom Claims + Active Directory Verification:**
   - Every privileged Cloud Function checks **both**:
     1. Verified Firebase Auth JWT custom claims (`token.admin === true` or `token.superAdmin === true`), **and**
     2. An active directory record in `adminUsers/{uid}` with `status === "ACTIVE"` (prevents suspended admins from continuing to act on cached JWTs).
   - Client-editable or mirror fields on `users/{uid}` (`role`, `adminLevel`, `isAdmin`, `accountType`) are **never** trusted for backend authorization.
2. **Privilege Tier Separation:**
   - **Normal Admin (`platform_admin`, `vendor_manager`, `support_manager`, etc.):** Scoped by `permissions` array (`VIEW_DASHBOARD`, `APPROVE_KYC`, `MODERATE_ITEMS`, `BAN_USERS`, `RESOLVE_DISPUTES`). Can review KYC, moderate listings, arbitrate disputes, update support tickets, view financial reports, and suspend/ban/reactivate regular non-admin users.
   - **Super Admin (`superAdmin: true` claim + `adminUsers/{uid}.role === "super_admin"`):** Exclusively authorized for `createAdmin`, `suspendAdmin`, `assignAdminRole`, `demoteAdmin`, `deleteAdminAccount`, suspending/banning/reactivating other administrators, `updatePlatformConfig`, and `adminOverrideBookingStatus`.
3. **Zero Client-Side Fallbacks:** All legacy direct Firestore fallbacks in [RentalRepository.kt](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/app/src/main/java/com/rentsphere/app/data/repository/RentalRepository.kt) (`banUser`, `unbanUser`, `createAdminViaCloudFunction`, `suspendAdminViaCloudFunction`, `assignAdminRoleViaCloudFunction`, `updateAdminPermissions`, `demoteAdminToUser`, `overrideBookingStatusSuperAdmin`, `deleteBookingSuperAdmin`, `deleteUserAccount`, `createUserAccount`) have been removed and strictly invoke trusted Cloud Functions.

---

## 2. Governance Cloud Functions

| Function | Authorization Tier | Audit Log Action |
| :--- | :--- | :--- |
| `verifyAdminAccess` | Active Admin + `admin` claim | `VERIFY_ADMIN_ACCESS` |
| `getAdminDashboard` | Active Admin (`VIEW_DASHBOARD`) | `VIEW_DASHBOARD` |
| `getAdminFinancialReport` | Active Admin (`VIEW_DASHBOARD`) | `VIEW_FINANCIAL_REPORT` |
| `getAdminAuditLogs` | Active Admin (`VIEW_DASHBOARD`) | Read-only immutable log query |
| `reviewKyc` | Active Admin (`APPROVE_KYC`) | `APPROVE_KYC` / `REJECT_KYC` / `RE_KYC_REQUIRED` |
| `approveListing` / `rejectListing` / `suspendListing` | Active Admin (`MODERATE_ITEMS`) | `APPROVE_ITEM` / `REJECT_ITEM` / `SUSPEND_ITEM` |
| `resolveDispute` | Active Admin (`RESOLVE_DISPUTES`) | `RESOLVE_DISPUTE` |
| `createSupportTicket` / `updateSupportTicket` | Authenticated User / Active Admin | `UPDATE_SUPPORT_TICKET` |
| `suspendPlatformAccount` / `banPlatformAccount` / `reactivatePlatformAccount` | Active Admin (`BAN_USERS`) for users; **Super Admin** for admin targets | `SUSPEND_ACCOUNT` / `BAN_ACCOUNT` / `REACTIVATE_ACCOUNT` |
| `createAdmin` / `suspendAdmin` / `assignAdminRole` / `demoteAdmin` / `deleteAdminAccount` | **Super Admin Only** | `CREATE_ADMIN` / `SUSPEND_ADMIN` / `ASSIGN_ROLE` / `DEMOTE_ADMIN` / `DELETE_ADMIN_ACCOUNT` |
| `adminOverrideBookingStatus` | **Super Admin Only** | `ROOT_OVERRIDE_BOOKING` + `bookingEvents` |
| `getPlatformConfig` / `updatePlatformConfig` | Active Admin (read) / **Super Admin Only** (write) | `UPDATE_PLATFORM_CONFIG` |

---

## 3. Android Governance Console Components

- [AdminGovernanceDialogs.kt](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/app/src/main/java/com/rentsphere/app/ui/roles/AdminGovernanceDialogs.kt):
  - `AdminSupportTicketsDialog`: Real-time ticket list with status filter (`ALL`, `OPEN`, `IN_PROGRESS`, `RESOLVED`) and audited status/notes editor.
  - `AdminFinancialReportDialog`: Live server reconciliation totals (captured volume, verified refunds, settled/pending payouts, COD expected vs. collected, failed payments, open dispute exposure).
  - `SuperAdminPlatformConfigDialog`: Super Admin configuration editor (`platformFeePercent`, `taxRatePercent`, `codMaxLimitInr`, `allowedCategories`, `serviceableCities`, `maintenanceMode`) with mandatory audit reason.
- Wired into `AdminCommandScreen` and `SuperAdminCommandScreen` via [RoleScreens.kt](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/app/src/main/java/com/rentsphere/app/ui/roles/RoleScreens.kt) and [MainActivity.kt](file:///C:/Users/babul/AndroidStudioProjects/RentSphere/app/src/main/java/com/rentsphere/app/MainActivity.kt).
