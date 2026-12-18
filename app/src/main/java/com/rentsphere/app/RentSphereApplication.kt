package com.rentsphere.app

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.google.firebase.FirebaseApp
import com.rentsphere.app.util.AppCheckInitializer
import com.rentsphere.app.util.RentSphereImageLoader

/**
 * Application entry point initializing Firebase SDKs, Firebase App Check
 * (Play Integrity in release builds; Debug provider strictly in debug builds),
 * and Coil 3's lazily instantiated SingletonImageLoader with bounded memory/disk caches.
 */
class RentSphereApplication : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        if (FirebaseApp.getApps(this).isEmpty()) {
            FirebaseApp.initializeApp(this)
        }
        AppCheckInitializer.install(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return RentSphereImageLoader.create(context)
    }
}
