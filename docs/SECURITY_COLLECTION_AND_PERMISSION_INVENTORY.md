# RentSphere — Database Security Rebuild: Collection, Storage & Permission Inventory (Phase 0)

**Firebase Project:** `rentsphere-9a9a2` (`us-central1`)  
**Pre-Rebuild Backup Folder:** `backups/security_rebuild_pre/` (`firestore.rules`, `storage.rules`, `firebase.json`, `firestore.indexes.json`)  
**Git Baseline:** `9dccf66` + current verified workspace

---

## 1. Complete Firestore Collection & Access Matrix

| Collection | Primary Fields | Read Access | Client Write Access | Backend Admin SDK Owner |
| :--- | :--- | :--- | :--- | :--- |
| `users/{uid}` | `uid`, `fullName`, `email`, `phoneNumber`, `role`, `activeRole`, `roles`, `borrowerEnabled`, `renterEnabled`, `city`, `district`, `state`, `pinCode`, `address`, `bio`, `photoUrl`, `kycStatus`, `kycVerified`, `status`, `isBanned`, `fcmTokens`, `notificationPreferences` | Self (`isDocumentOwner(uid)`) or Active Admin (`USERS_VIEW` / `OWNERS_VIEW`) | Strictly validated self-create (non-admin, unverified, `ACTIVE`) & safe-field self-update (`isActiveUser()`) with strict type & length limits; zero privileged fields; `delete: false` | `completeUserProfile`, `updateUserProfile`, `switchActiveRole`, `submitKyc`, `reviewKyc`, `suspendPlatformAccount`, `banPlatformAccount`, `reactivatePlatformAccount`, `processAccountDeletion` |
| `items/{itemId}` | `id`, `ownerId`, `title`, `category`, `dailyRateInr`, `securityDepositInr`, `approvedByAdmin`, `moderationStatus`, `isAvailable`, `inventoryStatus`, `totalStock`, `reservedStock`, `activeRentalStock`, `availableStock` | `get`: Publicly visible (`approvedByAdmin && moderationStatus=='APPROVED' && isAvailable && inventoryStatus=='ACTIVE'`) OR Owner OR Admin (`LISTINGS_VIEW`). `list`: `approvedByAdmin == true` OR Owner OR Admin (`LISTINGS_VIEW`) | `create, update, delete: false` (all listing & stock mutations via Cloud Functions) | `createRentalItem`, `updateRentalItem`, `deleteRentalItem`, `submitListingForReview`, `approveListing`, `rejectListing`, `suspendListing`, `updateInventory` |
| `cartItems/{cartItemId}` | `uid`, `itemId`, `quantity`, `durationMode`, `periods`, `startAt`, `endAt`, `deliveryMethod`, `returnMethod`, `deliveryPinCode`, `deliveryAddress`, `instructions` | Owner (`resource.data.uid == auth.uid`) | Active owner create/update with strict validator (`isActiveUser`, `quantity 1..50`, `hasOnly` whitelist, bounded strings); owner delete | `validateCart`, `createCheckout` |
| `checkouts/{checkoutId}` | `id`, `takerId`, `bookingIds`, `totalPayablePaise`, `status`, `expiresAt` | Borrower (`takerId`) or Admin (`BOOKINGS_VIEW` / `PAYMENTS_VIEW`) | `write: false` | `createCheckout`, `expireCheckout` |
| `bookings/{bookingId}` | `id`, `itemId`, `takerId`, `ownerId`, `status`, `paymentStatus`, `grandTotalInr`, `refundableDepositInr`, `startTimestamp`, `endTimestamp` | Participant (`takerId` or `ownerId`) or Admin (`BOOKINGS_VIEW`) | `write: false` (zero plaintext OTPs) | `createRentalBooking`, `approveRentalBooking`, `declineRentalBooking`, `cancelRentalBooking`, `confirmHandover`, `requestReturn`, `confirmReturnReceipt`, `extendRental`, `adminOverrideBookingStatus` |
| `bookingEvents/{eventId}` | `bookingId`, `takerId`, `ownerId`, `eventType`, `fromStatus`, `toStatus`, `summary`, `timestamp` | Participant or Admin (`BOOKINGS_VIEW`) | `write: false` (immutable) | All booking state-machine functions |
| `inventoryReservations/{resId}` | `bookingId`, `itemId`, `takerId`, `ownerId`, `quantity`, `status`, `expiresAt` | Participant or Admin (`BOOKINGS_VIEW`) | `write: false` | `createRentalBooking`, `expireUnpaidReservations` |
| `handoverChallenges/{bookingId}` | `bookingId`, `qrToken`, `otpHash`, `salt`, `expiresAt`, `attemptCount`, `maxAttempts`, `isUsed` | `read: false` (strictly server-only) | `write: false` | `generateHandoverChallenge`, `scanHandoverQR`, `verifyHandoverOTP`, `confirmHandover` |
| `returnChallenges/{reqId}` | `returnRequestId`, `bookingId`, `qrToken`, `otpHash`, `salt`, `expiresAt`, `attemptCount`, `isUsed` | `read: false` (strictly server-only) | `write: false` | `generateReturnChallenge`, `scanReturnQR`, `verifyReturnOTP`, `confirmReturnReceipt` |
| `handoverRecords/{id}` | `bookingId`, `customerId`, `vendorId`, `condition`, `evidenceImages`, `timestamp` | Participant or Admin (`BOOKINGS_VIEW`) | `write: false` | `confirmHandover` |
| `returnRequests/{id}` | `bookingId`, `customerId`, `vendorId`, `assignedStaffId`, `status`, `returnMethod` | Participant, assigned staff, or Admin (`BOOKINGS_VIEW`) | `write: false` | `requestReturn`, `approveReturnRequest`, `scheduleReturn`, `assignReturnPickup`, `confirmReturnReceipt` |
| `returnInspections/{id}` | `bookingId`, `customerId`, `vendorId`, `condition`, `claimAmountPaise`, `evidenceImages` | Participant or Admin (`BOOKINGS_VIEW` / `SUPPORT_VIEW`) | `write: false` | `submitReturnInspection`, `respondToReturnInspection` |
| `damageClaims/{id}` | `bookingId`, `customerId`, `vendorId`, `amountPaise`, `status` | Participant or Admin (`SUPPORT_VIEW` / `PAYMENTS_VIEW`) | `write: false` | `submitReturnInspection`, `resolveDispute` |
| `disputes/{id}` & `disputeEvidence/{id}` | `bookingId`, `customerId`, `vendorId`, `status`, `disputedAmountPaise`, `evidence` | Participant or Admin (`SUPPORT_VIEW`) | `write: false` | `createDispute`, `submitDisputeEvidence`, `respondToDispute`, `resolveDispute` |
| `payments/{id}`, `refunds/{id}`, `securityDeposits/{id}`, `codCollections/{id}`, `transactions/{id}` | Financial amounts in integer paise, provider IDs, statuses | Participant (`takerId`/`ownerId`/`customerId`/`vendorId`) or Admin with `PAYMENTS_VIEW`/`REPORTS_VIEW` | `write: false` | `payments.ts` callables & verified webhooks |
| `paymentEvents/{id}` | Webhook deduplication event IDs & provider payloads | Admin with `PAYMENTS_VIEW` / `REPORTS_VIEW` / `SECURITY_AUDIT` | `write: false` | `processPaymentWebhook`, `processRefundWebhook`, `processSettlementWebhook` |
| `ledgerEntries/{id}` | Immutable double-entry financial ledger records | Participant (`actorUid`/`sourceUid`/`destinationUid`) or Admin with `PAYMENTS_VIEW`/`REPORTS_VIEW` | `write: false` (immutable) | `postBalancedLedgerGroup` |
| `ownerSettlements/{id}` | `ownerId`, `amountPaise`, `status`, `providerTransferId` | Owner (`ownerId`) or Admin with `PAYMENTS_VIEW`/`REFUNDS_MANAGE`/`REPORTS_VIEW` | `write: false` | `initiateOwnerSettlement`, `processSettlementWebhook`, `reconcileSettlement` |
| `notifications/{id}` | `recipientUid`, `recipientEmail`, `subject`, `body`, `eventType`, `isRead`, `timestamp` | Recipient only (or Admin with `SUPPORT_VIEW`) | `create, delete: false`; `update`: active recipient may ONLY toggle `isRead` (`bool`) | `notifications.ts` & `dismissNotifications` callable |
| `reviews/{id}` | `itemId`, `authorId`, `authorName`, `rating`, `comment`, `status`, `verifiedRental` | Approved reviews (`status == 'APPROVED'`) public; all reviews to Admin (`LISTINGS_VIEW`) | `write: false` (created strictly via `submitReview` after completed rental) | `submitReview` |
| `support_tickets/{id}` | `authorId`, `category`, `subject`, `message`, `status`, `assignedAdminUid`, `resolutionNotes` | Ticket author or Admin (`SUPPORT_VIEW`) / assigned admin | Active user create with strict validator (`status == 'OPEN'`, bounded lengths, no admin fields); `update, delete: false` | `createSupportTicket`, `updateSupportTicket` |
| `supportTicketInternalNotes/{id}` | `ticketId`, `authorAdminUid`, `note`, `createdAt` | Active Admin with `SUPPORT_VIEW` / `SUPPORT_MANAGE` | `write: false` | `updateSupportTicket` |
| `adminUsers/{id}`, `roles/{id}`, `departments/{id}` | Admin RBAC profiles, roles, departments | Self (`adminUsers`) or Admin (`ADMINS_VIEW`) / Super Admin | `write: false` | `initializeSuperAdmin`, `createAdmin`, `inviteAdmin`, `assignAdminRole`, `updateAdminPermissions`, `suspendAdmin`, `demoteAdmin`, `deleteAdminAccount` |
| `adminInvitations/{id}` | Admin invite metadata (no plaintext passwords) | Super Admin only | `write: false` | `inviteAdmin` |
| `platformSettings/{id}`, `adminConfigurations/{id}`, `system_config/{id}` | Platform fees, tax %, COD limits, categories, PINs, policies | Active Admin (`CONFIG_VIEW`) | `write: false` | `getPlatformConfig`, `updatePlatformConfig` |
| `adminAuditLogs/{id}`, `auditLogs/{id}`, `admin_audit_logs/{id}`, `admin_activity_logs/{id}` | Immutable tamper-proof audit logs | Active Admin with `SECURITY_AUDIT` / `VIEW_AUDIT_LOGS` | `write: false` | `recordAuditLog` |
| `kycSubmissions/{id}`, `accountDeletionRequests/{id}`, `inventoryAuditLogs/{id}`, `fcmTokens/{id}` | Compliance & operational logs | Subject (`uid`/`ownerId`) or authorized Admin | `write: false` | Respective Cloud Functions |

---

## 2. Firebase Storage Path Inventory & Target Access Policies

| Storage Path | Purpose | Read Policy | Write Policy |
| :--- | :--- | :--- | :--- |
| `/items/{ownerId}/{fileName}` | Public listing product photos | Public (`true`) | Active owner (`uid == ownerId`), JPEG/PNG/WEBP, `<= 5 MB` |
| `/stores/{ownerId}/{fileName}` | Public storefront banners/avatars | Public (`true`) | Active owner (`uid == ownerId`), JPEG/PNG/WEBP, `<= 5 MB` |
| `/recent_photos/{ownerId}/{fileName}` | Item recent condition photos | Public (`true`) | Active owner (`uid == ownerId`), JPEG/PNG/WEBP, `<= 5 MB` |
| `/avatars/{userId}/{fileName}` | User profile photos | Authenticated (`isAuthenticated()`) | Active self (`uid == userId`), JPEG/PNG/WEBP, `<= 3 MB` |
| `/kyc_documents/{userId}/{fileName}` & `/kyc/{userId}/{fileName}` | **Private** KYC identity documents | Owner (`uid == userId`) OR Active Admin (`OWNERS_VERIFY`) | Active self (`create` only — no silent overwrite/delete), JPEG/PNG/WEBP/PDF, `<= 5 MB` |
| `/handover/{userId}/{fileName}` & `/handover_proofs/{userId}/{fileName}` | **Private** handover condition photos | Uploader (`uid == userId`) OR Active Admin (`BOOKINGS_VIEW`) | Active self (`create` only — immutable evidence), JPEG/PNG/WEBP, `<= 5 MB` |
| `/return_proofs/{userId}/{fileName}` & `/booking_condition/{userId}/{fileName}` | **Private** return/booking condition photos | Uploader (`uid == userId`) OR Active Admin (`BOOKINGS_VIEW`) | Active self (`create` only — immutable evidence), JPEG/PNG/WEBP, `<= 5 MB` |
| `/dispute_evidence/{userId}/{fileName}` & `/damage_claims/{userId}/{fileName}` | **Private** dispute & damage claim evidence | Uploader (`uid == userId`) OR Active Admin (`SUPPORT_VIEW`) | Active self (`create` only — immutable evidence), JPEG/PNG/WEBP/PDF, `<= 5 MB` |
| `/support_attachments/{userId}/{fileName}` | **Private** support ticket attachments | Uploader (`uid == userId`) OR Active Admin (`SUPPORT_VIEW`) | Active self (`create` only), JPEG/PNG/WEBP/PDF, `<= 5 MB` |
| Legacy non-UID `/kyc*/*` | Legacy KYC objects | Active Admin (`OWNERS_VERIFY`) only | `false` |
| Legacy non-UID `/items/*`, `/recent_photos/*` | Legacy catalog photos | Public (`true`) | `false` |
| Everything else `/{allPaths=**}` | Default Deny | `false` | `false` |
