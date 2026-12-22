package com.yan.familychat

import com.google.firebase.auth.EmailAuthProvider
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

    /**
     * Changes the password after re-authenticating with the current one.
     * Accounts sign in with a username-mapped email alias, so the
     * credential is built from that same alias (the signed-in user's
     * email). Reauth also satisfies Firebase's recent-login requirement
     * for updatePassword.
     */
    suspend fun changePassword(currentPassword: String, newPassword: String) {
        validatePassword(newPassword)
        require(currentPassword.isNotEmpty()) { "Current password is required." }
        require(newPassword != currentPassword) {
            "New password must be different from the current password."
        }
        val user = auth.currentUser ?: error("Please sign in first.")
        val alias = user.email?.takeIf { it.isNotBlank() }
            ?: error("Please sign in again to change your password.")
        val credential = EmailAuthProvider.getCredential(alias, currentPassword)
        user.reauthenticate(credential).await()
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
/**
 * Burmese-first mapping for account errors (auth, register, password
 * change). Shared by MainActivity and ProfileScreen so both surfaces
 * explain the same failure the same way.
 */
internal fun burmeseAccountError(e: Exception, passwordChange: Boolean = false): String {
    val raw = e.localizedMessage.orEmpty()
    val msg = raw.lowercase()
    return when {
        "username must be 3" in msg ->
            "Username သည် အက္ခရာ ၃–၂၄ လုံး ဖြစ်ရမည်ဖြစ်ပြီး a-z, 0-9, _, ., - သာ သုံးနိုင်ပါသည်။"
        "password must be at least 8" in msg ->
            "Password သည် အနည်းဆုံး အက္ခရာ ၈ လုံး ရှိရပါမည်။"
        "current password is required" in msg ->
            "လက်ရှိ Password ကို ထည့်ပေးပါ။"
        "different from the current" in msg ->
            "Password အသစ်သည် လက်ရှိ Password နှင့် မတူရပါ။"
        "display name must" in msg ->
            "အမည်သည် အက္ခရာ ၁–၆၀ လုံး ဖြစ်ရပါမည်။"
        "already linked to another" in msg || "already in use" in msg || "email-already" in msg ->
            "ဒီ Username ကို အခြားသူတစ်ဦး သုံးထားပြီးပါပြီ။ အခြား Username တစ်ခု ရွေးပေးပါ။"
        "requires-recent-login" in msg || "recent login" in msg || "credential-too-old" in msg ->
            "လုံခြုံရေးအတွက် အကောင့်မှ ထွက်ပြီး ပြန်ဝင်ပြီးမှ Password ပြောင်းပေးပါ။"
        "password is invalid" in msg || "invalid-credential" in msg ||
            "invalid_login_credentials" in msg || "no user record" in msg ||
            "user-not-found" in msg || "malformed" in msg || "wrong-password" in msg ->
            if (passwordChange) "လက်ရှိ Password မှားနေပါသည်။ ပြန်စစ်ပြီး ထပ်ကြိုးစားပါ။"
            else "Username သို့မဟုတ် Password မှားနေပါသည်။ ပြန်စစ်ပြီး ထပ်ကြိုးစားပါ။"
        "weak password" in msg || "weak-password" in msg ->
            "Password အားနည်းလွန်းပါသည်။ ပိုရှည်ပြီး ခန့်မှန်းရခက်သော Password သုံးပေးပါ။"
        "too many" in msg || "too-many-requests" in msg ->
            "ကြိုးစားမှု များလွန်းသောကြောင့် ခဏစောင့်ပြီးမှ ထပ်ကြိုးစားပါ။"
        "network" in msg || "unavailable" in msg || "timeout" in msg ->
            "အင်တာနက် ချိတ်ဆက်မှု မရပါ။ ချိတ်ဆက်မှုကို စစ်ဆေးပြီး ထပ်ကြိုးစားပါ။"
        "sign in again" in msg || "sign in first" in msg ->
            "ကျေးဇူးပြု၍ အကောင့်သို့ ပြန်ဝင်ပေးပါ။"
        raw.isNotBlank() -> "မအောင်မြင်ပါ။ ထပ်မံကြိုးစားပါ။ ($raw)"
        else -> "မအောင်မြင်ပါ။ ထပ်မံကြိုးစားပါ။"
    }
}
