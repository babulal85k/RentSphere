# RentSphere — Standardized Firestore Database Schema

## 1. Global Schema Principles

1. **Preserve Existing Collection Names:** Existing collections (`users`, `items`, `bookings`, `notifications`, `reviews`, `support_tickets`, `adminUsers`, `adminAuditLogs`, `platformSettings`, `roles`, `departments`, `handoverChallenges`, `handoverRecords`, `returnRequests`, `returnChallenges`, `returnInspections`, `damageClaims`, `ledgerEntries`, `securityDeposits`) remain primary.
2. **Integer Paise Currency:** All monetary calculations and persisted financial values use **integer paise** (`1 INR = 100 paise`). Legacy `*Inr` fields on `items` and `bookings` are retained only as read-compatible mirrors during migration.
3. **Deterministic Identifiers for Idempotency:**
   - `cartItems`: `{uid}_{itemId}` (or `{uid}_{cartLineId}`)
   - `inventoryReservations`: `res_{bookingId}`
   - `handoverChallenges`: `{bookingId}`
   - `returnChallenges`: `{returnRequestId}`
   - `paymentEvents`: `{provider}_{eventId}` (webhook deduplication)
   - `securityDeposits`: `dep_{bookingId}`
   - `reviews`: `{bookingId}_{authorId}` (one review per completed booking)
   - `ledgerEntries`: deterministic prefix where single-occurrence (`led_{bookingId}_{type}`) or sequence-numbered.
4. **Standard Transactional Envelope:** Every transactional document stores `id`, entity foreign keys, `status`, `createdAt`, `updatedAt`, `actorUid` / `updatedBy`, and `schemaVersion` (`2` for migrated/new v2 records).
5. **No Plaintext Secrets:** `bookings` documents must **never** contain `pickupOtp` or `returnOtp`. Only salted SHA-256 hashes live in `handoverChallenges` and `returnChallenges` (backend-only read/write).

---

## 2. Collection Reference

### Identity & Governance
| Collection | Document ID | Key Fields | Access Control |
| :--- | :--- | :--- | :--- |
| `users` | `{uid}` | `uid`, `fullName`, `email`, `phoneNumber`, `phoneOrEmail` (legacy mirror), `photoUrl`, `address`, `pinCode`, `city`, `district`, `state`, `latitude`, `longitude`, `role` (`TAKER`\|`RENTER`\|`ADMIN`\|`SUPER_ADMIN`), `activeRole`, `borrowerEnabled`, `renterEnabled`, `borrowerPermissions[]`, `renterPermissions[]`, `kycStatus`, `kycVerified`, `kycDocumentType`, `kycDocumentNumberMasked`, `kycStoragePath`, `status`, `isBanned`, `deletionState`, `fcmTokens[]`, `schemaVersion`, `createdAt`, `updatedAt` | Self-read/limited profile fields; sensitive role/KYC/status fields backend-only; private KYC fields isolated or owner/admin-only |
| `adminUsers` | `{uid}` | `uid`, `email`, `fullName`, `role` (AdminRole), `department`, `permissions[]`, `status`, `mfaEnrolled`, `createdAt`, `updatedAt`, `lastLoginAt`, `createdBy` | Admin read; backend/Super Admin write |
| `roles` | `{roleId}` | `role`, `department`, `permissions[]` | Admin read; backend write |
| `departments` | `{deptId}` | `name`, `roles[]` | Admin read; backend write |
| `platformSettings` | `bootstrap`, `fees`, `serviceability` | Bootstrap lock + configurable platform fee/tax/grace-period/COD policy settings | Admin read; backend write |
| `adminConfigurations` | `{configKey}` | `platformCommissionBps`, `gstRateBps`, `protectionFeeBps`, `codMaxAmountPaise`, `codAllowedScopes[]`, `reservationTtlMs`, `updatedBy`, `updatedAt` | Admin read; backend write |
| `adminAuditLogs` / `auditLogs` | Auto-ID | `id`, `adminId`, `adminEmail`, `adminRole`, `action`, `targetId`, `targetType`, `reasonCode`, `details`, `metadata`, `timestamp` | Admin read; immutable backend create only |

### Catalog, Cart & Checkout
| Collection | Document ID | Key Fields | Access Control |
| :--- | :--- | :--- | :--- |
| `items` | Auto-ID | `id`, `ownerId`, `ownerName`, `title`, `brand`, `model`, `category`, `description`, `condition`, `imageUrl`, `imageUrls[]`, `recentConditionImageUrl`, `dailyRatePaise`, `hourlyRatePaise`, `securityDepositPaise`, `dailyRateInr` (mirror), `securityDepositInr` (mirror), `totalStock`, `reservedStock`, `activeRentalStock`, `underMaintenanceStock`, `damagedUnavailableStock`, `inventoryStatus` (`ACTIVE`\|`INACTIVE`\|`ARCHIVED`), `moderationStatus` (`PENDING_REVIEW`\|`APPROVED`\|`REJECTED`\|`CHANGES_REQUESTED`\|`SUSPENDED`), `approvedByAdmin` (mirror), `isAvailable`, `maxSupportedScope`, `allowCustomerPickup`, `allowVendorDelivery`, `allowCourierDelivery`, `maxVendorDeliveryDistanceKm`, `vendorDeliveryFeePaise`, `pickupAddress`, `pickupPinCode`, `city`, `district`, `state`, `latitude`, `longitude`, `serviceablePinCodes[]`, `serviceableDistricts[]`, `serviceableStates[]`, `rentalSettings`, `cancellationPolicy`, `damagePolicy`, `rating`, `reviewCount`, `schemaVersion`, `createdAt`, `updatedAt` | Public read when `approvedByAdmin == true && isAvailable == true`; owner/admin read all; writes via Cloud Functions |
| `cartItems` | `{uid}_{lineId}` | `id`, `uid`, `itemId`, `ownerId`, `quantity`, `durationMode`, `requestedStartAt`, `requestedEndAt`, `numberOfPeriods`, `deliveryMethod`, `returnMethod`, `selectedScope`, `destinationPinCode`, `deliveryAddress`, `notes`, `pricingSnapshot`, `createdAt`, `updatedAt` | Owner (`uid`) read/write with field validation or Cloud Function managed |
| `checkouts` | Auto-ID | `id`, `takerId`, `bookingIds[]`, `ownerIds[]`, `paymentMethod`, `paymentId`, `gatewayOrderId`, `totalAmountPaise`, `rentalTotalPaise`, `depositTotalPaise`, `deliveryTotalPaise`, `taxTotalPaise`, `status` (`PENDING_RESERVATION`\|`AWAITING_PAYMENT`\|`CONFIRMED`\|`PARTIALLY_FAILED_ROLLED_BACK`\|`EXPIRED`\|`CANCELLED`), `reservationExpiresAt`, `idempotencyKey`, `createdAt`, `updatedAt` | Borrower (`takerId`) & Admin read; backend write only |

### Bookings, Inventory Reservations & Handover/Return
| Collection | Document ID | Key Fields | Access Control |
| :--- | :--- | :--- | :--- |
| `bookings` | Auto-ID | `id`, `checkoutId`, `itemId`, `itemTitle`, `quantity`, `takerId`, `takerName`, `ownerId`, `status`, `paymentStatus`, `paymentMethod`, `paymentId`, `durationMode`, `numberOfPeriods`, `requestedStartAt`, `requestedEndAt`, `agreedDurationMs`, `actualHandoverAt`, `rentalStartedAt`, `rentalDueAt`, `returnReceivedAt`, `overdueDurationMs`, `lateFeePaise`, `responsibleDelayParty`, `pricingSnapshot`, `selectedScope`, `deliveryMethod`, `deliveryPartner`, `trackingNumber`, `deliveryStatus`, `destinationPinCode`, `deliveryAddress`, `returnMethod`, `activeReturnRequestId`, `inspectionId`, `hasDamageClaim`, `claimAmountPaise`, `disputeId`, `reservationExpiresAt`, `declineReason`, `cancellationReason`, `schemaVersion`, `createdAt`, `updatedAt` | Read by `takerId`, `ownerId`, `admin`; **zero client writes** |
| `inventoryReservations` | `res_{bookingId}` | `id`, `bookingId`, `checkoutId`, `itemId`, `ownerId`, `takerId`, `quantity`, `startAt`, `endAt`, `state` (`HELD`\|`ACTIVE`\|`RELEASED`\|`EXPIRED`), `expiresAt`, `createdAt`, `updatedAt` | Read by participants/admin; backend write only |
| `handoverChallenges` | `{bookingId}` | `bookingId`, `takerId`, `ownerId`, `qrToken`, `otpHash`, `salt`, `expiresAt`, `maxAttempts`, `attemptCount`, `isUsed`, `createdAt` | **Never client-readable for hashes**; OTP delivered strictly to `takerId` via callable response |
| `handoverRecords` | Auto-ID | `id`, `bookingId`, `vendorId`, `customerId`, `verifiedBy`, `qrVerified`, `otpVerified`, `productCondition`, `accessories[]`, `serialNumber`, `evidenceImages[]`, `notes`, `handoverAt`, `createdAt` | Read by `customerId`, `vendorId`, `admin`; backend write only |
| `returnRequests` | Auto-ID | `id`, `bookingId`, `customerId`, `vendorId`, `returnMethod`, `requestedDate`, `requestedTimeSlot`, `scheduledAt`, `pickupLocation`, `customerNotes`, `returnPhotos[]`, `assignedStaffId`, `assignedStaffName`, `trackingNumber`, `status`, `returnReceivedAt`, `responsibleDelayParty`, `createdAt`, `updatedAt` | Read by `customerId`, `vendorId`, `admin`; backend write only |
| `returnChallenges` | `{returnRequestId}` | `bookingId`, `returnRequestId`, `customerId`, `vendorId`, `qrToken`, `otpHash`, `salt`, `expiresAt`, `maxAttempts`, `attemptCount`, `isUsed`, `createdAt` | **Backend-only** |
| `returnInspections` | Auto-ID | `id`, `bookingId`, `returnRequestId`, `customerId`, `vendorId`, `inspectedBy`, `condition`, `damageNotes`, `missingAccessories[]`, `evidenceImages[]`, `claimAmountPaise`, `customerAcknowledged`, `status`, `inspectedAt` | Read by `customerId`, `vendorId`, `admin`; backend write only |

### Payments, Deposits, Ledger & Settlements
| Collection | Document ID | Key Fields | Access Control |
| :--- | :--- | :--- | :--- |
| `payments` | Auto-ID | `id`, `checkoutId`, `bookingIds[]`, `takerId`, `provider` (`RAZORPAY`\|`COD`), `gatewayOrderId`, `gatewayPaymentId`, `amountPaise`, `currency`, `paymentMethod`, `status` (`CREATED`\|`PENDING`\|`AUTHORIZED`\|`CAPTURED`\|`FAILED`\|`REFUND_PENDING`\|`PARTIALLY_REFUNDED`\|`REFUNDED`), `idempotencyKey`, `capturedAt`, `codCollectedBy`, `codEvidenceUrl`, `createdAt`, `updatedAt` | Read by `takerId` & `admin`; backend write only |
| `paymentEvents` | `{provider}_{eventId}` | `id`, `provider`, `eventId`, `eventType`, `paymentId`, `gatewayOrderId`, `signatureVerified`, `processedAt`, `payloadHash` | Admin read; backend write only (deduplication) |
| `refunds` | Auto-ID | `id`, `paymentId`, `bookingId`, `takerId`, `provider`, `gatewayRefundId`, `amountPaise`, `reason`, `status` (`PENDING`\|`PROCESSED`\|`FAILED`), `createdAt`, `processedAt` | Read by `takerId`, `ownerId`, `admin`; backend write only |
| `securityDeposits` | `dep_{bookingId}` | `id`, `bookingId`, `customerId`, `vendorId`, `paymentId`, `handlingMode` (`AUTH_HOLD`\|`COLLECTED_DEPOSIT`), `amountPaise`, `authorizedUntil`, `deductedPaise`, `refundedPaise`, `status` (`HELD`\|`SETTLEMENT_PENDING`\|`PARTIALLY_REFUNDED`\|`REFUNDED`\|`FORFEITED`), `createdAt`, `updatedAt` | Read by `customerId`, `vendorId`, `admin`; backend write only |
| `ledgerEntries` | Auto-ID / deterministic | `id`, `bookingId`, `checkoutId`, `accountCode`, `entryDirection` (`DEBIT`\|`CREDIT`), `type`, `amountPaise`, `actorUid`, `sourceUid`, `destinationUid`, `status`, `referenceId`, `reversesEntryId`, `notes`, `createdAt` | Read by `actorUid` & `admin`; immutable backend write only |
| `ownerSettlements` | Auto-ID | `id`, `ownerId`, `bookingIds[]`, `grossRentalPaise`, `platformFeePaise`, `taxPaise`, `deductionsPaise`, `netPayoutPaise`, `providerTransferId`, `payoutReference`, `status` (`PENDING`\|`INITIATED`\|`PROCESSED`\|`FAILED`\|`REVERSED`), `createdAt`, `settledAt` | Read by `ownerId` & `admin`; backend write only |

### Disputes, Reviews, Support & Notifications
| Collection | Document ID | Key Fields | Access Control |
| :--- | :--- | :--- | :--- |
| `damageClaims` | Auto-ID | `id`, `bookingId`, `inspectionId`, `customerId`, `vendorId`, `claimAmountPaise`, `approvedAmountPaise`, `condition`, `evidenceImages[]`, `status`, `createdAt`, `updatedAt` | Read by `customerId`, `vendorId`, `admin`; backend write only |
| `disputes` | Auto-ID | `id`, `bookingId`, `claimId`, `openedByUid`, `customerId`, `vendorId`, `reason`, `description`, `evidenceUrls[]`, `vendorResponse`, `status` (`OPEN`\|`UNDER_REVIEW`\|`RESOLVED_REFUND_BORROWER`\|`RESOLVED_DEDUCT_DEPOSIT`\|`RESOLVED_SPLIT`\|`CLOSED`), `resolutionNotes`, `resolvedByAdminUid`, `createdAt`, `resolvedAt` | Read by `customerId`, `vendorId`, `admin`; backend write only |
| `reviews` | `{bookingId}_{authorId}` | `id`, `bookingId`, `itemId`, `ownerId`, `authorId`, `authorName`, `rating`, `comment`, `timestamp` | Public read; created via backend callable only after completed booking |
| `notifications` | Auto-ID | `id`, `recipientUid`, `recipientEmail`, `subject`, `body`, `eventType`, `entityId`, `isRead`, `timestamp` | Read/mark-read by `recipientUid` only; created by backend |
| `support_tickets` | Auto-ID | `id`, `authorId`, `authorName`, `authorRole`, `category`, `subject`, `message`, `bookingId`, `status` (`OPEN`\|`IN_PROGRESS`\|`RESOLVED`\|`CLOSED`), `assignedAdminUid`, `resolutionNotes`, `timestamp`, `updatedAt` | Read by `authorId` & `admin`; status updates admin/backend only |
