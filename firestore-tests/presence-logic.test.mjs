// Presence time-logic unit tests (v0.7.2).
//
// The pure functions are extracted from web/index.html so the test
// exercises the exact code the web client ships, and the Kotlin
// mirror (PresenceLogic.kt) is checked for the same window/clamp
// constants so Android and web cannot silently drift apart.
// Rules coverage for presence (caller writes, callee reads, outsider
// denied, exact-key server-time) lives in rules.test.mjs.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";

const here = dirname(fileURLToPath(import.meta.url));
const web = readFileSync(join(here, "..", "web", "index.html"), "utf8");
const kotlin = readFileSync(
  join(here, "..", "app", "src", "main", "java", "com", "yan", "familychat", "PresenceLogic.kt"),
  "utf8"
);

function extract(name, terminator) {
  const start = web.indexOf(`const ${name}=`);
  assert.ok(start >= 0, `${name} not found in web/index.html`);
  const end = web.indexOf(terminator, start);
  assert.ok(end > start, `${name} terminator not found in web/index.html`);
  return web.slice(start, end + terminator.length) + "\n";
}

// eslint-disable-next-line no-eval
const { estimateServerOffset, isOnlineAt } = eval(
  `${extract("estimateServerOffset", "null};")}${extract("isOnlineAt", "120000;")}` +
    "({ estimateServerOffset, isOnlineAt })"
);

const MIN = 60_000;
const HOUR = 60 * MIN;

test("online window: heartbeat within -60s..+120s of server now", () => {
  const now = 1_700_000_000_000;
  assert.equal(isOnlineAt(now, now), true);
  assert.equal(isOnlineAt(now - 119_000, now), true);
  assert.equal(isOnlineAt(now - 120_000, now), true);
  assert.equal(isOnlineAt(now - 120_001, now), false);
  assert.equal(isOnlineAt(now - 10 * MIN, now), false);
  // Slightly future server timestamp (latency/clock jitter) still online.
  assert.equal(isOnlineAt(now + 60_000, now), true);
  assert.equal(isOnlineAt(now + 60_001, now), false);
  // Unknown presence is never online.
  assert.equal(isOnlineAt(0, now), false);
});

test("server offset estimate: skewed device clock corrected", () => {
  const serverNow = 1_700_000_000_000;
  // Device clock 10 minutes fast: raw judging would call a peer who
  // heartbeated 30s ago offline; offset-corrected judging does not.
  const deviceNow = serverNow + 10 * MIN;
  const offset = estimateServerOffset(serverNow, deviceNow);
  assert.equal(offset, -10 * MIN);
  const peerLastSeen = serverNow - 30_000;
  assert.equal(isOnlineAt(peerLastSeen, deviceNow), false);
  assert.equal(isOnlineAt(peerLastSeen, deviceNow + offset), true);
  // Device clock 10 minutes slow: peer gone 5 minutes must be offline.
  const slowDevice = serverNow - 10 * MIN;
  const slowOffset = estimateServerOffset(serverNow, slowDevice);
  assert.equal(slowOffset, 10 * MIN);
  assert.equal(isOnlineAt(serverNow - 5 * MIN, slowDevice + slowOffset), false);
});

test("server offset estimate: absurd offsets ignored", () => {
  const now = 1_700_000_000_000;
  assert.equal(estimateServerOffset(now + 24 * HOUR, now), 24 * HOUR);
  assert.equal(estimateServerOffset(now + 24 * HOUR + 1, now), null);
  assert.equal(estimateServerOffset(now - 24 * HOUR - 1, now), null);
  assert.equal(estimateServerOffset(0, now), null);
});

test("Kotlin mirror keeps the same window and clamp", () => {
  assert.match(kotlin, /in -60_000\.\.120_000/);
  assert.match(kotlin, /MAX_SERVER_OFFSET_MILLIS: Long = 24L \* 60 \* 60 \* 1000/);
  assert.match(kotlin, /fun estimateServerOffsetMillis/);
  assert.match(kotlin, /fun isOnlineNow/);
});
