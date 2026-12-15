package com.yan.familychat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class FamilyChatMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        FcmTokenRepository.saveTokenForSignedInUser(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val preferences = getSharedPreferences("family_chat_settings", MODE_PRIVATE)
        if (!preferences.getBoolean("notifications", true)) return
        val data = message.data
        if (data["type"] != "incoming_call") return
        val callId = data["callId"] ?: return
        val calleeId = data["calleeId"] ?: return
        val currentUid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (currentUid != calleeId) return

        val mode = if (data["mode"] == "video") "video" else "audio"
        val callerName = data["callerName"]?.take(60)?.ifBlank { "Family Chat member" }
            ?: "Family Chat member"
        CallNotificationChannels.ensure(this)

        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("incoming_call_id", callId)
            putExtra("incoming_call_mode", mode)
        }
        val pendingIntent = PendingIntent.getActivity(
            this, callId.hashCode(), openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (mode == "video") "Incoming video call" else "Incoming voice call"
        val notification = NotificationCompat.Builder(this, CallNotificationChannels.INCOMING)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(title)
            .setContentText("$callerName is calling you")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(pendingIntent)
            .setFullScreenIntent(null, false)
            .build()
        val notifications = NotificationManagerCompat.from(this)
        if (notifications.areNotificationsEnabled()) {
            runCatching { notifications.notify(callId.hashCode(), notification) }
        }
    }
}

object CallNotificationChannels {
    const val INCOMING = "family_chat_calls"
    const val ACTIVE = "family_chat_active_call"

    fun refreshIncoming(context: android.content.Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel(INCOMING)
        ensure(context)
    }

    fun ensure(context: android.content.Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(INCOMING) == null) {
            val vibrationEnabled = context.getSharedPreferences("family_chat_settings", android.content.Context.MODE_PRIVATE)
                .getBoolean("call_vibration", true)
            manager.createNotificationChannel(
                NotificationChannel(INCOMING, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts for incoming Family Chat voice and video calls"
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    enableVibration(vibrationEnabled)
                }
            )
        }
        if (manager.getNotificationChannel(ACTIVE) == null) {
            manager.createNotificationChannel(
                NotificationChannel(ACTIVE, "Ongoing calls", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Keeps an active Family Chat call running"
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    setShowBadge(false)
                }
            )
        }
    }
}
