package com.yan.familychat

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import android.util.Log
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

data class FamilyChatConversation(
    val id: String,
    val memberIds: List<String>,
    val type: String,
    val title: String,
    val lastMessage: String,
    val lastMessageSenderId: String,
    val lastMessageAtMillis: Long = 0L
)

data class FamilyChatMessage(
    val id: String,
    val senderId: String,
    val text: String,
    val createdAtMillis: Long
)

data class FamilyChatUser(
    val uid: String,
    val username: String,
    val displayName: String
)

/**
 * Firestore data access for text conversations.
 *
 * All reads are scoped to the signed-in user or a conversation membership.
 * Security is enforced again by firestore.rules; UI filtering is not a
 * security boundary.
 */
class FirebaseChatRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    fun observeConversations(uid: String): Flow<List<FamilyChatConversation>> =
        callbackFlow {
            val registration: ListenerRegistration = db.collection("chats")
                // Avoid a composite-index dependency: filter by membership on the server,
                // then sort the small per-user result set locally.
                .whereArrayContains("memberIds", uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.e("FamilyChat", "Conversation listener failed", error)
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val conversations = snapshot?.documents.orEmpty()
                        .mapNotNull { doc -> doc.toConversation() }
                        .sortedByDescending { it.lastMessageAtMillis }
                    trySend(conversations)
                }
            awaitClose { registration.remove() }
        }

    fun observeMessages(chatId: String): Flow<List<FamilyChatMessage>> =
        callbackFlow {
            val registration = db.collection("chats").document(chatId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.e("FamilyChat", "Message listener failed", error)
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    val messages = snapshot?.documents.orEmpty().mapNotNull { doc ->
                        val senderId = doc.getString("senderId") ?: return@mapNotNull null
                        val text = doc.getString("text") ?: return@mapNotNull null
                        val timestamp = doc.getTimestamp("createdAt")
                        FamilyChatMessage(
                            id = doc.id,
                            senderId = senderId,
                            text = text,
                            createdAtMillis = timestamp?.toDate()?.time ?: 0L
                        )
                    }
                    trySend(messages)
                }
            awaitClose { registration.remove() }
        }

    fun observeUsers(): Flow<List<FamilyChatUser>> = callbackFlow {
        val registration = db.collection("users")
            .orderBy("displayName", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.e("FamilyChat", "User listener failed", error)
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val users = snapshot?.documents.orEmpty().mapNotNull { doc ->
                    val username = doc.getString("username") ?: return@mapNotNull null
                    FamilyChatUser(
                        uid = doc.id,
                        username = username,
                        displayName = doc.getString("displayName") ?: username
                    )
                }
                trySend(users)
            }
        awaitClose { registration.remove() }
    }

    suspend fun createDirectConversation(currentUid: String, otherUid: String): String {
        require(currentUid != otherUid) { "Choose another account." }
        val existing = db.collection("chats")
            .whereArrayContains("memberIds", currentUid)
            .get().await().documents.firstOrNull { doc ->
                val members = doc.get("memberIds") as? List<*>
                members?.filterIsInstance<String>()?.toSet() == setOf(currentUid, otherUid)
            }
        if (existing != null) return existing.id

        val ref = db.collection("chats").document()
        ref.set(
            mapOf(
                "memberIds" to listOf(currentUid, otherUid),
                "createdBy" to currentUid,
                "createdAt" to FieldValue.serverTimestamp(),
                "type" to "direct",
                "lastMessage" to "",
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "lastMessageSenderId" to ""
            )
        ).await()
        return ref.id
    }

    suspend fun createGroupConversation(
        currentUid: String,
        title: String,
        memberIds: List<String>
    ): String {
        val members = (memberIds + currentUid).distinct()
        require(title.isNotBlank() && title.trim().length <= 60) {
            "Group name must be 1–60 characters."
        }
        require(members.size in 2..10) { "A group must have 2–10 members." }

        val ref = db.collection("chats").document()
        ref.set(
            mapOf(
                "memberIds" to members,
                "createdBy" to currentUid,
                "createdAt" to FieldValue.serverTimestamp(),
                "type" to "group",
                "title" to title.trim(),
                "lastMessage" to "",
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "lastMessageSenderId" to ""
            )
        ).await()
        return ref.id
    }

    suspend fun sendTextMessage(chatId: String, senderId: String, rawText: String) {
        val text = rawText.trim()
        require(text.isNotEmpty()) { "Message cannot be empty." }
        require(text.length <= 4000) { "Message is too long (maximum 4,000 characters)." }

        val chatRef = db.collection("chats").document(chatId)
        val messageRef = chatRef.collection("messages").document()
        db.runBatch { batch ->
            batch.set(
                messageRef,
                mapOf(
                    "senderId" to senderId,
                    "text" to text,
                    "type" to "text",
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                chatRef,
                mapOf(
                    "lastMessage" to text,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "lastMessageSenderId" to senderId
                )
            )
        }.await()
    }

    private fun DocumentSnapshot.toConversation(): FamilyChatConversation? {
        val members = (get("memberIds") as? List<*>)?.filterIsInstance<String>()
            ?: return null
        return FamilyChatConversation(
            id = id,
            memberIds = members,
            type = getString("type") ?: "direct",
            title = getString("title") ?: "",
            lastMessage = getString("lastMessage") ?: "",
            lastMessageSenderId = getString("lastMessageSenderId") ?: "",
            lastMessageAtMillis = getTimestamp("lastMessageAt")?.toDate()?.time ?: 0L
        )
    }
}
