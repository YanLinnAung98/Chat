package com.yan.familychat

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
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
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata

data class FamilyChatConversation(
    val id: String,
    val memberIds: List<String>,
    val type: String,
    val title: String,
    val lastMessage: String,
    val lastMessageSenderId: String,
    val lastMessageAtMillis: Long = 0L,
    /** Group creator (admin); empty on legacy docs that predate the field. */
    val createdBy: String = "",
    val createdAtMillis: Long = 0L,
    /** Message the lastMessage preview came from; "" on legacy/call previews. */
    val lastMessageId: String = ""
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
    val seenBy: List<String> = emptyList(),
    /** Server time of the last edit, 0 when never edited. */
    val editedAtMillis: Long = 0L,
    /** True after a soft delete; [text] then holds a placeholder (see deleteMessage). */
    val deleted: Boolean = false,
    /** "text" or "image". For image, [text] is the caption or the photo placeholder. */
    val type: String = "text",
    val imageUrl: String = "",
    val imagePath: String = "",
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    /** Local write not yet acknowledged by the server (offline queue). */
    val pending: Boolean = false
) {
    val isImage: Boolean get() = type == "image" && imageUrl.isNotBlank()
    /** Caption to show under the photo; "" when there is none. */
    val caption: String
        get() = if (type == "image" && text == PHOTO_PLACEHOLDER) "" else text

    companion object {
        const val PHOTO_PLACEHOLDER = "📷 ဓာတ်ပုံ"
    }
}

/** Chat-list preview for a message: photo captions get a 📷 prefix. */
internal fun messagePreviewText(type: String, text: String): String =
    if (type == "image" && text != FamilyChatMessage.PHOTO_PLACEHOLDER) "📷 $text" else text

data class FamilyChatUser(
    val uid: String,
    val username: String,
    val displayName: String,
    val photoUrl: String = "",
    val bio: String = "",
    val status: String = "",
    /** Account creation time (joined date); 0 when unknown. */
    val createdAtMillis: Long = 0L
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
        // chatId -> hiddenAt millis. A pending serverTimestamp reads as null
        // locally; treat it as Long.MAX_VALUE so the row hides immediately
        // and only reappears once the server time is known and passed.
        var hidden: Map<String, Long> = emptyMap()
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
                    // A direct conversation can have legacy duplicate documents.
                    // Hiding writes a hiddenChats doc for every duplicate, so the
                    // logical conversation stays hidden until a message newer than
                    // hiddenAt arrives on any duplicate (lastMessageAtMillis >
                    // hiddenAt), at which point it becomes visible again. Only
                    // currently-visible duplicates may be chosen as the row, so
                    // opening it lands on the document that received the message.
                    val visibleDuplicates = duplicates.filter { conversation ->
                        val hiddenAt = hidden[conversation.id]
                        hiddenAt == null || conversation.lastMessageAtMillis > hiddenAt
                    }
                    if (visibleDuplicates.isEmpty()) null
                    else visibleDuplicates.sortedWith(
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
                    // Hidden markers are optional: if their rules are not
                    // published yet, show chats unhidden instead of blocking
                    // the whole list (messages must never become invisible).
                    Log.e("FamilyChat", "Hidden chat listener failed", error)
                    hiddenLoaded = true
                    emit()
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                hidden = snapshot.documents.associate { doc ->
                    doc.id to (doc.getTimestamp("hiddenAt")?.toDate()?.time ?: Long.MAX_VALUE)
                }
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
                        status = doc.getString("status") ?: "",
                        createdAtMillis = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                    )
                }.sortedWith(
                    compareBy<FamilyChatUser> { it.displayName.lowercase() }
                        .thenBy { it.username.lowercase() }
                )))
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
            PublishedRulesCompat.withLastMessageId { includeId ->
                db.runTransaction { tx ->
                    val snapshot = tx.get(ref)
                    if (!snapshot.exists()) {
                        val data = mutableMapOf<String, Any>(
                            "memberIds" to listOf(currentUid, otherUid).sorted(),
                            "createdBy" to currentUid,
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

    /**
     * Chat IDs this user pinned (users/{uid}/pinnedChats). Emits an empty set
     * immediately so the chat list never blocks on this listener (e.g. before
     * the v0.4.0 rules are published); a listener error keeps the last set.
     */
    fun observePinnedChatIds(uid: String): Flow<Set<String>> =
        observeChatIdSet(uid, "pinnedChats")

    /** Chat IDs this user muted (users/{uid}/mutedChats); same contract as pins. */
    fun observeMutedChatIds(uid: String): Flow<Set<String>> =
        observeChatIdSet(uid, "mutedChats")

    private fun observeChatIdSet(uid: String, collection: String): Flow<Set<String>> = callbackFlow {
        trySend(emptySet())
        val registration = db.collection("users").document(uid).collection(collection)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.e("FamilyChat", "$collection listener failed", error)
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                trySend(snapshot.documents.map { it.id }.toSet())
            }
        awaitClose { registration.remove() }
    }

    suspend fun setPinned(uid: String, chatId: String, pinned: Boolean) {
        val ref = db.collection("users").document(uid)
            .collection("pinnedChats").document(chatId)
        if (pinned) {
            ref.set(mapOf("pinnedAt" to FieldValue.serverTimestamp())).await()
        } else {
            ref.delete().await()
        }
    }

    suspend fun setMuted(uid: String, chatId: String, muted: Boolean) {
        val ref = db.collection("users").document(uid)
            .collection("mutedChats").document(chatId)
        if (muted) {
            ref.set(mapOf("mutedAt" to FieldValue.serverTimestamp())).await()
        } else {
            ref.delete().await()
        }
    }

    suspend fun createGroupConversation(currentUid: String, title: String, memberIds: List<String>): String {
        val members = (memberIds + currentUid).distinct()
        require(title.isNotBlank() && title.trim().length <= 60) { "Group name must be 1–60 characters." }
        require(members.size in 2..10) { "A group must have 2–10 members." }
        val ref = db.collection("chats").document()
        PublishedRulesCompat.withLastMessageId { includeId ->
            val data = mutableMapOf<String, Any>(
                "memberIds" to members,
                "createdBy" to currentUid,
                "createdAt" to FieldValue.serverTimestamp(),
                "type" to "group",
                "title" to title.trim(),
                "lastMessage" to "",
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "lastMessageSenderId" to ""
            )
            if (includeId) data["lastMessageId"] = ""
            ref.set(data).await()
        }
        return ref.id
    }

    // ---- v0.5.0 group management ----
    // Each write changes exactly one concern, matching the Firestore
    // rules branches: rename (any member), add one (any member),
    // remove one (creator only), leave (self, with creator transfer).
    // A PERMISSION_DENIED here almost always means the updated rules
    // have not been published yet; callers surface that specifically.

    suspend fun renameGroup(chatId: String, title: String) {
        val clean = title.trim()
        require(clean.isNotEmpty() && clean.length <= 60) {
            "Group name must be 1-60 characters."
        }
        db.collection("chats").document(chatId)
            .update(mapOf<String, Any>("title" to clean)).await()
    }

    suspend fun addGroupMember(chat: FamilyChatConversation, newUid: String) {
        require(newUid.isNotBlank() && newUid !in chat.memberIds) {
            "That person is already in the group."
        }
        require(chat.memberIds.size < 10) { "A group can have at most 10 members." }
        db.collection("chats").document(chat.id)
            .update(mapOf<String, Any>("memberIds" to chat.memberIds + newUid)).await()
    }

    suspend fun removeGroupMember(chat: FamilyChatConversation, targetUid: String) {
        require(targetUid in chat.memberIds && targetUid != chat.createdBy) {
            "That member cannot be removed."
        }
        db.collection("chats").document(chat.id)
            .update(mapOf<String, Any>("memberIds" to chat.memberIds - targetUid)).await()
    }

    /**
     * Leaves the group. When the creator leaves, createdBy transfers to
     * the first remaining member (in memberIds order) in the same write,
     * as the rules require. The sole remaining member cannot leave an
     * empty group behind.
     */
    suspend fun leaveGroup(chat: FamilyChatConversation, uid: String) {
        require(uid in chat.memberIds) { "You are not in this group." }
        val remaining = chat.memberIds - uid
        require(remaining.isNotEmpty()) {
            "You are the only member left, so the group cannot be left empty."
        }
        val update = mutableMapOf<String, Any>("memberIds" to remaining)
        if (chat.createdBy == uid) update["createdBy"] = remaining.first()
        db.collection("chats").document(chat.id).update(update).await()
    }

    // ---- v0.5.0 presence ----
    // presence/{uid} = { lastSeenAt: serverTimestamp }. Heartbeat writes
    // happen only while the app is foregrounded (enforced by the UI
    // loop); hiding last-seen deletes the doc and stops the loop.

    /** uid -> lastSeenAt millis for every family member who publishes it. */
    fun observePresence(): Flow<Map<String, Long>> = callbackFlow {
        trySend(emptyMap())
        val registration = db.collection("presence")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    // Presence is decorative: before the rules are
                    // published (or offline) simply show nobody online.
                    Log.e("FamilyChat", "Presence listener failed", error)
                    return@addSnapshotListener
                }
                if (snapshot == null) return@addSnapshotListener
                trySend(snapshot.documents.associate { doc ->
                    doc.id to (doc.getTimestamp("lastSeenAt")?.toDate()?.time ?: 0L)
                })
            }
        awaitClose { registration.remove() }
    }

    suspend fun writePresence(uid: String) {
        db.collection("presence").document(uid)
            .set(mapOf("lastSeenAt" to FieldValue.serverTimestamp())).await()
    }

    suspend fun deletePresence(uid: String) {
        db.collection("presence").document(uid).delete().await()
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
        PublishedRulesCompat.withLastMessageId { includeId ->
            db.runBatch { batch ->
                batch.set(messageRef, data)
                val preview = mutableMapOf<String, Any>(
                    "lastMessage" to text,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "lastMessageSenderId" to senderId
                )
                if (includeId) preview["lastMessageId"] = messageRef.id
                batch.update(chatRef, preview)
            }.await()
        }
        // Fire-and-forget: push delivery (incl. its one retry) runs off
        // the send path so it can never delay or fail the send itself.
        MessageNotificationRepository.notifyMessageInBackground(chatId, messageRef.id)
    }

    /** Pre-generated message id so a photo retry reuses the same doc/object. */
    fun newMessageId(chatId: String): String =
        db.collection("chats").document(chatId).collection("messages").document().id

    /**
     * Sends a photo message: compress to ~1280px JPEG q75 (same pipeline
     * as profile photos), upload to chats/{chatId}/{senderId}/{messageId}.jpg
     * reporting progress 0-100, then write the message + chat preview in
     * one batch. [messageId] is pre-generated by the caller so a retry
     * after a failure overwrites the same storage object and document
     * instead of duplicating the photo. If the document already exists
     * (an earlier attempt actually landed), the send is already done.
     * Caption-less photos store the placeholder as text so old clients
     * render "📷 ဓာတ်ပုံ" instead of an empty bubble.
     */
    suspend fun sendImageMessage(
        context: Context,
        chatId: String,
        senderId: String,
        messageId: String,
        photoUri: Uri,
        rawCaption: String,
        replyToMessageId: String = "",
        replyToText: String = "",
        onProgress: (Int) -> Unit = {}
    ) {
        val caption = rawCaption.trim()
        require(caption.length <= 4000) { "Message is too long (maximum 4,000 characters)." }
        val chatRef = db.collection("chats").document(chatId)
        val messageRef = chatRef.collection("messages").document(messageId)
        val existing = runCatching { messageRef.get().await() }.getOrNull()
        if (existing != null && existing.exists() &&
            existing.getString("senderId") == senderId &&
            existing.getString("type") == "image"
        ) {
            MessageNotificationRepository.notifyMessageInBackground(chatId, messageId)
            return
        }
        onProgress(0)
        val compressed = compressPhotoJpeg(context, photoUri, maxSide = 1280, quality = 75)
        val imagePath = "chats/$chatId/$senderId/$messageId.jpg"
        val storageRef = FirebaseStorage.getInstance().reference.child(imagePath)
        val metadata = StorageMetadata.Builder().setContentType("image/jpeg").build()
        val uploadTask = storageRef.putBytes(compressed.bytes, metadata)
        uploadTask.addOnProgressListener { snapshot ->
            val total = snapshot.totalByteCount
            if (total > 0) {
                onProgress(((snapshot.bytesTransferred * 100) / total).toInt().coerceIn(0, 100))
            }
        }
        uploadTask.await()
        val imageUrl = storageRef.downloadUrl.await().toString()
        val text = caption.ifBlank { FamilyChatMessage.PHOTO_PLACEHOLDER }
        val data = mutableMapOf<String, Any>(
            "senderId" to senderId,
            "text" to text,
            "type" to "image",
            "createdAt" to FieldValue.serverTimestamp(),
            "deliveredTo" to listOf(senderId),
            "seenBy" to listOf(senderId),
            "imageUrl" to imageUrl,
            "imagePath" to imagePath,
            "imageWidth" to compressed.width,
            "imageHeight" to compressed.height
        )
        if (replyToMessageId.isNotBlank()) {
            data["replyToMessageId"] = replyToMessageId
            data["replyToText"] = replyToText.take(500)
        }
        PublishedRulesCompat.withLastMessageId { includeId ->
            db.runBatch { batch ->
                batch.set(messageRef, data)
                val preview = mutableMapOf<String, Any>(
                    "lastMessage" to messagePreviewText("image", text),
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "lastMessageSenderId" to senderId
                )
                if (includeId) preview["lastMessageId"] = messageId
                batch.update(chatRef, preview)
            }.await()
        }
        onProgress(100)
        MessageNotificationRepository.notifyMessageInBackground(chatId, messageId)
    }

    /**
     * Mark-as-read from the chat list: seen-mark the recent window
     * (same 100-message window the thread loads; unread counts use 40).
     */
    suspend fun markChatRead(chatId: String, uid: String) {
        val snapshot = db.collection("chats").document(chatId).collection("messages")
            .orderBy("createdAt", Query.Direction.DESCENDING).limit(100)
            .get().await()
        val unseen = snapshot.documents.mapNotNull { it.toMessage() }
            .filter { it.senderId != uid && uid !in it.seenBy }
            .map { it.id }
        markSeen(chatId, unseen, uid)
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

    /**
     * Edits own message text (or photo caption; blank caption on a photo
     * restores the placeholder text). Rules enforce sender-only, 1-4000
     * characters, editedAt == server time, and no editing a deleted
     * message. In the same transaction, if the chat preview points at
     * this message (lastMessageId), the preview text is corrected
     * without bumping lastMessageAt; legacy chats without lastMessageId
     * simply keep their old preview until the next message.
     */
    suspend fun editMessage(
        chatId: String,
        message: FamilyChatMessage,
        newText: String
    ) {
        val trimmed = newText.trim()
        val text = if (message.type == "image" && trimmed.isEmpty()) {
            FamilyChatMessage.PHOTO_PLACEHOLDER
        } else trimmed
        require(text.isNotEmpty()) { "Message cannot be empty." }
        require(text.length <= 4000) { "Message is too long (maximum 4,000 characters)." }
        val chatRef = db.collection("chats").document(chatId)
        val messageRef = chatRef.collection("messages").document(message.id)
        updateMessageWithPreview(
            chatRef, messageRef, message.id,
            updates = mapOf(
                "text" to text,
                "editedAt" to FieldValue.serverTimestamp()
            ),
            previewText = messagePreviewText(message.type, text)
        )
    }

    /**
     * Soft-deletes own message: text becomes the placeholder
     * "ဖျက်ထားသော message" plus deletedAt/deletedBy. The placeholder (rather
     * than empty text) is deliberate: v0.3.0 clients do not know the deleted
     * flag and would render an empty bubble (and their parser drops messages
     * with no text field), while the placeholder reads correctly everywhere.
     * Newer clients render from [FamilyChatMessage.deleted] instead.
     * Rules enforce sender-only and exactly these fields. The chat
     * preview is corrected in the same transaction when it points at
     * this message, and a photo's storage object is deleted best-effort
     * afterwards (a failure there never resurrects the message).
     */
    suspend fun deleteMessage(chatId: String, message: FamilyChatMessage) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
            ?: error("Please sign in first.")
        val chatRef = db.collection("chats").document(chatId)
        val messageRef = chatRef.collection("messages").document(message.id)
        updateMessageWithPreview(
            chatRef, messageRef, message.id,
            updates = mapOf(
                "text" to DELETED_MESSAGE_PLACEHOLDER,
                "deletedAt" to FieldValue.serverTimestamp(),
                "deletedBy" to uid
            ),
            previewText = DELETED_MESSAGE_PLACEHOLDER
        )
        if (message.type == "image" && message.imagePath.isNotBlank()) {
            runCatching {
                FirebaseStorage.getInstance().reference.child(message.imagePath)
                    .delete().await()
            }
        }
    }

    /**
     * Edit/delete plus preview correction in one transaction. Under the
     * previously published rules the preview-only chat update is denied,
     * which would otherwise block the edit/delete itself; on
     * PERMISSION_DENIED fall back to the plain message update (preview
     * stays stale until the next message) and remember for the session.
     */
    private suspend fun updateMessageWithPreview(
        chatRef: com.google.firebase.firestore.DocumentReference,
        messageRef: com.google.firebase.firestore.DocumentReference,
        messageId: String,
        updates: Map<String, Any>,
        previewText: String
    ) {
        PublishedRulesCompat.withPreviewCorrection(
            transaction = {
                db.runTransaction { tx ->
                    val chat = tx.get(chatRef)
                    tx.update(messageRef, updates)
                    if (chat.getString("lastMessageId") == messageId) {
                        tx.update(chatRef, mapOf<String, Any>(
                            "lastMessage" to previewText
                        ))
                    }
                }.await()
            },
            plain = { messageRef.update(updates).await() }
        )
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
            seenBy = (get("seenBy") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
            editedAtMillis = getTimestamp("editedAt")?.toDate()?.time ?: 0L,
            deleted = getTimestamp("deletedAt") != null || getBoolean("deleted") == true,
            type = getString("type") ?: "text",
            imageUrl = getString("imageUrl") ?: "",
            imagePath = getString("imagePath") ?: "",
            imageWidth = (getLong("imageWidth") ?: 0L).toInt(),
            imageHeight = (getLong("imageHeight") ?: 0L).toInt(),
            pending = metadata.hasPendingWrites()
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
            lastMessageAtMillis = getTimestamp("lastMessageAt")?.toDate()?.time ?: 0L,
            createdBy = getString("createdBy") ?: "",
            createdAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
            lastMessageId = getString("lastMessageId") ?: ""
        )
    }

    companion object {
        /** Stored as the text of a soft-deleted message; see deleteMessage. */
        const val DELETED_MESSAGE_PLACEHOLDER = "ဖျက်ထားသော message"
    }
}

/** True when [e] is a Firestore PERMISSION_DENIED failure. */
internal fun isPermissionDenied(e: Throwable): Boolean {
    val code = (e as? com.google.firebase.firestore.FirebaseFirestoreException)?.code
    if (code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) {
        return true
    }
    val msg = e.localizedMessage.orEmpty().lowercase()
    return "permission_denied" in msg || "permission-denied" in msg ||
        "missing or insufficient permissions" in msg
}

/**
 * Backward compatibility with the previously published Firestore rules,
 * whose chat whitelist has no lastMessageId: until the new rules are
 * published, every chat create / send batch carrying the field would be
 * denied wholesale, so no message could be sent at all. Writes therefore
 * first attempt the new shape; on PERMISSION_DENIED the identical write
 * is retried without lastMessageId. Retries reuse the same pre-generated
 * document ids and batch/transaction atomicity means the denied attempt
 * wrote nothing, so a retry can never duplicate a message or chat. Once
 * a fallback succeeds it is remembered for the rest of the session, so
 * later writes skip the doomed attempt. Under the new rules the first
 * attempt succeeds and behaviour is exactly as before. The flag is only
 * cached after a fallback actually succeeds, so a denial with some other
 * cause (not a member, invalid payload) does not degrade the session.
 */
internal object PublishedRulesCompat {
    @Volatile private var lastMessageIdDenied = false
    @Volatile private var previewCorrectionDenied = false

    /** Runs [block] with lastMessageId, degrading to without it on denial. */
    suspend fun <T> withLastMessageId(
        block: suspend (includeLastMessageId: Boolean) -> T
    ): T {
        if (lastMessageIdDenied) return block(false)
        return try {
            block(true)
        } catch (e: Exception) {
            if (!isPermissionDenied(e)) throw e
            val result = block(false)
            lastMessageIdDenied = true
            Log.w("FamilyChat", "lastMessageId denied by the published " +
                "Firestore rules; omitting it for this session")
            result
        }
    }

    /**
     * Runs the edit/delete [transaction] (message update + preview
     * correction); on PERMISSION_DENIED falls back to the [plain] message
     * update alone, then skips the transaction for the rest of the session.
     */
    suspend fun withPreviewCorrection(
        transaction: suspend () -> Unit,
        plain: suspend () -> Unit
    ) {
        if (previewCorrectionDenied) {
            plain()
            return
        }
        try {
            transaction()
        } catch (e: Exception) {
            if (!isPermissionDenied(e)) throw e
            plain()
            previewCorrectionDenied = true
            Log.w("FamilyChat", "Preview correction denied by the " +
                "published Firestore rules; plain edits for this session")
        }
    }
}

/**
 * Burmese message for a group-management failure. Permission denied on
 * these writes means the v0.5.0 Firestore rules are not published yet,
 * so say exactly that instead of a generic retry message.
 */
internal fun burmeseGroupError(e: Exception): String = when {
    isPermissionDenied(e) ->
        "ခွင့်ပြုချက် မရပါ။ Group စီမံခန့်ခွဲမှုအတွက် Firestore rules အသစ် publish လုပ်ရန် လိုအပ်ပါသည်။"
    "at most 10" in e.localizedMessage.orEmpty() ->
        "အဖွဲ့ဝင် အများဆုံး ၁၀ ဦးသာ ထားနိုင်ပါသည်။"
    "already in the group" in e.localizedMessage.orEmpty() ->
        "ဒီလူက အဖွဲ့ထဲမှာ ရှိနှင့်ပြီးသားပါ။"
    "only member left" in e.localizedMessage.orEmpty() ->
        "သင်တစ်ဦးတည်းသာ ကျန်သောကြောင့် အဖွဲ့မှ ထွက်၍မရပါ။"
    "1-60" in e.localizedMessage.orEmpty() ->
        "အဖွဲ့အမည်သည် အက္ခရာ ၁–၆၀ လုံး ဖြစ်ရပါမည်။"
    else -> "မအောင်မြင်ပါ။ အင်တာနက်ချိတ်ဆက်မှုကို စစ်ပြီး ထပ်မံကြိုးစားပါ။"
}
