# Family Chat — Username registration and setup

## Current account flow

Users can create an account inside the Android app without a real email mailbox. Firebase Authentication's Email/Password provider requires an email-shaped identifier, so the app derives an alias:

`<username>@chat-a447e.firebaseapp.com`

The alias is not a mailbox and must not be used for email verification or password-reset delivery.

- Username: 3–24 lowercase Latin letters, digits, underscore, dot, or hyphen.
- Password: at least 8 characters.
- Display name: 1–60 characters.
- Registration creates a Firebase Auth account and a Firestore user profile/username mapping.
- The app keeps the newly created Auth session active so a successful registration should enter the app directly.

## Critical family-only security warning

Registration is currently open. Firestore's `familyMember()` check recognizes any authenticated account with a `users/{uid}` profile. Therefore, a person who can access the app and register may become a member under the current rules.

Do not distribute the app publicly or treat it as a secure family-only messenger until one of these is implemented and tested:
- admin-approved membership, or
- a secure allowlist/invitation flow that cannot be bypassed by client writes.

The Admin Panel is a legacy invitation-code interface and is not currently wired into Android registration. Do not assume that creating an invite in the panel restricts app registration.

## Firebase setup

1. Enable Authentication → Email/Password in Firebase Console.
2. Enable Cloud Firestore.
3. Review and publish `firestore.rules` only after testing them in the Firebase Emulator Suite.
4. Keep `app/google-services.json` local and uncommitted.
5. For GitHub Actions, store the full Android config JSON in the repository secret `GOOGLE_SERVICES_JSON` (or its base64 form in `GOOGLE_SERVICES_JSON_BASE64`). Never put service-account JSON, private keys, or admin passwords in these secrets.

## Admin bootstrap

Admin documents are under `admins/{uid}`. Client rules deny creating or modifying admin records. Create or promote admins only through a trusted Firebase Admin SDK process or a carefully controlled Firebase Console action.

## Known limitations

- Password reset is not available through email because username aliases are not real mailboxes.
- The Android chat list and conversation UI are currently demo state, not Firestore-backed.
- The web Admin Panel still manages legacy invites and is not a complete member-approval console.
- Push notifications, presence, read receipts, media/voice messages, and voice/video calls are not implemented.
- Debug APK build success is not production validation.
