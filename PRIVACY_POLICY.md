# Privacy Policy for RentSphere

**Effective Date:** December 17, 2026  
**Last Updated:** December 17, 2026

Welcome to **RentSphere** ("we", "our", or "us"). We operate the RentSphere Android mobile application (`com.rentsphere.app`), a peer-to-peer equipment and asset rental marketplace connecting equipment owners ("Renters") and borrowers ("Takers") across supported regions of India.

This Privacy Policy describes what personal data we collect, how we use and protect it, how payments and security deposits work, and how you can exercise your data deletion and privacy rights.

---

## 1. Information We Collect

### A. Account & Profile Information
- Full name, email address, phone number, profile photograph, address, PIN code, city, district, and state provided during registration or profile updates (Email/Password, Phone OTP, or Google Sign-In via Android Credential Manager).
- Single-account dual-role preferences (`TAKER` / `RENTER`) and notification preferences.

### B. Identity Verification (KYC) Data
- Government ID type, masked document number (last 4 characters only), SHA-256 verification hash, and private verification document image uploaded to restricted Firebase Cloud Storage.
- Plaintext government ID numbers are **not** stored in readable user profiles or displayed publicly.

### C. Listings, Bookings, Handovers & Disputes
- Equipment listing metadata, photographs, pickup addresses, serviceable PIN codes, and inventory counts.
- Booking dates, delivery/return methods, server-verified handover/return condition photos, inspection notes, reviews, support tickets, and dispute evidence.
- One-time handover and return verification challenges are stored as salted cryptographic hashes on the server and **never** transmitted in push notifications or public documents.

### D. Payments, Security Deposits & Payout Onboarding
- Payment references, order IDs, transaction status, refund references, and masked payout onboarding details (such as masked bank/IFSC summary and linked merchant payout account ID) processed via our configured Indian payment gateway partner (**Razorpay**).
- RentSphere does **not** store raw credit/debit card numbers, CVVs, UPI PINs, or unmasked full bank account numbers inside the Android app or public Firestore documents.
- **Security Deposit Disclosure:** Where a payment method supports a true payment-gateway authorization hold, authorization expiry is tracked explicitly. For UPI and payment methods that do not support authorization holds, security deposits are collected separately and refunded via the payment gateway upon return verification and settlement—never represented as bank escrow.

### E. Device & App Permissions
- **Location (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`):** Accessed strictly while the app is in use (foreground only, never in the background) to check delivery/pickup serviceability and display nearby equipment.
- **Notifications (`POST_NOTIFICATIONS`) & FCM Device Tokens:** Used to deliver transactional booking, payment, handover, return, refund, dispute, and settlement alerts. Device tokens are unregistered on logout.
- **App Integrity (`Firebase App Check` / Google Play Integrity):** Used to protect backend APIs against abuse and automated attacks.

---

## 2. How We Use Information

1. Authenticate accounts and enforce single-UID Borrower/Owner access controls.
2. Calculate authoritative rental pricing, taxes, delivery charges, deposits, and inventory availability on the server.
3. Process online payments, COD collection records, gateway-verified refunds, and approved owner settlements.
4. Perform KYC verification, listing moderation, fraud prevention, and dispute arbitration.
5. Send transactional in-app and push notifications (strictly redacted to exclude OTPs, government IDs, and API secrets).

---

## 3. Data Sharing & Third-Party Processors

We do **not** sell your personal data or share it with third-party ad networks. Data is shared strictly as necessary with:
- **Rental Counterparts:** Name, pickup/delivery details, and item condition records required to execute a confirmed rental.
- **Google Firebase & Google Cloud:** Authentication, Cloud Firestore, Cloud Storage, Cloud Functions, Cloud Messaging, and Play Integrity App Check.
- **Payment Gateway (Razorpay):** Order creation, payment verification, refunds, and approved marketplace payouts.
- **Law Enforcement / Legal Authorities:** Only when required by applicable Indian law or valid legal process.

---

## 4. Security Safeguards

- All traffic between the Android app and backend services enforces HTTPS/TLS (`cleartextTrafficPermitted="false"`).
- Android ADB/cloud backup and device-transfer extraction of app data are disabled (`allowBackup="false"` and `data_extraction_rules.xml`).
- Strict server-side Firestore and Cloud Storage Security Rules enforce ownership, private KYC isolation, and admin custom-claim verification.

---

## 5. Account Deletion & Lawful Retention

You may request account deletion at any time via:
1. **In-App:** Open **Account & Settings → Delete Account** (executes verified backend `requestAccountDeletion` / `processAccountDeletion`).
2. **External Web Request:** Visit our Account Deletion webpage or email **rentsphere.app@gmail.com** with subject `"Account Deletion Request"`.

### What Happens Upon Account Deletion
- Accounts with active rentals, open disputes, or pending financial settlements must resolve those obligations before final closure.
- Upon eligible closure: active listings are unpublished, FCM tokens are deleted, Firebase Authentication credentials are removed, and personal profile details are anonymized/deleted.
- **Lawful Retention:** Tax, financial ledger, payment/refund receipts, KYC compliance logs, and dispute arbitration records are retained in restricted backend storage only for the period mandated by applicable Indian financial/tax laws and fraud-prevention obligations.

---

## 6. Eligibility (18+ Only)

RentSphere is restricted to users aged **18 years or older**. We do not knowingly collect personal information from minors.

---

## 7. Contact

- **App:** RentSphere (`com.rentsphere.app`)
- **Support & Privacy Contact:** [rentsphere.app@gmail.com](mailto:rentsphere.app@gmail.com)
