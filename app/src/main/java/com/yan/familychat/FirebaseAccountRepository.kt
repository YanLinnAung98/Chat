package com.yan.familychat

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/**
 * Username/password accounts backed by Firebase Authentication.
 * The username is mapped to a Firebase email-shaped alias; no mailbox is used.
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
        validatePassword(password)
        val cleanName = validateDisplayName(displayName)

        // Do not delete the Auth account if Firestore is temporarily unavailable.
        // AuthGate will route an incomplete account to ProfileRecoveryScreen.
        auth.createUserWithEmailAndPassword(loginAlias(username), password).await()
        completeRegistrationProfile(username, cleanName)
    }

    /**
     * Idempotently finishes the profile + username transaction for the signed-in
     * account. Safe to retry after a network or Firestore-rules failure.
     */
    suspend fun completeRegistrationProfile(usernameInput: String, displayNameInput: String) {
        val user = auth.currentUser ?: error("Please sign in again to finish account setup.")
        val username = normalizeUsername(usernameInput)
        val displayName = validateDisplayName(displayNameInput)
        val usernameRef = firestore.collection("usernames").document(username)
        val profileRef = firestore.collection("users").document(user.uid)

        firestore.runTransaction { tx ->
            val usernameSnapshot = tx.get(usernameRef)
            val profileSnapshot = tx.get(profileRef)

            if (usernameSnapshot.exists()) {
                val mappedUid = usernameSnapshot.getString("uid")
                check(mappedUid == user.uid) {
                    "This username is already linked to another account. Please contact support."
                }
            }

            if (profileSnapshot.exists()) {
                check(profileSnapshot.getString("uid") == user.uid) {
                    "The existing account profile does not match this login."
                }
                check(profileSnapshot.getString("username") == username) {
                    "This account is already linked to a different username."
                }
            } else {
                tx.set(profileRef, mapOf(
                    "uid" to user.uid,
                    "username" to username,
                    "displayName" to displayName,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ))
            }

            if (!usernameSnapshot.exists()) {
                tx.set(usernameRef, mapOf(
                    "uid" to user.uid,
                    "createdAt" to FieldValue.serverTimestamp()
                ))
            }
        }.await()
    }

    suspend fun signIn(usernameInput: String, password: String) {
        val username = normalizeUsername(usernameInput)
        auth.signInWithEmailAndPassword(loginAlias(username), password).await()
        // Do not sign out if the profile is missing. AuthGate offers recovery.
    }

    suspend fun hasCurrentUserProfile(): Boolean {
        val user = auth.currentUser ?: return false
        return firestore.collection("users").document(user.uid).get().await().exists()
    }

    suspend fun changePassword(newPassword: String) {
        validatePassword(newPassword)
        val user = auth.currentUser ?: error("Please sign in first.")
        user.updatePassword(newPassword).await()
    }

    fun signOut() = auth.signOut()
    fun currentUserId(): String? = auth.currentUser?.uid

    private fun validatePassword(password: String) {
        require(password.length >= 8) { "Password must be at least 8 characters." }
    }

    private fun validateDisplayName(raw: String): String {
        val value = raw.trim()
        require(value.isNotEmpty() && value.length <= 60) {
            "Display name must be 1–60 characters."
        }
        return value
    }
}