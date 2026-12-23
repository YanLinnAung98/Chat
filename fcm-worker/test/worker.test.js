import test from "node:test";
import assert from "node:assert/strict";
import worker, {
  buildAndroidConfig, claimFields, clearGoogleAccessTokenCache,
  CALL_PAIR_RATE_LIMIT_MS, FANOUT_CONCURRENCY,
  hasTurnServer, isCallExpiredForToken, isRetryableFcmError, isSafeDocumentId,
  isStaleTokenError, isValidFcmToken, isAllowedWebOrigin, mapWithConcurrency,
  messagePreviewFor, messageRateLimitDecision, missingSecrets, normalizeIceServers,
  normalizePrivateKey, openRelayIceServers, parseFcmErrorStatus, selectFcmTokenDocs,
  selectFcmTokens, selectRecipientIds, stunOnlyIceServers
} from "../src/index.js";

test("accepts Firestore auto IDs and rejects path traversal", () => {
  assert.equal(isSafeDocumentId("Abc123_-"), true);
  assert.equal(isSafeDocumentId("../users"), false);
  assert.equal(isSafeDocumentId(""), false);
  assert.equal(isSafeDocumentId(123), false);
});

test("validates FCM registration token boundaries", () => {
  assert.equal(isValidFcmToken("a".repeat(20)), true);
  assert.equal(isValidFcmToken("a".repeat(4096)), true);
  assert.equal(isValidFcmToken("short"), false);
  assert.equal(isValidFcmToken("a".repeat(4097)), false);
  assert.equal(isValidFcmToken("token with spaces " + "a".repeat(20)), false);
});

test("normalizes Cloudflare ICE servers and drops malformed entries", () => {
  const servers = normalizeIceServers({ iceServers: {
    urls: ["stun:stun.cloudflare.com:3478",
      "turn:turn.cloudflare.com:3478?transport=udp",
      "turns:turn.cloudflare.com:5349?transport=tcp",
      "https://evil.example.com", "turn:bad host:3478"],
    username: "u", credential: "c"
  } });
  assert.equal(servers.length, 1);
  assert.equal(servers[0].urls.length, 3);
  assert.equal(servers[0].username, "u");
  assert.equal(hasTurnServer(servers), true);
  assert.equal(hasTurnServer(stunOnlyIceServers()), false);
  assert.deepEqual(normalizeIceServers(null), []);
  assert.deepEqual(normalizeIceServers({ iceServers: [{ urls: "stun:stun.cloudflare.com:3478" }] }),
    [{ urls: ["stun:stun.cloudflare.com:3478"] }]);
});

test("selects unique safe recipient IDs excluding the sender", () => {
  assert.deepEqual(
    selectRecipientIds(["sender", "alice", "alice", "../users", "", 42, "bob_1"], "sender"),
    ["alice", "bob_1"]
  );
  assert.deepEqual(selectRecipientIds(null, "sender"), []);
  assert.deepEqual(selectRecipientIds(["sender"], "sender"), []);
});

test("dedupes FCM tokens and drops invalid entries", () => {
  const token = "a".repeat(30);
  const other = "b".repeat(30);
  assert.deepEqual(selectFcmTokens([
    { platform: "android", token },
    { platform: "android", token },
    { platform: "ios", token: other },
    { platform: "android", token: "short" },
    { platform: "android", token: other },
    null
  ]), [token, other]);
  assert.deepEqual(selectFcmTokens(undefined), []);
});


test("reports missing configuration by name only", () => {
  assert.deepEqual(missingSecrets({}, ["A", "B"]), ["A", "B"]);
  assert.deepEqual(missingSecrets({ A: "x", B: "  " }, ["A", "B"]), ["B"]);
  assert.deepEqual(missingSecrets({ A: "x", B: "y" }, ["A", "B"]), []);
  assert.deepEqual(missingSecrets(undefined, ["A"]), ["A"]);
});

test("ice-servers with no Worker config returns 503 naming the missing variable", async () => {
  const response = await worker.fetch(new Request("https://worker.example/", {
    method: "POST",
    headers: { "content-type": "application/json", authorization: "Bearer a.b.c" },
    body: JSON.stringify({ action: "ice-servers", callId: "call123" })
  }), {});
  assert.equal(response.status, 503);
  const body = await response.json();
  assert.equal(body.error, "worker_not_configured");
  assert.equal(body.stage, "validate_configuration");
  assert.deepEqual(body.missing, ["FIREBASE_WEB_API_KEY"]);
});

// ---- Extended coverage: config normalization, token selection, expiry ----


test("normalizes service-account private key quotes and escaped newlines", () => {
  assert.equal(normalizePrivateKey('"-----BEGIN PRIVATE KEY-----\\nabc\\n-----END PRIVATE KEY-----"'),
    "-----BEGIN PRIVATE KEY-----\nabc\n-----END PRIVATE KEY-----");
  assert.equal(normalizePrivateKey("  'key\\nline'  "), "key\nline");
  assert.equal(normalizePrivateKey("plain"), "plain");
});

test("selects newest token docs first, capped at 5, retaining doc IDs", () => {
  const docs = Array.from({ length: 7 }, (_, i) => ({
    __docId: `doc${i}`,
    platform: "android",
    token: String(i).repeat(30),
    updatedAt: new Date(1_700_000_000_000 + i * 1000).toISOString()
  }));
  const selected = selectFcmTokenDocs(docs);
  assert.equal(selected.length, 5);
  assert.deepEqual(selected.map(d => d.id), ["doc6", "doc5", "doc4", "doc3", "doc2"]);
  // Duplicate token keeps the newest document.
  const dup = selectFcmTokenDocs([
    { __docId: "old", platform: "android", token: "a".repeat(30), updatedAt: "2026-01-01T00:00:00Z" },
    { __docId: "new", platform: "android", token: "a".repeat(30), updatedAt: "2026-01-02T00:00:00Z" }
  ]);
  assert.deepEqual(dup.map(d => d.id), ["new"]);
});

test("ICE credential age caps: ringing 120s, active 4h", () => {
  const now = Date.parse("2026-12-20T12:00:00Z");
  const at = (msAgo, status) => ({ status, createdAt: new Date(now - msAgo).toISOString() });
  assert.equal(isCallExpiredForToken(at(119_000, "ringing"), now), false);
  assert.equal(isCallExpiredForToken(at(121_000, "ringing"), now), true);
  assert.equal(isCallExpiredForToken(at(3 * 3600_000, "active"), now), false);
  assert.equal(isCallExpiredForToken(at(4 * 3600_000 + 1000, "active"), now), true);
  assert.equal(isCallExpiredForToken({ status: "active", createdAt: "junk" }, now), true);
});

test("stale-token error classification and FCM error parsing", () => {
  assert.equal(isStaleTokenError("UNREGISTERED"), true);
  // Generic INVALID_ARGUMENT must not delete a possibly-valid token.
  assert.equal(isStaleTokenError("INVALID_ARGUMENT"), false);
  assert.equal(isStaleTokenError("UNAVAILABLE"), false);
  assert.equal(parseFcmErrorStatus({ error: { status: "UNREGISTERED" } }), "UNREGISTERED");
  assert.equal(parseFcmErrorStatus({}), null);
  assert.equal(parseFcmErrorStatus(null), null);
});

test("android config TTL/collapse and claim expireAt", () => {
  assert.deepEqual(buildAndroidConfig({ ttl: "86400s", collapseKey: "chat_abc" }),
    { priority: "high", ttl: "86400s", collapse_key: "chat_abc" });
  assert.deepEqual(buildAndroidConfig({ ttl: "45s" }), { priority: "high", ttl: "45s" });
  const fields = claimFields("chat_message", 1_700_000_000_000);
  assert.equal(fields.kind.stringValue, "chat_message");
  assert.ok(Date.parse(fields.expireAt.timestampValue) > Date.parse(fields.createdAt.timestampValue));
});

test("message-notification validates IDs before any upstream call", async () => {
  let fetchCalls = 0;
  const original = globalThis.fetch;
  globalThis.fetch = async () => { fetchCalls++; throw new Error("must not be called"); };
  try {
    const response = await worker.fetch(new Request("https://worker.example/", {
      method: "POST",
      headers: { "content-type": "application/json", authorization: "Bearer a.b.c" },
      body: JSON.stringify({ action: "message-notification", chatId: "../x", messageId: "m1" })
    }), { FIREBASE_WEB_API_KEY: "k" });
    assert.equal(response.status, 400);
    assert.equal(fetchCalls, 0);
  } finally {
    globalThis.fetch = original;
  }
});

// ---- Mocked-fetch integration scenarios ----
let testPrivateKeyPem = null;
async function makeEnv() {
  if (!testPrivateKeyPem) {
    const pair = await crypto.subtle.generateKey(
      { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
      true, ["sign", "verify"]);
    const der = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
    let binary = "";
    for (const byte of der) binary += String.fromCharCode(byte);
    const b64 = btoa(binary).replace(/(.{64})/g, "$1\n");
    testPrivateKeyPem = `-----BEGIN PRIVATE KEY-----\n${b64}\n-----END PRIVATE KEY-----`;
  }
  return {
    FIREBASE_WEB_API_KEY: " web-key ",
    GOOGLE_SERVICE_ACCOUNT_EMAIL: "sa@example.com",
    // Quoted + escaped-newline form, as pasted from service-account JSON.
    GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY: `"${testPrivateKeyPem.replace(/\n/g, "\\n")}"`,
    TURN_KEY_ID: "turn-key-id",
    TURN_KEY_API_TOKEN: "turn-api-token"
  };
}

function fsDoc(fields) {
  const encoded = {};
  for (const [key, value] of Object.entries(fields)) {
    if (Array.isArray(value)) {
      encoded[key] = { arrayValue: { values: value.map(v => ({ stringValue: v })) } };
    } else if (key.endsWith("At")) {
      encoded[key] = { timestampValue: value };
    } else {
      encoded[key] = { stringValue: value };
    }
  }
  return { fields: encoded, updateTime: new Date().toISOString() };
}

function jsonResponse(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status, headers: { "content-type": "application/json" }
  });
}

// routes: handler(url, options) -> Response | null (null = default 404)
async function runWorker(body, routes, envOverrides = {}) {
  clearGoogleAccessTokenCache();
  const calls = [];
  const original = globalThis.fetch;
  globalThis.fetch = async (url, options = {}) => {
    const href = String(url);
    calls.push({ url: href, options });
    if (href.includes("identitytoolkit.googleapis.com")) {
      if (routes.identityThrows) throw new Error("identity unreachable");
      if (routes.identityStatus) {
        return jsonResponse({ error: { status: "UNAVAILABLE" } }, routes.identityStatus);
      }
      return jsonResponse({ users: [{ localId: routes.uid || "caller" }] });
    }
    if (href.includes("oauth2.googleapis.com")) {
      return jsonResponse({ access_token: `tok-${calls.length}`, expires_in: 3600 });
    }
    const routed = await routes.handler(href, options, calls);
    return routed ?? jsonResponse({ error: { status: "NOT_FOUND" } }, 404);
  };
  try {
    const response = await worker.fetch(new Request("https://worker.example/", {
      method: "POST",
      headers: { "content-type": "application/json", authorization: "Bearer a.b.c" },
      body: JSON.stringify(body)
    }), { ...(await makeEnv()), ...envOverrides });
    return { response, body: await response.json(), calls };
  } finally {
    globalThis.fetch = original;
    clearGoogleAccessTokenCache();
  }
}

const isoAgo = (ms) => new Date(Date.now() - ms).toISOString();
const tokenDoc = (id, token, updatedAt) => ({
  name: `projects/chat-a447e/databases/(default)/documents/users/x/fcmTokens/${id}`,
  ...fsDoc({ token, platform: "android", updatedAt })
});

test("ice-servers rejects ringing call older than 120s with 410", async () => {
  const { response, body } = await runWorker(
    { action: "ice-servers", callId: "call1" },
    { handler: (url) => url.includes("/documents/calls/call1")
      ? jsonResponse(fsDoc({ chatId: "chat1", callerId: "caller", calleeId: "callee", mode: "audio", status: "ringing", createdAt: isoAgo(121_000) }))
      : null });
  assert.equal(response.status, 410);
  assert.equal(body.error, "call_expired");
});

test("ice-servers rejects active call older than 4h, allows fresh active call with TURN", async () => {
  const make = (ageMs) => runWorker(
    { action: "ice-servers", callId: "call1" },
    { handler: (url) => {
      if (url.includes("/documents/calls/call1")) {
        return jsonResponse(fsDoc({ chatId: "chat1", callerId: "caller", calleeId: "callee", mode: "video", status: "active", createdAt: isoAgo(ageMs) }));
      }
      if (url.includes("/documents/chats/chat1")) {
        return jsonResponse(fsDoc({ type: "direct", memberIds: ["caller", "callee"] }));
      }
      if (url.includes("serverRateLimits")) return jsonResponse({}, 404);
      if (url.includes(":commit")) return jsonResponse({});
      if (url.includes("rtc.live.cloudflare.com")) {
        return jsonResponse({ iceServers: {
          urls: ["stun:stun.cloudflare.com:3478", "turn:turn.cloudflare.com:3478?transport=udp"],
          username: "turn-user", credential: "turn-cred"
        } });
      }
      return null;
    } });
  const expired = await make(4 * 3600_000 + 60_000);
  assert.equal(expired.response.status, 410);
  const fresh = await make(60_000);
  assert.equal(fresh.response.status, 200);
  assert.equal(fresh.body.turnConfigured, true);
  assert.equal(fresh.body.provider, "cloudflare");
  assert.equal(fresh.body.iceServers[0].username, "turn-user");
  assert.ok(fresh.body.iceServers[0].urls.some(u => u.startsWith("turn:")));
  const turnCall = fresh.calls.find(c => c.url.includes("rtc.live.cloudflare.com"));
  assert.ok(turnCall.url.includes("/turn/keys/turn-key-id/credentials/generate-ice-servers"));
  assert.equal(JSON.parse(turnCall.options.body).ttl, 3600);
});

test("openRelayIceServers mints coturn REST credentials (known HMAC vector)", async () => {
  // now = 1893452400s, ttl 3600 -> username expiry 1893456000.
  const servers = await openRelayIceServers(1893452400_000);
  assert.equal(hasTurnServer(servers), true);
  const turn = servers.find(sv => sv.urls.some(u => u.startsWith("turn:")));
  assert.equal(turn.username, "1893456000:familychat");
  // base64(HMAC-SHA1("openrelayprojectsecret", "1893456000:familychat"))
  assert.equal(turn.credential, "nKymvA5zVHbpRYGH7ksAMPGrPJY=");
  assert.ok(turn.urls.includes("turn:staticauth.openrelay.metered.ca:443?transport=tcp"));
  assert.ok(turn.urls.includes("turns:staticauth.openrelay.metered.ca:443?transport=tcp"));
  assert.ok(servers.some(sv => sv.urls.some(u => u.startsWith("stun:"))));
});

const iceCallHandler = (extra) => (url) => {
  if (url.includes("/documents/calls/call1")) {
    return jsonResponse(fsDoc({ chatId: "chat1", callerId: "caller", calleeId: "callee", mode: "audio", status: "ringing", createdAt: isoAgo(1000) }));
  }
  if (url.includes("/documents/chats/chat1")) {
    return jsonResponse(fsDoc({ type: "direct", memberIds: ["caller", "callee"] }));
  }
  if (url.includes("serverRateLimits")) return jsonResponse({}, 404);
  if (url.includes(":commit")) return jsonResponse({});
  return extra ? extra(url) : null;
};

test("ice-servers with no provider secrets uses free OpenRelay TURN (no card, no signup)", async () => {
  const { response, body } = await runWorker(
    { action: "ice-servers", callId: "call1" },
    { handler: iceCallHandler() },
    { TURN_KEY_ID: "", TURN_KEY_API_TOKEN: "" });
  assert.equal(response.status, 200);
  assert.equal(body.turnConfigured, true);
  assert.equal(body.provider, "openrelay");
  const turn = body.iceServers.find(sv => sv.urls.some(u => u.startsWith("turn:")));
  assert.ok(turn.urls.every(u => u.includes("staticauth.openrelay.metered.ca")));
  assert.match(turn.username, /^\d+:familychat$/);
  assert.ok(turn.credential.length > 10);
});

test("ice-servers prefers Metered account TURN when its secrets exist", async () => {
  const { response, body, calls } = await runWorker(
    { action: "ice-servers", callId: "call1" },
    { handler: iceCallHandler((url) => url.includes("metered.live")
      ? jsonResponse([
          { urls: "stun:stun.relay.metered.ca:80" },
          { urls: ["turn:global.relay.metered.ca:80", "turn:global.relay.metered.ca:443?transport=tcp"],
            username: "metered-user", credential: "metered-cred" }
        ])
      : null) },
    { METERED_APP_NAME: "familychat", METERED_API_KEY: "metered-key" });
  assert.equal(response.status, 200);
  assert.equal(body.provider, "metered");
  assert.equal(body.turnConfigured, true);
  const turn = body.iceServers.find(sv => sv.username === "metered-user");
  assert.ok(turn.urls.some(u => u.startsWith("turn:global.relay.metered.ca")));
  const meteredCall = calls.find(c => c.url.includes("metered.live"));
  assert.ok(meteredCall.url.startsWith(
    "https://familychat.metered.live/api/v1/turn/credentials?apiKey="));
  // Cloudflare TURN must not be consulted when Metered succeeds.
  assert.ok(!calls.some(c => c.url.includes("rtc.live.cloudflare.com")));
});

test("ice-servers degrades Metered failure to OpenRelay, never to a failed call", async () => {
  const { response, body } = await runWorker(
    { action: "ice-servers", callId: "call1" },
    { handler: iceCallHandler((url) => url.includes("metered.live")
      ? jsonResponse({ error: "bad key" }, 401)
      : null) },
    { METERED_APP_NAME: "familychat", METERED_API_KEY: "wrong-key",
      TURN_KEY_ID: "", TURN_KEY_API_TOKEN: "" });
  assert.equal(response.status, 200);
  assert.equal(body.provider, "openrelay");
  assert.equal(body.turnConfigured, true);
});

test("ice-servers rejects a non-participant and callee before accept", async () => {
  const handler = (url) => url.includes("/documents/calls/call1")
    ? jsonResponse(fsDoc({ chatId: "chat1", callerId: "caller", calleeId: "callee", mode: "audio", status: "ringing", createdAt: isoAgo(1000) }))
    : null;
  const outsider = await runWorker({ action: "ice-servers", callId: "call1" },
    { uid: "outsider", handler });
  assert.equal(outsider.response.status, 403);
  const callee = await runWorker({ action: "ice-servers", callId: "call1" },
    { uid: "callee", handler });
  assert.equal(callee.response.status, 409);
  assert.equal(callee.body.error, "callee_must_accept_first");
});

test("message total FCM failure releases claim, deletes stale token, returns 502 counts", async () => {
  const deleted = [];
  const { response, body, calls } = await runWorker(
    { action: "message-notification", chatId: "chat1", messageId: "msg1" },
    { handler: (url, options) => {
      if (options.method === "DELETE") { deleted.push(url); return jsonResponse({}); }
      if (url.includes("/documents/chats/chat1/messages/msg1")) {
        return jsonResponse(fsDoc({ senderId: "caller", type: "text", text: "hi", createdAt: isoAgo(1000) }));
      }
      if (url.includes("/documents/chats/chat1")) {
        return jsonResponse(fsDoc({ type: "group", memberIds: ["caller", "callee", "third"] }));
      }
      if (url.includes("/documents/users/caller")) return jsonResponse(fsDoc({ displayName: "Caller" }));
      if (url.includes("/fcmTokens")) {
        return jsonResponse({ documents: [tokenDoc("tokdoc1", "a".repeat(30), isoAgo(1000))] });
      }
      if (url.includes(":commit")) return jsonResponse({});
      if (url.includes("fcm.googleapis.com")) {
        return jsonResponse({ error: { status: "UNREGISTERED" } }, 404);
      }
      return null;
    } });
  assert.equal(response.status, 502);
  assert.equal(body.ok, false);
  assert.equal(body.sent, 0);
  assert.equal(body.failed, 2);
  assert.equal(body.claimReleased, true);
  assert.equal(body.recipients.length, 2);
  // Stale token docs deleted for both recipients + claim doc deleted.
  assert.equal(deleted.filter(u => u.includes("/fcmTokens/tokdoc1")).length, 2);
  assert.equal(deleted.filter(u => u.includes("serverNotifications/fcm")).length, 1);
  // Message FCM payload: 24h TTL + per-chat collapse key.
  const fcmCall = calls.find(c => c.url.includes("fcm.googleapis.com"));
  const payload = JSON.parse(fcmCall.options.body);
  assert.equal(payload.message.android.ttl, "86400s");
  assert.equal(payload.message.android.collapse_key, "chat_chat1");
  // Claim commit carries expireAt.
  const commit = calls.find(c => c.url.includes(":commit"));
  const writes = JSON.parse(commit.options.body).writes;
  assert.ok(writes[0].update.fields.expireAt.timestampValue);
});

test("message partial success keeps claim and reports degraded counts", async () => {
  let fcmCount = 0;
  const { response, body } = await runWorker(
    { action: "message-notification", chatId: "chat1", messageId: "msg1" },
    { handler: (url, options) => {
      if (url.includes("/documents/chats/chat1/messages/msg1")) {
        return jsonResponse(fsDoc({ senderId: "caller", type: "text", text: "hi", createdAt: isoAgo(1000) }));
      }
      if (url.includes("/documents/chats/chat1")) {
        return jsonResponse(fsDoc({ type: "group", memberIds: ["caller", "callee", "third"] }));
      }
      if (url.includes("/documents/users/caller")) return jsonResponse(fsDoc({ displayName: "Caller" }));
      if (url.includes("/fcmTokens")) {
        return jsonResponse({ documents: [tokenDoc("tokdoc1", "a".repeat(30), isoAgo(1000))] });
      }
      if (url.includes(":commit")) return jsonResponse({});
      if (url.includes("fcm.googleapis.com")) {
        fcmCount++;
        return fcmCount === 1
          ? jsonResponse({ name: "projects/x/messages/1" })
          : jsonResponse({ error: { status: "UNAVAILABLE" } }, 503);
      }
      if (options.method === "DELETE") return jsonResponse({});
      return null;
    } });
  assert.equal(response.status, 200);
  assert.equal(body.ok, true);
  assert.equal(body.sent, 1);
  assert.equal(body.failed, 1);
  assert.equal(body.degraded, true);
});

test("call total FCM failure releases claim and returns per-recipient counts", async () => {
  const deleted = [];
  const { response, body } = await runWorker(
    { action: "incoming-call", callId: "call1" },
    { handler: (url, options) => {
      if (url.includes("/documents/calls/call1") && !url.includes("serverNotifications")) {
        return jsonResponse(fsDoc({ chatId: "chat1", callerId: "caller", calleeId: "callee", mode: "audio", status: "ringing", createdAt: isoAgo(1000) }));
      }
      if (url.includes("/documents/chats/chat1")) {
        return jsonResponse(fsDoc({ type: "direct", memberIds: ["caller", "callee"] }));
      }
      if (url.includes("/documents/users/caller")) return jsonResponse(fsDoc({ displayName: "Caller" }));
      if (url.includes("/fcmTokens")) {
        return jsonResponse({ documents: [tokenDoc("tokdoc1", "a".repeat(30), isoAgo(1000))] });
      }
      if (url.includes("serverRateLimits")) return jsonResponse({}, 404);
      if (url.includes(":commit")) return jsonResponse({});
      if (url.includes("fcm.googleapis.com")) {
        return jsonResponse({ error: { status: "UNAVAILABLE" } }, 503);
      }
      if (options.method === "DELETE") { deleted.push(url); return jsonResponse({}); }
      return null;
    } });
  assert.equal(response.status, 502);
  assert.equal(body.sent, 0);
  assert.deepEqual(body.recipients, [{ recipientId: "callee", sent: 0, failed: 1 }]);
  assert.equal(body.claimReleased, true);
  assert.equal(deleted.filter(u => u.includes("calls/call1/serverNotifications/fcm")).length, 1);
});

test("401 from Firestore triggers one OAuth cache-bust retry", async () => {
  let callReads = 0;
  const { response } = await runWorker(
    { action: "ice-servers", callId: "call1" },
    { handler: (url) => {
      if (url.includes("/documents/calls/call1")) {
        callReads++;
        if (callReads === 1) return jsonResponse({ error: { status: "UNAUTHENTICATED" } }, 401);
        return jsonResponse(fsDoc({ chatId: "chat1", callerId: "caller", calleeId: "callee", mode: "audio", status: "ringing", createdAt: isoAgo(121_000) }));
      }
      return null;
    } });
  // Retry succeeded (second read), then age cap rejected with 410.
  assert.equal(callReads, 2);
  assert.equal(response.status, 410);
});

// ---- v0.4.0: CORS, chat mute, message rate limit ----

test("CORS preflight allows only the GitHub Pages origin", async () => {
  const allowed = await worker.fetch(new Request("https://worker.example/", {
    method: "OPTIONS",
    headers: {
      origin: "https://yanlinnaung98.github.io",
      "access-control-request-method": "POST",
      "access-control-request-headers": "authorization, content-type"
    }
  }), {});
  assert.equal(allowed.status, 204);
  assert.equal(allowed.headers.get("access-control-allow-origin"),
    "https://yanlinnaung98.github.io");
  assert.match(allowed.headers.get("access-control-allow-headers"), /Authorization/);
  assert.match(allowed.headers.get("access-control-allow-headers"), /Content-Type/);

  const denied = await worker.fetch(new Request("https://worker.example/", {
    method: "OPTIONS",
    headers: { origin: "https://evil.example.com" }
  }), {});
  assert.equal(denied.status, 403);
  assert.equal(denied.headers.get("access-control-allow-origin"), null);
  assert.equal(isAllowedWebOrigin("https://yanlinnaung98.github.io"), true);
  assert.equal(isAllowedWebOrigin("https://yanlinnaung98.github.io.evil.com"), false);
  assert.equal(isAllowedWebOrigin(null), false);
});

test("CORS header is present on actual responses for the web origin", async () => {
  const response = await worker.fetch(new Request("https://worker.example/", {
    method: "POST",
    headers: {
      "content-type": "application/json",
      authorization: "Bearer a.b.c",
      origin: "https://yanlinnaung98.github.io"
    },
    body: JSON.stringify({ action: "message-notification", chatId: "chat1", messageId: "msg1" })
  }), {});
  assert.equal(response.status, 503);
  assert.equal(response.headers.get("access-control-allow-origin"),
    "https://yanlinnaung98.github.io");
});

test("message rate-limit window decision", () => {
  const now = Date.parse("2026-12-21T12:00:00Z");
  const at = (count, agoMs) => ({
    count, windowStartedAt: new Date(now - agoMs).toISOString()
  });
  assert.deepEqual(messageRateLimitDecision(null, now),
    { allowed: true, count: 1, windowStartedAt: now });
  assert.equal(messageRateLimitDecision(at(29, 1000), now).allowed, true);
  assert.equal(messageRateLimitDecision(at(29, 1000), now).count, 30);
  assert.equal(messageRateLimitDecision(at(30, 1000), now).allowed, false);
  // Window expiry resets even at the cap; garbage state starts fresh.
  assert.equal(messageRateLimitDecision(at(30, 61_000), now).count, 1);
  assert.equal(messageRateLimitDecision({ count: "junk" }, now).count, 1);
});

test("muted recipient is skipped for message push, others still notified", async () => {
  let fcmCount = 0;
  const { response, body } = await runWorker(
    { action: "message-notification", chatId: "chat1", messageId: "msg1" },
    { handler: (url, options) => {
      if (url.includes("/mutedChats/")) {
        return url.includes("/users/callee/")
          ? jsonResponse(fsDoc({ mutedAt: isoAgo(1000) }))
          : jsonResponse({}, 404);
      }
      if (url.includes("/documents/chats/chat1/messages/msg1")) {
        return jsonResponse(fsDoc({ senderId: "caller", type: "text", text: "hi", createdAt: isoAgo(1000) }));
      }
      if (url.includes("/documents/chats/chat1")) {
        return jsonResponse(fsDoc({ type: "group", memberIds: ["caller", "callee", "third"] }));
      }
      if (url.includes("serverRateLimits")) return jsonResponse({}, 404);
      if (url.includes("/documents/users/caller")) return jsonResponse(fsDoc({ displayName: "Caller" }));
      if (url.includes("/fcmTokens")) {
        return jsonResponse({ documents: [tokenDoc("tokdoc1", "a".repeat(30), isoAgo(1000))] });
      }
      if (url.includes(":commit")) return jsonResponse({});
      if (url.includes("fcm.googleapis.com")) {
        fcmCount++;
        return jsonResponse({ name: "projects/x/messages/1" });
      }
      if (options.method === "DELETE") return jsonResponse({});
      return null;
    } });
  assert.equal(response.status, 200);
  assert.equal(body.ok, true);
  assert.equal(body.sent, 1);
  assert.equal(fcmCount, 1);
  assert.deepEqual(body.recipients.find(r => r.recipientId === "callee"),
    { recipientId: "callee", sent: 0, failed: 0, muted: true });
});

test("all recipients muted is ok with sent 0, not a delivery failure", async () => {
  const { response, body } = await runWorker(
    { action: "message-notification", chatId: "chat1", messageId: "msg1" },
    { handler: (url, options) => {
      if (url.includes("/mutedChats/")) return jsonResponse(fsDoc({ mutedAt: isoAgo(1000) }));
      if (url.includes("/documents/chats/chat1/messages/msg1")) {
        return jsonResponse(fsDoc({ senderId: "caller", type: "text", text: "hi", createdAt: isoAgo(1000) }));
      }
      if (url.includes("/documents/chats/chat1")) {
        return jsonResponse(fsDoc({ type: "direct", memberIds: ["caller", "callee"] }));
      }
      if (url.includes("serverRateLimits")) return jsonResponse({}, 404);
      if (url.includes("/documents/users/caller")) return jsonResponse(fsDoc({ displayName: "Caller" }));
      if (url.includes(":commit")) return jsonResponse({});
      if (options.method === "DELETE") return jsonResponse({});
      return null;
    } });
  assert.equal(response.status, 200);
  assert.equal(body.ok, true);
  assert.equal(body.sent, 0);
});

test("sender over 30 message notifications/min gets 429 and claim is released", async () => {
  const deleted = [];
  let fcmCount = 0;
  const { response, body } = await runWorker(
    { action: "message-notification", chatId: "chat1", messageId: "msg1" },
    { handler: (url, options) => {
      if (options.method === "DELETE") { deleted.push(url); return jsonResponse({}); }
      if (url.includes("serverRateLimits")) {
        return jsonResponse({
          fields: {
            count: { integerValue: "30" },
            windowStartedAt: { timestampValue: isoAgo(1000) }
          },
          updateTime: new Date().toISOString()
        });
      }
      if (url.includes("/documents/chats/chat1/messages/msg1")) {
        return jsonResponse(fsDoc({ senderId: "caller", type: "text", text: "hi", createdAt: isoAgo(1000) }));
      }
      if (url.includes("/documents/chats/chat1")) {
        return jsonResponse(fsDoc({ type: "direct", memberIds: ["caller", "callee"] }));
      }
      if (url.includes("/documents/users/caller")) return jsonResponse(fsDoc({ displayName: "Caller" }));
      if (url.includes(":commit")) return jsonResponse({});
      if (url.includes("fcm.googleapis.com")) { fcmCount++; return jsonResponse({}); }
      return null;
    } });
  assert.equal(response.status, 429);
  assert.equal(body.error, "message_notification_rate_limited");
  assert.equal(body.claimReleased, true);
  assert.equal(fcmCount, 0);
  assert.equal(deleted.filter(u => u.includes("serverNotifications/fcm")).length, 1);
});

test("INVALID_ARGUMENT from FCM does not delete the token document", async () => {
  const deleted = [];
  const { response } = await runWorker(
    { action: "message-notification", chatId: "chat1", messageId: "msg1" },
    { handler: (url, options) => {
      if (options.method === "DELETE") { deleted.push(url); return jsonResponse({}); }
      if (url.includes("/documents/chats/chat1/messages/msg1")) {
        return jsonResponse(fsDoc({ senderId: "caller", type: "text", text: "hi", createdAt: isoAgo(1000) }));
      }
      if (url.includes("/documents/chats/chat1")) {
        return jsonResponse(fsDoc({ type: "direct", memberIds: ["caller", "callee"] }));
      }
      if (url.includes("serverRateLimits")) return jsonResponse({}, 404);
      if (url.includes("/documents/users/caller")) return jsonResponse(fsDoc({ displayName: "Caller" }));
      if (url.includes("/fcmTokens")) {
        return jsonResponse({ documents: [tokenDoc("tokdoc1", "a".repeat(30), isoAgo(1000))] });
      }
      if (url.includes(":commit")) return jsonResponse({});
      if (url.includes("fcm.googleapis.com")) {
        return jsonResponse({ error: { status: "INVALID_ARGUMENT" } }, 400);
      }
      return null;
    } });
  assert.equal(response.status, 502);
  assert.equal(deleted.filter(u => u.includes("/fcmTokens/")).length, 0);
});

// ---- v0.5.0 batch C: pair rate limit, identity 5xx, fan-out, FCM retry ----

test("identity upstream 5xx/network failure is 503 verify stage, bad token stays 401", async () => {
  const body = { action: "message-notification", chatId: "chat1", messageId: "msg1" };
  const outage = await runWorker(body, { identityStatus: 503, handler: () => null });
  assert.equal(outage.response.status, 503);
  assert.equal(outage.body.stage, "verify_firebase_identity");
  const unreachable = await runWorker(body, { identityThrows: true, handler: () => null });
  assert.equal(unreachable.response.status, 503);
  assert.equal(unreachable.body.stage, "verify_firebase_identity");
  const badToken = await runWorker(body, { identityStatus: 400, handler: () => null });
  assert.equal(badToken.response.status, 401);
});

test("incoming-call rate limit is per caller+callee pair, 10s window", async () => {
  assert.equal(CALL_PAIR_RATE_LIMIT_MS, 10_000);
  const make = (lastSentAgoMs) => runWorker(
    { action: "incoming-call", callId: "call1" },
    { handler: (url, options) => {
      if (url.includes("/documents/calls/call1") && !url.includes("serverNotifications")) {
        return jsonResponse(fsDoc({ chatId: "chat1", callerId: "caller", calleeId: "callee", mode: "audio", status: "ringing", createdAt: isoAgo(1000) }));
      }
      if (url.includes("/documents/chats/chat1")) {
        return jsonResponse(fsDoc({ type: "direct", memberIds: ["caller", "callee"] }));
      }
      if (url.includes("/documents/users/caller") && !url.includes("serverRateLimits")) {
        return jsonResponse(fsDoc({ displayName: "Caller" }));
      }
      if (url.includes("/fcmTokens")) {
        return jsonResponse({ documents: [tokenDoc("tokdoc1", "a".repeat(30), isoAgo(1000))] });
      }
      if (url.includes("serverRateLimits")) {
        return jsonResponse(fsDoc({ createdAt: isoAgo(lastSentAgoMs), kind: "incoming_call" }));
      }
      if (url.includes(":commit")) return jsonResponse({});
      if (url.includes("fcm.googleapis.com")) return jsonResponse({ name: "projects/x/messages/1" });
      if (options.method === "DELETE") return jsonResponse({});
      return null;
    } });
  const limited = await make(5_000);
  assert.equal(limited.response.status, 429);
  assert.equal(limited.body.error, "duplicate_or_rate_limited");
  // The claim doc is keyed by the pair, not by the caller alone.
  assert.ok(limited.calls.some(c =>
    c.url.includes("/users/caller/serverRateLimits/incomingCall_callee")));
  const allowed = await make(11_000);
  assert.equal(allowed.response.status, 200);
  assert.equal(allowed.body.sent, 1);
});

test("mapWithConcurrency caps parallelism and preserves order", async () => {
  assert.equal(FANOUT_CONCURRENCY, 10);
  let active = 0;
  let maxActive = 0;
  const items = Array.from({ length: 25 }, (_, i) => i);
  const results = await mapWithConcurrency(items, FANOUT_CONCURRENCY, async (item) => {
    active++;
    maxActive = Math.max(maxActive, active);
    await new Promise(resolve => setTimeout(resolve, 5));
    active--;
    return item * 2;
  });
  assert.ok(maxActive <= FANOUT_CONCURRENCY, `maxActive=${maxActive}`);
  assert.deepEqual(results, items.map(i => i * 2));
  assert.deepEqual(await mapWithConcurrency([], 10, async () => 1), []);
});

test("retryable FCM error classification", () => {
  assert.equal(isRetryableFcmError({ ok: false, status: 503, errorStatus: "UNAVAILABLE" }), true);
  assert.equal(isRetryableFcmError({ ok: false, status: 429, errorStatus: "QUOTA_EXCEEDED" }), true);
  assert.equal(isRetryableFcmError({ ok: false, status: 429, errorStatus: "RESOURCE_EXHAUSTED" }), true);
  assert.equal(isRetryableFcmError({ ok: false, status: 503, errorStatus: null }), true);
  assert.equal(isRetryableFcmError({ ok: false, status: 404, errorStatus: "UNREGISTERED" }), false);
  assert.equal(isRetryableFcmError({ ok: false, status: 400, errorStatus: "INVALID_ARGUMENT" }), false);
  assert.equal(isRetryableFcmError({ ok: true, status: 200, errorStatus: null }), false);
});

test("message FCM UNAVAILABLE is retried once and then succeeds", async () => {
  let fcmCount = 0;
  const { response, body } = await runWorker(
    { action: "message-notification", chatId: "chat1", messageId: "msg1" },
    { handler: (url, options) => {
      if (url.includes("/documents/chats/chat1/messages/msg1")) {
        return jsonResponse(fsDoc({ senderId: "caller", type: "text", text: "hi", createdAt: isoAgo(1000) }));
      }
      if (url.includes("/documents/chats/chat1")) {
        return jsonResponse(fsDoc({ type: "direct", memberIds: ["caller", "callee"] }));
      }
      if (url.includes("/documents/users/caller")) return jsonResponse(fsDoc({ displayName: "Caller" }));
      if (url.includes("/fcmTokens")) {
        return jsonResponse({ documents: [tokenDoc("tokdoc1", "a".repeat(30), isoAgo(1000))] });
      }
      if (url.includes(":commit")) return jsonResponse({});
      if (url.includes("fcm.googleapis.com")) {
        fcmCount++;
        return fcmCount === 1
          ? jsonResponse({ error: { status: "UNAVAILABLE" } }, 503)
          : jsonResponse({ name: "projects/x/messages/1" });
      }
      if (options.method === "DELETE") return jsonResponse({});
      return null;
    } });
  assert.equal(response.status, 200);
  assert.equal(body.sent, 1);
  assert.equal(body.failed, 0);
  assert.equal(fcmCount, 2);
});

test("photo message preview: caption prefix and placeholder fallback", () => {
  assert.equal(messagePreviewFor({ type: "image", text: "မွေးနေ့" }), "📷 မွေးနေ့");
  assert.equal(messagePreviewFor({ type: "image", text: "📷 ဓာတ်ပုံ" }), "📷 ဓာတ်ပုံ");
  assert.equal(messagePreviewFor({ type: "image", text: "" }), "📷 ဓာတ်ပုံ");
  assert.equal(messagePreviewFor({ type: "image" }), "📷 ဓာတ်ပုံ");
  assert.equal(messagePreviewFor({ type: "text", text: "  hi   there " }), "hi there");
  assert.equal(messagePreviewFor({ type: "text", text: "" }), "New message");
  assert.equal(messagePreviewFor(null), "New message");
});

test("photo message notification is accepted with caption preview", async () => {
  const { response, body, calls } = await runWorker(
    { action: "message-notification", chatId: "chat1", messageId: "msg1" },
    { handler: (url, options) => {
      if (url.includes("/documents/chats/chat1/messages/msg1")) {
        return jsonResponse(fsDoc({
          senderId: "caller", type: "image", text: "မွေးနေ့ကိတ်",
          createdAt: isoAgo(1000)
        }));
      }
      if (url.includes("/documents/chats/chat1")) {
        return jsonResponse(fsDoc({ type: "direct", memberIds: ["caller", "callee"] }));
      }
      if (url.includes("serverRateLimits")) return jsonResponse({}, 404);
      if (url.includes("/documents/users/caller")) {
        return jsonResponse(fsDoc({ displayName: "Caller" }));
      }
      if (url.includes("/fcmTokens")) {
        return jsonResponse({ documents: [tokenDoc("tokdoc1", "a".repeat(30), isoAgo(1000))] });
      }
      if (url.includes(":commit")) return jsonResponse({});
      if (url.includes("fcm.googleapis.com")) {
        return jsonResponse({ name: "projects/x/messages/1" });
      }
      if (options.method === "DELETE") return jsonResponse({});
      return null;
    } });
  assert.equal(response.status, 200);
  assert.equal(body.sent, 1);
  const fcmCall = calls.find(c => c.url.includes("fcm.googleapis.com"));
  const payload = JSON.parse(fcmCall.options.body);
  assert.equal(payload.message.data.messagePreview, "📷 မွေးနေ့ကိတ်");
});
