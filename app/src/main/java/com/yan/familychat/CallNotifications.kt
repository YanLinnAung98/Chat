package com.yan.familychat

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Incoming-call notifications: full-screen intent on the lock screen (with a
 * heads-up fallback when the platform/user disallows full-screen intents),
 * Answer/Decline actions, a 45-second timeout, and a missed-call
 * notification afterwards.
 *
 * While a call is ringing in the background a short-lived Firestore watcher
 * cancels the notification if the call stops ringing (caller cancelled,
 * answered/rejected on another device), so it never rings on for a dead call
 * or turns into a false missed call.
 */
object CallNotifications {
    const val ACTION_DECLINE = "com.yan.familychat.action.DECLINE_CALL"
    const val ACTION_TIMEOUT = "com.yan.familychat.action.CALL_TIMEOUT"
    const val ACTION_END_ACTIVE_CALL = "com.yan.familychat.action.END_ACTIVE_CALL"
    const val EXTRA_CALL_ID = "incoming_call_id"
    const val EXTRA_CALL_MODE = "incoming_call_mode"
    const val EXTRA_CALLER_NAME = "incoming_caller_name"
    const val EXTRA_AUTO_ANSWER = "incoming_call_auto_answer"
    const val RING_TIMEOUT_MS = 45_000L

    fun incomingNotificationId(callId: String): Int = callId.hashCode()

    private fun missedNotificationId(callId: String): Int = ("missed:$callId").hashCode()

    // Firestore watchers for currently-ringing background calls, keyed by
    // callId. Guarded by synchronized(watchers); callbacks arrive on
    // Firestore's executor threads.
    private val watchers = mutableMapOf<String, ListenerRegistration>()
    private val handler = Handler(Looper.getMainLooper())

    fun showIncoming(context: Context, callId: String, mode: String, callerName: String) {
        val appContext = context.applicationContext
        val title = if (mode == "video") "Incoming video call" else "Incoming voice call"
        // Privacy setting: hide the caller name when preview is off.
        val showPreview = context.getSharedPreferences("family_chat_settings", Context.MODE_PRIVATE)
            .getBoolean("notification_preview", true)
        val body = if (showPreview) "$callerName is calling you" else "ဖုန်းခေါ်ဆိုမှု ရောက်လာသည်"

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_CALL_ID, callId)
            putExtra(EXTRA_CALL_MODE, mode)
            putExtra(EXTRA_CALLER_NAME, callerName)
        }
        val fullScreenIntent = PendingIntent.getActivity(
            context, incomingNotificationId(callId), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val answerIntent = PendingIntent.getActivity(
            context, incomingNotificationId(callId) + 1,
            Intent(openIntent).putExtra(EXTRA_AUTO_ANSWER, true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val declineIntent = PendingIntent.getBroadcast(
            context, incomingNotificationId(callId) + 2,
            Intent(context, CallActionReceiver::class.java).apply {
                action = ACTION_DECLINE
                putExtra(EXTRA_CALL_ID, callId)
                putExtra(EXTRA_CALL_MODE, mode)
                putExtra(EXTRA_CALLER_NAME, callerName)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val timeoutIntent = PendingIntent.getBroadcast(
            context, incomingNotificationId(callId) + 3,
            Intent(context, CallActionReceiver::class.java).apply {
                action = ACTION_TIMEOUT
                putExtra(EXTRA_CALL_ID, callId)
                putExtra(EXTRA_CALL_MODE, mode)
                putExtra(EXTRA_CALLER_NAME, callerName)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Lock-screen (public) version hides the caller name; the full
        // version with the name shows after unlock / in the shade.
        val channelId = CallNotificationChannels.incomingChannelId(context)
        val publicVersion = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("ဖုန်းခေါ်ဆိုမှု")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .build()

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(RING_TIMEOUT_MS)
            .setContentIntent(fullScreenIntent)
            // When full-screen intents are not permitted (Android 14+ opt-in),
            // the platform downgrades this to a heads-up notification, which
            // is the fallback; the in-app prompt explains how to allow it.
            .setFullScreenIntent(fullScreenIntent, true)
            .addAction(android.R.drawable.sym_call_outgoing, "လက်ခံမည်", answerIntent)
            .addAction(android.R.drawable.sym_call_missed, "ငြင်းပယ်မည်", declineIntent)
            .setDeleteIntent(timeoutIntent)
            .apply {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    val prefs = context.getSharedPreferences("family_chat_settings", Context.MODE_PRIVATE)
                    // Selected original ringtone (null when muted/silent choice).
                    setSound(AppSounds.ringtoneSoundUri(context))
                    setVibrate(
                        if (prefs.getBoolean("call_vibration", true)) {
                            AppSounds.vibrationPattern(context)
                        } else longArrayOf(0)
                    )
                }
            }
            .build()

        val manager = NotificationManagerCompat.from(context)
        if (manager.areNotificationsEnabled()) {
            runCatching { manager.notify(incomingNotificationId(callId), notification) }
        }
        watchForCallEnd(appContext, callId)
    }

    /**
     * Cancel the ringing notification as soon as the call document leaves
     * "ringing" (caller cancelled, or answered/rejected on another device).
     * The watcher removes itself then, on [cancelIncoming], or shortly after
     * the ring timeout.
     */
    private fun watchForCallEnd(appContext: Context, callId: String) {
        synchronized(watchers) {
            if (watchers.containsKey(callId)) return
            val registration = runCatching {
                FirebaseFirestore.getInstance().collection("calls").document(callId)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null || snapshot == null) return@addSnapshotListener
                        val status = if (snapshot.exists()) snapshot.getString("status") else null
                        // A cache miss (document not cached yet) is not proof
                        // the call ended; a cached terminal status is, since
                        // status only moves forward from "ringing".
                        val ended = when {
                            status != null -> status != "ringing"
                            !snapshot.exists() -> !snapshot.metadata.isFromCache
                            else -> false
                        }
                        if (ended) cancelIncoming(appContext, callId)
                    }
            }.getOrNull() ?: return
            watchers[callId] = registration
        }
        // Safety net: never keep a watcher past the ring window.
        handler.postAtTime(
            { cancelIncoming(appContext, callId) },
            callId,
            android.os.SystemClock.uptimeMillis() + RING_TIMEOUT_MS + 15_000L
        )
    }

    fun cancelIncoming(context: Context, callId: String?) {
        if (callId.isNullOrBlank()) return
        // Stop the in-app ringtone loop for this call too (answer/decline/
        // caller-cancelled); a loop for a different call is untouched.
        AppSounds.stopLoopForCall(context, callId)
        synchronized(watchers) { watchers.remove(callId)?.remove() }
        handler.removeCallbacksAndMessages(callId)
        runCatching {
            NotificationManagerCompat.from(context).cancel(incomingNotificationId(callId))
        }
    }

    fun showMissed(context: Context, callId: String, mode: String, callerName: String) {
        CallNotificationChannels.ensure(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context, missedNotificationId(callId), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val showPreview = context.getSharedPreferences("family_chat_settings", Context.MODE_PRIVATE)
            .getBoolean("notification_preview", true)
        val body = when {
            !showPreview -> "ဖုန်းခေါ်ဆိုမှုတစ်ခုကို မဖြေလိုက်ရပါ။"
            mode == "video" -> "$callerName ၏ video call ကို မဖြေလိုက်ရပါ။"
            else -> "$callerName ၏ ဖုန်းခေါ်ဆိုမှုကို မဖြေလိုက်ရပါ။"
        }
        val missedChannelId = CallNotificationChannels.missedChannelId(context)
        val publicVersion = NotificationCompat.Builder(context, missedChannelId)
            .setSmallIcon(android.R.drawable.sym_call_missed)
            .setContentTitle("ဖုန်းခေါ်ဆိုမှု")
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .build()
        val notification = NotificationCompat.Builder(context, missedChannelId)
            .setSmallIcon(android.R.drawable.sym_call_missed)
            .setContentTitle("လွတ်သွားသော ဖုန်းခေါ်ဆိုမှု")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .apply {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    setSound(AppSounds.missedSoundUri(context))
                }
            }
            .build()
        val manager = NotificationManagerCompat.from(context)
        if (manager.areNotificationsEnabled()) {
            runCatching { manager.notify(missedNotificationId(callId), notification) }
        }
    }

    /** True when Android 14+ will honour full-screen intents for this app. */
    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager?.canUseFullScreenIntent() == true
    }
}

/** Handles Decline / ring-timeout / End taps on call notifications. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val callId = intent?.getStringExtra(CallNotifications.EXTRA_CALL_ID)
            ?.takeIf { it.isNotBlank() }
            ?: AppForegroundState.activeCallId
            ?: return
        val mode = intent?.getStringExtra(CallNotifications.EXTRA_CALL_MODE) ?: "audio"
        val callerName = intent?.getStringExtra(CallNotifications.EXTRA_CALLER_NAME)
            ?.takeIf { it.isNotBlank() } ?: "Family Chat member"
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        when (intent?.action) {
            CallNotifications.ACTION_DECLINE -> {
                CallNotifications.cancelIncoming(context, callId)
                // Fire-and-forget: Firestore queues the write offline, so the
                // caller sees "declined" without this receiver blocking.
                if (uid != null) {
                    FirebaseCallRepository().updateStatusFireAndForget(callId, "rejected", uid)
                }
            }
            CallNotifications.ACTION_TIMEOUT -> {
                CallNotifications.cancelIncoming(context, callId)
                // Ring timed out (or the user swiped the alert away). Only
                // leave a missed-call record if the call is genuinely still
                // ringing: if the caller cancelled (or another device
                // answered/rejected) the status has already moved on and a
                // missed-call alert would be false. Writing "rejected" here
                // would also race the caller's own timeout and misreport a
                // no-answer as a decline, so this stays read-only.
                val pendingResult = goAsync()
                val appContext = context.applicationContext
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val status = FirebaseCallRepository().fetchStatus(callId)
                        if (status == "ringing") {
                            CallNotifications.showMissed(appContext, callId, mode, callerName)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            CallNotifications.ACTION_END_ACTIVE_CALL -> {
                // End tap on the ongoing-call notification. The call screen
                // observes the Firestore status, so writing "ended" makes it
                // close the WebRTC peer connection and itself; this receiver does not
                // touch the room.
                if (uid != null) {
                    FirebaseCallRepository().updateStatusFireAndForget(callId, "ended", uid)
                }
                CallNotifications.cancelIncoming(context, callId)
                CallForegroundService.stop(context)
            }
        }
    }
}
