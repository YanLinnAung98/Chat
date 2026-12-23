const PROJECT_ID = "chat-a447e";
const FIREBASE_AUTH_LOOKUP = "https://identitytoolkit.googleapis.com/v1/accounts:lookup";
const OAUTH_TOKEN_URL = "https://oauth2.googleapis.com/token";
const FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
const FIRESTORE_SCOPE = "https://www.googleapis.com/auth/datastore";
const MAX_CALL_AGE_MS = 120_000;
const MAX_ACTIVE_CALL_AGE_MS = 4 * 60 * 60 * 1000;
const MAX_FCM_TOKENS = 5;
const UPSTREAM_TIMEOUT_MS = 8_000;
const FANOUT_BUDGET_MS = 20_000;
// Message fan-out: at most this many recipients processed concurrently
// (each with up to MAX_FCM_TOKENS device sends), all under one deadline.
export const FANOUT_CONCURRENCY = 10;
// Incoming-call push rate limit per caller+callee pair: calling a
// different family member right away is fine, re-ringing the same person
// within this window is not.
export const CALL_PAIR_RATE_LIMIT_MS = 10_000;
const CLAIM_TTL_MS = 30 * 24 * 60 * 60 * 1000;
// Per-sender message-notification budget: generous enough that rapid family
// sends are unaffected, low enough to stop a runaway/abusive client.
export const MESSAGE_RATE_LIMIT = 30;
export const MESSAGE_RATE_WINDOW_MS = 60_000;
// The web companion is published to GitHub Pages from this repository
// (web/ only); only that exact origin gets CORS access. Android native
// clients send no Origin and are unaffected.
export const ALLOWED_WEB_ORIGIN = "https://yanlinnaung98.github.io";
let cachedAccessToken = null;
let cachedAccessTokenExpiry = 0;
let cachedEnv = null;

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") return corsPreflight(request);
    const response = await handleRequest(request, env);
    return withCors(response, request);
  }
};

export function isAllowedWebOrigin(origin) {
  return origin === ALLOWED_WEB_ORIGIN;
}

function corsHeaders(request) {
  const origin = request.headers.get("origin");
  if (!isAllowedWebOrigin(origin)) return {};
  return {
    "access-control-allow-origin": origin,
    "vary": "Origin"
  };
}

function withCors(response, request) {
  const headers = corsHeaders(request);
  if (!Object.keys(headers).length) return response;
  const merged = new Headers(response.headers);
  for (const [name, value] of Object.entries(headers)) merged.set(name, value);
  return new Response(response.body, { status: response.status, headers: merged });
}

function corsPreflight(request) {
  if (!isAllowedWebOrigin(request.headers.get("origin"))) {
    return json({ error: "cors_origin_not_allowed" }, 403);
  }
  return new Response(null, {
    status: 204,
    headers: {
      ...corsHeaders(request),
      "access-control-allow-methods": "POST, OPTIONS",
      "access-control-allow-headers": "Authorization, Content-Type",
      "access-control-max-age": "86400",
      "cache-control": "no-store"
    }
  });
}

async function handleRequest(request, env) {
    if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);
    if (request.headers.get("content-type")?.split(";")[0].trim().toLowerCase() !== "application/json") {
      return json({ error: "content_type_required" }, 415);
    }
    const auth = request.headers.get("authorization") || "";
    const match = /^Bearer ([\w.-]+)$/.exec(auth);
    if (!match) return json({ error: "unauthorized" }, 401);
    let body;
    try {
      const raw = await request.text();
      if (raw.length > 2048) return json({ error: "payload_too_large" }, 413);
      body = JSON.parse(raw);
    } catch {
      return json({ error: "invalid_json" }, 400);
    }
    const callId = body?.callId;
    const action = body?.action || "incoming-call";
    if (action !== "incoming-call" && action !== "ice-servers" && action !== "message-notification") {
      return json({ error: "unsupported_action" }, 400);
    }
    // Cheap input validation before any upstream call (identity lookup/OAuth).
    if (action !== "message-notification" && !isSafeDocumentId(callId)) {
      return json({ error: "invalid_call_id" }, 400);
    }
    const chatId = body?.chatId;
    const messageId = body?.messageId;
    if (action === "message-notification" &&
        (!isSafeDocumentId(chatId) || !isSafeDocumentId(messageId))) {
      return json({ error: "invalid_message_reference" }, 400);
    }

    let stage = "validate_configuration";
    try {
      // Report missing configuration by NAME only (names are documented in
      // fcm-worker/README.md; values are never exposed) so a misconfigured
      // deployment is diagnosable from the app instead of a bare 500.
      const missingWebKey = missingSecrets(env, ["FIREBASE_WEB_API_KEY"]);
      if (missingWebKey.length) {
        return json({ error: "worker_not_configured", stage, missing: missingWebKey }, 503);
      }
      stage = "verify_firebase_identity";
      const identity = await verifyFirebaseIdToken(match[1], env.FIREBASE_WEB_API_KEY.trim());
      stage = "validate_configuration";
      // TURN secrets are deliberately NOT required here: with no provider
      // secrets at all, ice-servers falls back to the free no-signup
      // OpenRelay TURN (see openRelayIceServers), so relay works with no
      // payment card and no account.
      const missingConfig = missingSecrets(env, [
        "GOOGLE_SERVICE_ACCOUNT_EMAIL",
        "GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY"
      ]);
      if (missingConfig.length) {
        return json({
          error: "worker_not_configured",
          stage, missing: missingConfig
        }, 503);
      }
      stage = "google_service_account_oauth";
      const googleToken = await getGoogleAccessToken(env);
      if (action === "ice-servers") {
        stage = "firestore_read";
        return await issueIceServers(callId, identity.localId, googleToken, env,
          (next) => { stage = next; });
      }
      if (action === "message-notification") {
        stage = "firestore_read";
        return await sendMessageNotifications(chatId, messageId, identity.localId, googleToken,
          (next) => { stage = next; });
      }
      stage = "firestore_read";
      const call = await getDocument(googleToken, `calls/${callId}`);
      if (!call) return json({ error: "call_not_found" }, 404);
      if (call.callerId !== identity.localId) return json({ error: "forbidden" }, 403);
      if (call.status !== "ringing" || !["audio", "video"].includes(call.mode)) {
        return json({ error: "call_not_ringing" }, 409);
      }
      if (!isSafeDocumentId(call.chatId) || !isSafeDocumentId(call.calleeId) || call.calleeId === call.callerId) {
        return json({ error: "invalid_call_record" }, 400);
      }
      const createdAt = Date.parse(call.createdAt || "");
      if (!Number.isFinite(createdAt) || Date.now() - createdAt > MAX_CALL_AGE_MS || createdAt > Date.now() + 30_000) {
        return json({ error: "call_expired" }, 410);
      }

      const [chat, caller, tokenDocs] = await Promise.all([
        getDocument(googleToken, `chats/${call.chatId}`),
        getDocument(googleToken, `users/${call.callerId}`),
        listDocuments(googleToken, `users/${call.calleeId}/fcmTokens`)
      ]);
      if (!chat || chat.type !== "direct" || !Array.isArray(chat.memberIds) ||
          chat.memberIds.length !== 2 || !chat.memberIds.includes(call.callerId) ||
          !chat.memberIds.includes(call.calleeId)) {
        return json({ error: "chat_membership_invalid" }, 403);
      }
      if (!caller) return json({ error: "caller_profile_missing" }, 403);

      const tokenDocsSelected = selectFcmTokenDocs(tokenDocs);
      if (tokenDocsSelected.length === 0) return json({ error: "no_valid_recipient_tokens" }, 404);

      // Atomically claim both this call and a 10-second caller+callee pair
      // rate-limit slot. Firestore create-only preconditions make
      // duplicate/replayed requests fail closed.
      stage = "firestore_claim";
      const claimResult = await claimOnce(googleToken, callId, call.callerId, call.calleeId);
      if (!claimResult) return json({ error: "duplicate_or_rate_limited" }, 429);

      const callerName = String(caller.displayName || "Family Chat member").slice(0, 60);
      // Chat mute (mutedChats) intentionally does NOT suppress incoming
      // calls: muting a conversation must never hide a ringing phone.
      stage = "fcm_send";
      const result = await sendToRecipient(googleToken, call.calleeId, tokenDocsSelected, {
        type: "incoming_call",
        callId,
        calleeId: call.calleeId,
        mode: call.mode,
        callerName
      }, { ttl: "45s" }, Date.now() + FANOUT_BUDGET_MS);
      const recipients = [{ recipientId: call.calleeId, sent: result.sent, failed: result.failed }];
      if (result.sent === 0) {
        // Total delivery failure: release the claim so a retry can succeed
        // (the 10s caller+callee pair rate limit still applies to that retry).
        const claimReleased = await deleteDocument(
          googleToken, `calls/${callId}/serverNotifications/fcm`);
        return json({
          ok: false, error: "fcm_delivery_failed",
          sent: 0, failed: result.failed, recipients, claimReleased
        }, 502);
      }
      return json({
        ok: true, sent: result.sent, failed: result.failed, recipients,
        ...(result.failed > 0 ? { degraded: true } : {})
      });
    } catch (error) {
      const status = error?.status || 500;
      // Log only a fixed stage and error class. Never log tokens, request bodies,
      // Firebase IDs, private keys, or upstream response bodies.
      console.error("worker_request_failed", JSON.stringify({
        action,
        stage,
        errorName: typeof error?.name === "string" ? error.name.slice(0, 40) : "Error"
      }));
      return json({
        error: status === 401 ? "unauthorized" : "request_failed",
        stage: status >= 500 ? (error?.stage || stage) : undefined
      }, status);
    }
}

// Milliseconds left until `deadline`, clamped to the per-call upstream
// timeout; at least 1 so fetchWithTimeout always gets a usable budget
// (callers check expiry separately and skip instead of sending).
function remainingMs(deadline) {
  return Math.max(1, Math.min(UPSTREAM_TIMEOUT_MS, deadline - Date.now()));
}

// Promise.all with a concurrency cap, preserving input order. Exported
// for tests.
export async function mapWithConcurrency(items, limit, worker) {
  const results = new Array(items.length);
  let next = 0;
  async function run() {
    while (next < items.length) {
      const index = next++;
      results[index] = await worker(items[index], index);
    }
  }
  await Promise.all(
    Array.from({ length: Math.min(limit, items.length) }, () => run()));
  return results;
}

// Push preview text. Photo messages store the caption (or the
// '📷 ဓာတ်ပုံ' placeholder) in text; caption previews get a 📷 prefix
// and a caption-less photo falls back to the placeholder. Exported
// for tests.
export function messagePreviewFor(message) {
  const text = String(message?.text || "").replace(/\s+/g, " ").trim();
  if (message?.type === "image") {
    if (!text || text === "📷 ဓာတ်ပုံ") return "📷 ဓာတ်ပုံ";
    return ("📷 " + text).slice(0, 120);
  }
  return (text || "New message").slice(0, 120);
}

async function sendMessageNotifications(chatId, messageId, senderId, accessToken, setStage = () => {}) {
  if (!isSafeDocumentId(senderId)) return json({ error: "invalid_sender" }, 403);
  const [chat, message, sender] = await Promise.all([
    getDocument(accessToken, `chats/${chatId}`),
    getDocument(accessToken, `chats/${chatId}/messages/${messageId}`),
    getDocument(accessToken, `users/${senderId}`)
  ]);
  if (!chat || !Array.isArray(chat.memberIds) || !chat.memberIds.includes(senderId)) {
    return json({ error: "chat_access_denied" }, 403);
  }
  if (!message || message.senderId !== senderId ||
      (message.type !== "text" && message.type !== "image")) {
    return json({ error: "message_not_owned" }, 403);
  }
  const createdAt = Date.parse(message.createdAt || "");
  if (!Number.isFinite(createdAt) || Date.now() - createdAt > 120_000 || createdAt > Date.now() + 30_000) {
    return json({ error: "message_notification_expired" }, 410);
  }
  setStage("firestore_claim");
  if (!(await claimMessageOnce(accessToken, chatId, messageId))) {
    return json({ ok: true, sent: 0, duplicate: true });
  }
  if (!(await claimMessageRateLimit(accessToken, senderId))) {
    // Release the per-message claim so a retry after the window can deliver.
    const claimReleased = await deleteDocument(
      accessToken, `chats/${chatId}/messages/${messageId}/serverNotifications/fcm`);
    return json({
      ok: false, error: "message_notification_rate_limited",
      sent: 0, failed: 0, claimReleased
    }, 429);
  }
  setStage("fcm_send");
  const recipientIds = selectRecipientIds(chat.memberIds, senderId);
  const senderName = String(sender?.displayName || "Family Chat member").slice(0, 60);
  const preview = messagePreviewFor(message);
  // Fan out to recipients with bounded concurrency under one total send
  // budget; the deadline is threaded into every upstream call (mute/token
  // lookups and FCM sends) so no single recipient can hold the request
  // open past the budget.
  const deadline = Date.now() + FANOUT_BUDGET_MS;
  const recipients = await mapWithConcurrency(recipientIds, FANOUT_CONCURRENCY, async (recipientId) => {
    if (Date.now() >= deadline) {
      return { recipientId, sent: 0, failed: 0, skipped: true };
    }
    try {
      // Chat mute suppresses message push only (never incoming calls).
      const mute = await getDocument(accessToken,
        `users/${recipientId}/mutedChats/${chatId}`, remainingMs(deadline));
      if (mute) return { recipientId, sent: 0, failed: 0, muted: true };
      const docs = await listDocuments(accessToken,
        `users/${recipientId}/fcmTokens`, remainingMs(deadline));
      const tokenDocs = selectFcmTokenDocs(docs);
      if (!tokenDocs.length) return { recipientId, sent: 0, failed: 0, noTokens: true };
      if (Date.now() >= deadline) {
        return { recipientId, sent: 0, failed: 0, skipped: true };
      }
      const result = await sendToRecipient(accessToken, recipientId, tokenDocs, {
        type: "chat_message", chatId, messageId, senderId, recipientId,
        senderName, messagePreview: preview
      }, { ttl: "86400s", collapseKey: `chat_${chatId}` }, deadline);
      return { recipientId, sent: result.sent, failed: result.failed };
    } catch {
      // One recipient's lookup failure must not sink the others; surface it
      // as an explicit per-recipient failure instead.
      return { recipientId, sent: 0, failed: 0, error: true };
    }
  });
  const sent = recipients.reduce((sum, r) => sum + r.sent, 0);
  const failed = recipients.reduce((sum, r) => sum + r.failed, 0);
  const degraded = recipients.some(r => r.failed > 0 || r.skipped || r.error || r.noTokens);
  const deliverable = recipients.filter(r => !r.muted).length;
  if (deliverable > 0 && sent === 0) {
    // Nothing was delivered: release the claim so a retry can succeed and
    // report failure explicitly instead of a silent ok:true with sent:0.
    const claimReleased = await deleteDocument(
      accessToken, `chats/${chatId}/messages/${messageId}/serverNotifications/fcm`);
    return json({
      ok: false, error: "fcm_delivery_failed",
      sent: 0, failed, recipients, degraded: true, claimReleased
    }, 502);
  }
  return json({ ok: true, sent, failed, recipients, ...(degraded ? { degraded: true } : {}) });
}

// Claim/rate-limit docs carry expireAt so a Firestore TTL policy (to be
// enabled on these collections in the Firebase console) can garbage-collect
// them; until then the field is inert.
export function claimFields(kind, now = Date.now()) {
  return {
    createdAt: { timestampValue: new Date(now).toISOString() },
    expireAt: { timestampValue: new Date(now + CLAIM_TTL_MS).toISOString() },
    kind: { stringValue: kind }
  };
}

async function claimMessageOnce(accessToken, chatId, messageId) {
  const base = `projects/${PROJECT_ID}/databases/(default)/documents`;
  const path = `chats/${chatId}/messages/${messageId}/serverNotifications/fcm`;
  const response = await googleFetch(accessToken, `https://firestore.googleapis.com/v1/${base}:commit`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ writes: [{
      update: { name: `${base}/${path}`, fields: claimFields("chat_message") },
      currentDocument: { exists: false }
    }] })
  }, "firestore");
  if (response.status === 409 || response.status === 400) return false;
  if (!response.ok) throw stageError("message_notification_claim_failed", "firestore_claim");
  return true;
}

// Pure decision for the per-sender message-notification window. `existing`
// is the decoded claim doc ({count, windowStartedAt}) or null/invalid, in
// which case a fresh window starts. Exported for tests.
export function messageRateLimitDecision(existing, now = Date.now()) {
  const started = Date.parse(existing?.windowStartedAt || "");
  const count = Number(existing?.count);
  if (!Number.isFinite(started) || !Number.isFinite(count) || count < 0 ||
      now - started >= MESSAGE_RATE_WINDOW_MS || started > now + 30_000) {
    return { allowed: true, count: 1, windowStartedAt: now };
  }
  if (count >= MESSAGE_RATE_LIMIT) {
    return { allowed: false, count, windowStartedAt: started };
  }
  return { allowed: true, count: count + 1, windowStartedAt: started };
}

// Claim-doc pattern (same as the call/ICE limiters): read the sender's
// counter doc, then commit the increment under an updateTime/exists
// precondition so concurrent sends cannot both slip past the limit. A lost
// race re-reads and re-decides, up to 3 attempts; persistent contention
// fails closed as rate-limited rather than sending uncounted.
async function claimMessageRateLimit(accessToken, senderId) {
  const base = `projects/${PROJECT_ID}/databases/(default)/documents`;
  const path = `users/${senderId}/serverRateLimits/messageNotification`;
  const url = `https://firestore.googleapis.com/v1/${base}/${path}`;
  for (let attempt = 0; attempt < 3; attempt++) {
    const current = await googleFetch(accessToken, url, {}, "firestore");
    let existing = null;
    let precondition;
    if (current.status === 404) {
      precondition = { exists: false };
    } else if (current.ok) {
      const doc = await current.json();
      existing = decodeFields(doc.fields || {});
      if (!doc.updateTime) throw stageError("message_rate_limit_state_invalid", "firestore_claim");
      precondition = { updateTime: doc.updateTime };
    } else {
      throw stageError("message_rate_limit_read_failed", "firestore_claim");
    }
    const now = Date.now();
    const decision = messageRateLimitDecision(existing, now);
    if (!decision.allowed) return false;
    const response = await googleFetch(accessToken, `https://firestore.googleapis.com/v1/${base}:commit`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ writes: [{
        update: {
          name: `${base}/${path}`,
          fields: {
            ...claimFields("message_notification", now),
            count: { integerValue: String(decision.count) },
            windowStartedAt: { timestampValue: new Date(decision.windowStartedAt).toISOString() }
          }
        },
        currentDocument: precondition
      }] })
    }, "firestore");
    if (response.ok) return true;
    if (response.status === 409 || response.status === 400) continue;
    throw stageError("message_rate_limit_claim_failed", "firestore_claim");
  }
  return false;
}

// Age caps for ICE credential issuance: a ringing call may only be joined within
// 120s of creation, an active call within 4h. Returns true when expired.
export function isCallExpiredForToken(call, now = Date.now()) {
  const createdAt = Date.parse(call?.createdAt || "");
  if (!Number.isFinite(createdAt) || createdAt > now + 30_000) return true;
  const cap = call.status === "active" ? MAX_ACTIVE_CALL_AGE_MS : MAX_CALL_AGE_MS;
  return now - createdAt > cap;
}

// Free public STUN (Cloudflare + Google). STUN only helps peers discover
// their public address; it never relays media, so it is safe to hand out
// without credentials.
export function stunOnlyIceServers() {
  return [
    { urls: ["stun:stun.cloudflare.com:3478"] },
    { urls: ["stun:stun.l.google.com:19302"] }
  ];
}

// Metered Open Relay Project static-auth TURN: free, no signup, no card.
// Metered publicly documents this shared secret for services that use
// coturn auth-secret (Nextcloud Talk, Matrix): the credential is the
// TURN REST convention username="<expiry_unix>:<label>",
// credential=base64(HMAC-SHA1(secret, username)). It is a public shared
// relay (20 GB/month class), so credentials are short-lived and only
// handed to verified call parties; media stays DTLS-SRTP encrypted end
// to end, the relay only forwards ciphertext. Ports 80/443 bypass
// restrictive firewalls; turns:443 covers UDP-blocked networks.
const OPENRELAY_STATIC_SECRET = "openrelayprojectsecret";
export const OPENRELAY_TTL_SECONDS = 3600;

export async function openRelayIceServers(nowMs = Date.now()) {
  const username = `${Math.floor(nowMs / 1000) + OPENRELAY_TTL_SECONDS}:familychat`;
  const key = await crypto.subtle.importKey(
    "raw", new TextEncoder().encode(OPENRELAY_STATIC_SECRET),
    { name: "HMAC", hash: "SHA-1" }, false, ["sign"]);
  const signature = new Uint8Array(await crypto.subtle.sign(
    "HMAC", key, new TextEncoder().encode(username)));
  let binary = "";
  for (const byte of signature) binary += String.fromCharCode(byte);
  const credential = btoa(binary);
  return [
    ...stunOnlyIceServers(),
    {
      urls: [
        "turn:staticauth.openrelay.metered.ca:80",
        "turn:staticauth.openrelay.metered.ca:443",
        "turn:staticauth.openrelay.metered.ca:80?transport=tcp",
        "turn:staticauth.openrelay.metered.ca:443?transport=tcp",
        "turns:staticauth.openrelay.metered.ca:443?transport=tcp"
      ],
      username,
      credential
    }
  ];
}

// Normalize Cloudflare's generate-ice-servers response into the array shape
// RTCPeerConnection / org.webrtc consume. Cloudflare returns
// { iceServers: { urls: [...], username, credential } } (an array form is
// also tolerated). Anything malformed is dropped, never passed through:
// a bad entry makes some WebRTC stacks reject the whole configuration.
export function normalizeIceServers(payload) {
  const raw = payload?.iceServers;
  const entries = Array.isArray(raw) ? raw : (raw && typeof raw === "object" ? [raw] : []);
  const out = [];
  for (const entry of entries.slice(0, 8)) {
    if (!entry || typeof entry !== "object") continue;
    const rawUrls = Array.isArray(entry.urls) ? entry.urls : [entry.urls];
    const urls = rawUrls
      .filter(u => typeof u === "string" && u.length <= 256 &&
        /^(stun|turn|turns):[A-Za-z0-9._-]+(:[0-9]{1,5})?(\?transport=(udp|tcp))?$/.test(u))
      .slice(0, 12);
    if (!urls.length) continue;
    const server = { urls };
    if (typeof entry.username === "string" && entry.username.length <= 256) {
      server.username = entry.username;
    }
    if (typeof entry.credential === "string" && entry.credential.length <= 512) {
      server.credential = entry.credential;
    }
    out.push(server);
  }
  return out;
}

export function hasTurnServer(iceServers) {
  return (iceServers || []).some(server =>
    (server.urls || []).some(url => url.startsWith("turn:") || url.startsWith("turns:")));
}

// Short-lived ICE configuration for one 1-to-1 WebRTC call. The caller may
// fetch while ringing; the callee only after accepting, so TURN
// credentials are never minted for a call nobody answered. No payment
// card or signup is required: with no provider secrets the free
// OpenRelay TURN is used, and a failing configured provider degrades to
// the next one instead of failing the call outright.
async function issueIceServers(callId, uid, googleToken, env, setStage = () => {}) {
  if (!isSafeDocumentId(uid)) return json({ error: "invalid_user" }, 403);
  const call = await getDocument(googleToken, `calls/${callId}`);
  if (!call) return json({ error: "call_not_found" }, 404);
  if (!["ringing", "active"].includes(call.status) || !["audio", "video"].includes(call.mode) ||
      ![call.callerId, call.calleeId].includes(uid)) {
    return json({ error: "call_access_denied" }, 403);
  }
  if (!isSafeDocumentId(call.chatId) || !isSafeDocumentId(call.callerId) ||
      !isSafeDocumentId(call.calleeId) || call.callerId === call.calleeId) {
    return json({ error: "invalid_call_record" }, 400);
  }
  if (call.status === "ringing" && uid !== call.callerId) {
    return json({ error: "callee_must_accept_first" }, 409);
  }
  if (isCallExpiredForToken(call)) {
    return json({ error: "call_expired" }, 410);
  }
  const chat = await getDocument(googleToken, `chats/${call.chatId}`);
  if (!chat || chat.type !== "direct" || !Array.isArray(chat.memberIds) ||
      chat.memberIds.length !== 2 || !chat.memberIds.includes(call.callerId) ||
      !chat.memberIds.includes(call.calleeId) || !chat.memberIds.includes(uid)) {
    return json({ error: "chat_membership_invalid" }, 403);
  }
  setStage("firestore_claim");
  if (!(await claimIceRateLimit(googleToken, uid, callId))) {
    return json({ error: "ice_rate_limited" }, 429);
  }
  // TURN provider priority, all card-free except the optional last-but-one:
  // (a) Metered account (free signup, no card, own 20 GB/month) when
  //     METERED_APP_NAME + METERED_API_KEY secrets exist;
  // (b) Cloudflare TURN when TURN_KEY_ID + TURN_KEY_API_TOKEN exist
  //     (needs a payment method on the Cloudflare account, so optional);
  // (c) OpenRelay static-auth, always available, no signup at all.
  // A configured provider that errors degrades to the next one, never to
  // a failed call: direct peer-to-peer plus OpenRelay may still connect.
  setStage("turn_credentials");
  const providers = [];
  if (!missingSecrets(env, ["METERED_APP_NAME", "METERED_API_KEY"]).length) {
    providers.push(["metered", () => fetchMeteredIceServers(env)]);
  }
  if (!missingSecrets(env, ["TURN_KEY_ID", "TURN_KEY_API_TOKEN"]).length) {
    providers.push(["cloudflare", () => fetchCloudflareIceServers(env)]);
  }
  providers.push(["openrelay", () => openRelayIceServers()]);
  for (const [provider, load] of providers) {
    try {
      const iceServers = await load();
      if (!iceServers.length || !hasTurnServer(iceServers)) {
        throw stageError("turn_credentials_invalid", "turn_credentials");
      }
      return json({
        ok: true,
        iceServers,
        turnConfigured: true,
        provider
      });
    } catch (error) {
      // Only the stage/provider is logged; no upstream body is exposed.
      console.error("turn_provider_unavailable", JSON.stringify({
        stage: "turn_credentials",
        provider,
        errorName: typeof error?.name === "string" ? error.name.slice(0, 40) : "Error"
      }));
    }
  }
  // OpenRelay generation is local HMAC and cannot realistically fail;
  // this is a last-resort guard so the call can still try direct P2P.
  return json({
    ok: true,
    iceServers: stunOnlyIceServers(),
    turnConfigured: false,
    provider: "stun-only",
    turnError: "turn_credentials_unavailable"
  });
}

async function fetchMeteredIceServers(env) {
  const appName = env.METERED_APP_NAME.trim().toLowerCase();
  if (!/^[a-z0-9][a-z0-9-]{0,62}$/.test(appName)) {
    throw stageError("metered_app_name_invalid", "turn_credentials");
  }
  const response = await fetchWithTimeout(
    `https://${appName}.metered.live/api/v1/turn/credentials` +
      `?apiKey=${encodeURIComponent(env.METERED_API_KEY.trim())}`,
    { method: "GET" }
  );
  logUpstreamStatus("metered_turn", response.status);
  if (!response.ok) throw stageError("turn_credentials_failed", "turn_credentials");
  const payload = await response.json().catch(() => null);
  // Metered returns the iceServers array directly; tolerate a wrapper too.
  return normalizeIceServers(Array.isArray(payload) ? { iceServers: payload } : payload);
}

async function fetchCloudflareIceServers(env) {
  const response = await fetchWithTimeout(
    `https://rtc.live.cloudflare.com/v1/turn/keys/${encodeURIComponent(env.TURN_KEY_ID.trim())}/credentials/generate-ice-servers`,
    {
      method: "POST",
      headers: {
        "authorization": `Bearer ${env.TURN_KEY_API_TOKEN.trim()}`,
        "content-type": "application/json"
      },
      body: JSON.stringify({ ttl: 3600 })
    }
  );
  logUpstreamStatus("cloudflare_turn", response.status);
  if (!response.ok) throw stageError("turn_credentials_failed", "turn_credentials");
  return normalizeIceServers(await response.json().catch(() => null));
}

async function claimIceRateLimit(accessToken, uid, callId) {
  const base = `projects/${PROJECT_ID}/databases/(default)/documents`;
  const path = `users/${uid}/serverRateLimits/ice_${callId}`;
  const url = `https://firestore.googleapis.com/v1/${base}/${path}`;
  const current = await googleFetch(accessToken, url, {}, "firestore");
  let precondition;
  if (current.status === 404) {
    precondition = { exists: false };
  } else if (current.ok) {
    const doc = await current.json();
    const last = Date.parse(doc.fields?.createdAt?.timestampValue || "");
    if (Number.isFinite(last) && Date.now() - last < 10_000) return false;
    if (!doc.updateTime) throw stageError("ice_rate_limit_state_invalid", "firestore_claim");
    precondition = { updateTime: doc.updateTime };
  } else {
    throw stageError("ice_rate_limit_read_failed", "firestore_claim");
  }
  const response = await googleFetch(accessToken, `https://firestore.googleapis.com/v1/${base}:commit`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({
      writes: [{
        update: {
          name: `${base}/${path}`,
          fields: claimFields("ice_servers")
        },
        currentDocument: precondition
      }]
    })
  }, "firestore");
  if (response.status === 409 || response.status === 400) return false;
  if (!response.ok) throw stageError("ice_rate_limit_claim_failed", "firestore_claim");
  return true;
}

// Recipients come from the chat document; only well-formed, unique user IDs
// may be interpolated into Firestore paths.
export function selectRecipientIds(memberIds, senderId) {
  if (!Array.isArray(memberIds)) return [];
  return [...new Set(memberIds.filter(uid => uid !== senderId && isSafeDocumentId(uid)))];
}

// The same device token can be stored more than once (reinstalls, account
// switches); send to each unique token once, newest registrations first,
// capped per recipient. Document IDs are retained so stale tokens reported
// by FCM can be deleted from Firestore.
export function selectFcmTokenDocs(tokenDocs) {
  const byToken = new Map();
  for (const doc of tokenDocs || []) {
    if (!doc || doc.platform !== "android" || !isValidFcmToken(doc.token)) continue;
    const updatedAt = Date.parse(doc.updatedAt || "");
    const entry = {
      id: typeof doc.__docId === "string" ? doc.__docId
        : (typeof doc.id === "string" ? doc.id : null),
      token: doc.token,
      updatedAt: Number.isFinite(updatedAt) ? updatedAt : 0
    };
    const existing = byToken.get(doc.token);
    if (!existing || entry.updatedAt > existing.updatedAt) byToken.set(doc.token, entry);
  }
  return [...byToken.values()]
    .sort((a, b) => b.updatedAt - a.updatedAt)
    .slice(0, MAX_FCM_TOKENS);
}

export function selectFcmTokens(tokenDocs) {
  return selectFcmTokenDocs(tokenDocs).map(entry => entry.token);
}

// Only UNREGISTERED proves the registration token itself is dead and its
// Firestore document should be removed. INVALID_ARGUMENT is generic (bad
// payload, bad TTL, malformed token, ...) and must NOT delete a token that
// may still be valid, so it is deliberately excluded.
export function isStaleTokenError(errorStatus) {
  return errorStatus === "UNREGISTERED";
}

export function parseFcmErrorStatus(body) {
  const status = body?.error?.status;
  return typeof status === "string" ? status : null;
}

export function isSafeDocumentId(value) {
  return typeof value === "string" && /^[A-Za-z0-9_-]{1,128}$/.test(value);
}

export function isValidFcmToken(value) {
  return typeof value === "string" && value.length >= 20 && value.length <= 4096 &&
    /^[A-Za-z0-9_:\-]+$/.test(value);
}

// Error carrying the pipeline phase that failed, surfaced as `stage` on
// 5xx responses so deployment/runtime faults are diagnosable without
// leaking any request or secret data.
function stageError(message, stage) {
  return Object.assign(new Error(message), { stage });
}

function json(value, status = 200) {
  return new Response(JSON.stringify(value), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" }
  });
}

// Names only, never values: which required Worker variables/secrets are
// absent or blank, so deployment mistakes are visible without leaking config.
export function missingSecrets(env, names) {
  return names.filter(name => typeof env?.[name] !== "string" || !env[name].trim());
}

async function verifyFirebaseIdToken(idToken, apiKey) {
  if (idToken.length > 8192) throw Object.assign(new Error("bad_token"), { status: 401 });
  let response;
  try {
    response = await fetchWithTimeout(
      `${FIREBASE_AUTH_LOOKUP}?key=${encodeURIComponent(apiKey)}`, {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ idToken })
      });
  } catch {
    // Identity service unreachable/timed out: that is an upstream outage,
    // not a bad token. 503 (with stage) lets clients retry instead of
    // treating the user as signed out.
    throw Object.assign(new Error("identity_lookup_unavailable"),
      { status: 503, stage: "verify_firebase_identity" });
  }
  if (!response.ok) {
    logUpstreamStatus("identity", response.status);
    if (response.status >= 500 || response.status === 429) {
      throw Object.assign(new Error("identity_lookup_unavailable"),
        { status: 503, stage: "verify_firebase_identity" });
    }
    throw Object.assign(new Error("invalid_firebase_token"), { status: 401 });
  }
  let data;
  try {
    data = await response.json();
  } catch {
    throw Object.assign(new Error("identity_lookup_unavailable"),
      { status: 503, stage: "verify_firebase_identity" });
  }
  const user = data.users?.[0];
  if (!user?.localId || user.disabled === true) throw Object.assign(new Error("invalid_firebase_user"), { status: 401 });
  return { localId: user.localId };
}

// Tolerate a private key pasted with surrounding quotes (JSON-style) and/or
// escaped newlines, both common when copying from the service-account JSON.
export function normalizePrivateKey(value) {
  let key = String(value || "").trim();
  if (key.length >= 2 &&
      ((key.startsWith('"') && key.endsWith('"')) ||
       (key.startsWith("'") && key.endsWith("'")))) {
    key = key.slice(1, -1).trim();
  }
  return key.replace(/\\n/g, "\n");
}

// Test hook: drop the cached OAuth token between mocked-fetch scenarios.
export function clearGoogleAccessTokenCache() {
  cachedAccessToken = null;
  cachedAccessTokenExpiry = 0;
  cachedEnv = null;
}

async function getGoogleAccessToken(env, { force = false } = {}) {
  cachedEnv = env;
  if (!force && cachedAccessToken && cachedAccessTokenExpiry > Date.now() + 60_000) {
    return cachedAccessToken;
  }
  const email = env.GOOGLE_SERVICE_ACCOUNT_EMAIL.trim();
  const privateKeyPem = normalizePrivateKey(env.GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY);
  const keyBytes = pemToBytes(privateKeyPem);
  const key = await crypto.subtle.importKey(
    "pkcs8", keyBytes, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]
  );
  const now = Math.floor(Date.now() / 1000);
  const assertion = {
    iss: email,
    scope: `${FCM_SCOPE} ${FIRESTORE_SCOPE}`,
    aud: OAUTH_TOKEN_URL,
    iat: now,
    exp: now + 3600
  };
  const unsigned = `${base64url(JSON.stringify({ alg: "RS256", typ: "JWT" }))}.${base64url(JSON.stringify(assertion))}`;
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(unsigned));
  const jwt = `${unsigned}.${base64urlBytes(new Uint8Array(signature))}`;
  const response = await fetchWithTimeout(OAUTH_TOKEN_URL, {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: jwt
    })
  });
  if (!response.ok) {
    logUpstreamStatus("oauth", response.status);
    throw stageError("google_oauth_failed", "google_service_account_oauth");
  }
  const data = await response.json();
  if (!data.access_token || !Number.isFinite(data.expires_in)) throw stageError("google_oauth_invalid_response", "google_service_account_oauth");
  cachedAccessToken = data.access_token;
  cachedAccessTokenExpiry = Date.now() + data.expires_in * 1000;
  return cachedAccessToken;
}

function pemToBytes(pem) {
  const base64 = pem.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g, "");
  const binary = atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

function base64url(value) {
  return base64urlBytes(new TextEncoder().encode(value));
}
function base64urlBytes(bytes) {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

// Every upstream fetch is time-bounded so a hung Google endpoint cannot
// hold the Worker request open indefinitely.
export function fetchWithTimeout(url, options = {}, timeoutMs = UPSTREAM_TIMEOUT_MS) {
  return fetch(url, { ...options, signal: AbortSignal.timeout(timeoutMs) });
}

// Log upstream status codes only: never bodies, IDs, tokens, or secrets.
function logUpstreamStatus(service, status) {
  console.warn("upstream_status", JSON.stringify({ service, status }));
}

// Google-authenticated fetch with one cache-bust retry on 401: a cached
// access token can be revoked/expire early, so drop it, mint a fresh one,
// and replay the request exactly once. A 401 means the request was rejected
// before being applied, so replaying writes/sends is safe.
async function googleFetch(accessToken, url, options = {}, service = "google", timeoutMs) {
  const attempt = (token) => fetchWithTimeout(url, {
    ...options,
    headers: { ...(options.headers || {}), authorization: `Bearer ${token}` }
  }, timeoutMs);
  const current = (cachedAccessToken && cachedAccessTokenExpiry > Date.now() + 60_000)
    ? cachedAccessToken
    : accessToken;
  let response = await attempt(current);
  if (response.status === 401 && cachedEnv) {
    logUpstreamStatus(service, 401);
    cachedAccessToken = null;
    cachedAccessTokenExpiry = 0;
    const fresh = await getGoogleAccessToken(cachedEnv, { force: true });
    response = await attempt(fresh);
  }
  if (!response.ok && response.status !== 404) logUpstreamStatus(service, response.status);
  return response;
}

async function getDocument(accessToken, path, timeoutMs) {
  const response = await googleFetch(accessToken,
    `https://firestore.googleapis.com/v1/projects/${PROJECT_ID}/databases/(default)/documents/${path}`,
    {}, "firestore", timeoutMs);
  if (response.status === 404) return null;
  if (!response.ok) throw stageError("firestore_read_failed", "firestore_read");
  const doc = await response.json();
  return decodeFields(doc.fields || {});
}

async function listDocuments(accessToken, path, timeoutMs) {
  const response = await googleFetch(accessToken,
    `https://firestore.googleapis.com/v1/projects/${PROJECT_ID}/databases/(default)/documents/${path}?pageSize=100`,
    {}, "firestore", timeoutMs);
  if (!response.ok) throw stageError("firestore_list_failed", "firestore_read");
  const data = await response.json();
  return (data.documents || []).map(doc => ({
    ...decodeFields(doc.fields || {}),
    // Retain the document ID (last path segment) for stale-token cleanup.
    __docId: typeof doc.name === "string" ? doc.name.split("/").pop() : null
  }));
}

// Best-effort delete used to release claims after total delivery failure and
// to remove stale FCM token documents. Returns whether it succeeded.
async function deleteDocument(accessToken, path, timeoutMs) {
  try {
    const response = await googleFetch(accessToken,
      `https://firestore.googleapis.com/v1/projects/${PROJECT_ID}/databases/(default)/documents/${path}`,
      { method: "DELETE" }, "firestore", timeoutMs);
    return response.ok || response.status === 404;
  } catch {
    return false;
  }
}

function decodeFields(fields) {
  const out = {};
  for (const [key, value] of Object.entries(fields)) {
    if ("stringValue" in value) out[key] = value.stringValue;
    else if ("booleanValue" in value) out[key] = value.booleanValue;
    else if ("integerValue" in value) out[key] = Number(value.integerValue);
    else if ("timestampValue" in value) out[key] = value.timestampValue;
    else if ("arrayValue" in value) out[key] = (value.arrayValue.values || []).map(item => decodeValue(item));
    else if ("mapValue" in value) out[key] = decodeFields(value.mapValue.fields || {});
  }
  return out;
}
function decodeValue(value) {
  if ("stringValue" in value) return value.stringValue;
  if ("booleanValue" in value) return value.booleanValue;
  if ("integerValue" in value) return Number(value.integerValue);
  if ("timestampValue" in value) return value.timestampValue;
  if ("mapValue" in value) return decodeFields(value.mapValue.fields || {});
  return null;
}

async function claimOnce(accessToken, callId, callerId, calleeId) {
  const base = `projects/${PROJECT_ID}/databases/(default)/documents`;
  // Per caller+callee pair (calleeId is validated as a safe document ID by
  // the caller). The old per-caller `incomingCall` doc is orphaned and
  // left for the TTL policy on serverRateLimits to collect.
  const ratePath = `users/${callerId}/serverRateLimits/incomingCall_${calleeId}`;
  const rateUrl = `https://firestore.googleapis.com/v1/${base}/${ratePath}`;
  const rateResponse = await googleFetch(accessToken, rateUrl, {}, "firestore");
  let ratePrecondition;
  if (rateResponse.status === 404) {
    ratePrecondition = { exists: false };
  } else if (rateResponse.ok) {
    const existing = await rateResponse.json();
    const lastSent = Date.parse(existing.fields?.createdAt?.timestampValue || "");
    if (Number.isFinite(lastSent) && Date.now() - lastSent < CALL_PAIR_RATE_LIMIT_MS) return false;
    if (!existing.updateTime) throw stageError("rate_limit_state_invalid", "firestore_claim");
    ratePrecondition = { updateTime: existing.updateTime };
  } else {
    throw stageError("firestore_rate_limit_read_failed", "firestore_claim");
  }

  const timestamp = new Date().toISOString();
  const writes = [
    {
      update: {
        name: `${base}/calls/${callId}/serverNotifications/fcm`,
        fields: claimFields("incoming_call", Date.parse(timestamp))
      },
      currentDocument: { exists: false }
    },
    {
      update: {
        name: `${base}/${ratePath}`,
        fields: claimFields("incoming_call", Date.parse(timestamp))
      },
      currentDocument: ratePrecondition
    }
  ];
  const response = await googleFetch(accessToken, `https://firestore.googleapis.com/v1/${base}:commit`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ writes })
  }, "firestore");
  if (response.status === 409 || response.status === 400) return false;
  if (!response.ok) throw stageError("firestore_claim_failed", "firestore_claim");
  return true;
}
export function buildAndroidConfig({ ttl = "45s", collapseKey = null } = {}) {
  const android = { priority: "high", ttl };
  if (collapseKey) android.collapse_key = collapseKey;
  return android;
}

// Returns { ok, status, errorStatus }; errorStatus is the FCM v1 error
// status string (e.g. UNREGISTERED) when the send failed.
export async function sendFcm(accessToken, token, data, androidOptions = {}, timeoutMs) {
  const response = await googleFetch(accessToken,
    `https://fcm.googleapis.com/v1/projects/${PROJECT_ID}/messages:send`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({
        message: { token, data, android: buildAndroidConfig(androidOptions) }
      })
    }, "fcm", timeoutMs);
  if (response.ok) return { ok: true, status: response.status, errorStatus: null };
  let errorStatus = null;
  try {
    errorStatus = parseFcmErrorStatus(await response.json());
  } catch {
    errorStatus = null;
  }
  return { ok: false, status: response.status, errorStatus };
}

// Transient FCM failures worth exactly one retry: UNAVAILABLE (FCM-side
// blip) and quota errors (QUOTA_EXCEEDED, or RESOURCE_EXHAUSTED in the
// generic Google error shape). A bare 503/429 with no parseable error
// status is treated the same. Everything else (UNREGISTERED,
// INVALID_ARGUMENT, ...) is final for this send. Exported for tests.
export function isRetryableFcmError(result) {
  if (!result || result.ok) return false;
  if (["UNAVAILABLE", "QUOTA_EXCEEDED", "RESOURCE_EXHAUSTED"].includes(result.errorStatus)) {
    return true;
  }
  return result.errorStatus == null && (result.status === 503 || result.status === 429);
}

const sleep = (ms) => new Promise(resolve => setTimeout(resolve, ms));

// Send to one recipient's token documents in parallel (at most
// MAX_FCM_TOKENS). One retry after a short jittered pause on transient
// FCM errors (see isRetryableFcmError), only while the deadline still
// leaves room for it. Stale tokens (UNREGISTERED only) have their
// Firestore documents deleted so future sends skip them. Returns
// per-recipient { sent, failed }.
async function sendToRecipient(accessToken, recipientId, tokenDocs, data, androidOptions, deadline) {
  const results = await Promise.all(tokenDocs.map(async (entry) => {
    let result = null;
    for (let attempt = 0; attempt < 2; attempt++) {
      let timeoutMs = UPSTREAM_TIMEOUT_MS;
      if (deadline) {
        const remaining = deadline - Date.now();
        if (remaining <= 0) return false;
        timeoutMs = Math.min(UPSTREAM_TIMEOUT_MS, remaining);
      }
      try {
        result = await sendFcm(accessToken, entry.token, data, androidOptions, timeoutMs);
      } catch {
        return false;
      }
      if (result.ok || attempt === 1 || !isRetryableFcmError(result)) break;
      const pauseMs = 250 + Math.random() * 250;
      // Skip the retry if the deadline cannot fit the pause plus a
      // minimal send window; the failure is reported as-is instead.
      if (deadline && deadline - Date.now() <= pauseMs + 1_000) break;
      await sleep(pauseMs);
    }
    if (!result.ok && isStaleTokenError(result.errorStatus) &&
        entry.id && isSafeDocumentId(entry.id) && isSafeDocumentId(recipientId)) {
      await deleteDocument(accessToken, `users/${recipientId}/fcmTokens/${entry.id}`,
        deadline ? remainingMs(deadline) : undefined);
    }
    return result.ok;
  }));
  const sent = results.filter(Boolean).length;
  return { sent, failed: results.length - sent };
}
