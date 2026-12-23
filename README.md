# Family Chat

Native Android messaging app built with Kotlin, Jetpack Compose, Firebase Authentication, Cloud Firestore, Firebase Storage and peer-to-peer WebRTC.

Current version: **0.7.10** (versionCode 20). Production setup checklist: see `FAMILY_SETUP.md`.

## Product decisions

- Open username/password registration; users can create accounts and use the app immediately.
- Private 1:1 and group text chats are in scope.
- Voice calls and video calls are included as separate real-time features.
- Voice messages are explicitly excluded.
- An admin system/admin panel is explicitly excluded.
- The repository is public. Never commit service-account keys, TURN API tokens, signing keys or private family information.

## Platform and services

- Android application ID: `com.yan.familychat`
- Firebase project: `chat-a447e`
- Authentication: Firebase Email/Password using a username-derived alias (not a real mailbox).
- Database: Cloud Firestore.
- Profile photos: Firebase Storage.
- Incoming-call push: FCM through the Cloudflare Worker.
- Call media: peer-to-peer WebRTC (Firestore signaling, free OpenRelay TURN relay fallback — **no card, no signup, no VPN needed**; optional Metered/Cloudflare TURN via Worker secrets); two-device no-VPN verification is still a release gate. Both sides must run v0.6.0+ to call each other.
- GitHub Actions requires `GOOGLE_SERVICES_JSON` or `GOOGLE_SERVICES_JSON_BASE64` as a repository Actions secret.

## Implemented in source

- Username/password registration and sign-in, plus retryable profile completion.
- Private direct chats and group creation/chat UI.
- Realtime conversation and message listeners.
- Reuse of direct conversations for the same two users.
- Per-user chat hiding (does not delete shared messages).
- Reply, animated long-press emoji reaction picker, quick reaction button, typing indicators and delivered/seen markers.
- Full emoji picker in the composer (categories, search, recents, skin tones; AndroidX EmojiPicker + own Unicode-name search on Android, emoji-picker-element 1.30.2 pinned on web; device emoji font, no bundled emoji images).
- In-chat search (loaded window), linkified URLs/phone numbers, draft indicators, mark-as-read, and `lastMessageId`-based preview correction on edit/delete (Android + web).
- Profile name, bio, status and profile-photo upload.
- Dark/light theme and chat bubble color preferences.
- Call notification/ICE Worker integration and WebRTC voice/video call UI (mic/speaker/camera/switch, ICE restart, rotation-safe session).
- Incoming-call and new-message FCM notification channels with configurable sound/vibration; local sent-message sound controls.
- Authenticated Cloudflare Worker message-push delivery after a message is written.
- Firestore and Storage rules.
- v0.6.0 (no-VPN calling): LiveKit Cloud removed. Calls are 1-to-1 peer-to-peer WebRTC with Firestore signaling (`calls/{id}/signaling/*` offer/answer with renegotiation epochs, `calls/{id}/candidates/*` ICE candidates, participants-only size-bounded rules), TURN relay fallback via the Worker's authenticated `ice-servers` action (short-lived credentials; provider priority Metered account → Cloudflare TURN → free no-signup OpenRelay, so relay works with no payment card), Android `org.webrtc` engine + native `RTCPeerConnection` web client (Android↔web), old-version peers rejected gracefully with an update message. **Publish the new Firestore rules before/with this build** — signaling is denied until then.
- v0.5.0 (notifications/Worker/reliability + docs): message/call push retries once on Worker 502/503 or network failure (never on 429) and message push is fire-and-forget off the send path; FCM token sync/save retry with backoff, sign-out token cleanup no longer blocks the main thread and is serialized against re-sync; missed-call launch sweep (stale ringing incoming calls alert once and are ended); Settings surfaces Android-blocked notification channels; Worker incoming-call rate limit is per caller+callee pair (10s), identity-service 5xx returns 503 `verify_firebase_identity` instead of 401, message fan-out is capped at 10 concurrent recipients under one deadline threaded into upstream calls, and transient FCM `UNAVAILABLE`/quota errors get one retry; unused `chats` composite index removed (three `calls` indexes remain — see `FAMILY_SETUP.md` for publish order, TTL policies, and post-publish verification).
- v0.4.0: per-user pin/mute chat markers, sender message edit + soft-delete (placeholder text for older clients), hidden chats reappear on a newer message; Firestore rules for pin/mute/edit/delete and Storage profile-photo content types restricted to jpeg/png/webp; calls composite index; Worker CORS for the GitHub Pages web origin, chat-mute push suppression (calls never muted), 30/min per-sender message-notification rate limit, stale FCM tokens deleted only on UNREGISTERED, per-phase error stages; web deterministic direct-chat IDs with unhide, web-sent message push via the Worker, incoming-call banner ordering + 120s expiry. **Publish the new Firestore/Storage rules and indexes before or with the v0.4.0 app** — pin/mute/edit/delete are denied until then.
- v0.3.0: professional audit round in progress (Android, rules, Worker, web, docs/build). Web voice/video calls disabled at that time — web showed an "answer on your phone" banner (superseded by the full web client in v0.4.1+); release build minifies/shrinks with optional env-configured signing (unsigned by default). See `PROJECT_AUDIT.md`.
- v0.2.0: notification tap opens the chat (deep link), sign-out clears the device FCM token, scrollable Settings/Profile, chat/sender names, message timestamps, unread badges, Back returns to the chat list, draft survives rotation, message history pages in (latest 100, load older), app icon. Source only — production rules/Worker deployment and two-device verification are still required.

## Known limitations and release gates

- Source implementation is not proof of live behavior. Registration, chat, profile upload, rules and calls still require physical-device/Firebase verification.
- This project is not production-ready.
- The current Android workflow creates a **debug APK**, not a signed release APK. Release builds minify/shrink resources and sign only when `FAMILY_CHAT_KEYSTORE_*` environment variables (or `familyChat.*` Gradle properties) are provided; otherwise the release build is unsigned. The release keystore is Yan's to create and safeguard — never commit it.
- CI build success proves compilation and packaging only.
- Firestore Emulator tests run in CI for call participant access/state transitions and private message membership; the latest PR test run passed. Production rules still need to be published manually.
- v0.7.11 (Yan's sound files): ALL sounds replaced with Yan-provided mp3 files (floraphonic / universfield / soundreality; sources + credits in `tools/sounds-src/`, processed by `tools/process_sounds.py`); synthesized tones and `tools/generate_tones.py` deleted. Six selectable ringtones မြည်သံ ၁–၆ (default ၂) + silent; message tones အသိပေးသံ/အသိပေးသံ ၂/Pop ၁/Pop ၂; sent/reaction/tap from happy pops, connected/missed from notification-051, ended from 040 pitched down, ringback is a soft segment of ringtone-023. Files are stored base64-encoded (push tooling is text-only): Android decodes `app/src/main/sounds/*.mp3.b64` at build time, web decodes `web/sounds/*.mp3.b64` at runtime. Notification-channel IDs bumped (calls v7, messages v6, missed v4); saved tone choices migrate. No calling/auth/rules changes.
- v0.7.10 (bubble-pop sounds): sent/received/reaction/tap are original synthesized bubble pops (pitch-sweep bloop + click transient), played instantly on send; default ringtone is the upbeat "Pop Melody" marimba/pluck loop and default message tone "Bubble Pop" (other options kept); notification-channel IDs bumped (calls v6, messages v5). No calling/auth/rules changes.
- v0.7.9 (sounds + icon redesign): all in-app sounds replaced with original international-social-app-style synthesized tones (default ringtone "Aurora", Classic Chime, Piano, Marimba, Digital + silent; new ringback, sent/received, reaction pop, connected/ended/missed/error/tap; Android tones generated at build time by `tools/generate_tones.py`, web WebAudio equivalents; notification-channel IDs bumped so the new sounds apply). New clean blue (#2563EB) adaptive app icon (white chat bubble + typing dots; round + monochrome themed + web favicon). No calling/auth/rules changes.
- v0.7.7 (noise cancellation): echo cancellation always on (phone hardware AEC/NS where available + WebRTC APM on Android; browser echoCancellation on web). Noise-cancel toggle (Settings + call screen, default on, persisted, applies mid-call without dropping it — Android swaps the audio track via RtpSender.setTrack, web uses applyConstraints) controls noise suppression + auto gain + high-pass/typing-noise detection; turn it off to share music/ambient sound. Honest limit: this is hardware + WebRTC/browser audio processing, NOT a neural denoiser — org.webrtc exposes no public capture-path hook to inject RNNoise (SamplesReadyCallback only gets a post-processing copy), and a CDN AudioWorklet RNNoise on web was judged too risky for call reliability. Android + web.
- v0.7.6 (Messenger-like look, own branding): grouped bubbles with joined corners, gradient own-message bubbles (existing bubble-color setting still applies, gradient derived from it), pop-in animation only for messages arriving while the chat is open (reduce-motion respected), quick-emoji send button when the composer is empty (tap = one, press-and-hold = three rendered large by the emoji-only rule; default 👍, changeable in Settings; plain text message, no schema change), double-tap a message to react ❤️ (single tap still replays motion emoji). Android + web.

- v0.7.1: sending photo messages is removed (Android + web attach/picker/upload gone). Old photo messages still display, open full view, and can be caption-edited, replied to and deleted; profile photos and Storage for them are unchanged. Firestore rules allow creating only `type: 'text'` messages and Storage rules block new writes under `chats/` (member read + owner delete kept). **Publish the updated Firestore + Storage rules with this build** — after publishing, older app versions can no longer send photos either. Search-in-chat covers only the loaded message window (labelled in the UI).
- New-message FCM delivery is implemented in source through the Cloudflare Worker, but the updated Worker must be deployed and verified on two physical devices in foreground, background and screen-off states. Android notification permission, per-channel settings and battery restrictions still apply.
- v0.7.2 (presence hardening): online/last-seen presence (added v0.5.0 — green dot on chat-list/people avatars, top-bar "အွန်လိုင်း"/last-seen, hide-last-seen toggle) no longer fails silently. A permission-denied presence read/write (Firestore rules with the `presence/{uid}` match not published yet) now shows a one-per-session Burmese warning `[stage: presence_permission]` on Android + web and a denied state in Settings ("ကျွန်ုပ်၏ အခြေအနေ" row, matching web). Online/last-seen is judged against estimated server time (heartbeat read-back offset, >24h offsets ignored) instead of the raw device clock, so a skewed phone clock cannot hide everyone. **Publish `firestore.rules` (incl. the presence match) for presence to work**; both phones should update and keep hide-last-seen off to see each other. Presence heartbeat is foreground-only, so a backgrounded/screen-off peer goes offline within ~2 minutes by design.
- The language preference is stored, but complete Burmese/English localization is not implemented.
- Sound/vibration preferences are stored in app settings. Android notification-channel settings can override app preferences; use the Settings shortcut to choose the exact system ringtone/notification tone. Sending sound plays locally after successful message write.
- Group message receipts currently show whether any other member has seen/delivered a message, not a per-member read roster.
- Existing duplicate direct-chat histories are not merged; the list collapses duplicates to one visible conversation.
- Username aliases are not real mailboxes, so standard email verification/password-reset emails cannot reach users. Account recovery needs a separate trusted design.
- WebRTC call connectivity has not yet passed two-physical-device, VPN-off acceptance tests. Direct vs TURN-relayed paths and network changes (Wi-Fi↔mobile data) must be tested; the default OpenRelay relay is a shared public service and may rate-limit (optional free Metered account, no card, gives an own relay).
- Firebase Functions source still contains an incoming-call notification trigger. If that legacy function is deployed alongside the Cloudflare Worker, duplicate incoming-call notifications may occur; verify deployed Functions before enabling both paths.
- Legacy admin-panel files remain in the repository but are not part of the current product scope or GitHub Pages deployment. Do not deploy or use them; deletion awaits a decision (see `PROJECT_AUDIT.md`).
- Web companion (GitHub Pages, `web/`): full Burmese UI matching Android v0.6.0 — login/register, 1:1 + group chat, reply/reaction/edit/delete, typing, delivered/seen, pin/mute/hide, search, profile photo, in-page + browser notifications, and peer-to-peer WebRTC voice/video calls (same `calls` docs + Firestore signaling + Worker ICE credentials as Android; callee accepts before ICE issue). Web↔Android call still needs Yan's live test; browser mic/camera permission required. The web `WORKER_URL` is hardcoded in `web/index.html`; **with the tab closed there is no web push** (browser notifications need the open tab) — closed-tab alerts require the Android app.
- Push device cap: at most 5 registered Android devices per account; a sixth sign-in prunes the oldest token registration and the Worker sends to at most 5 devices per recipient.

## Validation

- Android CI: validates Worker/Functions JavaScript, assembles the debug APK and uploads the artifact.
- GitHub Pages deploy: publishes only the `web/` directory.
- Firestore Emulator tests cover call participant authorization, call state transitions and private message membership.
- Physical-device tests, deployed-rule verification, Storage tests, crash handling, privacy review and signed release setup remain required.

## Firebase setup

Publish order for every release (full checklist in `FAMILY_SETUP.md`):
**Firestore rules + indexes + Storage rules → Cloudflare Worker → app/web**,
waiting for all indexes to show **Enabled** before shipping the app.

1. Enable Firebase Authentication → Email/Password.
2. Enable Cloud Firestore and Firebase Storage.
3. Publish rules/indexes/storage, e.g.
   `firebase deploy --only firestore:rules,firestore:indexes,storage --project chat-a447e`.
   Indexes are the three `calls` composites only (incoming-call ordering +
   both call-log directions); there is no `chats` composite index.
4. Enable Firestore TTL policies on collection groups `serverNotifications`
   and `serverRateLimits`, timestamp field `expireAt`.
5. Keep `app/google-services.json` local and uncommitted.
6. Configure `GOOGLE_SERVICES_JSON` or `GOOGLE_SERVICES_JSON_BASE64` in GitHub Actions secrets.
7. Keep Cloudflare Worker service-account and any optional TURN provider secrets in Cloudflare **Runtime** encrypted secrets only (not Builds secrets, not Variables). No TURN secret is required: OpenRelay relay works out of the box.
8. Review and test Firestore/Storage rules before publishing them in Firebase Console.

Do not enable paid infrastructure without explicit approval. TURN defaults to the free OpenRelay shared relay; a free Metered account (no card, 20 GB/month) is the optional own-relay upgrade. Cloudflare TURN needs a payment card and is not required.
