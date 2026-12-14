# Family Chat — Project Audit and Phone-Only Roadmap

Last reviewed: 2026-12-14

## Current repository

- Repository: `YanLinnAung98/Chat`
- Default branch: `main`
- Application: native Android (Kotlin + Jetpack Compose), not a React/Vite web app.
- Application ID: `com.yan.familychat`
- Minimum Android SDK: 24
- Firebase project: `chat-a447e`
- Authentication: Firebase Email/Password using username-derived aliases.
- Database: Cloud Firestore.
- Existing source separation: `FirebaseAccountRepository.kt` and `FirebaseChatRepository.kt`.
- Main UI entry point: `MainActivity.kt`; current UI/auth flow is substantially concentrated in this file.
- Firestore rules and one composite chat-list index are present.

## Product scope

In scope:
- Username/password registration and sign-in.
- Private 1-to-1 text conversations and group text conversations.
- Voice calls and video calls as real-time calls (not voice messages).
- User profile and settings.
- Responsive, polished Android UI.
- Push notifications, online/last-seen and read receipts after core messaging is stable.
- GitHub Actions APK build suitable for a phone-only workflow.

Out of scope unless explicitly requested:
- Voice messages.
- Admin panel/system.
- Paid infrastructure without explicit approval.

## Verified implementation snapshot

- Registration/sign-in and profile creation logic exist in source; actual device verification is still required.
- Firestore conversation and message observation logic exists.
- Firestore rules require authentication and conversation membership for private chat data.
- Group chat UI, media sharing, push notification integration, presence, and read receipts are incomplete or not implemented.
- Voice/video call UI is only a placeholder; no WebRTC calling implementation was found in the inspected source.
- A signed release APK pipeline is not confirmed.
- The README describes a debug APK workflow, but the workflow file path was not confirmed during this review.

## Phone-only development approach

All repository edits should be made through GitHub's mobile browser or connected GitHub tools. Build and APK packaging should run in GitHub Actions. No PC, local terminal, Android Studio, or local Node/Gradle setup is required from the user.

## Implementation order

1. **Baseline and build pipeline** — confirm workflow file, build result, APK artifact, and required Firebase configuration. Never commit `google-services.json`, service-account keys, signing keys, or other secrets.
2. **Code structure and UI foundation** — separate screens, navigation, theme, localization, and state from the current large activity file; verify 320–430px phone layouts.
3. **Core text messaging** — verify registration/login, user discovery, direct chats, group chat creation, real-time messages, and Firestore rules/indexes.
4. **Profiles and settings** — profile editing, sign-out, language/theme preferences, and account state handling.
5. **Notifications and messaging status** — FCM, online/last-seen, and read receipts with privacy-aware rules.
6. **Voice/video calling** — WebRTC signaling, call states, permissions, ICE configuration, TURN fallback assessment, and real-device tests. Do not enable paid TURN infrastructure without approval.
7. **Release readiness** — automated tests, rules tests, crash/error handling, APK signing strategy, backup/recovery notes, and final device QA.

## Important release cautions

- A successful debug APK build proves compilation and packaging, not Firebase runtime correctness or call quality.
- Username-derived aliases are not real mailboxes; ordinary email password-reset flows cannot deliver to them.
- Open registration does not mean users can read other users' chats. Firestore membership checks must remain enforced.
- Because the GitHub repository is public, source code and published web assets are visible publicly. Keep all private data and secrets out of the repository.
- Firebase Spark quotas and real-time calling relay costs must be monitored. Do not enable paid services without the user's explicit approval.
