package com.rentsphere.app.util

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Handles Firebase Cloud Messaging token refreshes, foreground/background push alerts,
 * and tap-navigation extras. Uses explicit us-central1 region and never leaks sensitive data.
 */
class RentSphereFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "FCM token refreshed")
        if (FirebaseAuth.getInstance().currentUser != null) {
            registerTokenWithBackend(token)
        }
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val title = remoteMessage.notification?.title
            ?: remoteMessage.data["title"]
            ?: "RentSphere Update"
        val body = remoteMessage.notification?.body
            ?: remoteMessage.data["body"]
            ?: return
        val eventType = remoteMessage.data["eventType"] ?: "GENERAL"
        val bookingId = remoteMessage.data["bookingId"].orEmpty()
        val relatedEntityType = remoteMessage.data["relatedEntityType"].orEmpty()
        val relatedEntityId = remoteMessage.data["relatedEntityId"].orEmpty().ifBlank { bookingId }
        val actionType = remoteMessage.data["actionType"].orEmpty()
        val targetRole = remoteMessage.data["targetRole"].orEmpty()
        val notificationKey = remoteMessage.data["notificationId"]
            ?: remoteMessage.messageId
            ?: ""

        DeviceNotificationHelper.showDeviceNotification(
            context = applicationContext,
            title = title,
            body = body,
            eventType = eventType,
            bookingId = bookingId,
            relatedEntityType = relatedEntityType,
            relatedEntityId = relatedEntityId,
            actionType = actionType,
            targetRole = targetRole,
            notificationKey = notificationKey
        )
    }

    companion object {
        private const val TAG = "RentSphereFCM"
        private const val REGION = "us-central1"
        private const val UNREGISTER_TIMEOUT_MS = 3000L

        fun syncCurrentTokenWithBackend() {
            if (FirebaseAuth.getInstance().currentUser == null) return
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { token ->
                    if (!token.isNullOrBlank()) {
                        registerTokenWithBackend(token)
                    }
                }
                .addOnFailureListener { e ->
                    Log.w(TAG, "Unable to fetch FCM token: ${e.message}")
                }
        }

        fun unregisterCurrentTokenBeforeLogout(onComplete: () -> Unit = {}) {
            if (FirebaseAuth.getInstance().currentUser == null) {
                onComplete()
                return
            }
            val finished = AtomicBoolean(false)
            val finishOnce = {
                if (finished.compareAndSet(false, true)) {
                    onComplete()
                }
            }
            Handler(Looper.getMainLooper()).postDelayed({ finishOnce() }, UNREGISTER_TIMEOUT_MS)

            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { token ->
                    if (!token.isNullOrBlank()) {
                        FirebaseFunctions.getInstance(REGION)
                            .getHttpsCallable("unregisterFcmToken")
                            .call(hashMapOf("token" to token.trim()))
                            .addOnCompleteListener { finishOnce() }
                    } else {
                        finishOnce()
                    }
                }
                .addOnFailureListener {
                    finishOnce()
                }
        }

        private fun registerTokenWithBackend(token: String) {
            val clean = token.trim()
            if (clean.length < 20) return
            FirebaseFunctions.getInstance(REGION)
                .getHttpsCallable("registerFcmToken")
                .call(
                    hashMapOf(
                        "token" to clean,
                        "platform" to "ANDROID"
                    )
                )
                .addOnFailureListener { e ->
                    Log.w(TAG, "FCM token registration failed: ${e.message}")
                }
        }
    }
}
