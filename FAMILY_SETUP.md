# Family Chat — Production setup checklist

Current app version: **0.4.0** (versionCode 5). This is the single checklist
for putting Family Chat into production. Merging code to GitHub does **not**
deploy Firebase rules, the Cloudflare Worker, or secrets — every step below
must be done in the relevant console and then verified on two phones.

> The repository is public. Never commit or paste into chat: service-account
> keys, LiveKit secrets, signing keystores/passwords, or private family data.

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
  message + incoming-call push, profiles with photo upload, LiveKit voice and
  video calls on Android. Excluded: voice messages, admin system/panel.
- The web companion (`web/`, GitHub Pages) is a full client: 1:1 + group
  chat with reply/reaction/edit/delete/typing/seen, pin/mute/hide, profile
  photo, and LiveKit voice/video calls to/from Android (browser mic/camera
  permission required; same Worker + runtime Secrets as Android calls).

## 1. Firebase project (`chat-a447e`)

- [ ] Authentication → Sign-in method → **Email/Password enabled**.
- [ ] Cloud Firestore created; Firebase Storage enabled.
- [ ] Publish the latest **`firestore.rules`** (Console → Firestore Database →
      Rules → paste → Publish, or `firebase deploy --only firestore:rules`).
      **v0.4.0: publish rules + indexes + storage rules BEFORE or WITH the
      v0.4.0 app** — pin/mute/edit/delete are denied by the old rules.
- [ ] Publish **`firestore.indexes.json`** (Console → Firestore → Indexes, or
      `firebase deploy --only firestore:indexes`). Chat list ordering needs the
      `memberIds` + `lastMessageAt` composite index; incoming-call ordering
      (Android + web banner) needs `calleeId` + `status` + `createdAt`.
- [ ] Publish **`storage.rules`** (Console → Storage → Rules, or
      `firebase deploy --only storage`).
- [ ] Keep `app/google-services.json` local and uncommitted.
- [ ] **Do NOT deploy the legacy `functions/`** (see §4). If a legacy function
      is already deployed, delete/disable it in Firebase Console → Functions,
      or incoming calls will notify twice.

## 2. Cloudflare Worker (`fcm-worker/`, name `family-chat-fcm`)

The Worker handles three actions: incoming-call push (default),
`message-notification`, and `livekit-token`. Deploy from GitHub with root
directory `fcm-worker`, or with Wrangler from that folder.

### Required Cloudflare **Secrets** (encrypted)

Add each one in Cloudflare Dashboard → Workers & Pages → `family-chat-fcm` →
Settings → Variables and Secrets → **Add → Secret**.

> ⚠️ These **must be Secrets, not Variables**. Plain dashboard **Variables are
> wiped by the Git auto-deploy** (this already happened in production).
> Secrets survive deploys; Variables do not.

| Secret name | Where to get the value |
|---|---|
| `GOOGLE_SERVICE_ACCOUNT_EMAIL` | The `client_email` field of a Google service-account key JSON. Create a dedicated service account (Google Cloud Console → IAM & Admin → Service Accounts, or Firebase Console → Project settings → Service accounts → Generate new private key). Grant only what FCM HTTP v1 + Firestore document read/write need, and enable the Firebase Cloud Messaging API (V1). |
| `GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY` | The `private_key` field (PEM, including `-----BEGIN PRIVATE KEY-----`) from that same service-account key JSON. Copy it only into the Cloudflare Secret — never into GitHub, the APK, or chat. |
| `LIVEKIT_API_KEY` | LiveKit Cloud → your project → Settings → Keys → API key. |
| `LIVEKIT_API_SECRET` | LiveKit Cloud → your project → Settings → Keys → API secret (shown when the key is created). |
| `LIVEKIT_URL` | LiveKit Cloud project WebSocket URL, e.g. `wss://your-project.livekit.cloud` (project dashboard / Settings). |

- [ ] All five Secrets above added **as Secrets** and the Worker redeployed.
- [ ] `FIREBASE_WEB_API_KEY` is **not** a dashboard entry: it lives in
      `fcm-worker/wrangler.toml` under `[vars]` so Git deploys keep it. It is
      the Firebase Web API key (Firebase Console → Project settings → Your
      apps → Web app), not a service-account key. Do not add it as a dashboard
      Variable (it would be wiped) and do not move service-account/LiveKit
      secrets into `wrangler.toml`.
- [ ] Copy the deployed Worker HTTPS URL for §3, and set the same URL as
      `WORKER_URL` in `web/index.html` before deploying the web companion
      (it is not stored in the repo; while empty, web-sent messages save but
      phones receive no push for them). The Worker allows browser CORS only
      from `https://yanlinnaung98.github.io`.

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

First, the config check: place a voice call between the two phones. If the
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
| Voice call: ring, accept, talk, end | ☐ | ☐ |
| Video call: ring, accept, camera/mic, end | ☐ | ☐ |
| Call declined / missed | ☐ | ☐ |
| Incoming-call push when app backgrounded/screen-off (exactly one notification) | ☐ | ☐ |
| Profile photo upload and display | ☐ | ☐ |
| Sign out, then no push to the signed-out device | ☐ | ☐ |
| Web companion open during a phone call: banner only, no Accept button; call still answerable on phone | ☐ | ☐ |

A green CI build is compilation proof only — production is verified only when
this matrix passes on real devices with the published rules and deployed
Worker above.
