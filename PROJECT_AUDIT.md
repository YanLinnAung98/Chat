# Family Chat — Engineering Audit

Audit baseline: source tree after the Firestore text-chat UI/repository commits on 2026-12-14. This is a source-level review. No live Firebase project access, Android device, Firebase Emulator execution or release-signing environment was available.

## Executive assessment

**Status: prototype / not production-ready.** Authentication and profile registration exist, but the Android chat UI remains mostly demo state. Open registration and exclusion of voice messages are approved product decisions.

## Approved product scope

- Open username registration; no invite gate.
- No voice-message feature.
- Real-time 1:1 and group text messaging.
- Image/file sharing.
- Push notifications, online/last seen, sent/delivered/read states.
- Profiles.
- Voice and video calls as distinct calling features.
- Admin system/admin panel is excluded from the approved scope.

## Findings

### P0 — Messaging UI is not connected to Firestore
- Chat previews are hard-coded.
- Conversation content is placeholder text.
- Send currently clears the input without writing a message.
- No live listeners, history pagination, retry behavior or message state is wired.
- Impact: app is not yet a working messenger.
- Required: implement Firestore-backed chat creation, membership validation, message send/receive and real-time updates.

### P1 — Open registration and authorization boundary
- Open registration is an intentional product decision, not a defect.
- Current `familyMember()` treats any authenticated UID with a `users/{uid}` profile as an app member.
- Every successful registration creates such a profile.
- Required: retain open registration but strictly enforce per-conversation membership and prevent users from reading or changing chats they do not belong to. Do not add client-controlled admin roles.

### P1 — Registration recovery and identity model
- Username aliases are email-shaped Firebase Auth identifiers, not real mailboxes.
- Standard email verification/reset flows cannot reach the user.
- Account recovery needs a trusted admin recovery process or a redesigned identity strategy.
- Registration rolls back/deletes the newly created Auth user if profile/username transaction fails; verify partial-failure behavior and provide a safe retry path.

### P1 — Firestore rules need automated tests
- Rules have not been demonstrated by an automated Firebase Emulator test suite.
- Chat creation and member-ID assignment require careful authorization tests.
- Add tests for unauthenticated access, non-member reads/writes, member reads/writes, username collisions, profile enumeration and privilege escalation.

### P1 — CI and release engineering
- CI requires a Firebase client config secret and validates project ID/package name; dummy config fallback has been removed.
- Workflow currently produces a debug APK only.
- No release signing, versionCode policy, release notes, artifact provenance or automated Android test suite exists.
- Add Gradle wrapper/reproducible build metadata if not maintained outside the repository.

### P2 — Planned features and platform integration
- FCM dependency exists but token registration, notification channel, delivery and deep-link routing are not wired.
- Realtime Database dependency exists but presence/call signaling is not wired.
- Voice/video call buttons are placeholders; WebRTC, TURN, runtime permissions, foreground service and call lifecycle are absent.
- Image/file sharing requires Firebase Storage integration and strict Storage rules.
- Voice messages are explicitly out of scope and must not be added.
- No crash reporting, offline-state handling or accessibility verification is present.

### P2 — Admin web panel
- Existing panel is a legacy invitation interface and not a complete user-management console.
- Admin role management must remain trusted and must not be granted by client-side writes.

## Changes made during this review

1. Documented the approved open-registration model.
2. Explicitly removed voice messages from product scope while retaining voice/video calling as planned separate features.
3. Clarified that open registration still requires per-conversation authorization and that the repository is public.
4. Retained the CI rule that builds fail when Firebase config secrets are missing.

## Release gates

- [ ] Verify Firestore-backed direct text messaging on two physical accounts.\n- [ ] Connect group creation UI and verify group messaging.
- [ ] Enforce and test per-chat membership authorization.
- [ ] Add Firebase Emulator security-rule tests.
- [ ] Verify register/sign-in and account recovery on physical Android devices.
- [ ] Implement image/file uploads and Storage rules.\n- [ ] Deploy and test the current Firestore rules and indexes.
- [ ] Implement FCM push notifications and test background/terminated behavior.
- [ ] Implement online/last-seen and sent/delivered/read receipts.
- [ ] Implement voice/video calling with a documented TURN cost decision.
- [ ] Complete profile and admin member-management tools.
- [ ] Add unit/UI/integration tests and crash handling.
- [ ] Configure signed release builds, versioning and secure key storage.
- [ ] Complete privacy/security review and end-to-end acceptance testing.

## Approved exclusions

- Do not implement voice messages.
- Do not implement an admin system or admin panel as part of this product.
- Voice calling and video calling are included, but must be implemented as real-time calls (not placeholder buttons).

## Important note

A successful GitHub Actions debug build proves compilation and packaging only. It does not prove Firebase runtime behavior, deployed rules, security or feature completeness.
