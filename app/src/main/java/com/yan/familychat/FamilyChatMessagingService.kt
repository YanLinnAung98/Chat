package com.yan.familychat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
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
        val prefs = getSharedPreferences("family_chat_settings", MODE_PRIVATE)
        if (!prefs.getBoolean("notifications", true)) return
        val data = message.data
        // On a shared phone the FCM token can briefly outlive a sign-out.
        // Never show another account's message/call notification.
        val currentUid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data["chatId"]?.let { putExtra("open_chat_id", it) }
        }
        val notificationId: Int
        val channelId: String
        val title: String
        val body: String
        when (data["type"]) {
            "incoming_call" -> {
                val callId = data["callId"] ?: return
                val calleeId = data["calleeId"] ?: return
                if (calleeId.isBlank() || calleeId != currentUid) return
                val mode = if (data["mode"] == "video") "video" else "audio"
                val callerName = data["callerName"]?.take(60)?.ifBlank { "Family Chat member" } ?: "Family Chat member"
                // In the foreground the in-app ringing dialog (with ringtone)
                // handles the call, and a second call while already in one is
                // auto-rejected as busy by the app; a system notification on
                // top of either would only duplicate/confuse.
                if (AppForegroundState.isForeground) return
                CallNotifications.showIncoming(this, callId, mode, callerName)
                return
            }
            "chat_message" -> {
                val chatId = data["chatId"] ?: return
                val recipientId = data["recipientId"] ?: return
                if (recipientId.isBlank() || recipientId != currentUid) return
                val senderId = data["senderId"] ?: return
                // Already looking at this chat: no notification needed.
                if (AppForegroundState.isForeground &&
                    AppForegroundState.activeChatId == chatId
                ) return
                CallNotificationChannels.ensure(this)
                channelId = CallNotificationChannels.MESSAGES
                notificationId = (chatId + senderId).hashCode()
                title = data["senderName"]?.take(60)?.ifBlank { "New message" } ?: "New message"
                body = data["messagePreview"]?.take(120)?.ifBlank { "You received a message" } ?: "You received a message"
            }
            else -> return
        }
        val pendingIntent = PendingIntent.getActivity(
            this, notificationId, openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val isCall = channelId == CallNotificationChannels.INCOMING
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(if (isCall) android.R.drawable.sym_call_incoming else android.R.drawable.ic_dialog_email)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(if (isCall) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (isCall) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .apply {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    val prefs = getSharedPreferences("family_chat_settings", MODE_PRIVATE)
                    val soundEnabled = if (isCall) prefs.getBoolean("call_sound", true)
                        else prefs.getBoolean("message_sound", true)
                    val vibrationEnabled = if (isCall) prefs.getBoolean("call_vibration", true)
                        else prefs.getBoolean("message_vibration", true)
                    setSound(if (soundEnabled) RingtoneManager.getDefaultUri(
                        if (isCall) RingtoneManager.TYPE_RINGTONE else RingtoneManager.TYPE_NOTIFICATION
                    ) else null)
                    setVibrate(if (vibrationEnabled) longArrayOf(0, 250, 150, 250) else longArrayOf(0))
                }
            }
            .build()
        val manager = NotificationManagerCompat.from(this)
        if (manager.areNotificationsEnabled()) runCatching { manager.notify(notificationId, notification) }
    }
}

object CallNotificationChannels {
    const val INCOMING = "family_chat_calls_v2"
    const val ACTIVE = "family_chat_active_call"
    const val MESSAGES = "family_chat_messages_v1"
    const val MISSED = "family_chat_missed_calls"

    fun refreshIncoming(context: android.content.Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java).deleteNotificationChannel(INCOMING)
        }
        ensure(context)
    }

    fun refreshMessages(context: android.content.Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java).deleteNotificationChannel(MESSAGES)
        }
        ensure(context)
    }

    fun ensure(context: android.content.Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val prefs = context.getSharedPreferences("family_chat_settings", android.content.Context.MODE_PRIVATE)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(INCOMING) == null) {
            val channel = NotificationChannel(INCOMING, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Alerts for incoming Family Chat voice and video calls"
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                enableVibration(prefs.getBoolean("call_vibration", true))
                if (prefs.getBoolean("call_sound", true)) {
                    setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
                } else setSound(null, null)
            }
            manager.createNotificationChannel(channel)
        }
        if (manager.getNotificationChannel(MESSAGES) == null) {
            val channel = NotificationChannel(MESSAGES, "New messages", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Alerts when a new Family Chat message arrives"
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                enableVibration(prefs.getBoolean("message_vibration", true))
                if (prefs.getBoolean("message_sound", true)) {
                    setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
                } else setSound(null, null)
            }
            manager.createNotificationChannel(channel)
        }
        if (manager.getNotificationChannel(MISSED) == null) {
            manager.createNotificationChannel(
                NotificationChannel(MISSED, "Missed calls", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Alerts for Family Chat calls you did not answer"
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    setSound(null, null)
                    enableVibration(false)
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