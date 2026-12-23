package com.yan.familychat

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import android.net.Uri
import android.os.Build
import android.os.SystemClock

/**
 * All Family Chat sounds: mp3 files provided by Yan (2026-12-23),
 * processed by tools/process_sounds.py from tools/sounds-src/ (credits
 * there) into res/raw. No synthesized tones remain.
 *
 * Short one-shot tones play through a [SoundPool]; the incoming ringtone
 * and outgoing ringback loop through a [MediaPlayer] (the ringtone with transient audio
 * focus; ringback without, so call connecting cannot pause it). Every entry point checks the user's settings in
 * "family_chat_settings" plus the device ringer mode, so no caller can
 * accidentally ring over silent mode or a muted toggle:
 *
 * - ringtone: needs call_notifications + call_sound, a non-silent ringtone
 *   choice, and ringer mode NORMAL (vibrate/silent stay quiet; vibration
 *   is handled by the caller / notification channel).
 * - ringback: needs call_sound. It is part of a call the user placed, so
 *   silent mode does not suppress it (voice-communication stream).
 * - in-app received-message tone: needs message_sound + in_app_sounds and
 *   ringer mode NORMAL, throttled so a burst of messages chimes once.
 * - UI feedback (sent / reaction / tap / connected / ended / error):
 *   needs in_app_sounds (call tones also call_sound) and is suppressed in
 *   silent mode; vibrate mode still allows these quiet in-app sounds.
 * - Settings previews bypass the toggles on purpose: the user explicitly
 *   tapped play, so the preview uses the media stream and always sounds.
 */
object AppSounds {
    const val PREFS = "family_chat_settings"

    data class ToneOption(val key: String, val label: String, val resId: Int)

    /** Selectable incoming-call ringtones; resId 0 means silent. */
    val ringtoneOptions: List<ToneOption> = listOf(
        ToneOption("ring2", "မြည်သံ ၂ (ပုံမှန်)", R.raw.ringtone_2),
        ToneOption("ring1", "မြည်သံ ၁", R.raw.ringtone_1),
        ToneOption("ring3", "မြည်သံ ၃", R.raw.ringtone_3),
        ToneOption("ring4", "မြည်သံ ၄", R.raw.ringtone_4),
        ToneOption("ring5", "မြည်သံ ၅", R.raw.ringtone_5),
        ToneOption("ring6", "မြည်သံ ၆", R.raw.ringtone_6),
        ToneOption("silent", "အသံမရှိ", 0)
    )

    /** Selectable message tones (notification + in-app received tone). */
    val messageToneOptions: List<ToneOption> = listOf(
        ToneOption("notif040", "အသိပေးသံ (ပုံမှန်)", R.raw.message_received),
        ToneOption("notif051", "အသိပေးသံ ၂", R.raw.message_tone_051),
        ToneOption("pop1", "Pop ၁", R.raw.message_tone_pop1),
        ToneOption("pop2", "Pop ၂", R.raw.message_tone_pop2)
    )

    // Pre-v0.7.11 saved choices map onto the new files (silent stays).
    private val legacyRingtoneKeys = mapOf(
        "burmese" to "ring2", "classic" to "ring1", "piano" to "ring3",
        "marimba" to "ring4", "digital" to "ring5"
    )
    private val legacyMessageKeys = mapOf(
        "chime" to "notif040", "bell" to "notif051",
        "marimba" to "pop1", "digital" to "pop2"
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun selectedRingtone(context: Context): ToneOption {
        val saved = prefs(context).getString("ringtone_choice", "ring2") ?: "ring2"
        val key = legacyRingtoneKeys[saved] ?: saved
        return ringtoneOptions.firstOrNull { it.key == key } ?: ringtoneOptions.first()
    }

    fun selectedMessageTone(context: Context): ToneOption {
        val saved = prefs(context).getString("message_tone_choice", "notif040") ?: "notif040"
        val key = legacyMessageKeys[saved] ?: saved
        return messageToneOptions.firstOrNull { it.key == key } ?: messageToneOptions.first()
    }

    fun rawUri(context: Context, resId: Int): Uri =
        Uri.parse("android.resource://${context.packageName}/$resId")

    /** Notification-channel sound for incoming calls, null when muted/silent. */
    fun ringtoneSoundUri(context: Context): Uri? {
        val option = selectedRingtone(context)
        if (!prefs(context).getBoolean("call_sound", true) || option.resId == 0) return null
        return rawUri(context, option.resId)
    }

    /** Notification-channel sound for messages, null when muted. */
    fun messageSoundUri(context: Context): Uri? {
        if (!prefs(context).getBoolean("message_sound", true)) return null
        return rawUri(context, selectedMessageTone(context).resId)
    }

    /** Notification-channel sound for missed calls, null when call sound off. */
    fun missedSoundUri(context: Context): Uri? {
        if (!prefs(context).getBoolean("call_sound", true)) return null
        return rawUri(context, R.raw.missed_call)
    }

    // ------------------------------------------------------------- vibration
    /** Channel / pre-Oreo notification vibration pattern for the setting. */
    fun vibrationPattern(context: Context): LongArray =
        when (prefs(context).getString("vibration_pattern", "standard")) {
            "gentle" -> longArrayOf(0, 150, 250, 150)
            "strong" -> longArrayOf(0, 500, 200, 500, 200, 500)
            else -> longArrayOf(0, 250, 150, 250)
        }

    /** Repeating waveform for the in-app ringing screen (repeat index 0). */
    fun inAppVibrationWaveform(context: Context): LongArray =
        when (prefs(context).getString("vibration_pattern", "standard")) {
            "gentle" -> longArrayOf(0, 180, 820)
            "strong" -> longArrayOf(0, 600, 300, 600, 500)
            else -> longArrayOf(0, 400, 600)
        }

    // ------------------------------------------------------------ SoundPool
    // Two pools: UI/message tones on the notification stream, and call
    // tones (connected / ended / call error) on the voice-communication
    // signalling stream so they stay audible in call audio mode instead
    // of being muted with notifications.
    private val lock = Any()
    private var lastReceivedAtMillis = 0L

    private class PoolState(val pool: SoundPool) {
        val soundIds = mutableMapOf<Int, Int>()       // resId -> pool id
        val loadedRes = mutableSetOf<Int>()
        val pendingPlays = mutableMapOf<Int, Float>() // resId -> volume
    }

    private var uiPool: PoolState? = null
    private var callPool: PoolState? = null

    private val uiToneRes = listOf(
        R.raw.message_sent, R.raw.message_received, R.raw.message_tone_051,
        R.raw.message_tone_pop1, R.raw.message_tone_pop2,
        R.raw.reaction_pop, R.raw.tap, R.raw.error_tone
    )
    private val callToneRes = listOf(
        R.raw.call_connected, R.raw.call_ended, R.raw.error_tone
    )

    /** Load the short tones ahead of first use (call from app start). */
    fun preload(context: Context) {
        synchronized(lock) {
            ensurePoolLocked(context.applicationContext, callPool = false)
            ensurePoolLocked(context.applicationContext, callPool = true)
        }
    }

    private fun ensurePoolLocked(appContext: Context, callPool: Boolean): PoolState {
        (if (callPool) this.callPool else uiPool)?.let { return it }
        val pool = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(
                        if (callPool) AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING
                        else AudioAttributes.USAGE_NOTIFICATION
                    )
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        val state = PoolState(pool)
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status != 0) return@setOnLoadCompleteListener
            synchronized(lock) {
                val resId = state.soundIds.entries
                    .firstOrNull { it.value == sampleId }?.key
                    ?: return@setOnLoadCompleteListener
                state.loadedRes += resId
                state.pendingPlays.remove(resId)?.let { volume ->
                    pool.play(sampleId, volume, volume, 1, 0, 1.0f)
                }
            }
        }
        if (callPool) this.callPool = state else uiPool = state
        (if (callPool) callToneRes else uiToneRes).forEach { resId ->
            state.soundIds[resId] = pool.load(appContext, resId, 1)
        }
        return state
    }

    private fun playShort(
        context: Context,
        resId: Int,
        volume: Float,
        callPool: Boolean = false
    ) {
        val appContext = context.applicationContext
        synchronized(lock) {
            val state = ensurePoolLocked(appContext, callPool)
            val soundId = state.soundIds[resId]
                ?: state.pool.load(appContext, resId, 1)
                    .also { state.soundIds[resId] = it }
            if (resId in state.loadedRes) {
                state.pool.play(soundId, volume, volume, 1, 0, 1.0f)
            } else {
                // First use before loading finished: play on load-complete.
                state.pendingPlays[resId] = volume
            }
        }
    }

    private fun ringerMode(context: Context): Int =
        context.getSystemService(AudioManager::class.java)?.ringerMode
            ?: AudioManager.RINGER_MODE_NORMAL

    private fun uiFeedbackAllowed(context: Context): Boolean =
        prefs(context).getBoolean("in_app_sounds", true) &&
            ringerMode(context) != AudioManager.RINGER_MODE_SILENT

    fun playMessageSent(context: Context) {
        if (!prefs(context).getBoolean("send_sound", true)) return
        if (!uiFeedbackAllowed(context)) return
        playShort(context, R.raw.message_sent, 0.8f)
    }

    /**
     * A new message arrived while the app is in the foreground. Quieter
     * when the user is already reading that chat; throttled to one chime
     * per 1.5s so a burst never spams.
     */
    fun playMessageReceived(context: Context, inThatChat: Boolean) {
        if (!prefs(context).getBoolean("message_sound", true)) return
        if (!prefs(context).getBoolean("in_app_sounds", true)) return
        if (ringerMode(context) != AudioManager.RINGER_MODE_NORMAL) return
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            if (now - lastReceivedAtMillis < 1_500L) return
            lastReceivedAtMillis = now
        }
        playShort(context, selectedMessageTone(context).resId, if (inThatChat) 0.45f else 0.9f)
    }

    fun playReactionPop(context: Context) {
        if (!uiFeedbackAllowed(context)) return
        playShort(context, R.raw.reaction_pop, 0.8f)
    }

    fun playTap(context: Context) {
        if (!uiFeedbackAllowed(context)) return
        playShort(context, R.raw.tap, 0.6f)
    }

    fun playCallConnected(context: Context) {
        if (!prefs(context).getBoolean("call_sound", true)) return
        if (!uiFeedbackAllowed(context)) return
        playShort(context, R.raw.call_connected, 0.85f, callPool = true)
    }

    fun playCallEnded(context: Context) {
        if (!prefs(context).getBoolean("call_sound", true)) return
        if (!uiFeedbackAllowed(context)) return
        playShort(context, R.raw.call_ended, 0.8f, callPool = true)
    }

    /** [callRelated] errors also respect the call-sound toggle. */
    fun playError(context: Context, callRelated: Boolean = false) {
        if (callRelated && !prefs(context).getBoolean("call_sound", true)) return
        if (!uiFeedbackAllowed(context)) return
        playShort(context, R.raw.error_tone, 0.8f, callPool = callRelated)
    }

    // ------------------------------------------------- looping ring players
    private enum class LoopKind { RINGTONE, RINGBACK }

    private var loopPlayer: MediaPlayer? = null
    private var loopKind: LoopKind? = null
    private var loopCallId: String? = null
    private var loopAppContext: Context? = null
    private var pausedByFocusLoss = false
    private var focusRequest: AudioFocusRequest? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        synchronized(lock) {
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> stopLoopLocked()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    if (loopPlayer?.isPlaying == true) {
                        runCatching { loopPlayer?.pause() }
                        pausedByFocusLoss = true
                    }
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    if (pausedByFocusLoss) {
                        pausedByFocusLoss = false
                        runCatching { loopPlayer?.start() }
                    }
                }
            }
        }
    }

    /**
     * Ring for a pending incoming call (in-app ringing screen). Returns
     * false without playing when any gate is off (call notifications,
     * call sound, silent ringtone choice, vibrate/silent ringer mode).
     */
    fun startRingtone(context: Context, callId: String?): Boolean {
        val p = prefs(context)
        if (!p.getBoolean("call_notifications", true)) return false
        if (!p.getBoolean("call_sound", true)) return false
        val resId = selectedRingtone(context).resId
        if (resId == 0) return false
        if (ringerMode(context) != AudioManager.RINGER_MODE_NORMAL) return false
        return startLoop(
            context, resId, LoopKind.RINGTONE, callId,
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE
        )
    }

    /** Ringback while an outgoing call is ringing (not yet answered). */
    fun startRingback(context: Context, callId: String?): Boolean {
        if (!prefs(context).getBoolean("call_sound", true)) return false
        return startLoop(
            context, R.raw.ringback_outgoing, LoopKind.RINGBACK, callId,
            AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING
        )
    }

    private fun startLoop(
        context: Context,
        resId: Int,
        kind: LoopKind,
        callId: String?,
        usage: Int
    ): Boolean {
        val appContext = context.applicationContext
        synchronized(lock) {
            if (loopKind == kind && loopCallId == callId && loopPlayer != null) {
                return true // already ringing for this call
            }
            stopLoopLocked()
            val player = MediaPlayer()
            return try {
                val afd = appContext.resources.openRawResourceFd(resId)
                    ?: return false
                afd.use {
                    player.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                }
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(usage)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                player.isLooping = true
                // Only the ringtone takes audio focus. Ringback plays
                // inside a call the user placed; requesting focus there
                // would let the call's own focus request pause it.
                if (kind == LoopKind.RINGTONE) requestFocusLocked(appContext, usage)
                player.prepare()
                player.start()
                loopPlayer = player
                loopKind = kind
                loopCallId = callId
                loopAppContext = appContext
                pausedByFocusLoss = false
                true
            } catch (e: Exception) {
                runCatching { player.release() }
                abandonFocusLocked(appContext)
                false
            }
        }
    }

    private fun requestFocusLocked(appContext: Context, usage: Int) {
        val audioManager = appContext.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(usage)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(focusListener)
                    .build()
                focusRequest = request
                audioManager.requestAudioFocus(request)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    focusListener, AudioManager.STREAM_RING,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }
        }
    }

    private fun abandonFocusLocked(appContext: Context) {
        val audioManager = appContext.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(focusListener)
            }
        }
        focusRequest = null
    }

    /** Stop whichever loop is playing (answer / decline / end / dispose). */
    fun stopLoop(context: Context) {
        synchronized(lock) { stopLoopLocked(context.applicationContext) }
    }

    /** Stop the loop only if it belongs to [callId] (notification actions). */
    fun stopLoopForCall(context: Context, callId: String?) {
        if (callId.isNullOrBlank()) return
        synchronized(lock) {
            if (loopCallId == callId) stopLoopLocked(context.applicationContext)
        }
    }

    private fun stopLoopLocked(appContext: Context? = null) {
        val player = loopPlayer
        loopPlayer = null
        loopKind = null
        loopCallId = null
        pausedByFocusLoss = false
        if (player != null) {
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
        (appContext ?: loopAppContext)?.let { abandonFocusLocked(it) }
        loopAppContext = null
    }

    // ------------------------------------------------------------ previews
    private var previewPlayer: MediaPlayer? = null
    private var previewResId: Int = 0

    /**
     * Play a tone once for the Settings preview buttons. Explicit user
     * action, so it uses the media stream and ignores the sound toggles
     * and ringer mode. [onDone] runs when playback finishes or is stopped.
     */
    fun playPreview(context: Context, resId: Int, onDone: () -> Unit) {
        val appContext = context.applicationContext
        synchronized(lock) {
            stopPreviewLocked()
            if (resId == 0) {
                onDone()
                return
            }
            val player = MediaPlayer()
            try {
                val afd = appContext.resources.openRawResourceFd(resId)
                if (afd == null) {
                    player.release()
                    onDone()
                    return
                }
                afd.use {
                    player.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                }
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                player.setOnCompletionListener {
                    synchronized(lock) { stopPreviewLocked() }
                    onDone()
                }
                player.prepare()
                player.start()
                previewPlayer = player
                previewResId = resId
            } catch (e: Exception) {
                runCatching { player.release() }
                onDone()
            }
        }
    }

    fun stopPreview() {
        synchronized(lock) { stopPreviewLocked() }
    }

    private fun stopPreviewLocked() {
        val player = previewPlayer
        previewPlayer = null
        previewResId = 0
        if (player != null) {
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
    }
}
