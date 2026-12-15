# Family Chat — Engineering Audit

Last reviewed: 2026-12-15. This is a source and CI review. No direct Firebase production-console access or physical Android devices are available to this audit; live behavior is therefore not claimed.

## Executive assessment

**Status: active prototype; not production-ready.** Android debug builds pass, core chat/profile/settings/call implementations exist in source, but device acceptance, deployed Firebase-rule verification, emulator security tests and release signing remain incomplete.

## Approved scope

- Open username/password registration.
- Private 1:1 and group text chat.
- Voice and video calls (not voice messages).
- Profiles, settings, notifications, presence and read receipts.
- Voice messages are excluded.
- Admin system/admin panel is excluded.

## Current source snapshot

- Firebase Auth registration/sign-in and retryable profile completion.
- Firestore direct/group conversation and message repositories.
- Duplicate direct-thread collapsing and per-user chat hiding.
- Reply, reactions, typing, delivered/seen markers.
- Profile photo upload and profile fields.
- Dark/light theme and chat bubble color preferences.
- FCM incoming-call notification flow through Cloudflare Worker.
- LiveKit voice/video calling implementation and foreground service.
- GitHub Actions debug APK build and Pages deployment limited to `web/`.

## Findings / remaining work

### P1 — Call lifecycle authorization
The previous call rules allowed either participant to set a call to active. A dedicated change is in PR #3: only the callee may accept/reject a ringing call; either participant may end a ringing/active call; terminal calls cannot be reopened. The PR adds Firestore Emulator tests and CI integration. Do not publish the new rules until those tests pass and the rules have been reviewed.

### P1 — Real-device call verification
LiveKit token issuance, call invitation state and foreground service exist in source. Voice/video calls have not passed a documented two-device test. Verify microphone/camera permissions, background/locked-screen incoming calls, mobile data/Wi-Fi transitions, rejected/ended states and relay fallback. Do not enable paid TURN infrastructure without approval.

### P1 — Firebase rules and data privacy
Firestore rules must be tested against the Emulator and then deployed intentionally. Open registration means any user can create an account; it must not grant access to chats where the user is not a member. User directory/profile data is visible to authenticated app members. Confirm this visibility is acceptable.

### P1 — Notifications
Cloudflare Worker sends incoming-call FCM. Message notifications are not implemented. Firebase Functions source also contains an incoming-call trigger; if deployed alongside the Worker it may send duplicate alerts. Check deployed Functions and use one notification path.

### P2 — Messaging completeness
- Chat image/file attachments are not implemented; profile-photo upload is separate.
- Online/last-seen presence is not implemented.
- Language preference is persisted, but full Burmese/English localization is not.
- Group receipts do not yet provide a per-member read roster.
- Existing duplicate direct chat histories are not merged; the list only collapses them visually.
- Username aliases are not real mailboxes; standard password reset/verification emails are not usable for these accounts.

### P1 — Release engineering
CI creates a debug APK only. Signed release builds, versioning, crash reporting, automated UI/device tests, recovery documentation and final privacy review remain open.

## CI evidence reviewed

- Main Android Build #168: success; debug APK artifact uploaded.
- Main GitHub Pages deployment #50: success; deployment source limited to `web/`.
- PR #3 introduces Firestore Emulator tests for call state transitions and membership. Its CI result must be checked before merge.

A successful build proves compilation and packaging only, not runtime correctness or production readiness.

## Release gates

- [ ] PR #3 Firestore Emulator suite passes.
- [ ] Review and publish updated Firestore rules.
- [ ] Verify Firebase Storage rules and profile-photo upload.
- [ ] Two-device direct/group messaging acceptance test.
- [ ] Two-device voice and video call acceptance test, including background and network changes.
- [ ] Verify only one incoming-call FCM trigger is deployed.
- [ ] Add chat image/file sharing and message push notifications.
- [ ] Implement presence and full localization.
- [ ] Add crash handling and automated Android tests.
- [ ] Configure signed release APK/AAB, versioning and recovery process.
- [ ] Complete privacy and security review.

## Important exclusions

- Do not implement voice messages.
- Do not implement an admin system or admin panel.
- Voice and video calls remain in scope.
