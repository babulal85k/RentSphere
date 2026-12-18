# RentSphere — Google Play Store Public Release Guide

> **Launch Rule:** Never publish or upload to the Google Play Production track without completing staging QA, hosting public policy URLs, signing with your production upload keystore, and obtaining explicit release approval.

---

## 1. Release Identity & Build Compliance

| Field | Verified Value | Source |
| :--- | :--- | :--- |
| **Application ID** | `com.rentsphere.app` | [app/build.gradle.kts](../app/build.gradle.kts) |
| **Version Code / Name** | `4` / `1.0.4` *(increment on each Play upload)* | [app/build.gradle.kts](../app/build.gradle.kts) |
| **Min / Target / Compile SDK** | `26` / `36` / `36` | Compliant with Google Play API 35/36 requirements |
| **Release Build Artifact** | `app/build/outputs/bundle/release/app-release.aab` | R8 minified, resource shrunk, `SYMBOL_TABLE` native debug symbols |
| **Network Security** | HTTPS-only (`cleartextTrafficPermitted="false"`) | [network_security_config.xml](../app/src/main/res/xml/network_security_config.xml) |
| **Backup / Data Extraction** | Disabled (`allowBackup="false"`, `fullBackupContent="false"`) | [data_extraction_rules.xml](../app/src/main/res/xml/data_extraction_rules.xml) |
| **App Integrity** | Play Integrity (`PlayIntegrityAppCheckProviderFactory`) in release only | [release/AppCheckInitializer.kt](../app/src/release/java/com/rentsphere/app/util/AppCheckInitializer.kt) |

---

## 2. Release Upload Keystore & Signed AAB Generation

Never commit `.jks`, `.keystore`, or `keystore.properties` to Git (all are blocked in `.gitignore`).

### Step 1 — Create Your Private Upload Keystore (Once, Stored Offline Safely)
```powershell
keytool -genkey -v -keystore rentsphere-upload.jks -keyalg RSA -keysize 2048 -validity 10000 -alias rentsphere-upload
```

### Step 2 — Create Local `keystore.properties` in Project Root (Gitignored)
```properties
storeFile=rentsphere-upload.jks
storePassword=<YOUR_STORE_PASSWORD>
keyAlias=rentsphere-upload
keyPassword=<YOUR_KEY_PASSWORD>
```

### Step 3 — Build the Signed Android App Bundle
```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat :app:bundleRelease --console=plain
```
Verify signature:
```powershell
jarsigner -verify -verbose -certs app\build\outputs\bundle\release\app-release.aab
```

### Step 4 — Register Play App Signing SHA-256 in Firebase Console
After opting into **Play App Signing** in Google Play Console → **Setup → App signing**, copy both the **App signing key SHA-256** and **Upload key SHA-256** into:
1. Firebase Console → **Project Settings → Your apps (`com.rentsphere.app`)**
2. Firebase Console → **App Check → Play Integrity**

---

## 3. Store Listing Metadata & Assets

- **App Name:** RentSphere — Equipment Rental Marketplace
- **Short Description (<= 80 chars):**
  `Rent cameras, drones & gear locally in India with verified owners and tracking.`
- **Full Description (Key Honest Points):**
  - Browse approved equipment listings publicly before registering.
  - Use one account to both borrow gear and list your own assets with instant role switching.
  - Server-calculated transparent pricing, refundable security deposits, and multi-owner cart checkout.
  - Secure QR/OTP physical handover verification, photographic return inspections, dispute resolution, and verified owner payouts.
  - *Do not claim bank escrow or instant UPI authorization holds.*
- **Required Visual Assets (Prepare before submission):**
  - App Icon: `512 × 512 px` PNG (32-bit, no alpha).
  - Feature Graphic: `1024 × 500 px` PNG/JPEG.
  - Phone Screenshots: Minimum 4–8 high-res screenshots (`1080 × 1920` or `1080 × 2400`) covering Discovery, Item Details, Multi-Owner Cart/Checkout, Active Rental & Handover, Renter Studio, and Return Inspection.
- **Public Policy URLs (Host files from `public/` on Firebase Hosting or HTTPS domain):**
  - Privacy Policy URL: `https://<YOUR_DOMAIN>/privacy-policy.html` ([public/privacy-policy.html](../public/privacy-policy.html))
  - Account Deletion URL: `https://<YOUR_DOMAIN>/account-deletion.html` ([public/account-deletion.html](../public/account-deletion.html))
  - Terms, Rental Agreement, Cancellation & Damage Policy: `https://<YOUR_DOMAIN>/terms-and-rental-agreement.html` ([public/terms-and-rental-agreement.html](../public/terms-and-rental-agreement.html))

---

## 4. Google Play Policy & Compliance Declarations

### A. Data Safety Form (Must Match Runtime Behavior Exactly)
- **Data Encrypted in Transit:** Yes (HTTPS/TLS enforced).
- **Account Deletion Available:** Yes (in-app **Account & Settings → Delete Account** AND external webpage `account-deletion.html`).
- **Data Sold / Used for Advertising:** No.
- **Data Collected (Required for App Functionality, Fraud Prevention, Account Management):**
  - *Personal info:* Name, Email address, Phone number, Physical address / PIN code, User IDs, Masked KYC identity verification metadata (optional until listing/KYC-gated rental).
  - *Financial info:* Purchase/rental payment history and Razorpay transaction references (raw card/UPI secrets are NOT collected by RentSphere).
  - *Location:* Precise & approximate location (foreground only while app is in use — NOT background location).
  - *Photos & videos:* User-uploaded listing photos, profile photo, private KYC document image, handover/return condition photos, dispute evidence.
  - *App activity & Device IDs:* In-app booking/review history and FCM device token (cleared on logout).

### B. Payments Policy (Physical Equipment Rentals)
- Under Google Play's Payments Policy, **Google Play Billing MUST NOT be used** for physical goods or physical equipment rentals.
- RentSphere uses an external Indian payment gateway (**Razorpay**) and eligible Cash-on-Delivery for physical equipment rentals and refundable security deposits.

### C. Financial Features & Permissions Declarations
- **Permissions Used:** `INTERNET`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` (foreground serviceability only), `POST_NOTIFICATIONS` (transactional alerts), `VIBRATE`. Zero sensitive restricted permissions (`READ_SMS`, `ACCESS_BACKGROUND_LOCATION`, `READ_CALL_LOG`, `MANAGE_EXTERNAL_STORAGE`).
- **Advertising ID:** Not used (`No` in Play Console Advertising declaration).
- **Target Audience / Content Rating:** `18+` (Adult peer-to-peer rental marketplace).

### D. App Access Instructions for Google Play Reviewers
Provide in Play Console → **App content → App access**:
- Public browsing works immediately via **Browse Approved Listings as Guest** without signing in.
- Provide a dedicated non-admin reviewer test account (created on the live backend before submission — never hardcoded inside the APK) with pre-approved KYC and one approved test listing so reviewers can test Borrower & Owner flows end-to-end.

### E. Closed Testing & Staged Rollout
- **Personal Developer Accounts (post-Nov 2023):** Complete mandatory **Closed Testing** with at least 12 opted-in testers continuously for 14 days before applying for Production access.
- **Country Availability:** India (supported serviceability regions).
- **Production Staged Rollout:** Start at `10%` -> monitor crashes, Cloud Functions errors, and Razorpay webhooks for 48 hours -> expand to `25%` -> `50%` -> `100%`.
