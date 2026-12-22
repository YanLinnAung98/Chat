package com.yan.familychat

import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest
import kotlin.random.Random

/**
 * FCM token lifecycle.
 *
 * All token operations (sign-in sync, onNewToken save, sign-out clear) are
 * serialized through [lifecycleMutex] so a sign-out `deleteToken()` can
 * never race a re-sync: whichever runs second sees the final state, and a
 * sync queued behind a clear fetches a fresh token only after the old one
 * was invalidated. [generation] is bumped synchronously when sign-out
 * starts; syncs/saves captured before that abort instead of resurrecting
 * the previous account's token document. Nothing here blocks the main
 * thread: sign-out cleanup is initiated synchronously (while still
 * authenticated) but awaited in the background.
 */
object FcmTokenRepository {
    /** Devices kept per account; older token docs beyond this are pruned. */
    private const val MAX_TOKENS_PER_USER = 5

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()

    @Volatile
    private var generation = 0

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

    private fun isCurrent(uid: String, gen: Int): Boolean =
        gen == generation && FirebaseAuth.getInstance().currentUser?.uid == uid

    /**
     * Register this device's token for the signed-in user. The first
     * attempt runs inline; on failure (offline, FCM/Firestore hiccup) two
     * more attempts run in the background with jittered backoff, so a
     * transient failure at sign-in does not leave the phone unregistered
     * until the next launch. Never throws.
     */
    suspend fun syncCurrentDevice() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val gen = generation
        // Launch sweep for missed calls runs off the same sign-in/launch
        // hook, independently of whether token sync succeeds.
        runCatching {
            FirebaseCallRepository.sweepMissedIncomingCallsInBackground(
                FirebaseApp.getInstance().applicationContext, uid
            )
        }
        if (attemptSync(uid, gen)) return
        scope.launch {
            for (backoffMs in listOf(5_000L, 20_000L)) {
                delay(backoffMs + Random.nextLong(2_000L))
                if (!isCurrent(uid, gen)) return@launch
                if (attemptSync(uid, gen)) return@launch
            }
        }
    }

    private suspend fun attemptSync(uid: String, gen: Int): Boolean =
        lifecycleMutex.withLock {
            if (!isCurrent(uid, gen)) return@withLock false
            try {
                val token = withTimeoutOrNull(15_000) {
                    FirebaseMessaging.getInstance().token.await()
                } ?: return@withLock false
                // Sign-out may have started while the token was fetched;
                // the clear queued behind this lock deletes what we save,
                // but aborting here avoids the pointless write entirely.
                if (!isCurrent(uid, gen)) return@withLock false
                cacheToken(uid, token)
                withTimeoutOrNull(15_000) { saveToken(uid, token) }
                    ?: return@withLock false
                withTimeoutOrNull(10_000) { pruneExcessTokenDocs(uid, token) }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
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
     * that a notification's recipient matches the signed-in user, and
     * `deleteToken()` invalidates the delivery target even if the Firestore
     * document delete loses the race with sign-out).
     */
    suspend fun clearCurrentDeviceToken() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        generation++
        clearLocked(uid, cachedTokenFor(uid))
    }

    /**
     * Sign-out variant used by MainActivity immediately before
     * `auth.signOut()`. Never blocks the calling (main) thread.
     *
     * The generation bump and cache clear happen synchronously, so any
     * queued sync/save for the old account aborts. When no token operation
     * is in flight, the document delete and `deleteToken()` are also
     * *initiated* synchronously — while the user is still authenticated —
     * and merely awaited in the background under the lifecycle mutex, so a
     * following sign-in sync cannot fetch a token until invalidation has
     * completed. If a sync is in flight, the clear queues behind it in the
     * background instead; the document delete may then be rejected after
     * sign-out, but `deleteToken()` still invalidates the token (the stale
     * document is pruned by the Worker on UNREGISTERED) and the messaging
     * service's recipient check covers the window.
     */
    fun clearCurrentDeviceTokenInBackground() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        generation++
        val token = cachedTokenFor(uid)
        if (cachedUid == uid) {
            cachedUid = null
            cachedToken = null
        }
        if (lifecycleMutex.tryLock()) {
            val deleteTask = token?.let { runCatching { tokenDocument(uid, it).delete() }.getOrNull() }
            val invalidateTask = runCatching { FirebaseMessaging.getInstance().deleteToken() }.getOrNull()
            scope.launch {
                try {
                    withTimeoutOrNull(3_000) { deleteTask?.await() }
                    withTimeoutOrNull(3_000) { invalidateTask?.await() }
                } catch (_: Exception) {
                    // Best-effort; see class doc.
                } finally {
                    lifecycleMutex.unlock()
                }
            }
        } else {
            scope.launch { clearLocked(uid, token) }
        }
    }

    /** Serialized clear; every step time-boxed so it can never hang offline. */
    private suspend fun clearLocked(uid: String, tokenHint: String?) {
        lifecycleMutex.withLock {
            val token = tokenHint ?: runCatching {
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
    }

    /**
     * `onNewToken` save, with bounded retry: a rotated token that fails to
     * save (offline at rotation time) is retried twice with jittered
     * backoff instead of leaving the old, dead token registered. Aborts if
     * the account signs out meanwhile. With no signed-in user there is
     * nothing to save; the next sign-in sync fetches the current token.
     */
    fun saveTokenForSignedInUser(token: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val gen = generation
        cacheToken(uid, token)
        scope.launch {
            val backoffs = listOf(0L, 2_000L, 8_000L)
            for ((index, backoffMs) in backoffs.withIndex()) {
                if (index > 0) delay(backoffMs + Random.nextLong(1_000L))
                if (!isCurrent(uid, gen)) return@launch
                val saved = lifecycleMutex.withLock {
                    if (!isCurrent(uid, gen)) return@withLock false
                    try {
                        withTimeoutOrNull(15_000) { saveToken(uid, token) } != null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                }
                if (saved) return@launch
            }
        }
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
