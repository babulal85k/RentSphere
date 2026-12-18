# RentSphere — KYC & Account Deletion / Data Retention Policy

**Last Updated:** Phase 5 Implementation  
**Backend Functions:** `submitKyc`, `reviewKyc`, `requestAccountDeletion`, `processAccountDeletion`

---

## 1. Identity Verification (KYC) Architecture

### 1.1 Private Storage & Upload Controls
- All KYC document images are uploaded exclusively via Firebase Storage to UID-scoped private folders:
  - `kyc_documents/{uid}/{filename}`
  - `kyc/{uid}/{filename}`
- Enforced by `storage.rules`:
  - Read access is restricted strictly to the document owner (`request.auth.uid == userId`) or an active Platform Administrator (`isAdmin()`).
  - Write access requires authentication, UID path ownership, max 5 MB file size, and MIME type `image/jpeg`, `image/jpg`, `image/png`, or `application/pdf`.
  - Base64 `data:` URIs are rejected in both Android (`RentalRepository.uploadImage`) and backend (`submitKyc`).

### 1.2 Document Validation & Data Minimization
- `submitKyc` validates accepted Indian government IDs:
  - `Aadhaar Card`: 12 digits
  - `PAN Card`: 10-character PAN format (`^[A-Z]{5}[0-9]{4}[A-Z]{1}$`)
  - `Passport`: 6–12 alphanumeric characters
  - `Driving License`: 6–20 alphanumeric characters
- Full document numbers are **never persisted in plaintext** in `users/{uid}`, `kycSubmissions`, logs, or notifications:
  - Backend stores `kycDocumentNumberMasked` (last 4 characters only, e.g., `XXXXXXXX9012`) and a SHA-256 `kycDocumentHash` for duplicate detection.
  - Android UI (`AppSettingsDialog.kt`, `RoleScreens.kt`) always renders `UserProfile.maskedKycNumber`.

### 1.3 KYC Lifecycle & Review Authority
- Valid states: `NOT_SUBMITTED` → `PENDING` → `VERIFIED` / `REJECTED` / `RE_KYC_REQUIRED`.
- Direct client updates to `kycStatus` or `kycVerified` on `users/{uid}` are denied by `firestore.rules`.
- Only `reviewKyc` (server-side Admin verification requiring active `adminUsers/{uid}` with `APPROVE_KYC` / `RE_KYC` permissions or `super_admin`) may transition approval states. Self-review by an administrator is explicitly blocked.
- Every submission and review decision records an immutable entry in `adminAuditLogs` and dispatches an in-app notification to the user.

---

## 2. Account Deletion & Lawful Retention Policy

### 2.1 In-App & External Deletion Channels
- **In-App:** Settings → Danger Zone → **Request Account Deletion** triggers `RentalRepository.deleteOwnAccount()`, which invokes backend callable `requestAccountDeletion` (`channel: "IN_APP"`) and signs out the local session.
- **External Web / Support Channel:** Users without app access can submit an external deletion request at `https://rentsphere.in/account-deletion` (or `support@rentsphere.in`). Operations administrators fulfill or audit requests via `processAccountDeletion` after identity verification.

### 2.2 Pre-Deletion Obligation Checks
Account deletion is **blocked** (`failed-precondition`) if the user has any:
- Active or in-flight rental bookings (as borrower or owner) in statuses:
  `PENDING_PAYMENT`, `PAYMENT_PENDING`, `PENDING_APPROVAL`, `APPROVED_AWAITING_PICKUP`, `READY_FOR_HANDOVER`, `ACTIVE_IN_USE`, `RETURN_REQUESTED`, `RETURN_SCHEDULED`, `RETURN_IN_TRANSIT`, `RETURN_RECEIVED`, `RETURN_INSPECTION_PENDING`, `DISPUTED`, or `DEPOSIT_SETTLEMENT_PENDING`.
- Unsettled `securityDeposits` (`HELD`, `PENDING`, `DISPUTED`, `REFUND_PENDING`).
- Open `disputes` (`OPEN`, `UNDER_REVIEW`, `ESCALATED`).
- Master Root Super Admin (`SUPER_ADMIN` / `MASTER_ROOT`) accounts cannot be self-deleted.

### 2.3 Deletion Execution & Honest Retention Disclosure
When all obligations are clear:
1. All owner equipment listings (`items`) are unpublished (`isAvailable: false`, `moderationStatus: "UNPUBLISHED"`, `inventoryStatus: "INACTIVE"`).
2. Transient shopping cart items (`cartItems`) for the UID are deleted.
3. Firebase Authentication refresh tokens are revoked and `auth.deleteUser(uid)` permanently deletes sign-in credentials.
4. Direct personal identifiers in `users/{uid}` (`fullName`, `email`, `phoneNumber`, `address`, `pinCode`, `kycDocumentNumber`, `kycDocumentImageUrl`, `fcmTokens`) are scrubbed and marked `status: "DELETED"`, `deletionState: "deleted"`.
5. An `accountDeletionRequests/{requestId}` record and an `adminAuditLogs` entry (`ACCOUNT_DELETION_PROCESSED`) are stored.

**What Is Retained (and Why):**
RentSphere does **not** falsely claim all historical traces vanish immediately: historical booking records, return inspections, financial payment/deposit/refund ledgers, and compliance audit references are lawfully retained where required for tax reporting, anti-fraud enforcement, and legal dispute defense.
