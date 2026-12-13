# Family Chat — Username + Admin Invite access

Family members do not need an existing email address. They register with a
username, password, display name, and a one-time invite code issued by the admin.

## Account model

Firebase Authentication's standard password provider requires an email-shaped
identifier. The Android app derives a private, non-deliverable login alias from
the username (username@chat-a447e.firebaseapp.com). No real mailbox is collected,
verified, or sent.

Usernames are 3–24 lowercase Latin letters, digits, underscore, dot, or hyphen.
Passwords must be at least 8 characters. Email-based password reset is not
available with this account model. Users can change their password while signed
in; a secure admin-assisted recovery flow requires a trusted server/Admin SDK.

## One-time invite flow

1. Admin signs in to the separate admin panel with an existing admin account.
2. The panel generates a random code and stores only its SHA-256 hash in invites.
3. A new member registers with username, password, display name, and code.
4. Android atomically consumes the invite, creates the profile, and reserves the
   username in one Firestore transaction.
5. Firestore rules require invite redemption and profile creation in the same
   atomic operation. A code cannot be reused.

## Initial admin bootstrap

Bootstrap the first admin manually because no admin exists yet to issue the
first invite:

1. In Firebase Console → Authentication, create an initial Auth user with a
   username alias such as owner@chat-a447e.firebaseapp.com and a strong password.
2. Copy its UID. In Firestore Console, manually create admins/{UID} with
   role: owner.
3. Also create users/{UID} with uid, username, displayName, createdAt and
   updatedAt fields, and usernames/{username} with uid and createdAt. Use
   Console/server-side setup for these bootstrap documents; client rules do not
   allow users to self-assign admin status.
4. Open the admin panel and sign in with that username and password. Create
   the first family invite code.

The initial admin should store a unique username in lowercase. Client apps
cannot create or modify admin records.

## Admin panel

The static panel is in admin-panel/index.html. Host it on GitHub Pages or open
it locally. Paste the Firebase web app public configuration, sign in using the
admin username/password, and create or revoke unused invite codes. The panel
checks admins/{uid} before showing admin controls.

## Firebase setup

- Enable Authentication → Email/Password (email verification is not needed).
- Enable Cloud Firestore.
- Bootstrap the first admin before publishing the new rules.
- Do not put service-account keys, private keys, or admin credentials in GitHub.
- Firebase client configuration is public; Firestore rules enforce authorization.

## Limitations and rollout warning

This is a Spark-compatible username alias approach, not a custom Auth provider.
The alias uses the project-specific firebaseapp.com domain and is never intended to receive mail.
Email verification and email-based password reset are unavailable.

The new Android registration repository and rules are source changes only. They
must be connected to the Compose screens and tested before an APK is considered
ready. Do not publish the new rules until the first admin document exists.
