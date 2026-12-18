# RentSphere — Environment Configuration (`DEVELOPMENT` / `STAGING` / `PRODUCTION`)

## 1. Environment Separation Policy

RentSphere maintains strict isolation across three environments:

| Setting | DEVELOPMENT | STAGING | PRODUCTION |
| :--- | :--- | :--- | :--- |
| **Purpose** | Local engineering & Emulator Suite | Internal QA & Play Closed Testing | Public Google Play Release |
| **Firebase Project** | Emulator Suite (`127.0.0.1`) / Dev alias | Dedicated staging project (or `rentsphere-9a9a2` pre-prod) | Dedicated production Firebase project |
| **Android `google-services.json`** | Dev/Staging config | Staging config | Production config only |
| **Payment Gateway Mode** | Sandbox / Test Keys | Sandbox / Test Keys | Live Merchant Keys |
| **App Check** | Debug provider / `false` in emulator | Play Integrity enforced | Play Integrity enforced (`enforceAppCheck: true`) |
| **Cloud Functions Secrets** | `.env.local` (gitignored) / Emulator | Firebase Secret Manager (staging) | Firebase Secret Manager (prod) |

---

## 2. Backend Environment Variables & Secrets (Never Commit Values)

Configure backend secrets in Google Cloud Secret Manager via Firebase CLI (`firebase functions:secrets:set <NAME>`):

| Secret / Config Key | Scope | Used In Phase | Description |
| :--- | :--- | :--- | :--- |
| `PAYMENT_PROVIDER` | Runtime config | Phase 8 | Active payment adapter identifier (e.g., `razorpay`) |
| `RAZORPAY_KEY_ID` | Secret Manager | Phase 8 | Gateway API Key ID (test in staging, live in prod) |
| `RAZORPAY_KEY_SECRET` | Secret Manager | Phase 8 | Gateway API Key Secret (backend-only) |
| `RAZORPAY_WEBHOOK_SECRET` | Secret Manager | Phase 8 | HMAC-SHA256 webhook signature verification secret |
| `APP_ENV` | Runtime config | Phase 1+ | `development` \| `staging` \| `production` |

---

## 3. Windows Local Tooling Requirements

- **JDK:** Android Studio JBR (`C:\Program Files\Android\Android Studio\jbr`, OpenJDK 25) or JDK 17/21. Set `JAVA_HOME` and prepend `%JAVA_HOME%\bin` to `PATH` when running Gradle or Firebase Emulators.
- **Node.js:** Host Node `v22.24.0` matching `"engines": { "node": "22" }` in [functions/package.json](../functions/package.json).
- **PowerShell:** Invoke `npm.cmd`, `npx.cmd`, and `.\node_modules\.bin\firebase.cmd` when PowerShell execution policy restricts `.ps1` shims.
