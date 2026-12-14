const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { logger } = require("firebase-functions");

initializeApp();

exports.notifyIncomingCall = onDocumentCreated(
  {
    document: "calls/{callId}",
    region: "asia-southeast1",
    retry: true,
  },
  async (event) => {
    const call = event.data?.data();
    if (!call || call.status !== "ringing") return;
    const { callerId, calleeId, chatId, mode } = call;
    if (
      typeof callerId !== "string" ||
      typeof calleeId !== "string" ||
      callerId === calleeId ||
      typeof chatId !== "string" ||
      !["audio", "video"].includes(mode)
    ) {
      logger.warn("Ignoring malformed call notification", { callId: event.params.callId });
      return;
    }

    const db = getFirestore();
    const latestCall = await db.doc(`calls/${event.params.callId}`).get();
    if (!latestCall.exists || latestCall.get("status") !== "ringing") return;
    if (
      latestCall.get("callerId") !== callerId ||
      latestCall.get("calleeId") !== calleeId ||
      latestCall.get("chatId") !== chatId
    ) return;

    const [callee, caller, chat] = await Promise.all([
      db.doc(`users/${calleeId}`).get(),
      db.doc(`users/${callerId}`).get(),
      db.doc(`chats/${chatId}`).get(),
    ]);
    if (!callee.exists || !caller.exists || !chat.exists) return;
    const members = chat.get("memberIds") || [];
    if (chat.get("type") !== "direct" || !members.includes(callerId) || !members.includes(calleeId)) {
      logger.warn("Rejected notification for non-member call", { callId: event.params.callId });
      return;
    }

    const tokensSnapshot = await db.collection(`users/${calleeId}/fcmTokens`).get();
    const tokens = [...new Set(tokensSnapshot.docs.map((doc) => doc.get("token")).filter((token) => typeof token === "string" && token.length > 20))];
    if (tokens.length === 0) return;

    const callerName = caller.get("displayName") || "Family Chat member";
    const response = await getMessaging().sendEachForMulticast({
      tokens,
      data: {
        type: "incoming_call",
        callId: event.params.callId,
        chatId,
        callerId,
        calleeId,
        mode,
        callerName,
      },
      android: {
        priority: "high",
        ttl: 45 * 1000,
        collapseKey: "incoming_call",

      },
    });

    const invalid = [];
    response.responses.forEach((result, index) => {
      if (!result.success && [
        "messaging/registration-token-not-registered",
        "messaging/invalid-registration-token",
      ].includes(result.error?.code)) {
        invalid.push(tokens[index]);
      }
    });
    if (invalid.length) {
      const batch = db.batch();
      for (const token of invalid) {
        const docId = require("crypto").createHash("sha256").update(token).digest("hex");
        batch.delete(db.doc(`users/${calleeId}/fcmTokens/${docId}`));
      }
      await batch.commit();
    }
    logger.info("Incoming call notification sent", {
      callId: event.params.callId,
      successCount: response.successCount,
      failureCount: response.failureCount,
    });
  }
);
