# RentSphere — Backend Setup & Verification Guide

## 1. Prerequisites

- **Node.js:** `20.x` or `22.x` (Cloud Functions `engines.node` is `>=20`; local verified version: `v22.24.0`).
- **Firebase CLI:** Installed via `functions/node_modules/.bin/firebase` (`15.40.0`) or global `npm install -g firebase-tools`.
- **Java JDK (for Android builds & Firebase Emulator Suite):** Android Studio JBR (JDK 25) or JDK 17/21.

---

## 2. Installing Dependencies & Building Cloud Functions

> **Windows PowerShell Note:** If PowerShell script execution policy blocks `npm.ps1`, invoke `npm.cmd` and `npx.cmd` instead.

```powershell
cd functions
npm.cmd install
npm.cmd run build
```

Verify TypeScript compilation outputs cleanly to `functions/lib/` with zero errors.

---

## 3. Firebase CLI Authentication & Project Selection

```powershell
# Authenticate Firebase CLI (if not already logged in)
npx.cmd firebase login

# List available projects
npx.cmd firebase projects:list

# Select project defined in .firebaserc
npx.cmd firebase use default
```

---

## 4. Running Local Emulators & Backend Tests

Emulator ports configured in [firebase.json](../firebase.json):
- Auth Emulator: `127.0.0.1:9099`
- Firestore Emulator: `127.0.0.1:8080`
- Functions Emulator: `127.0.0.1:5001`
- Emulator UI: `127.0.0.1:4000`

Run the backend test suite inside the Firebase Emulator:

```powershell
cd functions
..\functions\node_modules\.bin\firebase.cmd emulators:exec --only auth,firestore "npm.cmd test"
```

---

## 5. Initial Super Admin Bootstrap

The first-time Super Admin must be provisioned server-side via [bootstrap.ts](../functions/src/bootstrap.ts) (never via client self-registration):

```powershell
cd functions
npm.cmd run bootstrap:check
# Or to bootstrap with service account / emulator environment:
# npm.cmd run bootstrap
```

Do not commit any `serviceAccountKey.json` or `.env` files to Git.
