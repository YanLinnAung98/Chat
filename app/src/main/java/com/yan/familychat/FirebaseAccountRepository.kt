package com.yan.familychat

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/**
 * Firebase email/password account flow.
 *
 * Firestore rules enforce the family email allowlist. A successful Firebase
 * sign-in alone does not grant access to family data.
 */
class FirebaseAccountRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    suspend fun register(email: String, password: String) {
        require(email.isNotBlank()) { "Email is required." }
        require(password.length >= 8) { "Password must be at least 8 characters." }

        val user = auth.createUserWithEmailAndPassword(email.trim(), password)
            .await()
            .user ?: error("Firebase did not return a user.")

        user.sendEmailVerification().await()
        auth.signOut()
    }

    /**
     * Signs in, requires a verified email, and creates/updates the user's own
     * profile. The familyAllowlist check is performed by Firestore Security
     * Rules when the profile document is read or written.
     */
    suspend fun signInAndEnsureProfile(
        email: String,
        password: String,
        displayName: String
    ) {
        require(displayName.isNotBlank()) { "Please enter your display name." }

        val user = auth.signInWithEmailAndPassword(email.trim(), password)
            .await()
            .user ?: error("Firebase did not return a user.")

        user.reload().await()
        val refreshedUser = auth.currentUser ?: error("Please sign in again.")

        if (!refreshedUser.isEmailVerified) {
            auth.signOut()
            error("Please verify your email first, then sign in again.")
        }

        val uid = refreshedUser.uid
        val profile = firestore.collection("users").document(uid)
        val snapshot = profile.get().await()

        if (!snapshot.exists()) {
            profile.set(
                mapOf(
                    "uid" to uid,
                    "email" to (refreshedUser.email ?: email.trim()),
                    "displayName" to displayName.trim(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            profile.update(
                mapOf(
                    "displayName" to displayName.trim(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    fun signOut() {
        auth.signOut()
    }

    fun currentUserId(): String? = auth.currentUser?.uid
}
