# Family Chat

Private Android messenger for a small invited family group (approximately 5–10 members).

## Technology
- Kotlin + Jetpack Compose
- Firebase Authentication
- Cloud Firestore
- Firebase Cloud Messaging
- Firebase Realtime Database (presence and call signaling planned)
- WebRTC (voice/video calling planned)

## Firebase project configuration
The Android application ID is **com.yan.familychat** and is registered in the Firebase client configuration for project **chat-a447e**.

1. Install Android Studio and JDK 17.
2. Place your Firebase Android configuration at `app/google-services.json`.
3. The configuration file is intentionally ignored by Git and must not be committed.
4. Enable Email/Password in Firebase Authentication.
5. Create Cloud Firestore.
6. Keep the deny-by-default Firestore rules until authenticated family membership and authorization rules are implemented and tested.

## Current status
This repository is the initial Android project scaffold and UI prototype. The chat list and conversation screens currently use local demo state. **Real authentication, family invitations, message persistence, push notifications, voice messages, presence, read receipts, and calls are not implemented yet.** Do not distribute this prototype as a functioning private messenger.

## Planned implementation sequence
1. Firebase email/password authentication and invite-only family membership.
2. Secure Firestore data model and one-to-one/group text messaging.
3. Push notifications and online/last-seen presence.
4. Sent/delivered/read indicators and voice messages.
5. WebRTC voice/video calling and a tested TURN relay plan.
6. Security review, Android device testing, and signed APK release.

## Free-tier considerations
Use Firebase Spark where supported and monitor quotas. Reliable voice/video calls may require TURN relay infrastructure and data transfer that cannot be guaranteed to remain free. No paid service should be enabled without explicit approval.
