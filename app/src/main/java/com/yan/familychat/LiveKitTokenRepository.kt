package com.yan.familychat

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.webrtc.PeerConnection
import java.net.HttpURLConnection
import java.net.URL

/**
 * ICE configuration for one peer-to-peer WebRTC call.
 *
 * (This file keeps its historical name from the LiveKit era; the class is
 * the ICE-server repository now. Snapshot pushes cannot delete/rename
 * files, so the filename stays until a manual rename is possible.)
 *
 * [turnConfigured] is false when the Worker has no TURN secrets yet (or
 * TURN credential minting failed): the call then tries direct
 * peer-to-peer with public STUN only, which connects on many networks
 * but can fail behind strict NAT until TURN is configured.
 */
data class IceConfig(
    val servers: List<PeerConnection.IceServer>,
    val turnConfigured: Boolean,
    val missing: List<String> = emptyList()
)

object IceServerRepository {
    // TURN credentials live ~1 hour; cache TURN-bearing configs in-process
    // so a quick second call (or an ICE restart) does not hit the Worker's
    // per-call rate limit. STUN-only configs are never cached, so adding
    // the TURN secrets takes effect on the very next call.
    @Volatile private var cached: IceConfig? = null
    @Volatile private var cachedAtMillis: Long = 0L
    private const val CACHE_TTL_MS = 50 * 60 * 1000L

    fun stunOnly(): IceConfig = IceConfig(
        servers = listOf(
            PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        ),
        turnConfigured = false
    )

    suspend fun fetch(callId: String): IceConfig {
        cached?.takeIf {
            it.turnConfigured && System.currentTimeMillis() - cachedAtMillis < CACHE_TTL_MS
        }?.let { return it }

        val endpoint = BuildConfig.FCM_WORKER_URL.trim()
        // No Worker configured: direct peer-to-peer with public STUN can
        // still work, so degrade instead of failing the call outright.
        if (!endpoint.startsWith("https://")) return stunOnly()
        val idToken = FirebaseAuth.getInstance().currentUser
            ?.getIdToken(false)?.await()?.token
            ?: throw IllegalStateException("Firebase sign-in လိုအပ်ပါတယ်။")

        return withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    doOutput = true
                    setRequestProperty("Authorization", "Bearer $idToken")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "application/json")
                }
                val payload = JSONObject()
                    .put("action", "ice-servers")
                    .put("callId", callId)
                    .toString()
                connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    // Auth/party errors are real call errors and must
                    // surface with the Worker's safe diagnostics (error
                    // code, stage, missing config NAMES only). Transient
                    // failures (429 rate limit, 5xx) degrade to STUN-only
                    // so a direct connection can still be attempted.
                    if (status == 429 || status >= 500) return@withContext stunOnly()
                    val detail = runCatching {
                        val json = JSONObject(responseText)
                        buildString {
                            append(json.optString("error").ifBlank { "unknown" })
                            json.optString("stage").takeIf { it.isNotBlank() }
                                ?.let { append(" [stage: ").append(it).append("]") }
                            json.optJSONArray("missing")?.let { missing ->
                                val names = (0 until missing.length())
                                    .mapNotNull { missing.optString(it).takeIf(String::isNotBlank) }
                                if (names.isNotEmpty()) {
                                    append(" [missing: ").append(names.joinToString(", ")).append("]")
                                }
                            }
                        }
                    }.getOrNull()
                    throw IllegalStateException(
                        "ဖုန်းခေါ်ဆိုမှု ချိတ်ဆက်မရပါ။ ICE server request failed ($status): ${detail ?: "unknown"}"
                    )
                }
                val response = JSONObject(responseText)
                val servers = parseIceServers(response)
                if (servers.isEmpty()) return@withContext stunOnly()
                val missing = response.optJSONArray("missing")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
                } ?: emptyList()
                val config = IceConfig(
                    servers = servers,
                    turnConfigured = response.optBoolean("turnConfigured", false),
                    missing = missing
                )
                if (config.turnConfigured) {
                    cached = config
                    cachedAtMillis = System.currentTimeMillis()
                }
                config
            } catch (e: IllegalStateException) {
                throw e
            } catch (e: Exception) {
                // Worker unreachable (network): STUN-only direct attempt.
                stunOnly()
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun parseIceServers(response: JSONObject): List<PeerConnection.IceServer> {
        val array = response.optJSONArray("iceServers") ?: return emptyList()
        val servers = mutableListOf<PeerConnection.IceServer>()
        for (i in 0 until array.length()) {
            val entry = array.optJSONObject(i) ?: continue
            val urls = mutableListOf<String>()
            val rawUrls = entry.optJSONArray("urls")
            if (rawUrls != null) {
                for (j in 0 until rawUrls.length()) {
                    rawUrls.optString(j).takeIf { it.isNotBlank() }?.let { urls += it }
                }
            } else {
                entry.optString("urls").takeIf { it.isNotBlank() }?.let { urls += it }
            }
            if (urls.isEmpty()) continue
            val builder = PeerConnection.IceServer.builder(urls)
            entry.optString("username").takeIf { it.isNotBlank() }
                ?.let { builder.setUsername(it) }
            entry.optString("credential").takeIf { it.isNotBlank() }
                ?.let { builder.setPassword(it) }
            servers += builder.createIceServer()
        }
        return servers
    }
}
