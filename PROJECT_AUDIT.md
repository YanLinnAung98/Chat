# Family Chat — Engineering Audit

Last reviewed: 2026-12-15. This is a source/CI audit only. Production Firebase state, deployed Cloudflare Worker state, and physical Android device behavior cannot be inspected from repository source alone.

## Executive assessment

**Status: active prototype; not production-ready.** Android debug builds and Firestore Emulator rules tests pass in CI. The current code includes private/group text chat, profile/settings, reply/reactions/typing/receipts, notification preferences and FCM delivery code, plus LiveKit voice/video call code. Device acceptance, production rule deployment, Worker deployment, release signing and recovery/privacy review remain open.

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

- PR #4 merged: Messenger-style animated reactions, sound/vibration settings, message notification client and Cloudflare Worker message-notification action.
- PR #5 merged: clear composer after send, swipe-to-reply, clickable reply preview with scroll/highlight animation.
- PR #5 Android CI run #184 passed: Worker validation, Functions validation, Firestore Emulator tests, Android debug APK build and artifact upload.
- PR #4 main CI run #183 passed.
- Follow-up fixes are being prepared for typing expiry, chat scroll behavior and notification preview whitespace; these require their own CI run before being considered verified.

## Findings and remaining work

### P1 — Production deployment is not confirmed
Merging firestore.rules or Worker source does not publish either to production. Confirm the latest Firestore Rules are published in Firebase Console and deploy the latest fcm-worker/ Worker. Do not assume prior deployment includes recent source changes.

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
Android call source uses LiveKit media rooms. The web companion contains a separate WebRTC/Firestore signaling implementation; these are not a shared media protocol and cross-platform Android↔web calls are not established. Android↔Android calls still need physical-device verification. TURN/relay fallback and network handoff are unverified.

### P1 — Notification delivery and duplication
The updated Cloudflare Worker message-notification action must be deployed before message push works. Confirm Android FCM tokens are present for both devices. Check deployed Firebase Functions for a legacy incoming-call trigger so Cloudflare Worker and Functions do not send duplicate call notifications. Notification-channel settings can also be overridden by Android OS settings.

### P1 — Rules and privacy
Firestore Emulator tests pass in CI, but production rules must be published separately. Open registration must not grant access to chats where the user is not a member. Authenticated members can read the user directory/profile data; confirm that visibility is acceptable. Storage profile-image reads are available to authenticated users.

### P2 — Missing product features
- Chat image/file attachments are not implemented; profile-photo upload is separate.
- Online/last-seen presence is not implemented.
- Full Burmese/English app-wide localization is incomplete; the preference is persisted.
- Group receipts do not show a per-member read roster.
- Existing duplicate direct-chat histories are not merged; only one is shown in the list.
- Username aliases are not real mailboxes; normal email password reset/verification cannot reach users. A trusted recovery flow is needed.
- The web companion is a separate implementation and does not yet have feature parity with Android.

### P1 — Release engineering
CI produces a debug APK only. Signed release APK/AAB, versioning, crash reporting, Android UI/device tests, recovery documentation and final privacy review remain open.

## Release gates

- [x] Firestore Emulator tests pass in CI.
- [x] Android debug APK build passes in CI.
- [x] Composer/reply navigation changes merged after passing PR CI.
- [ ] Latest typing-expiry/scroll/notification-preview follow-up passes CI.
- [ ] Publish latest Firestore rules to production.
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
