package com.yan.familychat

/**
 * Process-wide UI state that non-Compose components (the FCM service) need to
 * read. Updated from MainActivity lifecycle callbacks and the chat/call
 * screens; all fields are volatile because FCM callbacks run on a binder
 * thread while the UI writes from the main thread.
 */
object AppForegroundState {
    /** True while MainActivity is resumed (app in foreground). */
    @Volatile
    var isForeground: Boolean = false

    /** Chat currently open on screen, or null when no chat is open. */
    @Volatile
    var activeChatId: String? = null

    /** True while a call screen (outgoing or accepted incoming) is showing. */
    @Volatile
    var inCall: Boolean = false

    /**
     * Firestore id of the call currently on the call screen, or null.
     * Set/cleared together with [inCall] by the call screen. Lets the FCM
     * busy-reject tell "a second call while busy" apart from a duplicate
     * delivery for the call already in progress, and lets the ongoing-call
     * notification's End action know which call to end.
     */
    @Volatile
    var activeCallId: String? = null
}
