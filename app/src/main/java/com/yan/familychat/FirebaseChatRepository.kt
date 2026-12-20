package com.yan.familychat

import android.util.Log
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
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
    val createdAtMillis: Long,
    val replyToMessageId: String = "",
    val replyToText: String = "",
    val reactions: Map<String, String> = emptyMap(),
    val deliveredTo: List<String> = emptyList(),
    val seenBy: List<String> = emptyList()
)

data class FamilyChatUser(
    val uid: String,
    val username: String,
    val displayName: String,
    val photoUrl: String = "",
    val bio: String = "",
    val status: String = ""
)

/** Loading / ready / failed wrapper so screens can tell "still loading"
 *  apart from "genuinely empty" and from a listener failure. */
sealed interface LoadResult<out T> {
    object Loading : LoadResult<Nothing>
    data class Ready<T>(val value: T) : LoadResult<T>
    data class Failed(val message: String) : LoadResult<Nothing>
}

class FirebaseChatRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    fun observeConversations(uid: String): Flow<List<FamilyChatConversation>> =
        observeConversationsResult(uid).mapNotNull { (it as? LoadResult.Ready)?.value }

    fun observeConversationsResult(uid: String): Flow<LoadResult<List<FamilyChatConversation>>> = callbackFlow {
        trySend(LoadResult.Loading)
        var chats: List<FamilyChatConversation> = emptyList()
        var hidden: Set<String> = emptySet()
        var chatsLoaded = false
        var hiddenLoaded = false
        fun emit() {
            // Both listeners must deliver their first snapshot before rendering.
            // Otherwise a hidden row can briefly flash before hiddenChats loads.
            if (!chatsLoaded || !hiddenLoaded) return
            val visible = chats.groupBy { conversation ->
                    if (conversation.type == "direct") {
                        "direct:" + conversation.memberIds.sorted().joinToString(":")
                    } else {
                        "group:" + conversation.id
                    }
                }
                .values
                .mapNotNull { duplicates ->
                    // A direct conversation can have legacy duplicate documents. Hiding
                    // any one of them must hide the whole logical conversation, otherwise
                    // the next duplicate is selected and the row appears to come back.
                    if (duplicates.any { it.id in hidden }) null
                    else duplicates.sortedWith(
                        compareByDescending<FamilyChatConversation> { it.lastMessage.isNotBlank() }
                            .thenByDescending { it.lastMessageAtMillis }
                    ).firstOrNull()
                }
                .sortedByDescending { it.lastMessageAtMillis }
            trySend(LoadResult.Ready(visible))
        }
        val chatsListener = db.collection("chats")
            .whereArrayContains("memberIds", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    // Keep the last known list during transient listener failures;
                    // only surface an error when nothing has loaded yet.
                    Log.e("FamilyChat", "Conversation listener failed", error)
                    if (!chatsLoaded || !hiddenLoaded) {
                        trySend(LoadResult.Failed("Chat စာရင်းကို ဖွင့်၍မရပါ။ အင်တာနက်ချိတ်ဆက်မှုကို စစ်ဆေးပါ။"))
                    }
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                chats = snapshot.documents.mapNotNull { it.toConversation() }
                chatsLoaded = true
                emit()
            }
        val hiddenListener = db.collection("users").document(uid).collection("hiddenChats")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    // Do not replace the last known hidden set on a transient error.
                    Log.e("FamilyChat", "Hidden chat listener failed", error)
                    if (!chatsLoaded || !hiddenLoaded) {
                        trySend(LoadResult.Failed("Chat စာရင်းကို ဖွင့်၍မရပါ။ အင်တာနက်ချိတ်ဆက်မှုကို စစ်ဆေးပါ။"))
                    }
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                hidden = snapshot.documents.map { it.id }.toSet()
                hiddenLoaded = true
                emit()
            }
        awaitClose { chatsListener.remove(); hiddenListener.remove() }
    }

    /**
     * Latest [limit] messages, oldest first. The chat screen raises the limit
     * to page in older history instead of loading the whole conversation.
     */
    fun observeMessages(chatId: String, limit: Long = 100): Flow<List<FamilyChatMessage>> =
        observeMessagesResult(chatId, limit).mapNotNull { (it as? LoadResult.Ready)?.value }

    fun observeMessagesResult(chatId: String, limit: Long = 100): Flow<LoadResult<List<FamilyChatMessage>>> = callbackFlow {
        trySend(LoadResult.Loading)
        var emitted = false
        val registration = db.collection("chats").document(chatId)
            .collection("messages").orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(limit)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    // Keep the last rendered messages during transient network/rules errors;
                    // only surface an error when nothing has loaded yet.
                    Log.e("FamilyChat", "Message listener failed", error)
                    if (!emitted) {
                        trySend(LoadResult.Failed("Message များကို ဖွင့်၍မရပါ။ အင်တာနက်ချိတ်ဆက်မှုကို စစ်ဆေးပါ။"))
                    }
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                emitted = true
                trySend(LoadResult.Ready(snapshot.documents.mapNotNull { it.toMessage() }.reversed()))
            }
        awaitClose { registration.remove() }
    }

    fun observeRecentMessages(chatId: String): Flow<List<FamilyChatMessage>> = callbackFlow {
        val registration = db.collection("chats").document(chatId).collection("messages")
            .orderBy("createdAt", Query.Direction.DESCENDING).limit(40)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    // Preserve the latest receipt window if Firestore briefly disconnects.
                    Log.e("FamilyChat", "Recent message listener failed", error)
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                trySend(snapshot.documents.mapNotNull { it.toMessage() })
            }
        awaitClose { registration.remove() }
    }

    fun observeTyping(chatId: String): Flow<List<String>> = callbackFlow {
        var latestTypingDocs: List<DocumentSnapshot> = emptyList()
        fun emitActiveTyping() {
            val now = System.currentTimeMillis()
            val active = latestTypingDocs.filter { doc ->
                val updatedAt = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                now - updatedAt in 0..10_000
            }.map { it.id }
            trySend(active)
        }
        val registration = db.collection("chats").document(chatId).collection("typing")
            .whereEqualTo("isTyping", true)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.e("FamilyChat", "Typing listener failed", error)
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                latestTypingDocs = snapshot.documents
                emitActiveTyping()
            }
        // Firestore emits only when a document changes. Re-evaluate expiry locally
        // so a stopped typist disappears even when no further write arrives.
        val expiryTicker = launch {
            while (true) {
                delay(1_000)
                emitActiveTyping()
            }
        }
        awaitClose {
            expiryTicker.cancel()
            registration.remove()
        }
    }

    fun observeUsers(): Flow<List<FamilyChatUser>> =
        observeUsersResult().mapNotNull { (it as? LoadResult.Ready)?.value }

    fun observeUsersResult(): Flow<LoadResult<List<FamilyChatUser>>> = callbackFlow {
        trySend(LoadResult.Loading)
        var emitted = false
        val registration = db.collection("users")
            .orderBy("displayName", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.e("FamilyChat", "User listener failed", error)
                    if (!emitted) {
                        trySend(LoadResult.Failed("မိသားစုဝင်စာရင်းကို ဖွင့်၍မရပါ။ အင်တာနက်ချိတ်ဆက်မှုကို စစ်ဆေးပါ။"))
                    }
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                emitted = true
                trySend(LoadResult.Ready(snapshot.documents.mapNotNull { doc ->
                    val username = doc.getString("username") ?: return@mapNotNull null
                    FamilyChatUser(
                        uid = doc.id,
                        username = username,
                        displayName = doc.getString("displayName") ?: username,
                        photoUrl = doc.getString("photoUrl") ?: "",
                        bio = doc.getString("bio") ?: "",
                        status = doc.getString("status") ?: ""
                    )
                }))
            }
        awaitClose { registration.remove() }
    }

    suspend fun createDirectConversation(currentUid: String, otherUid: String): String {
        require(currentUid != otherUid) { "Choose another account." }
        val members = setOf(currentUid, otherUid)
        val matchingChats = db.collection("chats").whereArrayContains("memberIds", currentUid)
            .get().await().documents
            .filter { doc ->
                doc.getString("type") == "direct" &&
                    (doc.get("memberIds") as? List<*>)?.filterIsInstance<String>()?.toSet() == members
            }
            .sortedWith(compareByDescending<DocumentSnapshot> {
                (it.getString("lastMessage") ?: "").isNotBlank()
            }.thenByDescending {
                it.getTimestamp("lastMessageAt")?.toDate()?.time ?: 0L
            })

        val existing = matchingChats.firstOrNull()
        val chatId = existing?.id ?: "direct_" + listOf(currentUid, otherUid).sorted().joinToString("_")
        if (existing == null) {
            val ref = db.collection("chats").document(chatId)
            db.runTransaction { tx ->
                val snapshot = tx.get(ref)
                if (!snapshot.exists()) {
                    tx.set(ref, mapOf(
                        "memberIds" to listOf(currentUid, otherUid).sorted(),
                        "createdBy" to currentUid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "type" to "direct",
                        "lastMessage" to "",
                        "lastMessageAt" to FieldValue.serverTimestamp(),
                        "lastMessageSenderId" to ""
                    ))
                }
            }.await()
        }
        // Restore every legacy duplicate for this same pair. The list observer hides
        // duplicates as one logical conversation, so clearing only the selected ID
        // could otherwise leave the conversation permanently hidden.
        val hiddenRefs = db.collection("users").document(currentUid).collection("hiddenChats")
        val unhideBatch = db.batch()
        (matchingChats.map { it.id } + chatId).distinct().forEach { id ->
            unhideBatch.delete(hiddenRefs.document(id))
        }
        unhideBatch.commit().await()
        return chatId
    }

    suspend fun removeConversationForMe(uid: String, chatId: String) {
        val chatSnapshot = db.collection("chats").document(chatId).get().await()
        val memberIds = (chatSnapshot.get("memberIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
        val isDirect = chatSnapshot.getString("type") == "direct" && uid in memberIds
        val idsToHide = if (isDirect) {
            db.collection("chats").whereArrayContains("memberIds", uid).get().await().documents
                .filter { doc ->
                    doc.getString("type") == "direct" &&
                        (doc.get("memberIds") as? List<*>)?.filterIsInstance<String>()?.toSet() == memberIds.toSet()
                }.map { it.id }
        } else listOf(chatId)

        val hiddenRefs = db.collection("users").document(uid).collection("hiddenChats")
        idsToHide.distinct().chunked(450).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { id ->
                batch.set(hiddenRefs.document(id), mapOf("hiddenAt" to FieldValue.serverTimestamp()))
            }
            batch.commit().await()
        }
    }

    suspend fun createGroupConversation(currentUid: String, title: String, memberIds: List<String>): String {
        val members = (memberIds + currentUid).distinct()
        require(title.isNotBlank() && title.trim().length <= 60) { "Group name must be 1–60 characters." }
        require(members.size in 2..10) { "A group must have 2–10 members." }
        val ref = db.collection("chats").document()
        ref.set(mapOf(
            "memberIds" to members,
            "createdBy" to currentUid,
            "createdAt" to FieldValue.serverTimestamp(),
            "type" to "group",
            "title" to title.trim(),
            "lastMessage" to "",
            "lastMessageAt" to FieldValue.serverTimestamp(),
            "lastMessageSenderId" to ""
        )).await()
        return ref.id
    }

    suspend fun sendTextMessage(
        chatId: String,
        senderId: String,
        rawText: String,
        replyToMessageId: String = "",
        replyToText: String = ""
    ) {
        val text = rawText.trim()
        require(text.isNotEmpty()) { "Message cannot be empty." }
        require(text.length <= 4000) { "Message is too long (maximum 4,000 characters)." }
        val chatRef = db.collection("chats").document(chatId)
        val messageRef = chatRef.collection("messages").document()
        val data = mutableMapOf<String, Any>(
            "senderId" to senderId,
            "text" to text,
            "type" to "text",
            "createdAt" to FieldValue.serverTimestamp(),
            "deliveredTo" to listOf(senderId),
            "seenBy" to listOf(senderId)
        )
        if (replyToMessageId.isNotBlank()) {
            data["replyToMessageId"] = replyToMessageId
            data["replyToText"] = replyToText.take(500)
        }
        db.runBatch { batch ->
            batch.set(messageRef, data)
            batch.update(chatRef, mapOf(
                "lastMessage" to text,
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "lastMessageSenderId" to senderId
            ))
        }.await()
        runCatching { MessageNotificationRepository.notifyMessage(chatId, messageRef.id) }
    }

    suspend fun setTyping(chatId: String, uid: String, typing: Boolean) {
        db.collection("chats").document(chatId).collection("typing").document(uid)
            .set(mapOf("uid" to uid, "isTyping" to typing, "updatedAt" to FieldValue.serverTimestamp()))
            .await()
    }

    suspend fun markDelivered(chatId: String, messageIds: List<String>, uid: String) {
        if (messageIds.isEmpty()) return
        val collection = db.collection("chats").document(chatId).collection("messages")
        messageIds.chunked(450).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { id ->
                batch.update(collection.document(id), "deliveredTo", FieldValue.arrayUnion(uid))
            }
            batch.commit().await()
        }
    }

    suspend fun markSeen(chatId: String, messageIds: List<String>, uid: String) {
        if (messageIds.isEmpty()) return
        val collection = db.collection("chats").document(chatId).collection("messages")
        messageIds.chunked(450).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { id ->
                batch.update(collection.document(id), mapOf(
                    "seenBy" to FieldValue.arrayUnion(uid),
                    "deliveredTo" to FieldValue.arrayUnion(uid)
                ))
            }
            batch.commit().await()
        }
    }

    suspend fun setReaction(chatId: String, messageId: String, uid: String, emoji: String?) {
        val ref = db.collection("chats").document(chatId).collection("messages").document(messageId)
        val reactionValue: Any = emoji ?: FieldValue.delete()
        ref.update(mapOf<String, Any>("reactions.$uid" to reactionValue)).await()
    }

    private fun DocumentSnapshot.toMessage(): FamilyChatMessage? {
        val senderId = getString("senderId") ?: return null
        val text = getString("text") ?: return null
        return FamilyChatMessage(
            id = id,
            senderId = senderId,
            text = text,
            createdAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
            replyToMessageId = getString("replyToMessageId") ?: "",
            replyToText = getString("replyToText") ?: "",
            reactions = (get("reactions") as? Map<*, *>)?.mapNotNull { (k, v) ->
                if (k is String && v is String) k to v else null
            }?.toMap() ?: emptyMap(),
            deliveredTo = (get("deliveredTo") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
            seenBy = (get("seenBy") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        )
    }

    private fun DocumentSnapshot.toConversation(): FamilyChatConversation? {
        val members = (get("memberIds") as? List<*>)?.filterIsInstance<String>() ?: return null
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
