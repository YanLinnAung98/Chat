# Family Chat

A private-family Android messenger project built with Kotlin, Jetpack Compose, and Firebase.

## Platform and services

- Android: Kotlin, Jetpack Compose, Material 3
- Authentication: Firebase Authentication Email/Password using username-derived aliases
- Database: Cloud Firestore
- Push notifications: Firebase Cloud Messaging dependency is present; app integration is not complete
- Realtime Database: dependency is present; presence/call signaling is not complete
- Build: GitHub Actions debug APK workflow

## Firebase project

- Firebase project ID: `chat-a447e`
- Android application ID: `com.yan.familychat`
- Place the Android Firebase client configuration at `app/google-services.json` locally.
- The configuration file is excluded by `.gitignore`; do not commit it.
- GitHub Actions requires `GOOGLE_SERVICES_JSON` or `GOOGLE_SERVICES_JSON_BASE64` repository secret. Builds must fail rather than silently use a placeholder Firebase project.

## Account model and security

The current app supports open username registration. Firebase Auth receives a username-derived email-shaped alias; users do not need a real mailbox. Usernames are 3–24 characters, passwords at least 8 characters, and display names 1–60 characters.

**Important:** open registration currently treats every successfully created user profile as a family member. This is not suitable for a publicly distributed family-only messenger. Before public distribution, implement admin approval or a secure family allowlist/invitation flow and test the Firestore rules. Do not publish service-account credentials or admin passwords.

## Implementation status

The current repository is an early prototype, not a production-ready messenger.

| Feature | Current status |
|---|---|
| Username/password registration | Implemented; requires end-to-end device verification |
| Sign-in and auth-state gate | Implemented |
| User profile creation | Implemented |
| Live chat list | Demo data only |
| Direct/group chat persistence | Not implemented in Android UI |
| Text message send/receive | Not implemented |
| Image/file/voice messages | Not implemented |
| Push notifications | Dependency only; not wired |
| Online/last seen | Not implemented |
| Sent/delivered/read receipts | Not implemented |
| Voice/video calls | Not implemented |
| Admin approval/member management | Not implemented |
| Signed release APK and release signing | Not configured |

## Development and validation

The CI workflow currently assembles a debug APK. A successful build confirms compilation and packaging only; it does not prove Firebase runtime behavior, security-rule correctness, or feature completeness.

Recommended next milestones:

1. Add automated unit and Firebase Emulator security-rule tests.
2. Implement and test member approval/allowlisting without exposing family data.
3. Implement Firestore-backed direct and group messaging.
4. Add image, file, and voice-message uploads with Storage rules and quotas.
5. Add FCM push notifications and presence/read-state design.
6. Add WebRTC calling with an explicitly approved TURN cost plan.
7. Add signed release builds, versioning, crash reporting, privacy policy, and device QA.

Firebase Spark free-tier quotas should be monitored. Voice/video relay traffic may incur costs; no paid service should be enabled without explicit approval.
