# RentSphere — Firebase Setup & Project Verification

## 1. Confirmed Firebase Project Identity

- **Firebase Project ID:** `rentsphere-9a9a2`
- **Project Number:** `668215929537`
- **Android Application ID:** `com.rentsphere.app`
- **Storage Bucket:** `rentsphere-9a9a2.firebasestorage.app`
- **Cloud Functions Region:** `us-central1` (2nd Generation HTTPS Callables)
- **Local CLI Mapping:** [.firebaserc](../.firebaserc) maps `default` to `rentsphere-9a9a2`.

---

## 2. Verified Firebase Components & Configuration Files

| Component | Configuration File | Status |
| :--- | :--- | :--- |
| **Project Alias** | [.firebaserc](../.firebaserc) | Configured (`default: "rentsphere-9a9a2"`) |
| **Emulator & Rules Routing** | [firebase.json](../firebase.json) | Configured (`auth: 9099`, `functions: 5001`, `firestore: 8080`, `storage: 9199`, `ui: 4000`) |
| **Firestore Rules** | [firestore.rules](../firestore.rules) | Strict rules authored and emulator-tested (10/10 passing) |
| **Firestore Composite Indexes** | [firestore.indexes.json](../firestore.indexes.json) | 21 composite indexes defined across core collections |
| **Storage Rules** | [storage.rules](../storage.rules) | Strict UID-scoped rules authored and emulator-tested |
| **Cloud Functions Package** | [functions/package.json](../functions/package.json) | Fixed `engines.node = "22"`, `main = "lib/src/index.js"`, `firebase-admin ^12.7.0`, `mocha ^10.7.0` |
| **Android Firebase SDKs** | [app/build.gradle.kts](../app/build.gradle.kts) | `firebase-bom:34.18.0` (`auth`, `firestore`, `storage`, `functions`); `messaging` & `appcheck` scheduled for Phases 14–15 |

---

## 3. Local Setup & Verification Commands

```powershell
# 1. Verify Firebase CLI authentication and active project
cd C:\Users\babul\AndroidStudioProjects\RentSphere\functions
.\node_modules\.bin\firebase.cmd projects:list

# 2. Build TypeScript Cloud Functions
npm.cmd run build

# 3. Boot full Firebase Emulator Suite (Auth, Firestore, Storage, Functions)
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\node_modules\.bin\firebase.cmd emulators:exec --only auth,firestore,storage,functions "cmd /c echo EMULATOR_BOOT_OK"
```

---

## 4. Required Firebase Console Services (Pre-Staging / Pre-Production)

1. **Blaze Plan:** Required for Cloud Functions v2, Cloud Scheduler, and Secret Manager.
2. **Authentication Providers:** Email/Password, Phone OTP (with SHA-1/SHA-256 Play Integrity), and Google Sign-In.
3. **Firebase Storage:** Bucket `rentsphere-9a9a2.firebasestorage.app` initialized before `firebase deploy --only storage`.
4. **App Check:** Register `com.rentsphere.app` with Play Integrity before enabling `enforceAppCheck: true` in Phase 15.
5. **FCM (Cloud Messaging API V1):** Enabled prior to Phase 14 push notification integration.
6. **Cloud Scheduler & Secret Manager:** Enabled prior to Phase 7/8/14 scheduled tasks and payment gateway secrets.
