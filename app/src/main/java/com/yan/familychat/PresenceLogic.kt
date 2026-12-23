package com.yan.familychat

/**
 * Pure presence time logic (v0.7.2), shared by the UI and unit tests.
 *
 * `lastSeenAt` is a Firestore server timestamp, so judging it against
 * the raw device clock breaks on phones whose clock is skewed: a fast
 * clock makes everyone look offline, a slow clock keeps them "online"
 * too long. The heartbeat therefore estimates
 * `offset = serverLastSeenAt - deviceNow` (see
 * [FirebaseChatRepository.writePresence]) and every online/last-seen
 * judgement uses `serverNow = deviceNow + offset`. Before the first
 * estimate (or while last-seen is hidden) the offset stays at its last
 * known value, initially 0.
 */

/** Presence docs (uid -> lastSeenAt server millis) + read-denied flag. */
data class PresenceSnapshot(
    val byUid: Map<String, Long>,
    val denied: Boolean
)

/** Offsets larger than this are treated as corrupt and ignored. */
internal const val MAX_SERVER_OFFSET_MILLIS: Long = 24L * 60 * 60 * 1000

/**
 * Estimated `serverNow - deviceNow` from one heartbeat read-back, or
 * null when the offset is absurd (>24h either way) and must be ignored.
 * Includes read-back latency, so it is approximate by design.
 */
internal fun estimateServerOffsetMillis(serverMillis: Long, deviceNowMillis: Long): Long? {
    if (serverMillis <= 0L) return null
    val offset = serverMillis - deviceNowMillis
    return if (offset in -MAX_SERVER_OFFSET_MILLIS..MAX_SERVER_OFFSET_MILLIS) offset else null
}

/** Online = heartbeat within the last two minutes (60s heartbeat). */
internal fun isOnlineNow(lastSeenMillis: Long, serverNowMillis: Long): Boolean =
    lastSeenMillis > 0L && serverNowMillis - lastSeenMillis in -60_000..120_000
