package com.yan.familychat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class FamilyChatMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        // Serialized with sign-in sync / sign-out clear and retried with
        // backoff inside the repository; a rotation while signed out is
        // picked up by the next sign-in sync instead.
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
                // Privacy setting: hide sender + message text on the
                // lock screen / shade when preview is turned off.
                val showPreview = prefs.getBoolean("notification_preview", true)
                val title = if (showPreview) {
                    data["senderName"]?.take(60)?.ifBlank { "New message" } ?: "New message"
                } else "Family Chat"
                val body = if (showPreview) {
                    data["messagePreview"]?.take(120)?.ifBlank { "You received a message" }
                        ?: "You received a message"
                } else "message အသစ် ရောက်လာသည်"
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
                            setSound(AppSounds.messageSoundUri(this@FamilyChatMessagingService))
                            setVibrate(
                                if (prefs.getBoolean("message_vibration", true)) {
                                    AppSounds.vibrationPattern(this@FamilyChatMessagingService)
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
 * Sound/vibration are channel properties on Android 8+, immutable after
 * creation, and Android resurrects a deleted channel's OLD settings when
 * the same ID is recreated. So every combination that changes the alert
 * behaviour -- sound on/off, vibration on/off, vibration pattern, and the
 * selected ringtone / message tone -- gets its own versioned channel ID,
 * selected from the preferences at notify time. Changing a setting in the
 * app therefore really changes the next notification's sound: it posts to
 * the channel created for the new combination (Settings deletes the other
 * combinations so Android's settings show a single entry; switching back
 * to a previous combination may resurrect any manual edits the user made
 * to that channel in Android settings, which is platform behaviour).
 * Legacy IDs from older versions are deleted on sight so their frozen
 * system-default sounds can never be reused.
 */
object CallNotificationChannels {
    /** Legacy channel IDs (pre-custom-tones); deleted by [ensure]. */
    private const val LEGACY_INCOMING = "family_chat_calls_v2"
    private const val LEGACY_MESSAGES = "family_chat_messages_v1"
    private const val LEGACY_MISSED = "family_chat_missed_calls"

    const val ACTIVE = "family_chat_active_call"

    private const val PREFS = "family_chat_settings"

    private fun patternKey(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("vibration_pattern", "standard") ?: "standard"

    private fun incomingId(ringtoneKey: String, sound: Boolean, vibration: Boolean, pattern: String): String =
        "family_chat_calls_v6_${ringtoneKey}_s${if (sound) 1 else 0}_v${if (vibration) 1 else 0}_p$pattern"

    private fun messageId(toneKey: String, sound: Boolean, vibration: Boolean, pattern: String): String =
        "family_chat_messages_v5_${toneKey}_s${if (sound) 1 else 0}_v${if (vibration) 1 else 0}_p$pattern"

    private fun missedId(sound: Boolean): String =
        "family_chat_missed_calls_v3_s${if (sound) 1 else 0}"

    // Every combination ID, for Settings refresh cleanup. Only the selected
    // combination is ever created; the rest are delete targets.
    private val allIncomingIds: List<String>
        get() = AppSounds.ringtoneOptions.flatMap { tone ->
            listOf(true, false).flatMap { s ->
                listOf(true, false).flatMap { v ->
                    listOf("gentle", "standard", "strong").map { p -> incomingId(tone.key, s, v, p) }
                }
            }
        }

    private val allMessageIds: List<String>
        get() = AppSounds.messageToneOptions.flatMap { tone ->
            listOf(true, false).flatMap { s ->
                listOf(true, false).flatMap { v ->
                    listOf("gentle", "standard", "strong").map { p -> messageId(tone.key, s, v, p) }
                }
            }
        }

    private fun selectedIncomingId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return incomingId(
            AppSounds.selectedRingtone(context).key,
            prefs.getBoolean("call_sound", true),
            prefs.getBoolean("call_vibration", true),
            patternKey(context)
        )
    }

    private fun selectedMessageId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return messageId(
            AppSounds.selectedMessageTone(context).key,
            prefs.getBoolean("message_sound", true),
            prefs.getBoolean("message_vibration", true),
            patternKey(context)
        )
    }

    /** Channel for the currently selected call sound/vibration/tone. */
    fun incomingChannelId(context: Context): String {
        ensure(context)
        return selectedIncomingId(context)
    }

    /** Channel for the currently selected message sound/vibration/tone. */
    fun messageChannelId(context: Context): String {
        ensure(context)
        return selectedMessageId(context)
    }

    /** Missed-call channel; plays the missed-call tone unless call sound off. */
    fun missedChannelId(context: Context): String {
        ensure(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return missedId(prefs.getBoolean("call_sound", true))
    }

    /**
     * Labels of the currently selected channels the user has blocked in
     * Android settings (importance NONE), e.g. ["Incoming calls"]. The
     * in-app toggles cannot override a blocked channel, so Settings
     * surfaces this instead of letting alerts silently never arrive.
     * Empty on Android < 8 (no channels) or when nothing is blocked.
     */
    fun blockedChannelLabels(context: Context): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
        ensure(context)
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return emptyList()
        val selected = listOf(
            selectedIncomingId(context) to "Incoming calls",
            selectedMessageId(context) to "New messages",
            missedChannelId(context) to "Missed calls"
        )
        return selected
            .filter { (id, _) ->
                manager.getNotificationChannel(id)?.importance ==
                    NotificationManager.IMPORTANCE_NONE
            }
            .map { it.second }
    }

    /**
     * Called by Settings after a call sound/vibration/tone change: create
     * the newly selected combination channel and remove the other
     * combinations so Android's notification settings show a single
     * "Incoming calls" entry.
     */
    fun refreshIncoming(context: Context) {
        ensure(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val selected = selectedIncomingId(context)
        allIncomingIds.filter { it != selected }
            .forEach { runCatching { manager.deleteNotificationChannel(it) } }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val selectedMissed = missedId(prefs.getBoolean("call_sound", true))
        listOf(true, false).map { missedId(it) }.filter { it != selectedMissed }
            .forEach { runCatching { manager.deleteNotificationChannel(it) } }
    }

    /** Message counterpart of [refreshIncoming]. */
    fun refreshMessages(context: Context) {
        ensure(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val selected = selectedMessageId(context)
        allMessageIds.filter { it != selected }
            .forEach { runCatching { manager.deleteNotificationChannel(it) } }
    }

    fun ensure(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        // Remove legacy channels whose frozen settings (system-default
        // sounds) would ignore the in-app toggles and tone choices.
        runCatching { manager.deleteNotificationChannel(LEGACY_INCOMING) }
        runCatching { manager.deleteNotificationChannel(LEGACY_MESSAGES) }
        runCatching { manager.deleteNotificationChannel(LEGACY_MISSED) }
        listOf(true, false).forEach { s ->
            listOf(true, false).forEach { v ->
                runCatching {
                    manager.deleteNotificationChannel(
                        "family_chat_calls_v3_s${if (s) 1 else 0}_v${if (v) 1 else 0}"
                    )
                }
                runCatching {
                    manager.deleteNotificationChannel(
                        "family_chat_messages_v2_s${if (s) 1 else 0}_v${if (v) 1 else 0}"
                    )
                }
            }
        }

        // Previous sound-pack channels (v0.7.9 and older): delete every
        // combination so the v0.7.10 bubble-pop sounds are not frozen out.
        for (tone in AppSounds.ringtoneOptions) for (s in listOf(true, false))
            for (v in listOf(true, false)) for (pat in listOf("gentle", "standard", "strong"))
                runCatching { manager.deleteNotificationChannel(
                    "family_chat_calls_v5_${tone.key}_s${if (s) 1 else 0}_v${if (v) 1 else 0}_p$pat") }
        for (tone in AppSounds.messageToneOptions) for (s in listOf(true, false))
            for (v in listOf(true, false)) for (pat in listOf("gentle", "standard", "strong"))
                runCatching { manager.deleteNotificationChannel(
                    "family_chat_messages_v4_${tone.key}_s${if (s) 1 else 0}_v${if (v) 1 else 0}_p$pat") }
        for (tone in AppSounds.ringtoneOptions) for (s in listOf(true, false))
            for (v in listOf(true, false)) for (pat in listOf("gentle", "standard", "strong"))
                runCatching { manager.deleteNotificationChannel(
                    "family_chat_calls_v4_${tone.key}_s${if (s) 1 else 0}_v${if (v) 1 else 0}_p$pat") }
        for (tone in AppSounds.messageToneOptions) for (s in listOf(true, false))
            for (v in listOf(true, false)) for (pat in listOf("gentle", "standard", "strong"))
                runCatching { manager.deleteNotificationChannel(
                    "family_chat_messages_v3_${tone.key}_s${if (s) 1 else 0}_v${if (v) 1 else 0}_p$pat") }
        for (s in listOf(true, false))
            runCatching { manager.deleteNotificationChannel(
                "family_chat_missed_calls_v2_s${if (s) 1 else 0}") }

        val callSound = prefs.getBoolean("call_sound", true)
        val callVibration = prefs.getBoolean("call_vibration", true)
        val incoming = selectedIncomingId(context)
        if (manager.getNotificationChannel(incoming) == null) {
            manager.createNotificationChannel(
                NotificationChannel(incoming, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts for incoming Family Chat voice and video calls"
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    enableVibration(callVibration)
                    if (callVibration) vibrationPattern = AppSounds.vibrationPattern(context)
                    val uri = AppSounds.ringtoneSoundUri(context)
                    if (uri != null) {
                        setSound(
                            uri,
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                    } else setSound(null, null)
                }
            )
        }

        val messageSound = prefs.getBoolean("message_sound", true)
        val messageVibration = prefs.getBoolean("message_vibration", true)
        val messages = selectedMessageId(context)
        if (manager.getNotificationChannel(messages) == null) {
            manager.createNotificationChannel(
                NotificationChannel(messages, "New messages", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts when a new Family Chat message arrives"
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    enableVibration(messageVibration)
                    if (messageVibration) vibrationPattern = AppSounds.vibrationPattern(context)
                    val uri = AppSounds.messageSoundUri(context)
                    if (uri != null) {
                        setSound(
                            uri,
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                    } else setSound(null, null)
                }
            )
        }

        val missed = missedId(callSound)
        if (manager.getNotificationChannel(missed) == null) {
            manager.createNotificationChannel(
                NotificationChannel(missed, "Missed calls", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Alerts for Family Chat calls you did not answer"
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    enableVibration(false)
                    val uri = AppSounds.missedSoundUri(context)
                    if (uri != null) {
                        setSound(
                            uri,
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                    } else setSound(null, null)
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
