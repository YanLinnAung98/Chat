package com.yan.familychat

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest

/**
 * Username/password registration for a closed family app.
 * Firebase's password provider requires an email-shaped identifier, so a
 * non-mailbox alias is derived from the username. No real email is collected.
 */
class FirebaseAccountRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    private fun normalizeUsername(raw: String): String {
        val value = raw.trim().lowercase()
        require(value.matches(Regex("^[a-z0-9_.-]{3,24}$"))) {
            "Username must be 3–24 characters (a-z, 0-9, _, ., -)."
        }
        return value
    }

    private fun loginAlias(username: String) = "$username@chat-a447e.firebaseapp.com"

    suspend fun register(usernameInput: String, password: String, displayName: String) {
        val username = normalizeUsername(usernameInput)
        require(password.length >= 8) { "Password must be at least 8 characters." }
        require(displayName.isNotBlank() && displayName.trim().length <= 60) {
            "Display name must be 1–60 characters."
        }
        val user = auth.createUserWithEmailAndPassword(loginAlias(username), password)
            .await().user ?: error("Firebase did not return a user.")

        try {
            val uid = user.uid
            val usernameRef = firestore.collection("usernames").document(username)
            val profileRef = firestore.collection("users").document(uid)

            firestore.runTransaction { tx ->
                val existingUsername = tx.get(usernameRef)
                check(!existingUsername.exists()) { "This username is already taken." }
                tx.set(profileRef, mapOf(
                    "uid" to uid,
                    "username" to username,
                    "displayName" to displayName.trim(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ))
                tx.set(usernameRef, mapOf(
                    "uid" to uid,
                    "createdAt" to FieldValue.serverTimestamp()
                ))
            }.await()
        } catch (error: Exception) {
            try { user.delete().await() } catch (_: Exception) { auth.signOut() }
            auth.signOut()
            throw error
        }
        // Keep the newly created Firebase session active so registration
        // immediately enters the app without asking the user to sign in again.
    }

    suspend fun signIn(usernameInput: String, password: String) {
        val username = normalizeUsername(usernameInput)
        auth.signInWithEmailAndPassword(loginAlias(username), password).await()
        val user = auth.currentUser ?: error("Sign-in failed.")
        val profile = firestore.collection("users").document(user.uid).get().await()
        if (!profile.exists()) {
            auth.signOut()
            error("Account profile is missing. Please contact support.")
        }
    }

    suspend fun changePassword(newPassword: String) {
        require(newPassword.length >= 8) { "Password must be at least 8 characters." }
        val user = auth.currentUser ?: error("Please sign in first.")
        user.updatePassword(newPassword).await()
    }

    fun signOut() = auth.signOut()
    fun currentUserId(): String? = auth.currentUser?.uid
}