# Family Chat — Open username registration

Users can create an account directly in the Android app without an email
mailbox or an invitation code.

## Account model

Firebase Authentication's standard password provider requires an email-shaped
identifier. The Android app derives a private login alias from the username:
username@chat-a447e.firebaseapp.com. No real email address is collected or
verified.

Usernames are 3–24 lowercase Latin letters, digits, underscore, dot, or hyphen.
Passwords must be at least 8 characters. Display names must be 1–60 characters.
Email-based password reset is not available with this account model. Users can
change their password while signed in; account recovery requires a trusted
server/Admin SDK process.

## Registration flow

1. User chooses Create a new account in the Android app.
2. User enters username, password, and display name.
3. Firebase Authentication creates the account using the username alias.
4. A Firestore transaction reserves the username and creates the user's profile.
5. The account can then sign in.

## Admin and invitation data

The old admins and invites collections are retained for compatibility, but
invite codes are no longer required for registration. The Admin Panel is not
needed for normal account creation.

## Security and privacy warning

Open registration means anyone who can access the app and Firebase project can
create an account. The current family-member checks treat every account with a
user profile as a member, so newly registered users may be able to discover
other member profiles and access chats they are added to. Do not distribute the
app publicly if it must remain family-only. A later release should add
admin-approved membership or an allowlist before enabling broad distribution.

## Firebase setup

- Enable Authentication → Email/Password.
- Enable Cloud Firestore.
- Publish the repository's updated firestore.rules in Firebase Console.
- Never put service-account keys, private keys, or admin credentials in GitHub.
- Firebase client configuration is public; Firestore rules enforce authorization.

## Limitations

This is a username-alias approach using Firebase's password provider, not a
custom authentication provider. The alias is never intended to receive mail.
The Android source changes must be built and tested before the APK is
considered ready. Chat UI currently contains demo content; real-time messaging,
media uploads, calls, and push notifications are separate implementation work.
