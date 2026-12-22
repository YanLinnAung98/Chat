package com.yan.familychat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class CallForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        CallNotificationChannels.ensure(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val mode = if (intent?.getStringExtra(EXTRA_MODE) == "video") "video" else "audio"
        val openApp = PendingIntent.getActivity(
            this, 7301,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val publicVersion = NotificationCompat.Builder(this, CallNotificationChannels.ACTIVE)
            .setSmallIcon(android.R.drawable.sym_call_outgoing)
            .setContentTitle("ဖုန်းခေါ်ဆိုမှု")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .build()
        val notification = NotificationCompat.Builder(this, CallNotificationChannels.ACTIVE)
            .setSmallIcon(android.R.drawable.sym_call_outgoing)
            .setContentTitle(if (mode == "video") "Family Chat video call" else "Family Chat voice call")
            .setContentText("Call in progress")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .apply {
                // End action, shown when the call screen has published the
                // active call id. It writes "ended" to Firestore via
                // CallActionReceiver; the call screen observes that status
                // and closes the WebRTC peer connection/itself, so room ownership
                // stays with the screen.
                val activeCallId = AppForegroundState.activeCallId
                if (!activeCallId.isNullOrBlank()) {
                    val endIntent = PendingIntent.getBroadcast(
                        this@CallForegroundService, 7303,
                        Intent(this@CallForegroundService, CallActionReceiver::class.java).apply {
                            action = CallNotifications.ACTION_END_ACTIVE_CALL
                            putExtra(CallNotifications.EXTRA_CALL_ID, activeCallId)
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    addAction(android.R.drawable.sym_call_missed, "ဖုန်းချမည်", endIntent)
                }
            }
            .build()

        // Android 14+ throws SecurityException when a foreground-service type
        // is requested without its runtime permission (e.g. a video call on a
        // fresh install where CAMERA has not been granted yet). Only claim
        // the types whose permissions are actually granted right now.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var types = 0
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            if (mode == "video" &&
                checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            ) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            val started = runCatching {
                if (types != 0) startForeground(NOTIFICATION_ID, notification, types)
                else startForeground(NOTIFICATION_ID, notification)
            }.isSuccess
            if (!started) {
                // Never crash the call because the FGS could not start; the
                // call itself continues while the app is in the foreground.
                stopSelf()
                return START_NOT_STICKY
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val NOTIFICATION_ID = 7302
        private const val ACTION_START = "com.yan.familychat.action.START_CALL"
        private const val ACTION_STOP = "com.yan.familychat.action.STOP_CALL"
        private const val EXTRA_MODE = "call_mode"

        fun start(context: android.content.Context, mode: String) {
            val intent = Intent(context, CallForegroundService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_MODE, mode)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: android.content.Context) {
            context.stopService(Intent(context, CallForegroundService::class.java).setAction(ACTION_STOP))
        }
    }
}
