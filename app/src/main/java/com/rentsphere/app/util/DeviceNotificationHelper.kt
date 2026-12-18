package com.rentsphere.app.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.rentsphere.app.MainActivity
import com.rentsphere.app.R
import kotlin.random.Random

object DeviceNotificationHelper {
    const val CHANNEL_ID = "rentsphere_device_alerts"
    private const val CHANNEL_NAME = "RentSphere Alerts"
    private const val CHANNEL_DESCRIPTION = "Real-time updates for bookings, handovers, returns, payments, and disputes"

    fun initNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, importance).apply {
                description = CHANNEL_DESCRIPTION
                enableVibration(true)
                setShowBadge(true)
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun showDeviceNotification(
        context: Context,
        title: String,
        body: String,
        eventType: String = "GENERAL",
        notificationId: Int = Random.nextInt(1000, 99999)
    ) {
        if (!hasNotificationPermission(context)) {
            Log.w("DeviceNotificationHelper", "POST_NOTIFICATIONS permission not granted. Skipping notification.")
            return
        }

        initNotificationChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("EXTRA_NOTIFICATION_TYPE", eventType)
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
            Log.d("DeviceNotificationHelper", "Dispatched device notification: $title")
        } catch (e: SecurityException) {
            Log.e("DeviceNotificationHelper", "SecurityException posting notification: ${e.message}")
        } catch (e: Exception) {
            Log.e("DeviceNotificationHelper", "Error posting notification: ${e.message}")
        }
    }

    fun clearAllDeviceNotifications(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancelAll()
        } catch (e: Exception) {
            Log.e("DeviceNotificationHelper", "Error clearing notifications: ${e.message}")
        }
    }
}
