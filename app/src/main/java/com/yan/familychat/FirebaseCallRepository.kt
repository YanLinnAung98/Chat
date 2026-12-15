package com.yan.familychat

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

data class FamilyCall(
    val id: String,
    val chatId: String,
    val callerId: String,
    val calleeId: String,
    val mode: String,
    val status: String,
    val offerSdp: String = "",
    val answerSdp: String? = null,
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
        mode: String
    ): String {
        require(mode == "audio" || mode == "video")
        require(callerId != calleeId)
        val ref = db.collection("calls").document()
        ref.set(
            mapOf(
                "chatId" to chatId,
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

    fun observeIncomingCalls(uid: String): Flow<List<FamilyCall>> = callbackFlow {
        val registration: ListenerRegistration = db.collection("calls")
            .whereEqualTo("calleeId", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val now = System.currentTimeMillis()
                trySend(snapshot?.documents.orEmpty().mapNotNull { it.toFamilyCall() }
                    .filter { call ->
                        call.status == "ringing" &&
                            call.createdAtMillis > 0L &&
                            now - call.createdAtMillis in 0..120_000
                    })
            }
        awaitClose { registration.remove() }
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

    suspend fun addIceCandidate(callId: String, fromCaller: Boolean, uid: String, candidate: Map<String, Any>) {
        val collection = if (fromCaller) "callerCandidates" else "calleeCandidates"
        db.collection("calls").document(callId).collection(collection).add(
            mapOf(
                "senderId" to uid,
                "candidate" to candidate,
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    fun observeIceCandidates(callId: String, fromCaller: Boolean): Flow<List<Map<String, Any>>> = callbackFlow {
        val collection = if (fromCaller) "callerCandidates" else "calleeCandidates"
        val registration = db.collection("calls").document(callId).collection(collection)
            .addSnapshotListener { snapshot, _ ->
                trySend(snapshot?.documents.orEmpty().mapNotNull { document ->
                    document.data?.toMutableMap()?.apply { put("_id", document.id) }
                })
            }
        awaitClose { registration.remove() }
    }

    private fun DocumentSnapshot.toFamilyCall(): FamilyCall? {
        val offer = get("offer") as? Map<*, *>
        val answer = get("answer") as? Map<*, *>
        return FamilyCall(
            id = id,
            chatId = getString("chatId").orEmpty(),
            callerId = getString("callerId").orEmpty(),
            calleeId = getString("calleeId").orEmpty(),
            mode = getString("mode") ?: "audio",
            status = getString("status") ?: "ended",
            offerSdp = offer?.get("sdp") as? String ?: "",
            answerSdp = answer?.get("sdp") as? String,
            createdAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L
        )
    }
}