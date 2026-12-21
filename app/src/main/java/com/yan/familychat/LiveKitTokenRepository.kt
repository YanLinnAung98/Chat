package com.yan.familychat

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class LiveKitCredentials(
    val serverUrl: String,
    val participantToken: String
)

object LiveKitTokenRepository {
    suspend fun fetch(callId: String): LiveKitCredentials {
        val endpoint = BuildConfig.FCM_WORKER_URL.trim()
        require(endpoint.startsWith("https://")) { "Cloudflare Worker URL ကို Build ထဲမှာ မထည့်ရသေးပါ။" }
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
                    .put("action", "livekit-token")
                    .put("callId", callId)
                    .toString()
                connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    // Surface the Worker's safe diagnostics (error code, stage,
                    // missing config NAMES only) so deployment problems are
                    // identifiable from the phone instead of a bare 500.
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
                        "ဖုန်းခေါ်ဆိုမှု ချိတ်ဆက်မရပါ။ LiveKit token request failed ($status): ${detail ?: "unknown"}"
                    )
                }
                val response = JSONObject(responseText)
                val serverUrl = response.optString("serverUrl")
                val token = response.optString("participantToken")
                require(serverUrl.startsWith("wss://") && token.isNotBlank()) {
                    "Worker မှ LiveKit connection details မမှန်ကန်ပါ။"
                }
                LiveKitCredentials(serverUrl, token)
            } finally {
                connection?.disconnect()
            }
        }
    }
}
