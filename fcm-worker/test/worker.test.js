import test from "node:test";
import assert from "node:assert/strict";
import { isSafeDocumentId, isValidFcmToken, isValidLiveKitUrl, selectRecipientIds, selectFcmTokens } from "../src/index.js";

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
