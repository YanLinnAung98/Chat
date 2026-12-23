# Family Chat — Production setup checklist

Current app version: **0.6.0** (versionCode 9). This is the single checklist
for putting Family Chat into production. Merging code to GitHub does **not**
deploy Firebase rules, the Cloudflare Worker, or secrets — every step below
must be done in the relevant console and then verified on two phones.

> The repository is public. Never commit or paste into chat: service-account
> keys, TURN API tokens, signing keystores/passwords, or private family data.

## Account flow (how sign-in works)

- Registration is currently **open**: anyone who can access the app may create
  an account and use it immediately. No invitation code is required yet
  (whether to add an invite gate is a pending product decision — see
  `PROJECT_AUDIT.md`).
- Firebase Authentication Email/Password uses a username-derived alias:
  `<username>@chat-a447e.firebaseapp.com`. The alias is an internal sign-in
  identifier, **not a mailbox** — email verification and password-reset emails
  cannot reach it. Account recovery needs a separate trusted design.
- Username: 3–24 lowercase Latin letters, digits, underscore, dot or hyphen.
  Password: at least 8 characters. Display name: 1–60 characters.
- Included: 1:1 and group text chat (reply, reactions, typing, delivered/seen),
  message + incoming-call push, profiles with photo upload, peer-to-peer
  WebRTC voice and video calls on Android (**no VPN needed**: signaling goes
  through Firestore, media goes directly between the phones, and Cloudflare
  TURN relays only when a direct path is impossible). Excluded: voice
  messages, admin system/panel.
- The web companion (`web/`, GitHub Pages) is a full client: 1:1 + group
  chat with reply/reaction/edit/delete/typing/seen, pin/mute/hide, profile
  photo, and WebRTC voice/video calls to/from Android (browser mic/camera
  permission required; same Worker + runtime Secrets as Android calls).
- **Both sides must run v0.6.0+ to call each other.** Older versions spoke
  LiveKit; a v0.6.0 client rejects an old-version call gracefully with an
  update message instead of hanging.
  **Limit:** the web companion has no push when its tab is closed — browser
  notifications only fire while the tab is open. Closed-tab alerts require
  the Android app.
- Push device cap: each account keeps at most **5** registered Android
  devices (`users/{uid}/fcmTokens`); signing in on a sixth prunes the
  oldest registration, and the Worker sends to at most 5 devices per
  recipient.

## Publish order (every release)

1. **Firestore rules + indexes + Storage rules** (§1) — then wait until every
   index shows **Enabled** in the console (building can take minutes; the
   app falls back to unordered queries meanwhile, but do not ship on that).
2. **Cloudflare Worker** (§2), with its Secrets in place.
3. **App / web** (§3): build and install the APK, deploy the web companion.

Publishing the app first risks features being denied by old rules or
queries failing on missing indexes; publishing the Worker before the rules
risks it writing claim documents the rules do not yet describe.

## 1. Firebase project (`chat-a447e`)

- [ ] Authentication → Sign-in method → **Email/Password enabled**.
- [ ] Cloud Firestore created; Firebase Storage enabled.
- [ ] Publish the latest **`firestore.rules`** (Console → Firestore Database →
      Rules → paste → Publish, or
      `firebase deploy --only firestore:rules --project chat-a447e`).
- [ ] Publish **`firestore.indexes.json`** (Console → Firestore → Indexes, or
      `firebase deploy --only firestore:indexes --project chat-a447e`), then
      **wait until all three indexes show Enabled**:
      - `calls`: `calleeId` + `status` + `createdAt` (incoming-call ordering,
        Android + web banner)
      - `calls`: `callerId` + `calleeId` + `createdAt` (call log, outgoing)
      - `calls`: `calleeId` + `callerId` + `createdAt` (call log, incoming)

      There is deliberately **no `chats` composite index**: the chat list is
      queried by `memberIds` array-contains only and sorted client-side, so
      the old `memberIds` + `lastMessageAt` index was removed from
      `firestore.indexes.json` in v0.5.0. If it still exists in the console
      it is harmless; a CLI deploy may offer to delete it — accepting is
      safe, declining only leaves an unused index.
- [ ] Publish **`storage.rules`** (Console → Storage → Rules, or
      `firebase deploy --only storage --project chat-a447e`).
- [ ] Enable **TTL policies** (Console → Firestore Database → TTL → Create
      policy) so the Worker's claim/rate-limit documents clean themselves
      up. Two policies, both on timestamp field **`expireAt`**:
      - collection group `serverNotifications`
      - collection group `serverRateLimits`

      Claim documents carry `expireAt` 30 days out. Without the policies
      nothing breaks immediately, but the documents accumulate forever.
- [ ] Keep `app/google-services.json` local and uncommitted.
- [ ] **Do NOT deploy the legacy `functions/`** (see §4). If a legacy function
      is already deployed, delete/disable it in Firebase Console → Functions,
      or incoming calls will notify twice.

## 2. Cloudflare Worker (`fcm-worker/`, name `family-chat-fcm`)

The Worker handles three actions: incoming-call push (default),
`message-notification`, and `ice-servers` (short-lived STUN/TURN
configuration for WebRTC calls). Deploy from GitHub with root directory
`fcm-worker`, or with Wrangler from that folder.

### Required Cloudflare **Runtime Secrets** (encrypted)

Add each one in Cloudflare Dashboard → Workers & Pages → `family-chat-fcm` →
Settings → **Runtime variables and secrets** → Production → **Add → Secret**,
then **Deploy**.

> ⚠️ Two traps, both already hit in production:
> 1. They must be under **Runtime** variables and secrets — **not** under
>    Settings → Builds → Variables and secrets. Build secrets are only
>    visible to the build/deploy step and are **never bound to the running
>    Worker**, so the app reports them missing forever.
> 2. They must be **Secrets, not Variables**. Plain dashboard Variables are
>    wiped by the Git auto-deploy. Secrets survive deploys; Variables do not.

| Secret name | Where to get the value |
|---|---|
| `GOOGLE_SERVICE_ACCOUNT_EMAIL` | The `client_email` field of a Google service-account key JSON. Create a dedicated service account (Google Cloud Console → IAM & Admin → Service Accounts, or Firebase Console → Project settings → Service accounts → Generate new private key). Grant only what FCM HTTP v1 + Firestore document read/write need, and enable the Firebase Cloud Messaging API (V1). |
| `GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY` | The `private_key` field (PEM, including `-----BEGIN PRIVATE KEY-----`) from that same service-account key JSON. Copy it only into the Cloudflare Secret — never into GitHub, the APK, or chat. |
| `METERED_APP_NAME` *(optional)* | Only if you want your own Metered relay: sign up free at metered.ca (**no credit card**), create an app; this is the app name in `<appname>.metered.live`. |
| `METERED_API_KEY` *(optional)* | The TURN API key from that Metered app's dashboard. Copy it straight into the Runtime Secret — never into chat or GitHub. |
| `TURN_KEY_ID` *(optional)* | Cloudflare Dashboard → **Realtime** → **TURN keys** → Create. ⚠️ Cloudflare asks for a **payment card** to enable this — skip it if you have no card; it is NOT required (see below). |
| `TURN_KEY_API_TOKEN` *(optional)* | The API token shown **once** when that Cloudflare TURN key is created. |

- [ ] The two Google Secrets added **as Runtime Secrets** and the Worker
      redeployed. (Without them, push and ICE issuance fail with a
      missing-config error naming the item.)
- [ ] **TURN relay needs NO card and NO signup.** With no TURN secrets at
      all, the Worker automatically uses the free Metered **Open Relay
      Project** static-auth TURN (`staticauth.openrelay.metered.ca`,
      ports 80/443) with short-lived credentials it mints per call, so
      strict-NAT calls (some mobile data / office Wi-Fi) can still relay.
      It is a shared public relay (20 GB/month class, may rate-limit);
      call media stays end-to-end encrypted (DTLS-SRTP) — the relay only
      forwards ciphertext. Optional upgrade for a more reliable own
      relay: free Metered account (**no credit card**, 20 GB/month) →
      add `METERED_APP_NAME` + `METERED_API_KEY` Runtime Secrets → Deploy;
      the Worker then prefers it automatically. Cloudflare TURN
      (`TURN_KEY_ID`/`TURN_KEY_API_TOKEN`) is also supported but
      Cloudflare requires a payment card to create the key, so it is
      only an option if you ever have one.
- [ ] The old `LIVEKIT_API_KEY` / `LIVEKIT_API_SECRET` / `LIVEKIT_URL`
      Runtime Secrets are **no longer needed** (v0.6.0 removed LiveKit).
      They may be deleted from the dashboard; leaving them is harmless.
- [ ] `FIREBASE_WEB_API_KEY` is **not** a dashboard entry: it lives in
      `fcm-worker/wrangler.toml` under `[vars]` so Git deploys keep it. It is
      the Firebase Web API key (Firebase Console → Project settings → Your
      apps → Web app), not a service-account key. Do not add it as a dashboard
      Variable (it would be wiped) and do not move service-account/TURN
      secrets into `wrangler.toml`.
- [ ] Copy the deployed Worker HTTPS URL for §3. The web companion's
      `WORKER_URL` is **hardcoded** as a constant in `web/index.html` (it is
      a public URL, not a secret); if the Worker URL ever changes, edit that
      constant and redeploy the web companion, or web-sent messages will
      save but phones receive no push for them. The Worker allows browser
      CORS only from `https://yanlinnaung98.github.io`.

## 3. GitHub Actions (before building the APK)

Repository → Settings → Secrets and variables → Actions:

- [ ] **Secret** `GOOGLE_SERVICES_JSON` = full contents of
      `app/google-services.json` (or `GOOGLE_SERVICES_JSON_BASE64` = its
      base64). This is the Android client config, never a service-account JSON.
- [ ] **Variable** `FCM_WORKER_URL` = the Worker HTTPS URL from §2. It is baked
      into the APK at build time (BuildConfig), so set it **before** building;
      changing it later requires a rebuild and reinstall.
- [ ] Run Android CI and install the new APK on both test phones. CI currently
      produces a debug APK (see §5 for release signing).

## 4. Legacy code — do not deploy

- [ ] **`functions/` must NOT be deployed.** It is the old Firebase Cloud
      Functions incoming-call trigger. Deploying it alongside the Cloudflare
      Worker causes duplicate incoming-call notifications and requires the
      paid Blaze plan. See the warning in `functions/README.md`.
- [ ] `admin-panel/` is legacy and out of scope: do not deploy, link, or use
      it. (Deletion is a pending decision — see `PROJECT_AUDIT.md`.)

## 5. Release signing (optional, keystore owned by Yan)

Release builds minify/shrink resources. Signing is optional and configured
only through environment variables or Gradle properties — never committed:

- `FAMILY_CHAT_KEYSTORE_PATH` / `familyChat.keystorePath`
- `FAMILY_CHAT_KEYSTORE_PASSWORD` / `familyChat.keystorePassword`
- `FAMILY_CHAT_KEY_ALIAS` / `familyChat.keyAlias`
- `FAMILY_CHAT_KEY_PASSWORD` / `familyChat.keyPassword`

If any value (or the keystore file) is missing, the release build is unsigned
and debug/CI builds are unaffected. Creating and safeguarding the release
keystore is Yan's decision/task; losing it means future updates cannot be
signed as the same app.

## 6. Verification (two physical phones)

Post-publish verification, before the two-phone matrix:

- [ ] Firestore → Indexes: all three `calls` indexes show **Enabled**.
- [ ] Firestore → Rules and Storage → Rules show the new publish time.
- [ ] Firestore → TTL: policies for `serverNotifications` and
      `serverRateLimits` on `expireAt` exist (status may show as building
      at first; that is fine).
- [ ] Cloudflare → `family-chat-fcm` → Deployments: the latest deployment is
      the v0.6.0 Worker and its Runtime Secrets are bound (no missing-config error
      on the first call/message below).
- [ ] Settings screen on each phone shows no notification-permission or
      blocked-channel banner.

Then the config check: place a voice call between the two phones. If the
Worker is missing configuration, the app/Worker error names the missing item
(e.g. `GOOGLE_SERVICE_ACCOUNT_EMAIL`). Add that exact name as a Cloudflare
**Secret** (§2), redeploy the Worker, and retest. Repeat until no
missing-config name is reported.

Then run the two-phone matrix (both phones signed in, notifications allowed):

| Check | Phone A → B | B → A |
|---|---|---|
| Register / sign in | ☐ | ☐ |
| 1:1 message send/receive + timestamp | ☐ | ☐ |
| Group message + sender name | ☐ | ☐ |
| Message push: foreground / background / screen-off | ☐ | ☐ |
| Notification tap opens the right chat | ☐ | ☐ |
| Voice call **with VPN OFF**: ring, accept, talk, end | ☐ | ☐ |
| Video call **with VPN OFF**: ring, accept, camera/mic/switch, end | ☐ | ☐ |
| Call on mobile data (not only Wi-Fi), VPN OFF | ☐ | ☐ |
| Incoming call on lock screen: answer + decline | ☐ | ☐ |
| Call log pill in thread + chat-list preview (duration/missed) | ☐ | ☐ |
| Ringtone/sent/received tones + Settings preview | ☐ | ☐ |
| Call declined / missed | ☐ | ☐ |
| Incoming-call push when app backgrounded/screen-off (exactly one notification) | ☐ | ☐ |
| Profile photo upload and display | ☐ | ☐ |
| Sign out, then no push to the signed-out device | ☐ | ☐ |
| Web companion voice/video call to/from phone (browser mic/camera permission) | ☐ | ☐ |
| Missed call while phone off/app killed: missed-call alert on next launch, once only | ☐ | ☐ |
| Web companion tab closed: no web push (expected limit); Android push still arrives | ☐ | ☐ |

A green CI build is compilation proof only — production is verified only when
this matrix passes on real devices with the published rules and deployed
Worker above.
