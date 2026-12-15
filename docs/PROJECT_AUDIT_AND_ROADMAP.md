# Family Chat — Current Status and Roadmap

Last reviewed: 2026-12-15

## Project

- Repository: YanLinnAung98/Chat
- Android package: com.yan.familychat
- Firebase project: chat-a447e
- Stack: Kotlin, Jetpack Compose, Firebase Auth, Firestore, Storage, FCM, Cloudflare Worker and LiveKit.

## Approved scope

Included:
- Open username/password registration and sign-in.
- Private 1:1 and group text chat.
- Voice calls and video calls.
- Profile, profile photo and settings.
- Reply, reactions, typing, delivered/seen receipts.
- Message/call notifications with sound and vibration preferences.

Excluded:
- Voice messages.
- Admin system/admin panel.
- Paid infrastructure without explicit approval.

## Recently merged

- PR #4: animated Messenger-style reactions, notification sound/vibration controls, FCM message-notification delivery code.
- PR #5: composer reset after send, swipe-to-reply and reply-preview navigation/highlight.
- PR #5 CI passed (Worker/Functions validation, Firestore Emulator tests and Android debug APK build).

## Current known gaps

1. Production Firestore Rules publish and Cloudflare Worker deployment must be confirmed separately.
2. Two-device testing remains required for chat, typing, reply, reactions, notifications and calls.
3. Android calls use LiveKit; web companion calls use a separate WebRTC/Firestore signaling flow, so cross-platform call compatibility is not established.
4. TURN/network fallback and background/locked-screen call handling need device validation.
5. Online/last-seen presence, chat attachments, full Burmese/English localization and per-member group read roster are not complete.
6. Username aliases are not real mailboxes; account recovery needs a trusted alternative.
7. Signed release APK/AAB, crash reporting, automated UI tests, recovery documentation and privacy review remain open.

## Operational safety

- A successful debug build proves compilation/packaging only.
- Do not commit google-services.json, service-account keys, LiveKit secrets or signing keys.
- The repository is public; keep private family data out of source and public Pages.
- Test Firestore rules in the Emulator before publishing.
- Do not enable paid services without explicit approval.
