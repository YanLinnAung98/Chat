# Family Chat — Firebase family access setup

The Firestore rules in this repository now require an administrator-managed
email allowlist and a verified Firebase Authentication email.

## Important: do not publish the rules before preparing the allowlist

Publishing the rules without first creating the allowlist documents will block
all app users from Firestore, including the owner.

## 1. Enable email/password authentication

In Firebase Console, open Authentication → Sign-in method and enable
Email/Password. Require users to verify their email before using the app.

## 2. Add the approved family email addresses

In Firestore Database, create a collection named `familyAllowlist`.
For each approved family member, create a document whose document ID is the
exact email address used by that person in Firebase Authentication.

Example:

- Collection: `familyAllowlist`
- Document ID: `familymember@example.com`
- Fields: no fields are required; an empty document is sufficient.

Only the project owner/admin should create, edit, or delete these documents.
The client security rules deny all client access to this collection.

## 3. Create the first user profile

The app must sign in with an approved, email-verified account, then create
`users/{Firebase Auth UID}` with these fields:

- `uid`: the authenticated UID
- `email`: the exact verified email from Firebase Auth
- `displayName`: a non-empty name, maximum 60 characters
- `photoUrl`: optional profile photo URL
- `createdAt`: server timestamp
- `updatedAt`: server timestamp

The first profile can be created by the app after sign-in. It must not try to
read the family user list before its own profile exists.

## 4. Publish the repository rules

After adding all approved email documents, copy the root `firestore.rules`
file into Firebase Console → Firestore Database → Rules, then Publish.

Do not replace the rules with a permissive signed-in-users-only rule.

## 5. Current limitations

These rules are a security baseline for the first text-chat stage. They do not
yet implement invitations, voice-note Storage access, push-notification
authorization, presence, or call signaling. Do not treat those features as
implemented until their corresponding code and rules have been added and tested.
