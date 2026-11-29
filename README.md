# 🌐 RentSphere — Peer-to-Peer & Vendor Equipment Rental Ecosystem

[![Android](https://img.shields.io/badge/Platform-Android%20(API%2026%2B)-3DDC84.svg?style=flat&logo=android)](https://www.android.com/)
[![Kotlin](https://img.shields.io/badge/Language-Kotlin-7F52FF.svg?style=flat&logo=kotlin)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20(Material%203)-4285F4.svg?style=flat&logo=jetpackcompose)](https://developer.android.com/jetpack/compose)
[![Firebase](https://img.shields.io/badge/Backend-Firebase%20Auth%20%7C%20Firestore%20%7C%20Functions-FFCA28.svg?style=flat&logo=firebase)](https://firebase.google.com/)

**RentSphere** is a modern, high-trust, production-grade equipment rental marketplace built with **Native Android (Kotlin + Jetpack Compose Material 3)** and **Firebase Cloud Services**. 

It powers end-to-end rental discovery, hybrid PIN-code serviceability, atomic inventory reservations, escrow security deposit protection, 4-digit handover/return OTP verifications, and multi-tier administrative governance (Customer, Owner/Vendor, Admin, and Super Admin).

---

## 🚀 Key Features & Architectural Modules

### 1. 📍 Hybrid PIN-Code Discovery & Nearest Vendor Engine
- **Customer Location Selector**: Real-time 6-digit Indian PIN code validation with automatic **City, District, State, and Postal Circle detection**.
- **Multi-Tier Geographic Scopes**: Discover equipment across **Hyper-Local (5 km)**, **City-Wide (40 km)**, **State-Level**, and **National**.
- **Smart Serviceability Evaluator**: Dynamically partitions products into:
  - 🚚 **Deliverable**: Direct vendor delivery or integrated logistics courier partners.
  - 🏬 **Store Pickup Only**: Collect equipment directly from the verified vendor address.
  - ⛔ **Unavailable / Non-Serviceable**: Excluded from local delivery.

### 2. 🛡️ 4-Digit Handover OTP & Escrow Security System
- **100% Refundable Security Deposit**: Held in escrow during the rental lifecycle.
- **4-Digit Handover OTP**: Generated upon booking approval; the owner or courier cannot claim payout until the customer tests the gear in person and releases the OTP.
- **Return OTP Verification**: Unlocks and refunds the security deposit immediately upon item return and condition check.
- **5% Escrow Damage Shield**: Built-in platform pool to protect owners against minor accidental damage without unnecessary disputes.

### 3. 🤖 SphereBot — 24/7 AI Help Assistant
- Embedded interactive chatbot built directly into the app.
- Instant, natural language guidance for security deposit refunds, handover OTP security, rental extensions, KYC rules, defective items, and delivery coverage.
- One-tap quick reply chips and direct support ticket desk escalation.

### 4. 🛒 Cart, Multi-Unit Inventory & Checkout
- **Atomic Backend Reservations**: Prevents double-booking of final units during high-demand dates.
- **Owner-Controlled Inventory**: Track total stock, units under maintenance, and damaged inventory.
- **Flexible Rental Modes**: Support for 24-hour periods, multi-day bookings, and advance reservation windows.
- **Transparent Price Breakdown**: Itemized daily rental rates, refundable deposit, damage shield, logistics fee, and taxes.

### 5. 👑 Multi-Role Hierarchy & Administration
- **Borrower / Customer**: Search, filter by PIN code, book, chat, track OTP, and submit reviews.
- **Owner / Vendor**: List assets, configure delivery radius, set serviceable PIN codes, approve bookings, and manage inventory.
- **Admin**: Review listings, arbitrate disputes, manage KYC verification queues, and audit transactions.
- **Super Admin**: Command console for full system governance, role permissions, and admin user provisioning with fallback redundancy.

---

## 🛠️ Tech Stack & Architecture

- **OS / Target**: Android 8.0+ (API level 26 minimum, API level 35 target)
- **Language**: Kotlin 2.0+ (100% Coroutines & StateFlow)
- **UI Framework**: Jetpack Compose Material 3 (Single Activity architecture)
- **Image Loading**: Coil 3
- **Local Persistence & Serialization**: Kotlinx Serialization, Android Keystore
- **Cloud Backend**:
  - **Firebase Authentication**: Email/Password, phone, verified credential workflows.
  - **Cloud Firestore**: Real-time reactive data with secure rule enforcement (`firestore.rules`).
  - **Cloud Functions (TypeScript / Node.js 20)**: Server-side pricing engines, admin provisioning, and atomic reservation transactions.

---

## 📂 Project Directory Structure

```
RentSphere/
├── app/
│   ├── src/main/
│   │   ├── java/com/rentsphere/app/
│   │   │   ├── MainActivity.kt               # Entry Point & Navigation Orchestrator
│   │   │   ├── data/
│   │   │   │   ├── model/
│   │   │   │   │   └── RentalModels.kt       # Domain Entities, PIN Directory & Calculations
│   │   │   │   └── repository/
│   │   │   │       ├── AuthRepository.kt     # Firebase Authentication State Management
│   │   │   │       └── RentalRepository.kt   # Firestore Data Layer & Cloud Functions Client
│   │   │   ├── ui/
│   │   │   │   ├── auth/AuthScreen.kt        # User Authentication & Role Sign-Up
│   │   │   │   ├── common/
│   │   │   │   │   ├── AppSettingsDialog.kt  # User Profile, Theme & Location Controls
│   │   │   │   │   └── HelpSupportDialog.kt  # SphereBot AI Assistant & Ticket Desk
│   │   │   │   ├── roles/RoleScreens.kt      # Vendor Studio, Admin & Super Admin Command
│   │   │   │   ├── taker/
│   │   │   │   │   ├── ItemDetailScreen.kt   # Product Showcase, Dates & Cart Add
│   │   │   │   │   └── TakerHomeScreen.kt    # Customer Marketplace & Delivery Header
│   │   │   │   └── theme/                    # Material 3 Color Schemes & Typography
│   │   │   └── util/                         # Notifications, Formatting & Error Handlers
│   │   └── AndroidManifest.xml
│   └── build.gradle.kts
├── functions/                                # Firebase Cloud Functions (TypeScript)
│   ├── src/
│   │   ├── index.ts                          # Cloud Endpoints (CreateAdmin, Inventory, Escrow)
│   │   ├── bootstrap.ts                      # Secure First-Time Super Admin Bootstrapper
│   │   └── types.ts                          # Backend Shared Type Definitions
│   ├── test/                                 # Unit & Integration Tests (Mocha / Chai)
│   └── package.json
├── firestore.rules                           # Security Rules for Escrow, Items & RBAC
├── firebase.json                             # Firebase CLI Hosting / Functions Config
└── build.gradle.kts                          # Project-level Gradle Configuration
```

---

## ⚙️ Setup & Running

### 1. Prerequisites
- **Android Studio Ladybug (2024.2+)** or newer.
- **JDK 17 or JDK 21** (`JAVA_HOME` configured).
- **Node.js 18+** & npm (for Firebase Cloud Functions).

### 2. Open Project in Android Studio
1. Clone the repository:
   ```bash
   git clone https://github.com/babulal85k/RentSphere.git
   ```
2. Open **Android Studio** -> **File** -> **Open** -> select the `RentSphere` root directory.
3. Place your active `google-services.json` inside the `app/` folder (standard development keys are pre-configured).

### 3. Build & Run Android App
- Select `:app` in the run configuration.
- Click **Run (Shift + F10)** on an emulator or connected physical device.
- Or compile via CLI:
  ```powershell
  .\gradlew.bat :app:assembleDebug
  ```

### 4. Deploy Backend (Cloud Functions & Firestore)
```bash
cd functions
npm install
npm test            # Run backend validation test suites
firebase deploy --only firestore:rules,functions
```

---

## 🔐 Security & Escrow Principles

1. **Zero Secret Leakage**: No private keys, `.env` files, or Admin SDK service account tokens are checked into version control.
2. **Escrow Guarantee**: Funds remain locked in escrow until the customer physically accepts the equipment and supplies the one-time 4-digit code.
3. **Role-Based Access Control (RBAC)**: All sensitive administration operations are enforced server-side using Firebase Custom Claims and Firestore Security Rules.

---

## 📄 License
This project is licensed under the [MIT License](LICENSE).
