# Family Chat Cloudflare Worker

One Cloudflare Worker provides three authenticated actions for Family Chat
(all `POST /` with a Firebase ID token):

- Default action (`incoming-call`): sends data-only FCM incoming-call notifications.
- `action: "message-notification"`: sends data-only FCM new-message notifications.
- `action: "livekit-token"`: issues short-lived LiveKit Cloud participant tokens.

Firebase Cloud Functions are not used. Firestore Rules still need to be published separately.

Current release: app **v0.5.0**. Publish order for every release:
**Firestore rules + indexes + Storage rules → this Worker → app/web**
(wait for all indexes to show **Enabled** first). Full checklist,
including TTL policies and post-publish verification: `../FAMILY_SETUP.md`.

## Security model

- Verifies Firebase sign-in through Firebase Authentication `accounts:lookup`; UID is derived from the verified token, never from client-supplied UID.
- Reads call/chat/profile/FCM token data from Firestore using a service-account OAuth token.
- Checks exact direct-chat membership and call participants before either notification or LiveKit token issuance.
- FCM path accepts only fresh ringing calls, validates Android FCM tokens, caps sends at **5 devices per recipient** (the per-account device cap; a sixth sign-in prunes the oldest registration), and uses atomic Firestore replay/rate-limit claims.
- LiveKit path permits only the caller while ringing; the callee must accept first. Both participants must be members of the same two-person direct chat.
- LiveKit JWT is scoped to a deterministic room `fc_<callId>`, verified Firebase UID, audio/video publish sources, subscribe permission, and no data publishing. JWT lifetime is 15 minutes, deliberately not shortened: the Android call screen fetches the token once and has no refresh path, so a shorter expiry would break reconnects/long calls. Shorten only together with client token refresh.
- LiveKit API key and secret stay in Cloudflare encrypted Secrets. They are never sent to Android.
- Browser CORS is enabled for exactly one origin, `https://yanlinnaung98.github.io` (the GitHub Pages web companion), with `Authorization, Content-Type` allowed headers; other origins get no CORS headers. Android native clients send no Origin and are unaffected.
- Message push skips recipients who muted the chat (`users/{uid}/mutedChats/{chatId}`); incoming-call push is never suppressed by chat mute.
- Message notifications are rate-limited per sender to 30/minute (claim-doc counter); excess requests return 429 and release the per-message claim for retry.
- Incoming-call push is rate-limited per **caller+callee pair** to one ring per 10 seconds (`users/{callerId}/serverRateLimits/incomingCall_{calleeId}`); calling a different person immediately is unaffected. Duplicate/replayed requests return 429.
- If the Firebase identity lookup (`accounts:lookup`) fails upstream (5xx, 429, timeout, unreachable), the Worker returns **503 with `stage: "verify_firebase_identity"`**, not 401 — clients retry instead of treating the user as signed out. A genuinely invalid token still returns 401.
- Message fan-out processes at most **10 recipients concurrently** under one 20s deadline that is threaded into the mute/token lookups and FCM sends; recipients past the deadline are reported `skipped`.
- Transient FCM errors (`UNAVAILABLE`, `QUOTA_EXCEEDED`/`RESOURCE_EXHAUSTED`, or a bare 503/429) get exactly **one retry** after a short jittered pause, deadline permitting. Android clients likewise retry a Worker 502/503 or network failure once, and never retry 429.
- Stale FCM token documents are deleted only on `UNREGISTERED`; generic `INVALID_ARGUMENT` never deletes a token.
- 5xx responses carry a `stage` naming the failed phase (`firestore_read`, `firestore_claim`, `fcm_send`, `livekit_jwt_signing`, ...).

## Cloudflare setup

1. Open Cloudflare Dashboard → Workers & Pages → Create Worker.
2. Name it `family-chat-fcm` and deploy `src/index.js` from this folder (or connect the GitHub repository with root directory `fcm-worker`).
3. Worker → Settings → Variables and Secrets: add the following as encrypted
   **Secrets** (not Variables — plain dashboard Variables are wiped by the Git
   auto-deploy; Secrets survive it):
   - `GOOGLE_SERVICE_ACCOUNT_EMAIL`: dedicated service-account email.
   - `GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY`: private key PEM.
   - `LIVEKIT_API_KEY`: LiveKit Cloud project API key.
   - `LIVEKIT_API_SECRET`: LiveKit Cloud project API secret.
   - `LIVEKIT_URL`: LiveKit Cloud WebSocket URL, for example `wss://your-project.livekit.cloud`.
4. Do **not** add `FIREBASE_WEB_API_KEY` in the dashboard: it already lives in
   `wrangler.toml` under `[vars]` so Git deploys keep it (a dashboard Variable
   would be wiped). It is the Firebase Web API key, not a service-account key.
   Conversely, never put the service-account or LiveKit secrets above into
   `wrangler.toml` — they belong only in Cloudflare Secrets.
5. Grant the dedicated Google service account only the permissions needed for FCM HTTP v1 and Firestore document reads/writes. Enable Firebase Cloud Messaging API (V1).
6. Create a LiveKit Cloud project on the Build plan. Copy its API key, API secret and WebSocket URL into the Worker settings above.
7. Deploy the Worker and copy its HTTPS URL.
8. GitHub repository → Settings → Secrets and variables → Actions → Variables: set `FCM_WORKER_URL` to the Worker HTTPS URL.
9. Run Android CI again and install the newly built APK.

Never upload a service-account JSON key, private key, LiveKit API secret, or any credential to GitHub, the APK, or chat. Copy the service-account email/private key only into Cloudflare encrypted Secrets. Rotate keys if they are exposed.

## FCM endpoint

`POST /` with Firebase ID token:

```http
Authorization: Bearer <Firebase ID token>
Content-Type: application/json

{"callId":"<Firestore call document ID>"}
```

Worker reads the call and derives recipient, mode, caller name and FCM tokens from Firestore. SDP and ICE are never sent through FCM.

## Message-notification endpoint

`POST /` with the same Firebase ID token:

```http
Authorization: Bearer <Firebase ID token>
Content-Type: application/json

{"action":"message-notification","chatId":"<Firestore chat ID>","messageId":"<Firestore message ID>"}
```

The Worker verifies the sender's chat membership and derives recipients,
sender name and FCM tokens from Firestore; message text is not trusted from
the client. This action must be deployed before new-message push works.
The web companion calls the same action after sending. Its `WORKER_URL`
is **hardcoded** in `web/index.html`; if this Worker's URL changes, edit
that constant and redeploy the web companion. Note the web companion
receives **no push with its tab closed** — browser notifications require
the open tab; closed-tab alerts are Android-only.

## LiveKit token endpoint

`POST /` with the same Firebase ID token:

```http
Authorization: Bearer <Firebase ID token>
Content-Type: application/json

{"action":"livekit-token","callId":"<Firestore call document ID>"}
```

Successful response:

```json
{
  "ok": true,
  "serverUrl": "wss://your-project.livekit.cloud",
  "participantToken": "<short-lived LiveKit JWT>",
  "expiresAt": "<ISO timestamp>"
}
```

The Worker verifies the Firebase identity and Firestore call/chat membership, then signs the participant token. While the call is ringing only the caller can get a token; the callee gets one after accepting the call. Audio calls may publish microphone only; video calls may publish microphone and camera. Both may subscribe, and data publishing is disabled.

## Firestore TTL policies (required once)

Claim/rate-limit documents (`serverNotifications`, `serverRateLimits`
collection groups) carry an `expireAt` timestamp 30 days out. Enable TTL
policies on both collection groups, timestamp field `expireAt`
(Firebase Console → Firestore Database → TTL), or the documents
accumulate forever. See `../FAMILY_SETUP.md` §1.

## Cost and limits

- LiveKit Cloud Build currently includes 5,000 WebRTC participant minutes, 100 concurrent participants and 50 GB downstream transfer. Free Build allowances are hard caps: new operations fail when exhausted rather than generating overage charges. All free projects under the account share allowances. Check the project's Usage and Limits page for live usage.
- Cloudflare Workers Free has request/CPU quotas. This Worker performs cryptographic signing and several external API calls; monitor actual Worker usage after deployment.
- Firestore reads/writes still consume the Firebase Spark free quota. If Firestore free quota is exceeded, token and notification requests can fail.
- No Firebase Blaze plan or Firebase Cloud Functions deployment is required for this Worker flow. Google Cloud API/IAM configuration is still required for the service account.

## Local validation

```sh
node --check fcm-worker/src/index.js
node --test fcm-worker/test/worker.test.js
```

## Secrets and redeploys

Production secrets (`GOOGLE_SERVICE_ACCOUNT_EMAIL`,
`GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY`, `LIVEKIT_API_KEY`,
`LIVEKIT_API_SECRET`, `LIVEKIT_URL`) live in the Cloudflare dashboard as
**Secret** entries on the `family-chat-fcm` Worker — never in this repo.
`wrangler.toml` sets `keep_vars = true` so Git auto-deploys do not wipe
dashboard variables/secrets. After adding or changing a secret in the
dashboard, trigger a fresh deployment (any commit touching `fcm-worker/`,
or Deployments → Redeploy in Cloudflare) so the new deployment binds the
updated secrets; an older active deployment keeps reporting them missing.
