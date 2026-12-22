package com.yan.familychat

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.channels.awaitClose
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
    val createdAtMillis: Long = 0L
)

/**
 * Firestore stores call invitations and state. LiveKit Cloud carries all audio/video media.
 */
class FirebaseCallRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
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
        ref.set(
            mapOf(
                "chatId" to resolvedChatId,
                "callerId" to callerId,
                "calleeId" to calleeId,
                "mode" to mode,
                "status" to "ringing",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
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
        db.runTransaction { tx ->
            val snapshot = tx.get(ref)
            if (!snapshot.exists()) {
                tx.set(ref, mapOf(
                    "memberIds" to listOf(callerId, calleeId).sorted(),
                    "createdBy" to callerId,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "type" to "direct",
                    "lastMessage" to "",
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "lastMessageSenderId" to ""
                ))
            }
        }.await()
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
     * Non-blocking status update for hang-up/decline: Firestore queues the
     * write locally and syncs it when connectivity returns, so the UI can
     * close immediately instead of hanging on a network round-trip.
     */
    fun updateStatusFireAndForget(callId: String, status: String, uid: String) {
        if (status !in setOf("rejected", "ended")) return
        runCatching {
            db.collection("calls").document(callId).update(
                mapOf(
                    "status" to status,
                    "endedBy" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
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
        db.collection("calls").document(callId).update(
            mapOf(
                "status" to "active",
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun updateStatus(callId: String, status: String, uid: String) {
        require(status in setOf("rejected", "ended"))
        db.collection("calls").document(callId).update(
            mapOf(
                "status" to status,
                "endedBy" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    private fun DocumentSnapshot.toFamilyCall(): FamilyCall? {
        return FamilyCall(
            id = id,
            chatId = getString("chatId").orEmpty(),
            callerId = getString("callerId").orEmpty(),
            calleeId = getString("calleeId").orEmpty(),
            mode = getString("mode") ?: "audio",
            status = getString("status") ?: "ended",
            createdAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L
        )
    }
}