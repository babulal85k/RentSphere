package com.rentsphere.app.util

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/**
 * Debug-only Firebase App Check initializer.
 * Excluded completely from release builds via the debug source set.
 */
object AppCheckInitializer {
    private const val TAG = "RentSphereAppCheck"

    fun install(context: Context) {
        if (FirebaseApp.getApps(context).isEmpty()) return
        runCatching {
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "Installed DebugAppCheckProviderFactory (debug build)")
        }.onFailure { err ->
            Log.w(TAG, "App Check debug provider init skipped: ${err.message}")
        }
    }
}
