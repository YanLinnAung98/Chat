package com.yan.familychat

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest

object FcmTokenRepository {
    suspend fun syncCurrentDevice() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val token = FirebaseMessaging.getInstance().token.await()
        saveToken(uid, token)
    }

    /**
     * Remove this device's FCM token before sign-out so the previous account's
     * message/call notifications stop arriving on a shared phone. Best-effort:
     * callers sign out even if this fails (the messaging service also checks
     * that a notification's recipient matches the signed-in user).
     */
    suspend fun clearCurrentDeviceToken() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val token = runCatching { FirebaseMessaging.getInstance().token.await() }.getOrNull()
        if (token != null) {
            runCatching {
                FirebaseFirestore.getInstance().collection("users").document(uid)
                    .collection("fcmTokens").document(tokenId(token)).delete().await()
            }
        }
        runCatching { FirebaseMessaging.getInstance().deleteToken().await() }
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
