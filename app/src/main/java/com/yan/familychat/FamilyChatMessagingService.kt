package com.yan.familychat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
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
        val data = message.data
        // On a shared phone the FCM token can briefly outlive a sign-out.
        // Never show another account's message/call notification.
        val currentUid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        when (data["type"]) {
            "incoming_call" -> {
                val callId = data["callId"] ?: return
                val calleeId = data["calleeId"] ?: return
                if (calleeId.isBlank() || calleeId != currentUid) return
                // Busy: already on a call (even with the app backgrounded,
                // where the in-app listener may not run promptly). Reject as
                // busy instead of ringing over the active call. A duplicate
                // delivery for the call already in progress is not busy.
                if (AppForegroundState.inCall && callId != AppForegroundState.activeCallId) {
                    FirebaseCallRepository().updateStatusFireAndForget(callId, "rejected", currentUid)
                    CallNotifications.cancelIncoming(this, callId)
                    return
                }
                // Incoming calls are gated ONLY by the call_notifications
                // preference; the master "notifications" toggle controls
                // message alerts and must not silence background calls.
                if (!prefs.getBoolean("call_notifications", true)) return
                val mode = if (data["mode"] == "video") "video" else "audio"
                val callerName = data["callerName"]?.take(60)?.ifBlank { "Family Chat member" }
                    ?: "Family Chat member"
                // In the foreground the in-app ringing dialog (with ringtone)
                // handles the call; a system notification on top would only
                // duplicate/confuse.
                if (AppForegroundState.isForeground) return
                CallNotifications.showIncoming(this, callId, mode, callerName)
            }
            "chat_message" -> {
                if (!prefs.getBoolean("notifications", true)) return
                val chatId = data["chatId"] ?: return
                val recipientId = data["recipientId"] ?: return
                if (recipientId.isBlank() || recipientId != currentUid) return
                val senderId = data["senderId"] ?: return
                // Already looking at this chat: no notification needed.
                if (AppForegroundState.isForeground &&
                    AppForegroundState.activeChatId == chatId
                ) return
                val openApp = Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra("open_chat_id", chatId)
                }
                val notificationId = (chatId + senderId).hashCode()
                val title = data["senderName"]?.take(60)?.ifBlank { "New message" } ?: "New message"
                val body = data["messagePreview"]?.take(120)?.ifBlank { "You received a message" }
                    ?: "You received a message"
                val pendingIntent = PendingIntent.getActivity(
                    this, notificationId, openApp,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notification = NotificationCompat.Builder(
                    this, CallNotificationChannels.messageChannelId(this)
                )
                    .setSmallIcon(android.R.drawable.ic_dialog_email)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent)
                    .apply {
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                            // Pre-Oreo there are no channels; apply the
                            // message sound/vibration prefs per notification.
                            setSound(
                                if (prefs.getBoolean("message_sound", true)) {
                                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                                } else null
                            )
                            setVibrate(
                                if (prefs.getBoolean("message_vibration", true)) {
                                    longArrayOf(0, 250, 150, 250)
                                } else longArrayOf(0)
                            )
                        }
                    }
                    .build()
                val manager = NotificationManagerCompat.from(this)
                if (manager.areNotificationsEnabled()) {
                    runCatching { manager.notify(notificationId, notification) }
                }
            }
            else -> return
        }
    }
}

/**
 * Notification channels.
 *
 * Sound/vibration are channel properties on Android 8+, and Android
 * resurrects a deleted channel's OLD settings when the same ID is recreated,
 * so the old delete-and-recreate refresh made the in-app sound/vibration
 * toggles dead. Instead each sound/vibration combination gets its own
 * versioned channel ID, selected from the preferences at notify time. A
 * recreated combination channel can only resurrect that combination's own
 * settings, so the toggles always take effect. Legacy single-ID channels are
 * deleted on sight.
 */
object CallNotificationChannels {
    /** Legacy incoming-call channel ID (pre-v0.4.0); deleted by [ensure]. */
    const val INCOMING = "family_chat_calls_v2"

    /** Legacy message channel ID (pre-v0.4.0); deleted by [ensure]. */
    const val MESSAGES = "family_chat_messages_v1"

    const val ACTIVE = "family_chat_active_call"
    const val MISSED = "family_chat_missed_calls"

    private const val PREFS = "family_chat_settings"
    private val VIBRATION_PATTERN = longArrayOf(0, 250, 150, 250)

    private fun incomingId(sound: Boolean, vibration: Boolean): String =
        "family_chat_calls_v3_s${if (sound) 1 else 0}_v${if (vibration) 1 else 0}"

    private fun messageId(sound: Boolean, vibration: Boolean): String =
        "family_chat_messages_v2_s${if (sound) 1 else 0}_v${if (vibration) 1 else 0}"

    private val allIncomingIds: List<String>
        get() = listOf(true, false).flatMap { s -> listOf(true, false).map { v -> incomingId(s, v) } }

    private val allMessageIds: List<String>
        get() = listOf(true, false).flatMap { s -> listOf(true, false).map { v -> messageId(s, v) } }

    /** Channel for the currently selected call sound/vibration combination. */
    fun incomingChannelId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = incomingId(
            prefs.getBoolean("call_sound", true),
            prefs.getBoolean("call_vibration", true)
        )
        ensure(context)
        return id
    }

    /** Channel for the currently selected message sound/vibration combination. */
    fun messageChannelId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = messageId(
            prefs.getBoolean("message_sound", true),
            prefs.getBoolean("message_vibration", true)
        )
        ensure(context)
        return id
    }

    /**
     * Called by Settings after a call sound/vibration toggle: create the newly
     * selected combination channel and remove the other combinations so
     * Android's notification settings show a single "Incoming calls" entry.
     */
    fun refreshIncoming(context: Context) {
        ensure(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val selected = incomingId(
            prefs.getBoolean("call_sound", true),
            prefs.getBoolean("call_vibration", true)
        )
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        allIncomingIds.filter { it != selected }
            .forEach { runCatching { manager.deleteNotificationChannel(it) } }
    }

    /** Message counterpart of [refreshIncoming]. */
    fun refreshMessages(context: Context) {
        ensure(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val selected = messageId(
            prefs.getBoolean("message_sound", true),
            prefs.getBoolean("message_vibration", true)
        )
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        allMessageIds.filter { it != selected }
            .forEach { runCatching { manager.deleteNotificationChannel(it) } }
    }

    fun ensure(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        // Remove the legacy channels whose resurrected settings ignored the
        // in-app toggles.
        runCatching { manager.deleteNotificationChannel(INCOMING) }
        runCatching { manager.deleteNotificationChannel(MESSAGES) }

        val callSound = prefs.getBoolean("call_sound", true)
        val callVibration = prefs.getBoolean("call_vibration", true)
        val incoming = incomingId(callSound, callVibration)
        if (manager.getNotificationChannel(incoming) == null) {
            manager.createNotificationChannel(
                NotificationChannel(incoming, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts for incoming Family Chat voice and video calls"
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    enableVibration(callVibration)
                    if (callVibration) vibrationPattern = VIBRATION_PATTERN
                    if (callSound) {
                        setSound(
                            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
                        )
                    } else setSound(null, null)
                }
            )
        }

        val messageSound = prefs.getBoolean("message_sound", true)
        val messageVibration = prefs.getBoolean("message_vibration", true)
        val messages = messageId(messageSound, messageVibration)
        if (manager.getNotificationChannel(messages) == null) {
            manager.createNotificationChannel(
                NotificationChannel(messages, "New messages", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts when a new Family Chat message arrives"
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    enableVibration(messageVibration)
                    if (messageVibration) vibrationPattern = VIBRATION_PATTERN
                    if (messageSound) {
                        setSound(
                            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
                        )
                    } else setSound(null, null)
                }
            )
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
