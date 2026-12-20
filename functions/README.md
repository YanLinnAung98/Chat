# Family Chat incoming-call notifications (LEGACY)

> ⛔ **DO NOT DEPLOY.** This legacy Cloud Function is superseded by the
> Cloudflare Worker in `fcm-worker/`. Deploying it alongside the Worker sends
> **duplicate incoming-call notifications**, and Cloud Functions deploys
> require the paid Firebase **Blaze** plan. It is kept in the repository only
> as reference until a deletion decision is made. If it is already deployed,
> delete/disable it in Firebase Console → Functions. The deploy instructions
> below are historical — do not follow them.

This Cloud Function sends a high-priority, data-only FCM message when a valid
one-to-one call document is created. It verifies both user profiles and direct
chat membership, reads only the callee's private device-token subcollection,
and never sends SDP or ICE data through push notifications.

## Deploy

The Firebase project must have Cloud Functions enabled and be on the Blaze
billing plan (Firebase requires a billing account for Cloud Functions deploys).
From the repository root, install the Firebase CLI, authenticate to the
`chat-a447e` project, then run:

```sh
firebase use chat-a447e
firebase deploy --only firestore:rules,functions:notifyIncomingCall
```

Publish the updated `firestore.rules` before testing token registration. The
Android app writes FCM tokens to
`users/{uid}/fcmTokens/{sha256-token-id}`; only that signed-in user can read,
write, or delete their own token documents. The Admin SDK function bypasses
client rules and sends the notification server-side.

## Android requirements

- Install the newest debug APK.
- Open the app and allow notifications.
- Sign in on both devices while online so each device registers its FCM token.
- Keep battery/background restrictions in mind; force-stopped apps may not
  receive FCM until manually launched again.
- Test with the receiving app in foreground, background, and screen-off states.
