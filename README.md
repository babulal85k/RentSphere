# RentSphere — Native Android Studio Project (Kotlin + Jetpack Compose)

## How to Open in Android Studio
1. Extract the `.zip` archive to a local directory.
2. Open **Android Studio** -> **File -> Open** -> select the extracted folder.
3. Add your `google-services.json` file into `app/` if connecting to live Firebase Auth & Firestore (the app also runs standalone out-of-the-box for UI & flow testing).
4. Sync Gradle and run on an emulator or physical Android device (API 26+).

## Included Roles & Features
- **Authentication & Logout**: Sign in / sign up as **Taker**, **Renter**, or **Admin**, with instant logout.
- **Multi-Tier Geographic Availability**: Filter and expand across **Hyper-Local (5 km)**, **City-Wide**, **State-Level**, and **National**.
- **Escrow Checkout & 4-Digit Handover OTP**: Duration slider with live rental subtotal, 5% Damage Shield, logistics fee, and refundable deposit.
- **Renter Studio & Admin Console**: Publish items, approve bookings, verify handover OTPs, approve Renter KYC, and settle disputes.
