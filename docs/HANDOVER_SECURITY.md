# RentSphere Secure Handover & Pickup Architecture

> Covers Phase 11 hardening of pickup/handover and return challenge verification.

---

## 1. Threat Model & Core Guarantees

1. **Zero Plaintext OTP Storage:** `BookingRequest` and Firestore `bookings/{bookingId}` never store `pickupOtp` or `returnOtp` in plaintext. Legacy `pickupOtp` and `returnOtp` fields on existing booking documents are deleted via `FieldValue.delete()` during challenge generation and handover confirmation.
2. **Restricted Challenge Storage (`handoverChallenges` & `returnChallenges`):**
   - Challenge documents store `otpHash = SHA256(salt + otp)` and a per-challenge cryptographic `salt`.
   - Direct client reads/writes to `handoverChallenges` and `returnChallenges` are denied in `firestore.rules`.
   - Both verification paths (`verifyHandoverOTP`, `confirmHandover`, `verifyReturnOTP`) use constant-time comparison (`crypto.timingSafeEqual`).
3. **Cryptographically Secure OTP Generation:** OTPs are generated server-side via `crypto.randomInt(100000, 1000000)` rather than `Math.random()`.
4. **Short Expiry & Attempt Limiting:**
   - Pickup challenges expire after 15 minutes (`expiresAt`).
   - Failed attempts increment `attemptCount` transactionally (`confirmHandover` and `verifyHandoverOTP`) and lock the challenge at `maxAttempts = 5` (`resource-exhausted`).
5. **Replay Prevention:** Once `confirmHandover` or `verifyReturnOTP` consumes a challenge, `isUsed = true` is persisted inside the Firestore transaction, and `generateHandoverChallenge` rejects non-handover booking states.
6. **Notification Privacy:** Handover confirmation and pickup notifications never include OTP codes or challenge secrets.

---

## 2. Pickup Handover Flow

```
Borrower (APPROVED_AWAITING_PICKUP / READY_FOR_HANDOVER)
   │ calls generateHandoverChallenge(bookingId)
   ▼
Backend verifies caller === booking.takerId & account active
   ├─ generates 6-digit crypto.randomInt OTP + qrToken (15-min TTL)
   ├─ saves SHA-256(salt + otp) in handoverChallenges/{bookingId}
   ├─ strips any legacy pickupOtp / returnOtp on bookings/{bookingId}
   └─ returns { customerOtp, qrToken, expiresAt } ONLY to the borrower

Owner / Authorized Staff at Physical Meetup
   │ inspects condition, serial number, accessories & uploads photos
   │ enters borrower's OTP (+ optional QR token)
   │ calls confirmHandover(...)
   ▼
Backend Transaction:
   ├─ verifies caller === booking.ownerId (or active admin)
   ├─ checks challenge !isUsed, !expired, attemptCount < maxAttempts, qrToken match
   ├─ checks timingSafeEqual(hash(enteredOtp, salt), otpHash)
   │    └─ mismatch: commits attemptCount++ and returns 403 permission-denied
   ├─ creates persistent handoverRecords/{recordId}
   ├─ transitions bookings/{bookingId}: -> ACTIVE_IN_USE (sets server rentalDueAt)
   ├─ transitions inventoryReservations/{bookingId}: CONFIRMED -> ACTIVE_IN_USE
   ├─ moves items/{itemId}: reservedStock -= qty, activeRentalStock += qty
   └─ appends bookingEvents audit entry & sends non-OTP notifications
```

---

## 3. Return Challenge Flow

- Borrower calls `generateReturnChallenge(returnRequestId)` only after creating an eligible `returnRequest`.
- Backend verifies `caller === returnRequest.customerId`, generates a hashed challenge in `returnChallenges/{returnRequestId}`, and returns `customerReturnOtp` + `qrToken` to the borrower.
- Owner verifies the return challenge via `verifyReturnOTP(returnRequestId, enteredOtp)` / `scanReturnQR` / `confirmReturnReceipt`, which enforces expiry, constant-time hash comparison, `maxAttempts`, and `isUsed`.

---

## 4. Client UI & Repository Mapping

| Layer | File | Responsibility |
| :--- | :--- | :--- |
| Model | `RentalModels.kt` | Plaintext `pickupOtp`/`returnOtp` removed from `BookingRequest`; added `handoverRecordId`, `HandoverRecord.serialNumber`, `HandoverRecord.notes` |
| Repository | `RentalRepository.kt` | `generateHandoverChallenge`, `confirmHandoverBackend`, `generateReturnChallenge`, `verifyReturnOtpBackend`, `observeHandoverRecord` |
| Borrower UI | `TakerHomeScreen.kt` | On-demand "Generate Pickup OTP & QR" (`APPROVED_AWAITING_PICKUP` / `READY_FOR_HANDOVER`) and "Generate Return OTP & QR" |
| Owner UI | `RoleScreens.kt` | Handover inspection checklist (condition grade, serial number, accessories, `MultipleImagePickerButton` evidence photos) + OTP/QR submission via `onConfirmHandover` |
| Admin UI | `RoleScreens.kt` | Displays server-hashed challenge verification status instead of plaintext OTPs |
