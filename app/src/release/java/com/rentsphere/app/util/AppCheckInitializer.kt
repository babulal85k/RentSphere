package com.rentsphere.app.util

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

/**
 * Production Firebase App Check initializer backed by Google Play Integrity.
 */
object AppCheckInitializer {
    private const val TAG = "RentSphereAppCheck"

    fun install(context: Context) {
        if (FirebaseApp.getApps(context).isEmpty()) return
        runCatching {
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                PlayIntegrityAppCheckProviderFactory.getInstance()
            )
            Log.i(TAG, "Installed PlayIntegrityAppCheckProviderFactory (release build)")
        }.onFailure { err ->
            Log.e(TAG, "App Check Play Integrity init failed: ${err.message}")
        }
    }
}
