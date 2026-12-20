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
        // Only ringing calls matter here; limiting the query stops the listener
        // from re-reading the user's whole call history on every change.
        val registration: ListenerRegistration = db.collection("calls")
            .whereEqualTo("calleeId", uid)
            .whereEqualTo("status", "ringing")
            .limit(20)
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