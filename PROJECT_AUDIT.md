# Family Chat — Engineering Audit

Last reviewed: 2026-12-20 (v0.2.0 upgrade batch in source; deployment and device verification still outstanding). This is a source/CI audit only. Production Firebase state, deployed Cloudflare Worker state, and physical Android device behavior cannot be inspected from repository source alone.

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
Android call source uses LiveKit media rooms. The web companion contains a separate WebRTC/Firestore signaling implementation; these are not a shared media protocol and cross-platform Android↔web calls are not established. Android↔Android calls still need physical-device verification. TURN/relay fallback and network handoff are unverified. PR #9 and #10 address local call-screen state handling, not end-to-end connectivity.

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
CI produces a debug APK only. The latest debug APK is not a signed production release. Signed release APK/AAB, versioning, crash reporting, Android UI/device tests, recovery documentation and final privacy review remain open.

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
- [ ] Configure signed release APK/AAB, crash reporting and recovery.
- [ ] Complete privacy/security review.

## Important exclusions

- Do not implement voice messages.
- Do not implement an admin system or admin panel.
- Do not enable paid services without explicit approval.
