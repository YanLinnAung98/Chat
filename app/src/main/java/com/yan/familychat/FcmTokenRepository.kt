package com.yan.familychat

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest

object FcmTokenRepository {
    suspend fun syncCurrentDevice() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val token = FirebaseMessaging.getInstance().token.await()
        saveToken(uid, token)
        pruneOtherTokenDocs(uid, token)
    }

    /**
     * Delete this account's other token documents, keeping only the current
     * device token. Stale tokens (reinstalls, rotated tokens, old phones)
     * otherwise accumulate and the Worker wastes sends on dead endpoints.
     * Best-effort: a prune failure never blocks sign-in.
     */
    private suspend fun pruneOtherTokenDocs(uid: String, currentToken: String) {
        runCatching {
            val collection = FirebaseFirestore.getInstance().collection("users")
                .document(uid).collection("fcmTokens")
            val currentId = tokenId(currentToken)
            val stale = collection.get().await().documents.filter { it.id != currentId }
            stale.chunked(450).forEach { chunk ->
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
        val token = runCatching {
            kotlinx.coroutines.withTimeoutOrNull(3_000) {
                FirebaseMessaging.getInstance().token.await()
            }
        }.getOrNull()
        if (token != null) {
            runCatching {
                kotlinx.coroutines.withTimeoutOrNull(3_000) {
                    FirebaseFirestore.getInstance().collection("users").document(uid)
                        .collection("fcmTokens").document(tokenId(token)).delete().await()
                }
            }
        }
        runCatching {
            kotlinx.coroutines.withTimeoutOrNull(3_000) {
                FirebaseMessaging.getInstance().deleteToken().await()
            }
        }
    }

    /**
     * Fire-and-forget variant for sign-out: starts token cleanup on a
     * background scope and returns immediately so the UI signs out at once.
     * The messaging service's recipient check covers any token that briefly
     * outlives the sign-out.
     */
    fun clearCurrentDeviceTokenInBackground() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            val token = runCatching {
                kotlinx.coroutines.withTimeoutOrNull(5_000) {
                    FirebaseMessaging.getInstance().token.await()
                }
            }.getOrNull()
            if (token != null) {
                runCatching {
                    FirebaseFirestore.getInstance().collection("users").document(uid)
                        .collection("fcmTokens").document(tokenId(token)).delete()
                }
            }
            runCatching { FirebaseMessaging.getInstance().deleteToken() }
        }
    }

    fun saveTokenForSignedInUser(token: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val id = tokenId(token)
        FirebaseFirestore.getInstance().collection("users").document(uid)
            .collection("fcmTokens").document(id)
            .set(mapOf("token" to token, "platform" to "android", "updatedAt" to FieldValue.serverTimestamp()))
    }

    private suspend fun saveToken(uid: String, token: String) {
        val id = tokenId(token)
        FirebaseFirestore.getInstance().collection("users").document(uid)
            .collection("fcmTokens").document(id)
            .set(mapOf("token" to token, "platform" to "android", "updatedAt" to FieldValue.serverTimestamp())).await()
    }

    private fun tokenId(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
