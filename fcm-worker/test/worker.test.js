import test from "node:test";
import assert from "node:assert/strict";
import { isSafeDocumentId, isValidFcmToken } from "../src/index.js";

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
