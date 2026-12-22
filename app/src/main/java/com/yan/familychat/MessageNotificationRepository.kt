package com.yan.familychat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

object MessageNotificationRepository {
    // Push delivery must never delay or fail the message send that
    // triggered it, so sends hand off to this scope and return at once.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Fire-and-forget variant used on the send path. */
    fun notifyMessageInBackground(chatId: String, messageId: String) {
        scope.launch { notifyMessage(chatId, messageId) }
    }

    /**
     * Ask the Worker to push this message to the other chat members.
     * Returns whether the Worker accepted the request (2xx); transient
     * 502/503/network failures are retried once inside [WorkerPushClient],
     * 429 is not. The message itself is already saved either way.
     */
    suspend fun notifyMessage(chatId: String, messageId: String): Boolean {
        val payload = JSONObject()
            .put("action", "message-notification")
            .put("chatId", chatId)
            .put("messageId", messageId)
        return WorkerPushClient.post(payload, readTimeoutMs = 10_000)
    }
}
