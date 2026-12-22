package com.yan.familychat

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

/**
 * Shared client for the Cloudflare Worker's push actions
 * (message-notification / incoming-call).
 *
 * Bounded retry: at most [MAX_ATTEMPTS] attempts total, and only for
 * transient failures — HTTP 502/503 from the Worker or a network-level
 * [IOException] (connect/read timeout, connection reset). 429 (rate
 * limited / duplicate claim) and every other status are returned
 * immediately: retrying a 429 would only add load, and the Worker's
 * claim docs already make a later, user-driven retry safe. The pause
 * between attempts is jittered so many family phones do not retry in
 * lockstep after a Worker blip.
 */
internal object WorkerPushClient {
    private const val MAX_ATTEMPTS = 2

    /**
     * POST [payload] to the Worker with the signed-in user's ID token.
     * Returns true only on a 2xx response; false for a missing/non-HTTPS
     * endpoint, no signed-in user, or a failed (possibly retried) request.
     */
    suspend fun post(payload: JSONObject, readTimeoutMs: Int): Boolean {
        val endpoint = BuildConfig.FCM_WORKER_URL.trim()
        // Never send the ID token to a non-HTTPS endpoint.
        if (!endpoint.startsWith("https://")) return false
        val idToken = try {
            FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return false

        return withContext(Dispatchers.IO) {
            for (attempt in 1..MAX_ATTEMPTS) {
                val status = try {
                    postOnce(endpoint, idToken, payload, readTimeoutMs)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    // Network failure: retryable, same as 502/503.
                    -1
                } catch (_: Exception) {
                    return@withContext false
                }
                if (status in 200..299) return@withContext true
                val retryable = status == -1 || status == 502 || status == 503
                if (!retryable || attempt >= MAX_ATTEMPTS) return@withContext false
                delay(400L + Random.nextLong(500L))
            }
            false
        }
    }

    private fun postOnce(
        endpoint: String,
        idToken: String,
        payload: JSONObject,
        readTimeoutMs: Int
    ): Int {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty("Authorization", "Bearer $idToken")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            return connection.responseCode
        } finally {
            connection?.disconnect()
        }
    }
}
