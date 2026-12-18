# RentSphere — Firebase Configuration & Environment Topology

## 1. Current Firebase Project Details

- **Project ID:** `rentsphere-9a9a2`
- **Project Number:** `668215929537`
- **Android Application ID:** `com.rentsphere.app`
- **Default Cloud Storage Bucket:** `rentsphere-9a9a2.firebasestorage.app`
- **Cloud Functions Region:** `us-central1` (2nd Generation HTTPS Callables & Webhooks)
- **Local CLI Mapping:** [.firebaserc](../.firebaserc) maps `default` → `rentsphere-9a9a2`.

---

## 2. Environment Separation Strategy

Before public Google Play release, maintain three isolated Firebase projects:

| Environment | Purpose | Firebase Project Alias | Payment Mode | App Check |
| :--- | :--- | :--- | :--- | :--- |
| **DEVELOPMENT** | Local dev & Firebase Emulator Suite | `development` (`rentsphere-dev` or local emulators) | Gateway Sandbox / Test Mode | Debug Provider |
| **STAGING** | Internal QA, Google Play Internal/Closed Testing | `staging` (`rentsphere-9a9a2` or dedicated staging project) | Gateway Test Mode | Play Integrity (Enforced) |
| **PRODUCTION** | Public Google Play Release | `production` (dedicated prod Firebase project) | Gateway Live Mode | Play Integrity (Enforced) |

> **Important:** Never reuse production API secrets, webhook secrets, or `google-services.json` across development/staging and production.

---

## 3. Required Firebase Services & Console Setup

1. **Firebase Authentication:**
   - Enable Email/Password, Phone Authentication (with Play Integrity / SHA-256 fingerprints), and Google Sign-In.
   - Add debug, staging, and Google Play App Signing SHA-1 / SHA-256 certificates in Project Settings → Your Apps → `com.rentsphere.app`.
2. **Cloud Firestore:**
   - Deploy `firestore.rules` and `firestore.indexes.json`.
   - Enable automated daily scheduled backups in Google Cloud Firestore before public launch.
3. **Firebase Storage:**
   - Deploy `storage.rules` restricting paths, file sizes, MIME types, and private KYC documents.
4. **Cloud Functions (v2) & Cloud Scheduler:**
   - Requires Firebase **Blaze** pay-as-you-go billing plan.
   - Enable APIs: `cloudfunctions.googleapis.com`, `run.googleapis.com`, `cloudscheduler.googleapis.com`, `secretmanager.googleapis.com`, `firebaseappcheck.googleapis.com`.
5. **Firebase Secret Manager (Backend Secrets Only):**
   - Store payment gateway secrets (`RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET`, `RAZORPAY_WEBHOOK_SECRET`) via `firebase functions:secrets:set`.
   - Never place payment secrets, webhook secrets, or service-account JSON keys inside `app/`.
6. **Firebase App Check:**
   - Register `com.rentsphere.app` with **Play Integrity** in Firebase Console → App Check.
   - Enable `enforceAppCheck: true` on production Cloud Functions once staging verification passes.
7. **Firebase Cloud Messaging (FCM):**
   - Enable Cloud Messaging API (V1) for booking, handover, return, payment, refund, and dispute push notifications.
