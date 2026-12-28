package com.example.export

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.R

object NotificationHelper {
    private const val ID_WRONG_AMOUNT = 1001
    private const val ID_SECOND_DEPOSIT = 1002
    private const val ID_MISSED_DAY = 1003
    private const val ID_COMPLETED = 1004

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channelId = context.getString(R.string.notification_channel_id)
            val channelName = context.getString(R.string.notification_channel_name)
            val channelDesc = context.getString(R.string.notification_channel_desc)
            val channel = NotificationChannel(
                channelId,
                channelName,
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = channelDesc
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun notifyWrongAmount(context: Context, message: String) {
        postNotification(context, ID_WRONG_AMOUNT, "Deposit rejected", message)
    }

    fun notifySecondDeposit(context: Context, message: String) {
        postNotification(context, ID_SECOND_DEPOSIT, "Already deposited today", message)
    }

    fun notifyMissedDay(context: Context, title: String, body: String) {
        postNotification(context, ID_MISSED_DAY, title, body)
    }

    fun notifyCompleted(context: Context, message: String) {
        postNotification(context, ID_COMPLETED, "100-day grid completed!", message)
    }

    private fun postNotification(
        context: Context,
        id: Int,
        title: String,
        body: String,
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)
        val channelId = context.getString(R.string.notification_channel_id)
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission revoked between check and notify
        }
    }
}
