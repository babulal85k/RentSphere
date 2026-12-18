# RentSphere — Super Admin & Admin Console Deployment, Provisioning & Emergency Recovery Guide

**Firebase Project:** `rentsphere-9a9a2`  
**Package:** `com.rentsphere.app`

---

## 1. Backend & Security Rules Deployment

Before deploying updated RBAC Cloud Functions and Firestore Rules to production, verify in Firebase Emulator Suite and obtain explicit founder/owner approval:

```powershell
# 1. Build TypeScript Cloud Functions
cd functions
npm.cmd run build

# 2. Deploy updated Firestore Security Rules (adds protection for adminInvitations & supportTicketInternalNotes)
cd ..
.\functions\node_modules\.bin\firebase.cmd deploy --only firestore:rules --project rentsphere-9a9a2

# 3. Deploy updated & new Admin/RBAC Cloud Functions
.\functions\node_modules\.bin\firebase.cmd deploy --only `
  functions:getAdminDashboard,`
  functions:getAdminFinancialReport,`
  functions:getAdminAuditLogs,`
  functions:updateSupportTicket,`
  functions:getPlatformConfig,`
  functions:updatePlatformConfig,`
  functions:suspendAdmin,`
  functions:demoteAdmin,`
  functions:updateAdminPermissions,`
  functions:revokeAdminSession,`
  functions:inviteAdmin `
  --project rentsphere-9a9a2
```

---

## 2. Secure Administrator Account Creation & Invitation Workflow

1. **Super Admin Bootstrap (One-Time Sealed):**
   - Executed via `initializeSuperAdmin` once during platform setup.
   - Sealed in `platformSettings/bootstrap` (`bootstrapCompleted: true`). No secondary `super_admin` can be self-assigned or created via `createAdmin`, `assignAdminRole`, or `inviteAdmin`.
2. **Inviting a New Normal Admin (`inviteAdmin`):**
   - Open **Super Admin Console -> Governance -> Admin Directory & RBAC -> Invite Admin**.
   - Enter Full Name, Work Email, Operational Scope (`City / State / All India`), Role Preset, and exact **12-Category Permission Matrix** checkboxes.
   - Backend generates a cryptographic random bootstrap credential (never stored in Firestore or logged in `adminAuditLogs`), sets Firebase Auth custom claims (`{ admin: true, superAdmin: false, role }`), writes `adminUsers/{uid}` and `adminInvitations/{id}`, and generates a password setup/reset link.
   - Super Admin-reserved permissions (`ALL_ACCESS`, `CONFIG_MANAGE`, `ADMINS_MANAGE`) are automatically stripped server-side for normal admins.
3. **Updating Permissions & Revoking Sessions:**
   - Use **RBAC Matrix** (`updateAdminPermissions`) to update role/permissions/scope with a mandatory audit reason and immediate refresh token revocation.
   - Use **Revoke Session** (`revokeAdminSession`) to invalidate all active tokens immediately if an admin device is lost or compromised.

---

## 3. Emergency Super Admin Access Recovery Runbook

If the active Super Admin loses password access, device access, or becomes locked out:

### Case A — Password Lost (Email Access Intact)
1. Use Firebase Console -> **Authentication -> Users** -> locate the Super Admin account -> **Reset password** (or trigger standard Firebase Auth password reset email from the Login screen).
2. Sign in on a trusted device and verify `adminUsers/{uid}.status == "ACTIVE"` and custom claim `superAdmin: true`.

### Case B — Compromised Super Admin Account
1. Immediately revoke sessions via Firebase Console or trusted Admin SDK CLI script (using Google Cloud IAM-authenticated ADC, **never** committing service-account JSON keys to the repository):
   - Revoke refresh tokens (`auth.revokeRefreshTokens(compromisedUid)`).
   - Reset password / disable compromised Auth account.
   - Inspect `adminAuditLogs` (`result == "DENIED"` and recent `UPDATE_PLATFORM_CONFIG` / `INVITE_ADMIN` / `UPDATE_ADMIN_PERMISSIONS` events).

### Case C — Emergency Replacement of Last Active Super Admin
Because `suspendAdmin`, `demoteAdmin`, and `deleteAdminAccount` intentionally enforce **Last Active Super Admin Protection**, transferring root authority requires an out-of-band Google Cloud / Firebase Owner IAM action:
1. Authenticate with GCP IAM Owner credentials on a secured operator workstation (no credentials stored in repo).
2. Provision the replacement verified Auth account (`newSuperUid`), set custom claims `{ admin: true, superAdmin: true, role: "super_admin" }`, and create `adminUsers/{newSuperUid}` with `role: "super_admin"`, `status: "ACTIVE"`, `permissions: ["ALL_ACCESS"]`.
3. Update `platformSettings/bootstrap` with the audited handoff record and sign in with the new Super Admin account.
4. Once verified active, suspend/revoke the old Super Admin account via the console (now permitted because another active Super Admin exists) and record an incident audit note.
