# Family Chat — Account and Firebase setup

## Account flow

Open registration is intentional: anyone who can access the app may create an account and use it immediately. No invitation code or real email mailbox is required.

Firebase Authentication Email/Password uses a username-derived alias:

`<username>@chat-a447e.firebaseapp.com`

The alias is an internal sign-in identifier, not a mailbox. Do not expect email verification or password-reset emails to reach it.

- Username: 3–24 lowercase Latin letters, digits, underscore, dot or hyphen.
- Password: at least 8 characters.
- Display name: 1–60 characters.
- Registration creates a Firebase Auth account and Firestore profile/username mapping.
- After successful registration the Auth session should remain active and the app should open without a second login.

## Product scope

- Included: 1:1 text chat, group text chat, image/file sharing, push notifications, online/last seen, read receipts, profiles, voice calls and video calls.
- Explicitly excluded: voice messages.
- Voice/video calls are separate features and may still need microphone/camera permissions.

## Security expectations

Open registration does not mean unrestricted database access. Firestore must require authentication and verify conversation membership for every chat/message read or write. Users must not be able to access another conversation by guessing its document ID or changing client-side data.

The repository is public. Do not commit Firebase service-account credentials, private keys, signing keys, admin passwords or private family data. The Android client config is not a service-account credential, but keep the local file excluded from Git as configured.

## Firebase setup

1. Enable Authentication → Email/Password in Firebase Console.
2. Enable Cloud Firestore.
3. Review and publish `firestore.rules` only after validating them in Firebase Emulator Suite.
4. Keep `app/google-services.json` local and uncommitted.
5. GitHub Actions needs the full client config in repository secret `GOOGLE_SERVICES_JSON` or `GOOGLE_SERVICES_JSON_BASE64`. Never put service-account JSON in these secrets.

## Admin bootstrap

Admin records live under `admins/{uid}`. Client rules deny creating or modifying admin records. Admin privileges must be granted through a trusted administrative process, not from the Android client.

## Known limitations

- Username aliases are not real mailboxes; account recovery requires a separate trusted recovery design.
- Android chat list and conversation UI are currently demo state, not yet Firestore-backed.
- Push notifications, presence, read receipts, image/file upload and voice/video calling are not implemented.
- The web Admin Panel is not yet a complete user-management console.
- Debug APK build success is not production validation.
