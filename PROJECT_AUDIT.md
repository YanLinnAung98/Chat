# Family Chat — Engineering Audit

Last reviewed: 2026-12-21 (**v0.4.0 data/rules/Worker/web batch in progress**; v0.3.0 audit round — Android, Firestore/Storage rules, Cloudflare Worker, web companion, and docs/build-config audited in parallel batches; deployment and device verification still outstanding). This is a source/CI audit only. Production Firebase state, deployed Cloudflare Worker state, and physical Android device behavior cannot be inspected from repository source alone.

## Executive assessment

**Status: active prototype; not production-ready.** The current main branch builds a debug APK successfully. Worker and Functions source validation and Firestore Emulator rules tests pass in CI. These results do not prove production deployment or runtime behavior on physical devices.

## Approved scope

Included:
- Open username/password registration and sign-in.
- Private 1:1 and group text chat.
- Voice and video calls (not voice messages).
- Profile, settings, message reactions/replies, typing and read receipts.
- Message/call notifications and sound/vibration settings.

Excluded:
- Voice messages.
- Admin system/admin panel.
- Paid infrastructure without explicit approval.

## Recent verified source changes

- PR #7 merged: hide/restore duplicate direct-chat documents consistently; wait for initial chat/hidden-chat snapshots; preserve prior state on transient listener errors; serialize sends per chat while keeping Send enabled.
- PR #8 merged: preserve last rendered messages, delivery-receipt state, typing and user-directory state during transient listener errors.
- PR #9 merged: do not end a shared call when a local LiveKit connection exception occurs; surface a local error and preserve the other participant's call state; propagate coroutine cancellation correctly.
- PR #10 merged: show LiveKit Connected only after room.connect() succeeds, not merely after creating a Room object.
- v0.4.0 batch (2026-12-21, in progress): versionName 0.4.0 / versionCode 5. Data: pin/mute markers (`users/{uid}/pinnedChats|mutedChats`), sender edit + soft-delete (text becomes the Burmese placeholder so v0.3.0 clients render it instead of a blank bubble; `editedAt`/`deletedAt` optional so old clients keep working), hidden chats reappear when `lastMessageAt > hiddenAt`. Rules: own-only pin/mute with server timestamps, sender-only edit (text+editedAt) and soft-delete (text+deletedAt+deletedBy, exact placeholder), Storage profile photos jpeg/png/webp only (Android uploader must send explicit image/jpeg metadata — bare `putBytes` may be rejected; verify on device). Index: calls `calleeId+status+createdAt`. Worker: CORS for `https://yanlinnaung98.github.io` only, message push skips muted recipients (incoming calls never muted), 30/min per-sender message-notification rate limit, stale tokens deleted only on UNREGISTERED (not generic INVALID_ARGUMENT), per-phase error stages; LiveKit JWT kept at 15 minutes because NativeCallScreen has no token refresh. Web: deterministic `direct_<sortedUids>` get-or-create + unhide (legacy duplicates still reused, like Android), Worker message-notification after send (requires setting `WORKER_URL` in `web/index.html`, not stored in repo), incoming-call banner ordered with 120s expiry timer. **Publish Firestore/Storage rules + indexes before or with the v0.4.0 app.**
- v0.3.0 batch (2026-12-20, in progress): versionName 0.3.0 / versionCode 4. Web companion: voice/video call buttons disabled with a Burmese+English "use the phone app" note, dead WebRTC offer/answer/ICE code and Accept/Decline overlay removed — a fresh ringing call (status `ringing`, age <120s, limit 5) now only shows an "Incoming call — answer on your phone" banner, so web can never kill an Android LiveKit call; chat/user IDs escaped in `innerHTML` renderers; message history limited to latest 100; group bubbles show sender name; composer draft cleared on chat switch; unused `updatePassword` import removed; users-listener errors shown visibly; registration checks username availability before creating the Auth account (where rules allow) and best-effort deletes the Auth account if the profile claim then fails, avoiding orphans. Build: release buildType minifies + shrinks resources with `app/proguard-rules.pro` conservative keeps (LiveKit/WebRTC, Firebase, Compose, Coil); optional release signing from `FAMILY_CHAT_KEYSTORE_*` env vars / `familyChat.*` Gradle properties, unsigned otherwise, debug/CI unaffected; Gradle wrapper added (8.9, matching CI — properties plus a genuine wrapper jar copied from a local Gradle 8.9 project; `gradlew` scripts not added in this batch). Docs: `FAMILY_SETUP.md` rewritten as the single production checklist (Cloudflare Secrets vs Variables, rules/indexes/storage publish, GitHub secret/variable, legacy functions must not deploy, two-phone verification matrix); `fcm-worker/README.md` corrected to three actions incl. `message-notification` and `FIREBASE_WEB_API_KEY` in `wrangler.toml`; `functions/README.md` carries a DO NOT DEPLOY warning. Android/rules/Worker changes in this round are tracked in their own batches and are not claimed here.
- v0.2.1 (2026-12-20): Worker missing-configuration name reported on-screen; `FIREBASE_WEB_API_KEY` moved into `fcm-worker/wrangler.toml` `[vars]` after dashboard Variables were wiped by Git auto-deploy.
- v0.2.0 batch (2026-12-20): notification deep-link, sign-out FCM token clearing + recipient check in the messaging service, scrollable Settings/Profile, chat/sender names, timestamps, unread badges, BackHandler, saveable draft, message pagination (latest 100 + load older), chunked markDelivered, ringing-only incoming-call listener, firestore.rules hardening (unique string memberIds, lastMessage/replyToText limits) with emulator tests, Worker recipient safe-ID validation + token dedupe, dead WebRTC ICE code and unused dependencies removed, adaptive app icon. Not yet production-deployed or device-verified.
- Main commit b8809989ca1a6300853144919c9c2452ff8651a0 built successfully in Android CI run #195.
- CI run #195 passed Worker source validation and unit tests, Firebase Functions source validation, Firestore Emulator rules tests, Android debug APK assembly and artifact upload.
- Latest debug APK artifact ID: 16887295480; generated 2026-12-15; artifact retention expires 2026-12-22.

## Findings and remaining work

### P1 — Production deployment is not confirmed
Merging firestore.rules, storage.rules or Worker source does not publish them to production. Confirm the latest Firestore and Storage Rules are published in Firebase Console and deploy the latest fcm-worker/ Worker. Do not assume prior deployment includes recent source changes.

### P1 — Two-device acceptance is outstanding
Test on two physical Android devices:
- Direct and group messages, including rapid consecutive sends.
- Typing indicator appears promptly and disappears after typing stops.
- Swipe-to-reply and tap-reply-preview scroll/highlight.
- Reactions sync both directions.
- Notifications in foreground, background and screen-off states; sound/vibration preferences.
- Voice/video call accept/reject/end, microphone/camera permissions, locked-screen behavior and Wi-Fi/mobile-data transitions.

A passing build is not proof of runtime behavior.

### P1 — Voice/video call connectivity
Android call source uses LiveKit media rooms. As of v0.3.0 web calls are **disabled** (buttons disabled, WebRTC code removed, incoming-call banner only), so Android↔web calls are intentionally not supported and web can no longer accept/decline — and thereby kill — an Android call. Android↔Android calls still need physical-device verification. TURN/relay fallback and network handoff are unverified. PR #9 and #10 address local call-screen state handling, not end-to-end connectivity.

### P1 — Notification delivery and duplication
The updated Cloudflare Worker message-notification action must be deployed before message push works. Confirm Android FCM tokens are present for both devices. Check deployed Firebase Functions for a legacy incoming-call trigger so Cloudflare Worker and Functions do not send duplicate call notifications. Notification-channel settings can also be overridden by Android OS settings.

### P1 — Rules and privacy
Firestore Emulator tests pass in CI, but production rules must be published separately. Open registration does not grant access to chats where the user is not a member. Authenticated family accounts can read the user directory/profile data; confirm that visibility is acceptable. Storage profile-image reads are available to authenticated users.

### P2 — Missing product features
- Chat image/file attachments are not implemented; profile-photo upload is separate.
- Online/last-seen presence is not implemented.
- Full Burmese/English app-wide localization is incomplete; the preference is persisted.
- Group receipts do not show a per-member read roster.
- Existing duplicate direct-chat histories are not merged; duplicate list rows are hidden/restored.
- Username aliases are not real mailboxes; normal email password reset/verification cannot reach users. A trusted recovery flow is needed.
- The web companion is a separate implementation and does not yet have feature parity with Android.
- Group creation UX and larger-history pagination need further validation.

### P1 — Release engineering
CI produces a debug APK only; it is not a signed production release. As of v0.3.0 the release buildType minifies/shrinks resources with conservative ProGuard keeps and signs only when `FAMILY_CHAT_KEYSTORE_*` env vars / `familyChat.*` Gradle properties point at a real keystore (unsigned otherwise; debug/CI unaffected). Still open: Yan creating/safeguarding the release keystore, device-testing a minified release APK (calls, sign-in, chat, upload) before distribution, crash reporting, Android UI/device tests, recovery documentation and final privacy review. The Gradle wrapper (8.9) is now in the repo; CI still installs Gradle 8.9 itself and runs `assembleDebug`.

### P2 — Dependency versions (not upgraded in v0.3.0 batch)
Deliberately unchanged in this batch to limit risk; upgrade as a separate tested change: AGP 8.7.3, Kotlin 2.0.21, google-services plugin 4.4.2, Compose BOM 2024.12.01, activity-compose 1.10.0, lifecycle 2.8.7, Firebase BOM 33.7.0, Coil 2.7.0, LiveKit Android 2.32.0, coroutines 1.9.0, compile/target SDK 35, min SDK 24. The `jitpack.io` repository in `settings.gradle.kts` is required (LiveKit transitive dependencies) and must be kept.

### P1 — Legacy admin-panel risk
`admin-panel/index.html` remains in this public repository. It is out of scope and not part of the GitHub Pages deployment (which publishes only `web/`), but its mere presence invites accidental deployment or use, and any credentials/endpoints it references must be treated as public. Do not deploy, link, or expand it. Deleting `admin-panel/` (and legacy `functions/`) awaits Yan's decision; `functions/README.md` now warns DO NOT DEPLOY (duplicate notifications + paid Blaze plan).

### Known remaining decisions
- **Invite gate**: registration is still open to anyone with the app; whether to require an invitation/family gate is Yan's decision.
- **Release keystore**: Yan to create and safeguard it; signing config is ready but no keystore exists in the repo (and none must be committed).
- **Web calls**: disabled in v0.3.0 (banner only). Re-enabling would require a real LiveKit web client, not the removed WebRTC path.
- **Legacy deletion**: `functions/` and `admin-panel/` deletion awaits Yan's decision.

## Release gates

- [x] Firestore Emulator tests pass in CI.
- [x] Android debug APK build passes in CI.
- [x] Message-send serialization and transient listener-state preservation merged after passing CI.
- [x] Call-screen local error handling and LiveKit connection-state reporting merged after passing CI.
- [ ] Publish latest Firestore rules to production.
- [ ] Publish latest Storage rules to production.
- [ ] Deploy latest Cloudflare Worker.
- [ ] Verify Firebase Storage profile-photo upload and rules.
- [ ] Two-device direct/group messaging acceptance.
- [ ] Two-device voice/video call acceptance, including background and network changes.
- [ ] Confirm only one incoming-call notification trigger is deployed.
- [ ] Implement presence, attachments and full localization.
- [ ] Yan creates/safeguards release keystore; build + device-test signed minified release APK/AAB; crash reporting and recovery.
- [ ] Decide invite gate for registration.
- [ ] Decide deletion of legacy `functions/` and `admin-panel/` (do not deploy either meanwhile).
- [ ] Complete privacy/security review.

## Important exclusions

- Do not implement voice messages.
- Do not implement an admin system or admin panel.
- Do not enable paid services without explicit approval.
