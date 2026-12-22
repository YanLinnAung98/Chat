package com.yan.familychat

import android.content.Context
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

data class FamilyCall(
    val id: String,
    val chatId: String,
    val callerId: String,
    val calleeId: String,
    val mode: String,
    val status: String,
    val createdAtMillis: Long = 0L,
    // Optional call-log timestamps. Older clients never write them, so
    // they stay 0 for legacy calls and labels fall back gracefully.
    val answeredAtMillis: Long = 0L,
    val endedAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
    val endedBy: String = "",
    // Media transport marker. v0.6.0+ writes "webrtc-v1"; older clients
    // omit it, which is how a new client recognises an old-version peer.
    val transport: String = "",
    val calleeTransport: String = ""
)

/** Centered call-log entry derived from a call document. */
data class CallLogLabel(val text: String, val missed: Boolean)

internal fun burmeseDigits(text: String): String =
    text.map { ch -> if (ch in '0'..'9') "၀၁၂၃၄၅၆၇၈၉"[ch - '0'] else ch }
        .joinToString("")

private val BurmeseMonths = listOf(
    "ဇန်နဝါရီ", "ဖေဖော်ဝါရီ", "မတ်", "ဧပြီ", "မေ", "ဇွန်",
    "ဇူလိုင်", "သြဂုတ်", "စက်တင်ဘာ", "အောက်တိုဘာ", "နိုဝင်ဘာ", "ဒီဇင်ဘာ"
)

/** "၁၂ ဒီဇင်ဘာ" (plus " ၂၀၂၆" with [withYear]) in Burmese digits/month. */
internal fun burmeseDateLabel(millis: Long, withYear: Boolean = false): String {
    if (millis <= 0L) return ""
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = millis }
    val day = burmeseDigits(cal.get(java.util.Calendar.DAY_OF_MONTH).toString())
    val month = BurmeseMonths[cal.get(java.util.Calendar.MONTH)]
    val base = "$day $month"
    return if (withYear) {
        base + " " + burmeseDigits(cal.get(java.util.Calendar.YEAR).toString())
    } else base
}

private fun formatCallDuration(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    val raw = if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%d:%02d".format(minutes, seconds)
    return burmeseDigits(raw)
}

private fun callModeLabel(mode: String): String =
    if (mode == "video") "Video ခေါ်ဆိုမှု" else "အသံခေါ်ဆိုမှု"

/**
 * Viewer-relative label for a finished call, or null while it is still
 * ringing/active. A ringing call older than the 120s ring window is
 * shown as missed/no-answer even if nobody wrote the terminal status
 * (e.g. the caller's app was killed mid-ring).
 */
fun callLogLabel(
    call: FamilyCall,
    viewerUid: String,
    nowMillis: Long = System.currentTimeMillis()
): CallLogLabel? {
    val outgoing = call.callerId == viewerUid
    val endedAt = call.endedAtMillis.takeIf { it > 0L } ?: call.updatedAtMillis
    val ringMillis = endedAt - call.createdAtMillis
    return when (call.status) {
        "rejected" -> CallLogLabel(
            if (outgoing) "ငြင်းပယ်ခံရသည်" else "ငြင်းပယ်ခဲ့သည်",
            missed = false
        )
        "ended" -> when {
            call.answeredAtMillis > 0L -> CallLogLabel(
                (if (outgoing) "အထွက် " else "အဝင် ") + callModeLabel(call.mode) +
                    " • " + formatCallDuration(endedAt - call.answeredAtMillis),
                missed = false
            )
            // Legacy call (no answeredAt) that lasted past the ring
            // timeout: it almost certainly connected, but the talk time
            // is unknowable, so say so neutrally instead of guessing.
            ringMillis > 55_000L -> CallLogLabel("ခေါ်ဆိုမှု ပြီးဆုံးသည်", missed = false)
            outgoing && ringMillis >= 40_000L -> CallLogLabel("ဖုန်းမကိုင်", missed = true)
            outgoing -> CallLogLabel("ပယ်ဖျက်ခဲ့သော ခေါ်ဆိုမှု", missed = false)
            else -> CallLogLabel("လွတ်သွားသော ခေါ်ဆိုမှု", missed = true)
        }
        "ringing" -> if (call.createdAtMillis > 0L && nowMillis - call.createdAtMillis > 120_000L) {
            CallLogLabel(
                if (outgoing) "ဖုန်းမကိုင်" else "လွတ်သွားသော ခေါ်ဆိုမှု",
                missed = true
            )
        } else null
        else -> null
    }
}

/**
 * Neutral chat-list preview for a call that just reached [terminalStatus].
 * The phone/video emoji prefix also lets the in-app message chime tell a
 * call preview apart from a real message.
 */
internal fun callPreviewLabel(
    call: FamilyCall,
    terminalStatus: String,
    nowMillis: Long = System.currentTimeMillis()
): String {
    val icon = if (call.mode == "video") "📹" else "📞"
    val ringMillis = nowMillis - call.createdAtMillis
    val text = when {
        terminalStatus == "rejected" -> "ငြင်းပယ်ခဲ့သော " + callModeLabel(call.mode)
        call.answeredAtMillis > 0L -> callModeLabel(call.mode) + " • " +
            formatCallDuration(nowMillis - call.answeredAtMillis)
        ringMillis > 55_000L -> callModeLabel(call.mode) + " ပြီးဆုံးသည်"
        ringMillis >= 40_000L -> "ဖုန်းမကိုင်"
        else -> "ပယ်ဖျက်ခဲ့သော ခေါ်ဆိုမှု"
    }
    return "$icon $text"
}

/**
 * Firestore stores call invitations, state and WebRTC signaling
 * (offer/answer/ICE candidates). Audio/video media flows peer-to-peer
 * between the two devices, relayed by Cloudflare TURN only when a direct
 * path is impossible — no LiveKit Cloud, so no VPN is needed.
 */
class FirebaseCallRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    companion object {
        // UIDs already swept in this process, so repeated sign-in syncs do
        // not re-query; the per-device notified-set below dedupes across
        // process restarts.
        private val sweptUids = mutableSetOf<String>()

        /**
         * Fire-and-forget launch sweep, hooked from
         * [FcmTokenRepository.syncCurrentDevice] (the existing
         * sign-in/launch path) so no MainActivity change is needed.
         * Runs at most once per UID per process.
         */
        fun sweepMissedIncomingCallsInBackground(context: Context, uid: String) {
            synchronized(sweptUids) {
                if (!sweptUids.add(uid)) return
            }
            val appContext = context.applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                runCatching {
                    FirebaseCallRepository().sweepMissedIncomingCalls(appContext, uid)
                }
            }
        }
    }

    suspend fun createOutgoingCall(
        chatId: String,
        callerId: String,
        calleeId: String,
        mode: String,
        callId: String? = null
    ): String {
        require(mode == "audio" || mode == "video")
        require(callerId != calleeId)
        // Rules only allow a call whose chatId points at a direct chat with
        // exactly these two members. A legacy duplicate chat doc (missing
        // type, duplicated/extra memberIds) makes the create fail with
        // PERMISSION_DENIED even though messaging that chat works, so
        // resolve a canonical direct chat first and call through it.
        val resolvedChatId = resolveDirectChatId(chatId, callerId, calleeId)
        // A caller-supplied id (kept in rememberSaveable by the call screen)
        // makes creation idempotent across rotation/process recreation: the
        // same document is reused instead of ringing the peer twice.
        val ref = if (callId.isNullOrBlank()) db.collection("calls").document()
        else db.collection("calls").document(callId)
        if (!callId.isNullOrBlank() && runCatching { ref.get().await().exists() }.getOrDefault(false)) {
            return ref.id
        }
        val base = mapOf<String, Any>(
            "chatId" to resolvedChatId,
            "callerId" to callerId,
            "calleeId" to calleeId,
            "mode" to mode,
            "status" to "ringing",
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            ref.set(base + ("transport" to "webrtc-v1")).await()
        } catch (e: Exception) {
            // Rules without the transport whitelist (not yet published):
            // create with the legacy field set so the call still rings.
            // Signaling will still need the new rules; the call screen
            // reports that stage clearly instead of failing silently.
            if (!isPermissionDenied(e)) throw e
            ref.set(base).await()
        }
        return ref.id
    }

    private suspend fun resolveDirectChatId(chatId: String, callerId: String, calleeId: String): String {
        val pair = setOf(callerId, calleeId)
        fun isCanonical(data: Map<String, Any?>?): Boolean {
            if (data == null || data["type"] != "direct") return false
            val members = (data["memberIds"] as? List<*>)?.filterIsInstance<String>() ?: return false
            return members.size == 2 && members.toSet() == pair
        }
        val current = runCatching {
            db.collection("chats").document(chatId).get().await()
        }.getOrNull()
        if (current != null && current.exists() && isCanonical(current.data)) return chatId
        // Look for another existing canonical direct chat for this pair.
        val existing = runCatching {
            db.collection("chats").whereArrayContains("memberIds", callerId).get().await()
                .documents.firstOrNull { isCanonical(it.data) }
        }.getOrNull()
        if (existing != null) return existing.id
        // Create the deterministic direct chat (same shape as
        // createDirectConversation) so the call create passes rules.
        val canonicalId = "direct_" + listOf(callerId, calleeId).sorted().joinToString("_")
        val ref = db.collection("chats").document(canonicalId)
        PublishedRulesCompat.withLastMessageId { includeId ->
            db.runTransaction { tx ->
                val snapshot = tx.get(ref)
                if (!snapshot.exists()) {
                    val data = mutableMapOf<String, Any>(
                        "memberIds" to listOf(callerId, calleeId).sorted(),
                        "createdBy" to callerId,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "type" to "direct",
                        "lastMessage" to "",
                        "lastMessageAt" to FieldValue.serverTimestamp(),
                        "lastMessageSenderId" to ""
                    )
                    if (includeId) data["lastMessageId"] = ""
                    tx.set(ref, data)
                }
            }.await()
        }
        return canonicalId
    }

    fun observeIncomingCalls(uid: String): Flow<List<FamilyCall>> = callbackFlow {
        // Newest ringing call first, capped, so stale ringing documents can
        // never crowd out a fresh call. The ordered query needs a composite
        // index (calleeId + status + createdAt); until that index exists in
        // Firestore the listener errors, so fall back once to the unordered
        // query and sort client-side instead of showing no calls at all.
        var registration: ListenerRegistration? = null
        var fellBack = false
        fun emit(snapshot: com.google.firebase.firestore.QuerySnapshot?) {
            val now = System.currentTimeMillis()
            trySend(snapshot?.documents.orEmpty().mapNotNull { it.toFamilyCall() }
                .filter { call ->
                    call.status == "ringing" &&
                        call.createdAtMillis > 0L &&
                        now - call.createdAtMillis in 0..120_000
                }
                .sortedByDescending { it.createdAtMillis })
        }
        fun listen(ordered: Boolean) {
            var query = db.collection("calls")
                .whereEqualTo("calleeId", uid)
                .whereEqualTo("status", "ringing")
            if (ordered) query = query.orderBy("createdAt", Query.Direction.DESCENDING)
            registration = query.limit(if (ordered) 20 else 50).addSnapshotListener { snapshot, error ->
                if (error != null) {
                    if (ordered && !fellBack) {
                        fellBack = true
                        registration?.remove()
                        listen(ordered = false)
                    } else {
                        trySend(emptyList())
                    }
                    return@addSnapshotListener
                }
                emit(snapshot)
            }
        }
        listen(ordered = true)
        awaitClose { registration?.remove() }
    }.distinctUntilChanged()

    /**
     * Call-log entries for the direct thread with [peerId]: every call
     * between the two users, either direction, oldest first. Queried by
     * participant pair (not chatId) so calls placed through a canonical
     * duplicate chat still appear in the thread the user is reading, and
     * so the list rule (participant only) is satisfied by the query
     * constraints. Ordered queries need composite indexes
     * (callerId+calleeId+createdAt and the reverse, in
     * firestore.indexes.json); until they exist, fall back to unordered
     * equality queries sorted client-side.
     */
    fun observeCallLog(uid: String, peerId: String): Flow<List<FamilyCall>> = callbackFlow {
        var outgoing: List<FamilyCall> = emptyList()
        var incoming: List<FamilyCall> = emptyList()
        val registrations = mutableListOf<ListenerRegistration>()
        fun emit() {
            trySend(
                (outgoing + incoming).distinctBy { it.id }
                    .sortedBy { it.createdAtMillis }
            )
        }
        fun listen(callerId: String, calleeId: String, isOutgoing: Boolean) {
            var fellBack = false
            var registration: ListenerRegistration? = null
            fun start(ordered: Boolean) {
                var query = db.collection("calls")
                    .whereEqualTo("callerId", callerId)
                    .whereEqualTo("calleeId", calleeId)
                if (ordered) query = query.orderBy("createdAt", Query.Direction.DESCENDING)
                registration = query.limit(if (ordered) 100 else 200)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) {
                            if (ordered && !fellBack) {
                                fellBack = true
                                registration?.remove()
                                start(ordered = false)
                            }
                            return@addSnapshotListener
                        }
                        val calls = snapshot?.documents.orEmpty()
                            .mapNotNull { it.toFamilyCall() }
                        if (isOutgoing) outgoing = calls else incoming = calls
                        emit()
                    }
                registration?.let { registrations += it }
            }
            start(ordered = true)
        }
        listen(callerId = uid, calleeId = peerId, isOutgoing = true)
        listen(callerId = peerId, calleeId = uid, isOutgoing = false)
        awaitClose { registrations.forEach { it.remove() } }
    }.distinctUntilChanged()

    /**
     * One-shot status read for the ring-timeout receiver, which must know
     * whether the call is still ringing before showing a missed-call alert.
     * Prefers the server (a caller-cancel may not be in the local cache yet);
     * falls back to the cache when the server is unreachable. Returns null
     * when the status cannot be determined or the call does not exist.
     */
    suspend fun fetchStatus(callId: String): String? {
        val ref = db.collection("calls").document(callId)
        val server = runCatching {
            withTimeoutOrNull(5_000) { ref.get(Source.SERVER).await() }
        }.getOrNull()
        if (server != null) {
            return if (server.exists()) server.getString("status") else null
        }
        val cached = runCatching { ref.get(Source.CACHE).await() }.getOrNull()
        return cached?.takeIf { it.exists() }?.getString("status")
    }

    /**
     * Startup sweep: end this user's own outgoing calls still stuck in
     * "ringing" for over two minutes (app killed mid-ring, peer never
     * answered). Best-effort; failures are ignored.
     */
    suspend fun endStaleOutgoingCalls(uid: String) {
        val snapshot = runCatching {
            db.collection("calls")
                .whereEqualTo("callerId", uid)
                .whereEqualTo("status", "ringing")
                .limit(20)
                .get().await()
        }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        snapshot.documents.mapNotNull { it.toFamilyCall() }
            .filter { it.createdAtMillis > 0L && now - it.createdAtMillis > 120_000 }
            .forEach { call -> runCatching { updateStatus(call.id, "ended", uid) } }
    }

    /**
     * Launch sweep for incoming calls this user never saw ring: still
     * "ringing" past the 120s ring window (phone off / app killed / push
     * missed, and the caller never wrote a terminal status). Each such
     * call gets one missed-call notification (only when under 24h old,
     * call notifications are on, and this device has not already reported
     * it) and is then ended so it stops haunting the ringing query and
     * the call log shows it as missed. The status is re-checked against
     * the server before notifying, so a call answered/rejected on another
     * device in the meantime never produces a false missed alert.
     * Best-effort; returns how many missed alerts were shown.
     */
    suspend fun sweepMissedIncomingCalls(context: Context, uid: String): Int {
        val snapshot = runCatching {
            withTimeoutOrNull(10_000) {
                db.collection("calls")
                    .whereEqualTo("calleeId", uid)
                    .whereEqualTo("status", "ringing")
                    .limit(50)
                    .get().await()
            }
        }.getOrNull() ?: return 0
        val now = System.currentTimeMillis()
        val stale = snapshot.documents.mapNotNull { it.toFamilyCall() }
            .filter { it.createdAtMillis > 0L && now - it.createdAtMillis > 120_000 }
        if (stale.isEmpty()) return 0
        val prefs = context.getSharedPreferences("missed_call_sweep", Context.MODE_PRIVATE)
        val notified = prefs.getStringSet("notified_ids", emptySet())?.toMutableSet()
            ?: mutableSetOf()
        val callNotificationsOn = context
            .getSharedPreferences("family_chat_settings", Context.MODE_PRIVATE)
            .getBoolean("call_notifications", true)
        var shown = 0
        for (call in stale) {
            val ageMs = now - call.createdAtMillis
            if (callNotificationsOn && ageMs <= 24 * 60 * 60 * 1000L &&
                call.id !in notified && fetchStatus(call.id) == "ringing"
            ) {
                val callerName = runCatching {
                    withTimeoutOrNull(5_000) {
                        db.collection("users").document(call.callerId).get().await()
                    }?.getString("displayName")?.take(60)?.takeIf { it.isNotBlank() }
                }.getOrNull() ?: "Family Chat member"
                CallNotifications.showMissed(context, call.id, call.mode, callerName)
                notified += call.id
                shown++
            }
            runCatching { updateStatus(call.id, "ended", uid) }
        }
        // Bound the dedupe set; ended calls leave the ringing query anyway.
        val kept = if (notified.size > 200) {
            notified.intersect(stale.map { it.id }.toSet())
        } else notified
        prefs.edit().putStringSet("notified_ids", kept).apply()
        return shown
    }

    /**
     * Non-blocking status update for hang-up/decline: Firestore queues the
     * write locally and syncs it when connectivity returns, so the UI can
     * close immediately instead of hanging on a network round-trip.
     */
    fun updateStatusFireAndForget(callId: String, status: String, uid: String) {
        if (status !in setOf("rejected", "ended")) return
        val ref = db.collection("calls").document(callId)
        // Queue the status write synchronously: a broadcast receiver's
        // process may be killed as soon as it returns, and Firestore's
        // offline queue is what makes the decline/hang-up survive that.
        runCatching {
            ref.update(
                mapOf(
                    "status" to status,
                    "endedBy" to uid,
                    "endedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).addOnFailureListener {
                // Rules without the endedAt whitelist (not yet deployed):
                // retry with the legacy field set so the call still ends.
                runCatching {
                    ref.update(
                        mapOf(
                            "status" to status,
                            "endedBy" to uid,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
        }
        // Best-effort chat-list preview refresh.
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val call = withTimeoutOrNull(3_000) {
                    runCatching { ref.get().await() }.getOrNull()
                }?.takeIf { it.exists() }?.toFamilyCall() ?: return@launch
                if (call.chatId.isBlank()) return@launch
                PublishedRulesCompat.withLastMessageId { includeId ->
                    val preview = mutableMapOf<String, Any>(
                        "lastMessage" to callPreviewLabel(call, status),
                        "lastMessageAt" to FieldValue.serverTimestamp(),
                        "lastMessageSenderId" to uid
                    )
                    // Call previews have no message; clear the id so
                    // editing that older message cannot overwrite this.
                    if (includeId) preview["lastMessageId"] = ""
                    db.collection("chats").document(call.chatId)
                        .update(preview).await()
                }
            }
        }
    }

    /**
     * Write a terminal status (with endedAt for the call log) and refresh
     * the chat-list preview to the call label. The call document is read
     * first (short timeout so an offline hang-up still queues promptly);
     * if it is already terminal, another participant's write won and this
     * one is skipped so the preview is not rewritten.
     */
    private suspend fun terminalUpdate(callId: String, status: String, uid: String) {
        val ref = db.collection("calls").document(callId)
        val call = withTimeoutOrNull(2_000) {
            runCatching { ref.get().await() }.getOrNull()
        }?.takeIf { it.exists() }?.toFamilyCall()
        if (call != null && call.status !in setOf("ringing", "active")) return
        try {
            ref.update(
                mapOf(
                    "status" to status,
                    "endedBy" to uid,
                    "endedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: Exception) {
            // Rules without the endedAt whitelist: legacy field set.
            ref.update(
                mapOf(
                    "status" to status,
                    "endedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
        if (call != null && call.chatId.isNotBlank()) {
            runCatching {
                PublishedRulesCompat.withLastMessageId { includeId ->
                    val preview = mutableMapOf<String, Any>(
                        "lastMessage" to callPreviewLabel(call, status),
                        "lastMessageAt" to FieldValue.serverTimestamp(),
                        "lastMessageSenderId" to uid
                    )
                    // Call previews have no message; clear the id so
                    // editing that older message cannot overwrite this.
                    if (includeId) preview["lastMessageId"] = ""
                    db.collection("chats").document(call.chatId)
                        .update(preview).await()
                }
            }
        }
    }

    fun observeCall(callId: String): Flow<FamilyCall?> = callbackFlow {
        val registration = db.collection("calls").document(callId)
            .addSnapshotListener { snapshot, _ ->
                trySend(snapshot?.takeIf { it.exists() }?.toFamilyCall())
            }
        awaitClose { registration.remove() }
    }

    suspend fun acceptCall(callId: String) {
        val ref = db.collection("calls").document(callId)
        // Fallback chain for rules that are not published yet: full field
        // set, then answeredAt only, then the legacy set. Each denied
        // update wrote nothing, so retrying can never double-accept.
        val attempts = listOf(
            mapOf<String, Any>(
                "status" to "active",
                // Talk-time start for the call-log duration.
                "answeredAt" to FieldValue.serverTimestamp(),
                // Lets the caller tell a v0.6.0+ callee from an old one.
                "calleeTransport" to "webrtc-v1",
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            mapOf<String, Any>(
                "status" to "active",
                "answeredAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            mapOf<String, Any>(
                "status" to "active",
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        var lastError: Exception? = null
        for (attempt in attempts) {
            try {
                ref.update(attempt).await()
                return
            } catch (e: Exception) {
                if (!isPermissionDenied(e)) throw e
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("accept failed")
    }

    private fun isPermissionDenied(e: Exception): Boolean =
        e is com.google.firebase.firestore.FirebaseFirestoreException &&
            e.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED

    suspend fun updateStatus(callId: String, status: String, uid: String) {
        require(status in setOf("rejected", "ended"))
        terminalUpdate(callId, status, uid)
    }

    private fun DocumentSnapshot.toFamilyCall(): FamilyCall? {
        return FamilyCall(
            id = id,
            chatId = getString("chatId").orEmpty(),
            callerId = getString("callerId").orEmpty(),
            calleeId = getString("calleeId").orEmpty(),
            mode = getString("mode") ?: "audio",
            status = getString("status") ?: "ended",
            createdAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
            answeredAtMillis = getTimestamp("answeredAt")?.toDate()?.time ?: 0L,
            endedAtMillis = getTimestamp("endedAt")?.toDate()?.time ?: 0L,
            updatedAtMillis = getTimestamp("updatedAt")?.toDate()?.time ?: 0L,
            endedBy = getString("endedBy").orEmpty(),
            transport = getString("transport").orEmpty(),
            calleeTransport = getString("calleeTransport").orEmpty()
        )
    }
}