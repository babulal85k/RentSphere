# RentSphere — Firestore & Storage Security Rules

## 1. Security Model Overview

RentSphere enforces defense-in-depth across [firestore.rules](../firestore.rules) and [storage.rules](../storage.rules):

- **Zero Client Writes on Transactional Collections:** `bookings`, `checkouts`, `inventoryReservations`, `handoverRecords`, `returnRequests`, `returnInspections`, `damageClaims`, `disputes`, `payments`, `paymentEvents`, `refunds`, `securityDeposits`, `ledgerEntries`, `ownerSettlements`, `reviews`, `items`, `adminUsers`, `adminAuditLogs`, `platformSettings`, and `adminConfigurations` reject all direct client creates, updates, and deletes (`allow write: if false`).
- **Private Challenge Isolation:** `handoverChallenges` and `returnChallenges` block both client reads and writes (`allow read, write: if false`) so OTP hashes, salts, and QR tokens are never exposed to clients.
- **Public Catalog Filtering:** Unauthenticated users can read `items` only when `approvedByAdmin == true`, `isAvailable == true` (or legacy `available == true`), and `inventoryStatus == 'ACTIVE'`. Client catalog queries in `RentalRepository.observeItems()` include `.whereEqualTo("approvedByAdmin", true)` to satisfy Firestore query-rule evaluation.
- **Private Profile & KYC Protection:** `users/{userId}` can be read only by `userId` itself or an active `isAdmin()`. Client self-creates/updates cannot set `ADMIN`/`SUPER_ADMIN` roles, `kycVerified = true`, `isBanned = false`, or privileged admin fields.
- **Owner-Scoped Storage Paths:** Product images (`items/{uid}/`), condition photos (`recent_photos/{uid}/`), avatars (`avatars/{uid}/`), KYC docs (`kyc_documents/{uid}/`, `kyc/{uid}/`), and evidence (`handover_proofs/{uid}/`, `return_proofs/{uid}/`, `dispute_evidence/{uid}/`) enforce `request.auth.uid == uid`, MIME type validation (`image/jpeg|jpg|png|webp` or `application/pdf` for KYC), and file size caps (`3 MB` avatars, `5 MB` others).
- **Private KYC Storage Reads:** `kyc_documents/{uid}/*` and `kyc/{uid}/*` are readable only by `uid` or an active admin (`isAdmin()`). Legacy non-UID KYC files are readable only by admins.

---

## 2. Testing Rules with Firebase Emulator Suite

Run the dedicated Firestore + Storage security rules test suite (`functions/test/rules.test.ts`):

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
cd functions
npm.cmd run build
.\node_modules\.bin\firebase.cmd emulators:exec --only firestore,storage "npx.cmd mocha lib/test/rules.test.js --timeout 60000 --exit"
```

### Verified Negative & Positive Rules Matrix (14 Passing Tests)
- Unauthenticated user can read approved active `items`, cannot read pending or suspended `items`, cannot read `users`, `bookings`, `handoverChallenges`, or `kyc_documents/*`.
- Authenticated borrower can read own `bookings` and `users/{ownUid}`, cannot read/edit another user's `users/{otherUid}`, cannot update own profile if suspended/banned, cannot delete `users/{ownUid}` directly, cannot create/update `bookings`, cannot approve own/other `items`, cannot read `handoverChallenges`, cannot create `reviews` or modify `ledgerEntries`.
- Authenticated owner can read their own unapproved `items` and bookings where `ownerId == uid`, cannot approve their own listing (`approvedByAdmin = true`) or write `bookings`, `returnRequests`, `returnInspections`, or `disputes`.
- Suspended admins with stale JWT `admin: true` claims are blocked via `adminUsers/{uid}.status == 'ACTIVE'` checks; non-admins cannot forge `adminUsers` or `adminAuditLogs`.
- `payments`, `paymentEvents`, `refunds`, `securityDeposits`, `handoverRecords`, `returnRequests`, `returnInspections`, `disputes`, and `ledgerEntries` reject all client writes and restrict reads strictly to authorized participants or active admins.
- `cartItems` enforce self-ownership (`uid == request.auth.uid`), valid `itemId`, and `1 <= quantity <= 50`; `support_tickets` allow self-create with `status == 'OPEN'` and block admin assignment/status tampering.
- Storage rejects oversized files (`> 3 MB` avatars, `> 5 MB` others), invalid MIME types (`application/javascript`), cross-user path uploads, and cross-user/unauthenticated reads on `kyc_documents/{uid}/*` and legacy KYC paths.
