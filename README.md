# Family Chat

An Android messaging app built with Kotlin, Jetpack Compose, Firebase Authentication and Cloud Firestore.

## Product decisions

- Open username registration: anyone who can access the app may create an account and use it immediately.
- No voice-message feature will be built.
- Text-based 1:1 and group conversations are in scope.
- Voice calls and video calls remain in scope as separate real-time calling features.
- Image/file sharing, push notifications, presence, read receipts and profiles are planned.
- Voice calls and video calls are planned as separate real-time calling features.
- Admin system/admin panel is excluded from the current product scope.

## Platform and Firebase

- Android application ID: `com.yan.familychat`
- Firebase project ID: `chat-a447e`
- Authentication: Email/Password with a username-derived alias (no real email mailbox required).
- Database: Cloud Firestore.
- FCM and Realtime Database dependencies exist; integrations are not complete.
- Keep `app/google-services.json` local and uncommitted.
- GitHub Actions requires `GOOGLE_SERVICES_JSON` or `GOOGLE_SERVICES_JSON_BASE64`; builds must fail if neither is configured.

## Account constraints

- Username: 3–24 lowercase Latin letters, digits, underscore, dot or hyphen.
- Password: at least 8 characters.
- Display name: 1–60 characters.
- Successful registration should leave the user signed in.
- Username-derived aliases are not mailboxes; standard email password reset cannot deliver to them.

## Privacy and security

Open registration is intentional product behavior. A successful registration creates a user profile and currently qualifies that account as an app member. This repository is public, so the source and GitHub Pages content can be viewed by anyone; do not commit secrets, private family information, service-account keys or signing keys.

Firestore rules must still enforce authentication and conversation membership. One user must never be able to read or modify another user's private conversations unless they are a member. Open registration is not permission to bypass per-chat authorization.

## Implementation status

This is still an active prototype and is not yet production-ready.

| Feature | Status |
|---|---|
| Username/password registration and sign-in | Implemented; device verification still required |
| User profile creation | Implemented |
| Firestore text-chat repository and 1:1 chat UI | Implemented in source; device verification pending |
| Group chat creation UI | Not implemented |
| Group text messaging repository | Repository method exists; UI and device verification pending |
| Real-time conversation/message listeners | Implemented in source; Firestore indexes/rules deployment and device verification pending |
| Image/file sharing | Not implemented |
| Voice messages | Explicitly out of scope |
| Push notifications | Dependency only; integration incomplete |
| Online/last seen | Not implemented |
| Sent/delivered/read receipts | Not implemented |
| Voice calls | Not implemented; UI placeholder only |
| Video calls | Not implemented; UI placeholder only |
| Admin system / Admin Panel | Explicitly excluded from current product scope; legacy web files may remain in repository |
| Profile | Basic display/sign-out UI only |
| Admin system | Excluded from current scope |
| Signed release APK | Not configured |

## Validation and release

The current GitHub Actions workflow assembles a debug APK. A successful build proves compilation and packaging only; it does not prove Firebase runtime behavior, deployed rules, or end-to-end feature operation.

Release gates include automated tests, Firestore rules tests, real-device QA, crash handling, notification validation, signed release configuration and a documented backup/recovery plan.

Firebase Spark quotas should be monitored. Voice/video calling may require TURN relay infrastructure and can incur costs. No paid service should be enabled without explicit approval.
