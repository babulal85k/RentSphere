package com.rentsphere.app

import android.app.Application
import com.google.firebase.FirebaseApp
import com.rentsphere.app.util.AppCheckInitializer

/**
 * Application entry point initializing Firebase SDKs and Firebase App Check
 * (Play Integrity in release builds; Debug provider strictly in debug builds).
 */
class RentSphereApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (FirebaseApp.getApps(this).isEmpty()) {
            FirebaseApp.initializeApp(this)
        }
        AppCheckInitializer.install(this)
    }
}
