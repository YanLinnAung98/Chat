# Family Chat — Engineering Audit

Audit baseline: repository state inspected after commit `70713c2`. This is a source-level review; no live Firebase project, Android device, Firebase Emulator, or release-signing environment was available.

## Executive assessment

**Status: prototype / not production-ready.**

The Android project currently contains two Kotlin source files. Authentication and profile registration are implemented, but the chat interface is mostly static demo UI. The repository's README previously overstated/contradicted the account model and implementation status; documentation has been corrected.

## Findings

### P0 — Family membership is not restricted
- Registration is open.
- Firestore `familyMember()` returns true for any authenticated UID with a `users/{uid}` document.
- The registration transaction creates that document for any registrant.
- The legacy web Admin Panel creates invite documents, but Android registration does not redeem or validate them.
- Impact: anyone able to access the app can create an account and be treated as a family member. This is incompatible with a private family-only deployment.
- Required fix: implement trusted admin approval or a server-validated invitation/allowlist. Do not rely on a client-controlled role or a hidden UI control.

### P0 — No real messaging implementation
- Chat previews are hard-coded local data.
- Conversation content is placeholder text.
- Send clears the input field; it does not write a Firestore message.
- No Firestore listeners, pagination, retry queue, attachment upload, or message state model is connected.
- Impact: this is not yet a functioning messenger.

### P1 — Registration recovery and identity model
- Username aliases are email-shaped Firebase Auth identifiers, not real mailboxes.
- Standard email verification/reset flows cannot reach the user.
- Account recovery needs a trusted server/Admin SDK workflow or a redesigned phone/passkey identity strategy.
- Registration rolls back/deletes the newly created Auth user if profile/username transaction fails; verify behavior and provide recovery for partial failures.

### P1 — Firestore rules require emulator tests
- Rules are security-sensitive and have not been demonstrated by an automated rules test suite.
- User profile reads are available to signed-in family members.
- Chat creation lets a family member specify member IDs; membership policy must be validated before enabling production use.
- Message rules currently support text-only messages and immutable messages.
- Add Firebase Emulator Suite tests for unauthenticated access, non-member reads, member reads/writes, user enumeration, username collisions, and privilege escalation.

### P1 — CI Firebase configuration safety
- Earlier workflow versions allowed a placeholder Firebase config when secrets were missing.
- This has been changed: Android CI now fails when neither Firebase config secret is present, and the base64 path validates the expected project ID and package name.
- Confirm the next CI run uses the intended Firebase secret and inspect only step status, never print the secret.

### P1 — Release engineering is incomplete
- Workflow assembles a debug APK only.
- No release signing, Play/App distribution channel, versionCode policy, release notes, or artifact provenance is configured.
- No automated unit, integration, or UI tests are present.
- Add Gradle wrapper files and reproducible build metadata if not maintained outside the repository.

### P2 — Features and Android platform integration
- FCM dependency exists but token registration, notification channel, message delivery, and notification routing are not wired.
- Realtime Database dependency exists but presence/call signaling is not wired.
- Voice/video call buttons are placeholders; WebRTC, TURN, runtime permissions, foreground service, and call lifecycle are absent.
- Camera/microphone/notification permissions are declared, but there is no feature implementation or runtime permission flow.
- No Storage dependency/rules are present for image, file, or voice attachments.
- No crash reporting, analytics/privacy consent, accessibility verification, or offline-state handling is present.

### P2 — Admin web panel
- The panel still creates/revokes legacy invite records.
- It does not approve members or connect invites to the Android registration flow.
- It should not be treated as an effective access-control boundary until backend enforcement is implemented.

## Changes made during this review

1. Android CI no longer silently builds with a dummy Firebase project when secrets are missing.
2. The base64 Firebase config path now validates project ID `chat-a447e`, package `com.yan.familychat`, and a plausible API key string.
3. README and family setup instructions now describe the actual open-registration model, current feature gaps, and family-only security risk.

## Required release gates

- [ ] Choose and implement family membership policy (admin approval or secure invitation/allowlist).
- [ ] Add and pass Firebase Emulator security-rule tests.
- [ ] Implement Firestore-backed direct and group text messaging.
- [ ] Verify registration/sign-in on physical Android devices with the production Firebase project.
- [ ] Implement account recovery that does not depend on a non-existent mailbox.
- [ ] Implement FCM notifications and test background/terminated app behavior.
- [ ] Implement media/voice uploads with Storage security rules and quotas.
- [ ] Implement online/last-seen and read receipts with privacy controls.
- [ ] Implement voice/video calls with a documented TURN cost decision.
- [ ] Add unit/UI/integration tests and crash handling.
- [ ] Configure signed release builds, versioning, and secure key storage.
- [ ] Complete privacy/security review and end-to-end family acceptance testing.

## Important scope note

A successful GitHub Actions debug build proves that the source compiles and an APK artifact is produced. It does not prove that Firebase rules are deployed, that the Firebase runtime configuration is correct on-device, or that any unfinished messenger feature works.
