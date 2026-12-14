# Family Chat FCM Worker (Cloudflare Workers Free)

This Worker sends data-only incoming-call FCM notifications without Firebase Cloud Functions. It does not replace Firestore Rules or WebRTC signaling.

## Security model

- Accepts only POST JSON requests with a Firebase ID token in the Authorization bearer header.
- Validates the ID token against Firebase Authentication's `accounts:lookup` endpoint; the caller UID is taken from the verified response, never from the request body.
- Loads the call, chat, caller profile, and recipient token documents from Firestore using a service-account OAuth access token.
- Requires a fresh (maximum 120 seconds old), still-ringing call and an exact two-member direct chat containing caller and callee.
- Validates stored Android FCM token shape and caps sends to 10 devices.
- Uses a single atomic Firestore commit with create-only preconditions for both a per-call replay marker and a per-caller 30-second rate-limit marker.
- Sends only call metadata; never sends SDP, ICE candidates, service-account credentials, or Firebase ID tokens in FCM data.
- No CORS is enabled because the native Android client does not need browser cross-origin access.

The claim is intentionally one-shot: if FCM itself is unavailable after the claim, the same call will not be resent. A new call creates a new call ID. This favors duplicate-notification prevention over retrying.

## Cloudflare setup (phone-friendly)

1. Create a Cloudflare account and open **Workers & Pages**.
2. Create a Worker named `family-chat-fcm`.
3. Deploy the contents of `src/index.js` (or connect this repository and set the Worker root directory to `fcm-worker`).
4. In Worker **Settings → Variables and Secrets**, add these as encrypted **Secrets**, not plain variables:
   - `GOOGLE_SERVICE_ACCOUNT_EMAIL`: service-account email.
   - `GOOGLE_SERVICE_ACCOUNT_PRIVATE_KEY`: the private key PEM only. Preserve line breaks; if pasted with literal `\\n`, the Worker normalizes them.
5. Add `FIREBASE_WEB_API_KEY` as a Worker variable. This is the Firebase web API key (not a service-account key); restrict the API key to Identity Toolkit API in Google Cloud if your project configuration permits.
6. In Google Cloud IAM, grant the service account only the roles needed:
   - Firebase Cloud Messaging API Admin (`roles/firebasecloudmessaging.admin`).
   - Cloud Datastore User (`roles/datastore.user`) for Firestore document reads and create-only claims.
   Enable Firebase Cloud Messaging API (V1).
7. In Firebase Console → Project settings → Service accounts, create a dedicated service account/key for this Worker. Store the JSON file privately and copy only `client_email` and `private_key` into the Cloudflare Secrets. Never upload the JSON key to GitHub, chat, or the app.
8. In Cloudflare Worker settings, add the two encrypted secrets and the API key variable, then deploy.
9. Copy the Worker HTTPS URL. In GitHub → Settings → Secrets and variables → Actions → Variables, add `FCM_WORKER_URL` with that URL. Run Android CI again and install the resulting APK.
10. Sign in on both phones, allow notifications, and test calls with the app foregrounded, backgrounded, and screen off.

## Google/Firebase notes

- Cloud Functions are not used; this Worker does not require Firebase Blaze just to deploy.
- FCM HTTP v1 itself is a no-cost Firebase product, but Firestore usage still consumes the project's Spark free quota. Exceeding free quotas can make Firestore requests fail; monitor Firebase usage.
- Cloudflare Workers Free currently lists 100,000 requests/day and 10 ms CPU time per invocation. This implementation performs RSA signing on cold starts, so validate actual Worker CPU usage after deployment. Exceeding free limits can cause requests to fail; no paid upgrade is assumed.
- Creating/using service-account credentials and enabling APIs are Google Cloud IAM tasks. Project organization policies may restrict key creation. Prefer key rotation and least privilege.
- This repository does not contain service-account credentials.

## Local validation

```sh
node --check fcm-worker/src/index.js
node --test fcm-worker/test/worker.test.js
```

## Endpoint contract

`POST /` with:
```http
Authorization: Bearer <Firebase ID token>
Content-Type: application/json

{"callId":"<Firestore call document ID>"}
```

The Worker derives all other data from Firestore and the verified identity.
