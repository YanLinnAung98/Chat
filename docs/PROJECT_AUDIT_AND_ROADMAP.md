# Family Chat — Current Status and Roadmap

Last reviewed: 2026-12-15

## Project

- Repository: `YanLinnAung98/Chat`
- Branch: `main`
- Android package: `com.yan.familychat`
- Firebase project: `chat-a447e`
- Stack: Kotlin, Jetpack Compose, Firebase Auth, Firestore, Storage, FCM, Cloudflare Worker and LiveKit.

## Approved scope

Included:
- Open username/password registration and sign-in.
- Private 1:1 and group text chat.
- Voice calls and video calls.
- Profile, profile photo and settings.
- Reply, reactions, typing and message receipts.
- Notifications, presence, attachments and localization as ongoing work.

Excluded:
- Voice messages.
- Admin system/admin panel.
- Paid infrastructure without explicit approval.

## Current implementation snapshot

- Direct and group chat UI/repository paths exist.
- Duplicate direct conversations are collapsed in the chat list; old histories are not merged.
- Chat remove hides a conversation for the current user; it does not delete shared messages.
- Profile photo upload uses Firebase Storage.
- Theme and bubble-color preferences are implemented.
- Language preference is saved but app-wide translations are incomplete.
- FCM incoming-call notification path uses Cloudflare Worker.
- LiveKit call flow exists but has not passed two-device acceptance tests.
- Android CI produces a debug APK; it is not a signed release.
- Pages deploy publishes only `web/`.

## Active work

1. PR #3 is merged; its Firestore Emulator suite passed for call lifecycle and private message membership.
2. Review and publish the updated Firestore rules to Firebase Console; merging source code does not deploy rules.
3. Verify that only one incoming-call notification trigger is deployed (Cloudflare Worker vs legacy Firebase Function).
4. Run two-device chat, profile, notification, voice-call and video-call acceptance tests.

## Remaining release work

- Chat image/file attachments.
- New-message push notifications.
- Online/last-seen presence.
- Full Burmese/English localization.
- Per-member group read receipts.
- Account recovery design for username aliases (they are not real email mailboxes).
- TURN/network fallback verification for calls.
- Crash handling, automated Android tests and signed release APK/AAB.

## Development and safety notes

- A successful debug build proves compilation/packaging only.
- Do not commit `google-services.json`, service-account keys, LiveKit secrets or signing keys.
- The repository is public; keep private family data out of source and public Pages.
- Test Firestore rules in the Emulator before publishing.
- Do not enable paid services without explicit approval.
