package com.yan.familychat

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest

object FcmTokenRepository {
    /** Devices kept per account; older token docs beyond this are pruned. */
    private const val MAX_TOKENS_PER_USER = 5

    // Last token this process registered, so sign-out can delete its token
    // document immediately without an async token fetch racing auth.signOut().
    @Volatile
    private var cachedUid: String? = null

    @Volatile
    private var cachedToken: String? = null

    private fun cacheToken(uid: String, token: String) {
        cachedUid = uid
        cachedToken = token
    }

    private fun cachedTokenFor(uid: String): String? =
        cachedToken?.takeIf { cachedUid == uid }

    suspend fun syncCurrentDevice() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val token = FirebaseMessaging.getInstance().token.await()
        cacheToken(uid, token)
        saveToken(uid, token)
        pruneExcessTokenDocs(uid, token)
    }

    /**
     * Keep only the newest [MAX_TOKENS_PER_USER] token documents for this
     * account. Signing in on one phone must NOT prune the family's other
     * phones/tablets (the old behaviour deleted every other device, so only
     * the most recently signed-in device ever rang); this only bounds growth
     * from reinstalls/rotated tokens. Best-effort: never blocks sign-in.
     */
    private suspend fun pruneExcessTokenDocs(uid: String, currentToken: String) {
        runCatching {
            val collection = FirebaseFirestore.getInstance().collection("users")
                .document(uid).collection("fcmTokens")
            val documents = collection.get().await().documents
            if (documents.size <= MAX_TOKENS_PER_USER) return
            val currentId = tokenId(currentToken)
            val excess = documents
                .sortedWith(
                    compareByDescending<com.google.firebase.firestore.DocumentSnapshot> {
                        it.id == currentId
                    }.thenByDescending {
                        // Docs without updatedAt are legacy/stale: prune first.
                        it.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                    }
                )
                .drop(MAX_TOKENS_PER_USER)
            excess.chunked(450).forEach { chunk ->
                val batch = FirebaseFirestore.getInstance().batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        }
    }

    /**
     * Remove this device's FCM token before sign-out so the previous account's
     * message/call notifications stop arriving on a shared phone. Best-effort:
     * callers sign out even if this fails (the messaging service also checks
     * that a notification's recipient matches the signed-in user).
     */
    suspend fun clearCurrentDeviceToken() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        // Every step is time-boxed so sign-out can never hang offline waiting
        // for a token fetch/delete that needs the network.
        val token = cachedTokenFor(uid) ?: runCatching {
            withTimeoutOrNull(3_000) {
                FirebaseMessaging.getInstance().token.await()
            }
        }.getOrNull()
        if (token != null) {
            runCatching {
                withTimeoutOrNull(3_000) {
                    tokenDocument(uid, token).delete().await()
                }
            }
        }
        runCatching {
            withTimeoutOrNull(3_000) {
                FirebaseMessaging.getInstance().deleteToken().await()
            }
        }
        if (cachedUid == uid) {
            cachedUid = null
            cachedToken = null
        }
    }

    /**
     * Sign-out variant used by MainActivity immediately before
     * `auth.signOut()`. With a cached token (the normal case: syncCurrentDevice
     * ran at sign-in) the token document is deleted and awaited — briefly,
     * time-boxed — while the user is still authenticated, so the delete cannot
     * lose the race with sign-out and be rejected by Firestore rules. Without
     * a cached token it falls back to the old background cleanup; the
     * messaging service's recipient check covers that window.
     */
    fun clearCurrentDeviceTokenInBackground() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val token = cachedTokenFor(uid)
        if (cachedUid == uid) {
            cachedUid = null
            cachedToken = null
        }
        if (token != null) {
            // Bounded wait (online deletes complete in well under this);
            // offline it gives up and sign-out proceeds anyway. A latch with
            // a background-executor listener is used instead of awaiting the
            // Task: Task listeners resume on the main thread, which this call
            // is blocking, so an await would deadlock until the timeout.
            runCatching {
                val latch = java.util.concurrent.CountDownLatch(1)
                val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
                try {
                    tokenDocument(uid, token).delete()
                        .addOnCompleteListener(executor) { latch.countDown() }
                    latch.await(1_500, java.util.concurrent.TimeUnit.MILLISECONDS)
                } finally {
                    executor.shutdown()
                }
            }
            // Invalidate the FCM token itself so this device stops being a
            // delivery target even if the document delete failed.
            runCatching { FirebaseMessaging.getInstance().deleteToken() }
            return
        }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            val fetched = runCatching {
                withTimeoutOrNull(5_000) {
                    FirebaseMessaging.getInstance().token.await()
                }
            }.getOrNull()
            if (fetched != null) {
                runCatching { tokenDocument(uid, fetched).delete() }
            }
            runCatching { FirebaseMessaging.getInstance().deleteToken() }
        }
    }

    fun saveTokenForSignedInUser(token: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        cacheToken(uid, token)
        FirebaseFirestore.getInstance().collection("users").document(uid)
            .collection("fcmTokens").document(tokenId(token))
            .set(mapOf("token" to token, "platform" to "android", "updatedAt" to FieldValue.serverTimestamp()))
    }

    private suspend fun saveToken(uid: String, token: String) {
        tokenDocument(uid, token)
            .set(mapOf("token" to token, "platform" to "android", "updatedAt" to FieldValue.serverTimestamp()))
            .await()
    }

    private fun tokenDocument(uid: String, token: String) =
        FirebaseFirestore.getInstance().collection("users").document(uid)
            .collection("fcmTokens").document(tokenId(token))

    private fun tokenId(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
