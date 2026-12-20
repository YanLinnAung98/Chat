package com.yan.familychat

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth

/**
 * Incoming-call notifications: full-screen intent on the lock screen (with a
 * heads-up fallback when the platform/user disallows full-screen intents),
 * Answer/Decline actions, a 45-second timeout, and a missed-call
 * notification afterwards.
 */
object CallNotifications {
    const val ACTION_DECLINE = "com.yan.familychat.action.DECLINE_CALL"
    const val ACTION_TIMEOUT = "com.yan.familychat.action.CALL_TIMEOUT"
    const val EXTRA_CALL_ID = "incoming_call_id"
    const val EXTRA_CALL_MODE = "incoming_call_mode"
    const val EXTRA_CALLER_NAME = "incoming_caller_name"
    const val EXTRA_AUTO_ANSWER = "incoming_call_auto_answer"
    const val RING_TIMEOUT_MS = 45_000L

    fun incomingNotificationId(callId: String): Int = callId.hashCode()

    private fun missedNotificationId(callId: String): Int = ("missed:$callId").hashCode()

    fun showIncoming(context: Context, callId: String, mode: String, callerName: String) {
        CallNotificationChannels.ensure(context)
        val title = if (mode == "video") "Incoming video call" else "Incoming voice call"
        val body = "$callerName is calling you"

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

        val notification = NotificationCompat.Builder(context, CallNotificationChannels.INCOMING)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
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
                    setSound(
                        if (prefs.getBoolean("call_sound", true)) {
                            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                        } else null
                    )
                    setVibrate(
                        if (prefs.getBoolean("call_vibration", true)) {
                            longArrayOf(0, 250, 150, 250)
                        } else longArrayOf(0)
                    )
                }
            }
            .build()

        val manager = NotificationManagerCompat.from(context)
        if (manager.areNotificationsEnabled()) {
            runCatching { manager.notify(incomingNotificationId(callId), notification) }
        }
    }

    fun cancelIncoming(context: Context, callId: String?) {
        if (callId.isNullOrBlank()) return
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
        val body = if (mode == "video") {
            "$callerName ၏ video call ကို မဖြေလိုက်ရပါ။"
        } else {
            "$callerName ၏ ဖုန်းခေါ်ဆိုမှုကို မဖြေလိုက်ရပါ။"
        }
        val notification = NotificationCompat.Builder(context, CallNotificationChannels.MISSED)
            .setSmallIcon(android.R.drawable.sym_call_missed)
            .setContentTitle("လွတ်သွားသော ဖုန်းခေါ်ဆိုမှု")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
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

/** Handles Decline / ring-timeout taps on the incoming-call notification. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val callId = intent?.getStringExtra(CallNotifications.EXTRA_CALL_ID) ?: return
        val mode = intent.getStringExtra(CallNotifications.EXTRA_CALL_MODE) ?: "audio"
        val callerName = intent.getStringExtra(CallNotifications.EXTRA_CALLER_NAME)
            ?.takeIf { it.isNotBlank() } ?: "Family Chat member"
        CallNotifications.cancelIncoming(context, callId)
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        when (intent.action) {
            CallNotifications.ACTION_DECLINE -> {
                // Fire-and-forget: Firestore queues the write offline, so the
                // caller sees "declined" without this receiver blocking.
                if (uid != null) {
                    FirebaseCallRepository().updateStatusFireAndForget(callId, "rejected", uid)
                }
            }
            CallNotifications.ACTION_TIMEOUT -> {
                // Ring timed out (or the user swiped the alert away). The
                // caller's own 45-second timeout ends the Firestore call, so
                // only leave a missed-call record here; writing "rejected"
                // would race it and misreport a no-answer as a decline.
                CallNotifications.showMissed(context, callId, mode, callerName)
            }
        }
    }
}
