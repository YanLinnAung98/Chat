import test from "node:test";
import assert from "node:assert/strict";
import worker, { isSafeDocumentId, isValidFcmToken, isValidLiveKitUrl, missingSecrets, selectRecipientIds, selectFcmTokens } from "../src/index.js";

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

test("accepts secure LiveKit websocket URLs only", () => {
  assert.equal(isValidLiveKitUrl("wss://family-chat.livekit.cloud"), true);
  assert.equal(isValidLiveKitUrl("https://family-chat.livekit.cloud"), false);
  assert.equal(isValidLiveKitUrl("ws://family-chat.livekit.cloud"), false);
  assert.equal(isValidLiveKitUrl("wss://family-chat.livekit.cloud/path"), false);
  assert.equal(isValidLiveKitUrl("wss://"), false);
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

test("livekit-token with no Worker config returns 503 naming the missing variable", async () => {
  const response = await worker.fetch(new Request("https://worker.example/", {
    method: "POST",
    headers: { "content-type": "application/json", authorization: "Bearer a.b.c" },
    body: JSON.stringify({ action: "livekit-token", callId: "call123" })
  }), {});
  assert.equal(response.status, 503);
  const body = await response.json();
  assert.equal(body.error, "worker_not_configured");
  assert.equal(body.stage, "validate_configuration");
  assert.deepEqual(body.missing, ["FIREBASE_WEB_API_KEY"]);
});
