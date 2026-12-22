package com.yan.familychat

import org.json.JSONObject

object IncomingCallNotifier {
    /**
     * Ask the Worker to push the incoming-call alert for [callId].
     * Returns whether the Worker accepted the request (2xx); transient
     * 502/503/network failures are retried once inside [WorkerPushClient]
     * (the call keeps ringing for ~45s, so one quick retry is worthwhile),
     * 429 (duplicate claim / pair rate limit) is not retried.
     */
    suspend fun notify(callId: String): Boolean {
        val payload = JSONObject().put("callId", callId)
        return WorkerPushClient.post(payload, readTimeoutMs = 8_000)
    }
}
