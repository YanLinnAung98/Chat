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
