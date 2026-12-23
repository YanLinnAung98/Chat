import test, { after, before } from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment
} from "@firebase/rules-unit-testing";
import {
  deleteDoc,
  deleteField,
  doc,
  getDoc,
  runTransaction,
  serverTimestamp,
  setDoc,
  updateDoc,
  writeBatch,
  Timestamp
} from "firebase/firestore";

const projectId = "demo-family-chat";
let testEnv;

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId,
    firestore: {
      rules: await readFile(new URL("../firestore.rules", import.meta.url), "utf8")
    }
  });
});

after(async () => {
  await testEnv?.cleanup();
});

async function seedBase() {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await Promise.all([
      setDoc(doc(db, "users/caller"), { uid: "caller" }),
      setDoc(doc(db, "users/callee"), { uid: "callee" }),
      setDoc(doc(db, "users/outsider"), { uid: "outsider" }),
      setDoc(doc(db, "chats/direct-1"), {
        type: "direct",
        memberIds: ["caller", "callee"],
        createdBy: "caller",
        createdAt: Timestamp.now()
      })
    ]);
  });
}

async function seedCall(status = "ringing") {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "calls/call-1"), {
      chatId: "direct-1",
      callerId: "caller",
      calleeId: "callee",
      mode: "audio",
      status,
      createdAt: Timestamp.now(),
      updatedAt: Timestamp.now()
    });
  });
}

function dbFor(uid) {
  return testEnv.authenticatedContext(uid).firestore();
}

test("a direct-chat member can create a call to the other member", async () => {
  await seedBase();
  const db = dbFor("caller");
  await assertSucceeds(setDoc(doc(db, "calls/new-call"), {
    chatId: "direct-1",
    callerId: "caller",
    calleeId: "callee",
    mode: "video",
    status: "ringing",
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));
});

test("a non-member cannot create a call using someone else's direct chat", async () => {
  await seedBase();
  const db = dbFor("outsider");
  await assertFails(setDoc(doc(db, "calls/forbidden-call"), {
    chatId: "direct-1",
    callerId: "outsider",
    calleeId: "callee",
    mode: "audio",
    status: "ringing",
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));
});

test("a member can create a call through a legacy chat doc without type", async () => {
  await seedBase();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "chats/legacy-1"), {
      memberIds: ["caller", "callee", "callee"],
      createdBy: "caller",
      createdAt: Timestamp.now()
    });
  });
  const db = dbFor("caller");
  await assertSucceeds(setDoc(doc(db, "calls/legacy-call"), {
    chatId: "legacy-1",
    callerId: "caller",
    calleeId: "callee",
    mode: "audio",
    status: "ringing",
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));
});

test("only the callee can accept a ringing call", async () => {
  await seedBase();
  await seedCall();
  const callerDb = dbFor("caller");
  const calleeDb = dbFor("callee");
  await assertFails(updateDoc(doc(callerDb, "calls/call-1"), {
    status: "active",
    updatedAt: serverTimestamp()
  }));
  await assertSucceeds(updateDoc(doc(calleeDb, "calls/call-1"), {
    status: "active",
    updatedAt: serverTimestamp()
  }));
});

test("only the callee can reject a ringing call", async () => {
  await seedBase();
  await seedCall();
  const callerDb = dbFor("caller");
  const calleeDb = dbFor("callee");
  await assertFails(updateDoc(doc(callerDb, "calls/call-1"), {
    status: "rejected",
    endedBy: "caller",
    updatedAt: serverTimestamp()
  }));
  await assertSucceeds(updateDoc(doc(calleeDb, "calls/call-1"), {
    status: "rejected",
    endedBy: "callee",
    updatedAt: serverTimestamp()
  }));
});

test("either participant can end an active call", async () => {
  await seedBase();
  await seedCall("active");
  await assertSucceeds(updateDoc(doc(dbFor("caller"), "calls/call-1"), {
    status: "ended",
    endedBy: "caller",
    updatedAt: serverTimestamp()
  }));
  await seedCall("active");
  await assertSucceeds(updateDoc(doc(dbFor("callee"), "calls/call-1"), {
    status: "ended",
    endedBy: "callee",
    updatedAt: serverTimestamp()
  }));
});

test("accept may record answeredAt, end/reject may record endedAt", async () => {
  await seedBase();
  await seedCall();
  // Newer clients write the call-log timestamps as server time.
  await assertSucceeds(updateDoc(doc(dbFor("callee"), "calls/call-1"), {
    status: "active",
    answeredAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));
  await assertSucceeds(updateDoc(doc(dbFor("caller"), "calls/call-1"), {
    status: "ended",
    endedBy: "caller",
    endedAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));
  // Reject with endedAt.
  await seedCall();
  await assertSucceeds(updateDoc(doc(dbFor("callee"), "calls/call-1"), {
    status: "rejected",
    endedBy: "callee",
    endedAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));
});

test("call-log timestamps must be server time and on the right transition", async () => {
  await seedBase();
  await seedCall();
  // Client-supplied answeredAt is not request.time. (Explicitly stale,
  // not Timestamp.now(), so it can never coincide with request.time.)
  await assertFails(updateDoc(doc(dbFor("callee"), "calls/call-1"), {
    status: "active",
    answeredAt: Timestamp.fromMillis(Date.now() - 60_000),
    updatedAt: serverTimestamp()
  }));
  // endedAt does not belong on the accept transition.
  await assertFails(updateDoc(doc(dbFor("callee"), "calls/call-1"), {
    status: "active",
    endedAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));
  // answeredAt does not belong on the end transition.
  await seedCall("active");
  await assertFails(updateDoc(doc(dbFor("caller"), "calls/call-1"), {
    status: "ended",
    endedBy: "caller",
    answeredAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));
});

test("a terminal call cannot be reopened", async () => {
  await seedBase();
  await seedCall("ended");
  await assertFails(updateDoc(doc(dbFor("callee"), "calls/call-1"), {
    status: "active",
    updatedAt: serverTimestamp()
  }));
});

test("a user outside a call cannot read its record", async () => {
  await seedBase();
  await seedCall();
  await assertSucceeds(getDoc(doc(dbFor("caller"), "calls/call-1")));
  await assertSucceeds(getDoc(doc(dbFor("callee"), "calls/call-1")));
  await assertFails(getDoc(doc(dbFor("outsider"), "calls/call-1")));
});

test("call create may carry transport webrtc-v1, nothing else", async () => {
  await seedBase();
  const db = dbFor("caller");
  await assertSucceeds(setDoc(doc(db, "calls/webrtc-call"), {
    chatId: "direct-1", callerId: "caller", calleeId: "callee",
    mode: "audio", status: "ringing", transport: "webrtc-v1",
    createdAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
  await assertFails(setDoc(doc(db, "calls/bad-transport-call"), {
    chatId: "direct-1", callerId: "caller", calleeId: "callee",
    mode: "audio", status: "ringing", transport: "livekit",
    createdAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
});

test("accept may record calleeTransport webrtc-v1 only", async () => {
  await seedBase();
  await seedCall();
  await assertFails(updateDoc(doc(dbFor("callee"), "calls/call-1"), {
    status: "active", calleeTransport: "livekit",
    updatedAt: serverTimestamp()
  }));
  await assertSucceeds(updateDoc(doc(dbFor("callee"), "calls/call-1"), {
    status: "active", answeredAt: serverTimestamp(),
    calleeTransport: "webrtc-v1", updatedAt: serverTimestamp()
  }));
});

test("only caller writes offer, only callee writes answer, participants read", async () => {
  await seedBase();
  await seedCall("active");
  const offer = { from: "caller", sdp: "v=0 fake-offer-sdp", epoch: 1, createdAt: serverTimestamp() };
  const answer = { from: "callee", sdp: "v=0 fake-answer-sdp", epoch: 1, answerId: "a1", createdAt: serverTimestamp() };
  await assertSucceeds(setDoc(doc(dbFor("caller"), "calls/call-1/signaling/offer"), offer));
  await assertSucceeds(setDoc(doc(dbFor("callee"), "calls/call-1/signaling/answer"), answer));
  // Wrong side / outsider / unknown signal id / oversized SDP all fail.
  await assertFails(setDoc(doc(dbFor("callee"), "calls/call-1/signaling/offer"),
    { ...offer, from: "callee", createdAt: serverTimestamp() }));
  await assertFails(setDoc(doc(dbFor("caller"), "calls/call-1/signaling/answer"),
    { ...answer, from: "caller", createdAt: serverTimestamp() }));
  await assertFails(setDoc(doc(dbFor("outsider"), "calls/call-1/signaling/offer"),
    { ...offer, from: "outsider", createdAt: serverTimestamp() }));
  await assertFails(setDoc(doc(dbFor("caller"), "calls/call-1/signaling/bogus"),
    { ...offer, createdAt: serverTimestamp() }));
  await assertFails(setDoc(doc(dbFor("caller"), "calls/call-1/signaling/offer"),
    { ...offer, sdp: "x".repeat(20001), createdAt: serverTimestamp() }));
  await assertSucceeds(getDoc(doc(dbFor("callee"), "calls/call-1/signaling/offer")));
  await assertFails(getDoc(doc(dbFor("outsider"), "calls/call-1/signaling/offer")));
  // Renegotiation: caller may overwrite the offer with a new epoch.
  await assertSucceeds(setDoc(doc(dbFor("caller"), "calls/call-1/signaling/offer"),
    { ...offer, epoch: 2, createdAt: serverTimestamp() }));
});

test("signaling is closed once the call is terminal", async () => {
  await seedBase();
  await seedCall("ended");
  await assertFails(setDoc(doc(dbFor("caller"), "calls/call-1/signaling/offer"),
    { from: "caller", sdp: "v=0 fake-offer-sdp", epoch: 1, createdAt: serverTimestamp() }));
  await assertFails(setDoc(doc(dbFor("caller"), "calls/call-1/candidates/c1"),
    { from: "caller", epoch: 1, candidate: "candidate:1 1 udp 1 1.2.3.4 5000 typ host",
      sdpMid: "0", sdpMLineIndex: 0, createdAt: serverTimestamp() }));
});

test("participants exchange ICE candidates, outsiders cannot", async () => {
  await seedBase();
  await seedCall("active");
  const cand = (from) => ({ from, epoch: 1,
    candidate: "candidate:1 1 udp 1 1.2.3.4 5000 typ host",
    sdpMid: "0", sdpMLineIndex: 0, createdAt: serverTimestamp() });
  await assertSucceeds(setDoc(doc(dbFor("caller"), "calls/call-1/candidates/c1"), cand("caller")));
  await assertSucceeds(setDoc(doc(dbFor("callee"), "calls/call-1/candidates/c2"), cand("callee")));
  await assertFails(setDoc(doc(dbFor("outsider"), "calls/call-1/candidates/c3"), cand("outsider")));
  // Forged sender and oversized candidate fail.
  await assertFails(setDoc(doc(dbFor("caller"), "calls/call-1/candidates/c4"), cand("callee")));
  await assertFails(setDoc(doc(dbFor("caller"), "calls/call-1/candidates/c5"),
    { ...cand("caller"), candidate: "x".repeat(1001) }));
  await assertSucceeds(getDoc(doc(dbFor("callee"), "calls/call-1/candidates/c1")));
  await assertFails(getDoc(doc(dbFor("outsider"), "calls/call-1/candidates/c1")));
});

test("only direct-chat members can read and send chat messages", async () => {
  await seedBase();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "chats/direct-1/messages/message-1"), {
      senderId: "caller",
      text: "Hello",
      type: "text",
      createdAt: Timestamp.now(),
      deliveredTo: ["caller"],
      seenBy: ["caller"]
    });
  });

  const memberDb = dbFor("callee");
  const outsiderDb = dbFor("outsider");
  await assertSucceeds(getDoc(doc(memberDb, "chats/direct-1/messages/message-1")));
  await assertFails(getDoc(doc(outsiderDb, "chats/direct-1/messages/message-1")));

  await assertSucceeds(setDoc(doc(memberDb, "chats/direct-1/messages/member-message"), {
    senderId: "callee",
    text: "Reply",
    type: "text",
    createdAt: serverTimestamp(),
    deliveredTo: ["callee"],
    seenBy: ["callee"]
  }));
  await assertFails(setDoc(doc(outsiderDb, "chats/direct-1/messages/outsider-message"), {
    senderId: "outsider",
    text: "Unauthorized",
    type: "text",
    createdAt: serverTimestamp(),
    deliveredTo: ["outsider"],
    seenBy: ["outsider"]
  }));
});

function chatPayload(overrides = {}) {
  return {
    memberIds: ["caller", "callee"],
    createdBy: "caller",
    createdAt: serverTimestamp(),
    type: "direct",
    lastMessage: "",
    lastMessageAt: serverTimestamp(),
    lastMessageSenderId: "",
    ...overrides
  };
}

test("a member can create a valid direct chat", async () => {
  await seedBase();
  await assertSucceeds(setDoc(doc(dbFor("caller"), "chats/new-direct"), chatPayload()));
});

test("chat creation rejects duplicate or non-string memberIds", async () => {
  await seedBase();
  const db = dbFor("caller");
  await assertFails(setDoc(doc(db, "chats/dup-members"), chatPayload({
    memberIds: ["caller", "caller"]
  })));
  await assertFails(setDoc(doc(db, "chats/bad-member-type"), chatPayload({
    memberIds: ["caller", 42]
  })));
  await assertFails(setDoc(doc(db, "chats/empty-member"), chatPayload({
    memberIds: ["caller", ""]
  })));
});

test("chat creation rejects malformed lastMessage fields", async () => {
  await seedBase();
  const db = dbFor("caller");
  await assertFails(setDoc(doc(db, "chats/bad-last-message"), chatPayload({
    lastMessage: "x".repeat(4001)
  })));
  await assertFails(setDoc(doc(db, "chats/bad-last-sender"), chatPayload({
    lastMessageSenderId: 42
  })));
  const missing = chatPayload();
  delete missing.lastMessage;
  await assertFails(setDoc(doc(db, "chats/missing-last-message"), missing));
});

test("message creation limits reply preview size", async () => {
  await seedBase();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "chats/direct-1/messages/message-1"), {
      senderId: "caller", text: "Original", type: "text",
      createdAt: Timestamp.now(), deliveredTo: ["caller"], seenBy: ["caller"]
    });
  });
  const db = dbFor("callee");
  const base = {
    senderId: "callee",
    text: "Reply",
    type: "text",
    createdAt: serverTimestamp(),
    deliveredTo: ["callee"],
    seenBy: ["callee"],
    replyToMessageId: "message-1"
  };
  await assertSucceeds(setDoc(doc(db, "chats/direct-1/messages/reply-ok"), {
    ...base, replyToText: "x".repeat(500)
  }));
  await assertFails(setDoc(doc(db, "chats/direct-1/messages/reply-too-long"), {
    ...base, replyToText: "x".repeat(501)
  }));
});

test("chat creation rejects chat IDs outside the safe charset", async () => {
  await seedBase();
  const db = dbFor("caller");
  await assertFails(setDoc(doc(db, "chats/bad.id"), chatPayload()));
  await assertFails(setDoc(doc(db, "chats/bad id"), chatPayload()));
  await assertFails(setDoc(doc(db, `chats/${"a".repeat(129)}`), chatPayload()));
  await assertSucceeds(setDoc(doc(db, "chats/direct_caller_callee-1"), chatPayload()));
});

test("chat creation rejects a spoofed lastMessage preview", async () => {
  await seedBase();
  const db = dbFor("caller");
  await assertFails(setDoc(doc(db, "chats/spoofed-preview"), chatPayload({
    lastMessage: "You owe me money", lastMessageSenderId: "caller"
  })));
  await assertFails(setDoc(doc(db, "chats/spoofed-sender"), chatPayload({
    lastMessageSenderId: "callee"
  })));
});

test("chat update requires lastMessageAt to be the server time", async () => {
  await seedBase();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "chats/preview-1"), {
      memberIds: ["caller", "callee"], createdBy: "caller",
      createdAt: Timestamp.now(), type: "direct",
      lastMessage: "", lastMessageAt: Timestamp.now(), lastMessageSenderId: ""
    });
  });
  const db = dbFor("caller");
  await assertFails(updateDoc(doc(db, "chats/preview-1"), {
    lastMessage: "from the future",
    lastMessageAt: Timestamp.fromMillis(Date.now() + 60_000),
    lastMessageSenderId: "caller"
  }));
  await assertFails(updateDoc(doc(db, "chats/preview-1"), {
    lastMessage: "from the past",
    lastMessageAt: Timestamp.fromMillis(Date.now() - 60_000),
    lastMessageSenderId: "caller"
  }));
  await assertSucceeds(updateDoc(doc(db, "chats/preview-1"), {
    lastMessage: "now",
    lastMessageAt: serverTimestamp(),
    lastMessageSenderId: "caller"
  }));
});

test("reply must reference an existing message in the same chat", async () => {
  await seedBase();
  const db = dbFor("callee");
  const base = {
    senderId: "callee", text: "Reply", type: "text",
    createdAt: serverTimestamp(), deliveredTo: ["callee"], seenBy: ["callee"]
  };
  await assertFails(setDoc(doc(db, "chats/direct-1/messages/reply-ghost"), {
    ...base, replyToMessageId: "no-such-message", replyToText: "ghost"
  }));
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "chats/direct-1/messages/real-1"), {
      senderId: "caller", text: "Original", type: "text",
      createdAt: Timestamp.now(), deliveredTo: ["caller"], seenBy: ["caller"]
    });
  });
  await assertSucceeds(setDoc(doc(db, "chats/direct-1/messages/reply-real"), {
    ...base, replyToMessageId: "real-1", replyToText: "Original"
  }));
});

test("profile photoUrl must be empty or this project's Storage URL", async () => {
  await seedBase();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "users/caller"), {
      uid: "caller", username: "caller", displayName: "Caller",
      createdAt: Timestamp.now(), updatedAt: Timestamp.now()
    });
  });
  const db = dbFor("caller");
  const update = (photoUrl) => updateDoc(doc(db, "users/caller"), {
    displayName: "Caller", photoUrl, updatedAt: serverTimestamp()
  });
  await assertFails(update("https://evil.example.com/tracker.jpg"));
  await assertFails(update(
    "https://firebasestorage.googleapis.com/v0/b/other-project.firebasestorage.app/o/users%2Fcaller%2Fprofile.jpg?alt=media&token=x"));
  await assertFails(update(
    "https://firebasestorage.googleapis.com/v0/b/chat-a447e.firebasestorage.app/o/users%2Fcallee%2Fprofile.jpg?alt=media&token=x"));
  await assertSucceeds(update(""));
  await assertSucceeds(update(
    "https://firebasestorage.googleapis.com/v0/b/chat-a447e.firebasestorage.app/o/users%2Fcaller%2Fprofile.jpg?alt=media&token=abc"));
});

test("profile update requires updatedAt to be the server time", async () => {
  await seedBase();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "users/caller"), {
      uid: "caller", username: "caller", displayName: "Caller",
      createdAt: Timestamp.now(), updatedAt: Timestamp.now()
    });
  });
  const db = dbFor("caller");
  await assertFails(updateDoc(doc(db, "users/caller"), {
    displayName: "Caller",
    updatedAt: Timestamp.fromMillis(Date.now() - 60_000)
  }));
});

test("callee cannot accept a call more than 120s after creation", async () => {
  await seedBase();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "calls/stale-call"), {
      chatId: "direct-1", callerId: "caller", calleeId: "callee",
      mode: "audio", status: "ringing",
      createdAt: Timestamp.fromMillis(Date.now() - 121_000),
      updatedAt: Timestamp.fromMillis(Date.now() - 121_000)
    });
  });
  await assertFails(updateDoc(doc(dbFor("callee"), "calls/stale-call"), {
    status: "active", updatedAt: serverTimestamp()
  }));
  // Rejecting / ending a stale ringing call is still allowed.
  await assertSucceeds(updateDoc(doc(dbFor("callee"), "calls/stale-call"), {
    status: "rejected", endedBy: "callee", updatedAt: serverTimestamp()
  }));
});

test("deliveredTo and seenBy are capped at 10 entries", async () => {
  await seedBase();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "chats/direct-1/messages/cap-1"), {
      senderId: "caller", text: "Hi", type: "text",
      createdAt: Timestamp.now(),
      deliveredTo: ["caller", ...Array.from({ length: 9 }, (_, i) => `u${i}`)],
      seenBy: ["caller"]
    });
  });
  const db = dbFor("callee");
  await assertFails(updateDoc(doc(db, "chats/direct-1/messages/cap-1"), {
    deliveredTo: ["caller", ...Array.from({ length: 9 }, (_, i) => `u${i}`), "callee"]
  }));
  await assertSucceeds(updateDoc(doc(db, "chats/direct-1/messages/cap-1"), {
    seenBy: ["caller", "callee"]
  }));
});

test("registration requires server timestamps on users and usernames", async () => {
  const db = dbFor("newuser");
  const stale = Timestamp.fromMillis(Date.now() - 60_000);
  const badBatch = writeBatch(db);
  badBatch.set(doc(db, "users/newuser"), {
    uid: "newuser", username: "newuser", displayName: "New",
    createdAt: stale, updatedAt: stale
  });
  badBatch.set(doc(db, "usernames/newuser"), { uid: "newuser", createdAt: stale });
  await assertFails(badBatch.commit());

  const goodBatch = writeBatch(db);
  goodBatch.set(doc(db, "users/newuser"), {
    uid: "newuser", username: "newuser", displayName: "New",
    createdAt: serverTimestamp(), updatedAt: serverTimestamp()
  });
  goodBatch.set(doc(db, "usernames/newuser"), {
    uid: "newuser", createdAt: serverTimestamp()
  });
  await assertSucceeds(goodBatch.commit());
});

// ---- v0.4.0: pin/mute markers, message edit, soft-delete ----

test("pin and mute markers are own-only with server timestamps", async () => {
  await seedBase();
  const callerDb = dbFor("caller");
  const calleeDb = dbFor("callee");
  await assertSucceeds(setDoc(doc(callerDb, "users/caller/pinnedChats/direct-1"), {
    pinnedAt: serverTimestamp()
  }));
  await assertSucceeds(setDoc(doc(callerDb, "users/caller/mutedChats/direct-1"), {
    mutedAt: serverTimestamp()
  }));
  await assertSucceeds(getDoc(doc(callerDb, "users/caller/pinnedChats/direct-1")));
  // Another user cannot read, write, or delete someone else's markers.
  await assertFails(getDoc(doc(calleeDb, "users/caller/pinnedChats/direct-1")));
  await assertFails(setDoc(doc(calleeDb, "users/caller/mutedChats/direct-1"), {
    mutedAt: serverTimestamp()
  }));
  // Backdated / extra-field markers are rejected.
  await assertFails(setDoc(doc(callerDb, "users/caller/pinnedChats/direct-2"), {
    pinnedAt: Timestamp.fromMillis(Date.now() - 60_000)
  }));
  await assertFails(setDoc(doc(callerDb, "users/caller/mutedChats/direct-2"), {
    mutedAt: serverTimestamp(), note: "extra"
  }));
  await assertFails(setDoc(doc(callerDb, "users/caller/pinnedChats/direct-3"), {}));
});

async function seedMessage(id = "message-1", overrides = {}) {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), `chats/direct-1/messages/${id}`), {
      senderId: "caller",
      text: "Original",
      type: "text",
      createdAt: Timestamp.now(),
      deliveredTo: ["caller"],
      seenBy: ["caller"],
      ...overrides
    });
  });
}

test("only the sender can edit a message, within text limits", async () => {
  await seedBase();
  await seedMessage();
  const ref = (db) => doc(db, "chats/direct-1/messages/message-1");
  await assertSucceeds(updateDoc(ref(dbFor("caller")), {
    text: "Edited", editedAt: serverTimestamp()
  }));
  await assertFails(updateDoc(ref(dbFor("callee")), {
    text: "Hijacked", editedAt: serverTimestamp()
  }));
  await assertFails(updateDoc(ref(dbFor("caller")), {
    text: "", editedAt: serverTimestamp()
  }));
  await assertFails(updateDoc(ref(dbFor("caller")), {
    text: "x".repeat(4001), editedAt: serverTimestamp()
  }));
  // editedAt must be the server time, and no other field may ride along.
  await assertFails(updateDoc(ref(dbFor("caller")), {
    text: "Backdated", editedAt: Timestamp.fromMillis(Date.now() - 60_000)
  }));
  await assertFails(updateDoc(ref(dbFor("caller")), {
    text: "Sneaky", editedAt: serverTimestamp(), senderId: "callee"
  }));
});

test("only the sender can soft-delete, to the exact placeholder", async () => {
  await seedBase();
  await seedMessage();
  const ref = (db) => doc(db, "chats/direct-1/messages/message-1");
  await assertFails(updateDoc(ref(dbFor("callee")), {
    text: "ဖျက်ထားသော message", deletedAt: serverTimestamp(), deletedBy: "callee"
  }));
  // Delete cannot be used as an edit to arbitrary text.
  await assertFails(updateDoc(ref(dbFor("caller")), {
    text: "something else", deletedAt: serverTimestamp(), deletedBy: "caller"
  }));
  await assertFails(updateDoc(ref(dbFor("caller")), {
    text: "ဖျက်ထားသော message", deletedAt: serverTimestamp(), deletedBy: "callee"
  }));
  await assertSucceeds(updateDoc(ref(dbFor("caller")), {
    text: "ဖျက်ထားသော message", deletedAt: serverTimestamp(), deletedBy: "caller"
  }));
  // A deleted message cannot be edited back or deleted again.
  await assertFails(updateDoc(ref(dbFor("caller")), {
    text: "Resurrected", editedAt: serverTimestamp()
  }));
  await assertFails(updateDoc(ref(dbFor("caller")), {
    text: "ဖျက်ထားသော message", deletedAt: serverTimestamp(), deletedBy: "caller"
  }));
});

test("reactions and receipts still work on v0.3.0-shaped messages", async () => {
  await seedBase();
  await seedMessage();
  const db = dbFor("callee");
  await assertSucceeds(updateDoc(doc(db, "chats/direct-1/messages/message-1"), {
    "reactions.callee": "👍",
    seenBy: ["caller", "callee"],
    deliveredTo: ["caller", "callee"]
  }));
});

test("any single emoji reaction allowed, bounded and own-uid only (Task 7)", async () => {
  await seedBase();
  await seedMessage();
  const ref = (db) => doc(db, "chats/direct-1/messages/message-1");
  // Arbitrary emoji beyond the old 8, incl. skin tone and ZWJ sequence.
  await assertSucceeds(updateDoc(ref(dbFor("callee")), {
    "reactions.callee": "🎉"
  }));
  await assertSucceeds(updateDoc(ref(dbFor("callee")), {
    "reactions.callee": "👍🏽"
  }));
  await assertSucceeds(updateDoc(ref(dbFor("callee")), {
    "reactions.callee": "👨‍👩‍👧"
  }));
  // Removal via deleteField and via empty string both allowed.
  await assertSucceeds(updateDoc(ref(dbFor("callee")), {
    "reactions.callee": deleteField()
  }));
  await assertSucceeds(updateDoc(ref(dbFor("callee")), {
    "reactions.callee": ""
  }));
  // Long string, whitespace text, and non-string values denied.
  await assertFails(updateDoc(ref(dbFor("callee")), {
    "reactions.callee": "🎉".repeat(20)
  }));
  await assertFails(updateDoc(ref(dbFor("callee")), {
    "reactions.callee": "hello world"
  }));
  await assertFails(updateDoc(ref(dbFor("callee")), {
    "reactions.callee": 42
  }));
  // Cannot set or clear another member's reaction.
  await assertFails(updateDoc(ref(dbFor("callee")), {
    "reactions.caller": "🎉"
  }));
  await assertFails(updateDoc(ref(dbFor("outsider")), {
    "reactions.outsider": "🎉"
  }));
});

test("storage rules restrict profile photos to jpeg/png/webp (static check)", async () => {
  // CI runs only the Firestore emulator, so storage.rules cannot be
  // exercised here; guard the content-type restriction textually instead.
  const rules = await readFile(new URL("../storage.rules", import.meta.url), "utf8");
  assert.match(rules, /contentType\.matches\('image\/\(jpeg\|png\|webp\)'\)/);
  assert.doesNotMatch(rules, /image\/\.\*/);
});

// ---- v0.5.0 Batch A: group management + presence ----

async function seedGroup(overrides = {}) {
  await seedBase();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await Promise.all([
      setDoc(doc(db, "users/member"), { uid: "member" }),
      setDoc(doc(db, "users/newcomer"), { uid: "newcomer" }),
      setDoc(doc(db, "chats/group-1"), {
        type: "group",
        title: "Family",
        memberIds: ["caller", "callee", "member"],
        createdBy: "caller",
        createdAt: Timestamp.now(),
        lastMessage: "",
        lastMessageAt: Timestamp.now(),
        lastMessageSenderId: "",
        ...overrides
      })
    ]);
  });
}

test("any group member can rename, within title limits, nothing else changes", async () => {
  await seedGroup();
  const ref = (db) => doc(db, "chats/group-1");
  await assertSucceeds(updateDoc(ref(dbFor("member")), { title: "Renamed" }));
  await assertFails(updateDoc(ref(dbFor("outsider")), { title: "Hijack" }));
  await assertFails(updateDoc(ref(dbFor("member")), { title: "" }));
  await assertFails(updateDoc(ref(dbFor("member")), { title: "x".repeat(61) }));
  // Rename cannot smuggle a membership or creator change.
  await assertFails(updateDoc(ref(dbFor("member")), {
    title: "Sneaky", memberIds: ["caller", "callee", "member", "outsider"]
  }));
  await assertFails(updateDoc(ref(dbFor("member")), {
    title: "Sneaky", createdBy: "member"
  }));
});

test("group rename/add/remove/leave do not apply to direct chats", async () => {
  await seedGroup();
  await assertFails(updateDoc(doc(dbFor("caller"), "chats/direct-1"), { title: "Nope" }));
  await assertFails(updateDoc(doc(dbFor("caller"), "chats/direct-1"), {
    memberIds: ["caller", "callee", "member"]
  }));
  await assertFails(updateDoc(doc(dbFor("callee"), "chats/direct-1"), {
    memberIds: ["caller"]
  }));
});

test("any group member can add one existing account, nobody else changes", async () => {
  await seedGroup();
  const ref = (db) => doc(db, "chats/group-1");
  await assertSucceeds(updateDoc(ref(dbFor("member")), {
    memberIds: ["caller", "callee", "member", "newcomer"]
  }));
  await seedGroup();
  // Added uid must exist as a family account.
  await assertFails(updateDoc(ref(dbFor("member")), {
    memberIds: ["caller", "callee", "member", "ghost"]
  }));
  // Two at once, a swap, duplicates, and outsider actors are rejected.
  await assertFails(updateDoc(ref(dbFor("member")), {
    memberIds: ["caller", "callee", "member", "newcomer", "outsider"]
  }));
  await assertFails(updateDoc(ref(dbFor("member")), {
    memberIds: ["caller", "callee", "newcomer"]
  }));
  await assertFails(updateDoc(ref(dbFor("member")), {
    memberIds: ["caller", "callee", "member", "member"]
  }));
  await assertFails(updateDoc(ref(dbFor("outsider")), {
    memberIds: ["caller", "callee", "member", "outsider"]
  }));
  // Add cannot ride along with a rename or creator change.
  await assertFails(updateDoc(ref(dbFor("member")), {
    memberIds: ["caller", "callee", "member", "newcomer"], title: "Sneaky"
  }));
});

test("group add respects the 10-member cap", async () => {
  const ten = ["caller", "callee", "member", "newcomer", "outsider",
    "u5", "u6", "u7", "u8", "u9"];
  await seedGroup({ memberIds: ten });
  await assertFails(updateDoc(doc(dbFor("caller"), "chats/group-1"), {
    memberIds: [...ten, "u10"]
  }));
});

test("only the creator can remove another member", async () => {
  const ref = (db) => doc(db, "chats/group-1");
  const expectFail = async (label, uid, memberIds) => {
    await seedGroup();
    let succeeded = false;
    try { await updateDoc(ref(dbFor(uid)), { memberIds }); succeeded = true; } catch {}
    if (succeeded) {
      const snap = await getDoc(ref(dbFor("caller"))).catch(() => null);
      throw new Error(`REMOVE-CASE ${label} unexpectedly succeeded; state=${JSON.stringify(snap?.data())}`);
    }
  };
  await expectFail("member-removes-creator", "member", ["callee", "member"]);
  // Callee removing "member" keeps callee in the list. (["caller","member"]
  // would be callee leaving, which is allowed and covered below.)
  await expectFail("callee-removes-member", "callee", ["caller", "callee"]);
  await seedGroup();
  await assertSucceeds(updateDoc(ref(dbFor("caller")), {
    memberIds: ["caller", "callee"]
  }));
  // Creator cannot remove themself through the remove branch (use leave),
  // cannot remove two at once, and cannot empty the group.
  await expectFail("creator-removes-self", "caller", ["callee", "member"]);
  await expectFail("creator-removes-two", "caller", ["caller"]);
  await seedGroup({ memberIds: ["caller", "callee"] });
  await assertSucceeds(updateDoc(ref(dbFor("caller")), { memberIds: ["caller"] }));
});

test("a member can leave; creator leave transfers createdBy atomically", async () => {
  await seedGroup();
  const ref = (db) => doc(db, "chats/group-1");
  // Non-creator leave: createdBy untouched.
  await assertSucceeds(updateDoc(ref(dbFor("member")), {
    memberIds: ["caller", "callee"]
  }));
  // Nobody can remove someone else by calling it a leave.
  await seedGroup();
  await assertFails(updateDoc(ref(dbFor("member")), {
    memberIds: ["caller", "member"]
  }));
  // Creator leave without transfer, or transferring to a non-member /
  // to themself, is rejected; transferring to a remaining member works.
  await assertFails(updateDoc(ref(dbFor("caller")), {
    memberIds: ["callee", "member"]
  }));
  await assertFails(updateDoc(ref(dbFor("caller")), {
    memberIds: ["callee", "member"], createdBy: "outsider"
  }));
  await assertFails(updateDoc(ref(dbFor("caller")), {
    memberIds: ["callee", "member"], createdBy: "caller"
  }));
  await assertSucceeds(updateDoc(ref(dbFor("caller")), {
    memberIds: ["callee", "member"], createdBy: "callee"
  }));
  // The last remaining member cannot leave an empty group behind.
  await seedGroup({ memberIds: ["caller"] });
  await assertFails(updateDoc(ref(dbFor("caller")), {
    memberIds: [], createdBy: "callee"
  }));
});

test("group management keeps createdAt and type immutable", async () => {
  await seedGroup();
  const ref = (db) => doc(db, "chats/group-1");
  // Explicitly different from the seeded createdAt (serverTimestamp()
  // could theoretically land in the same millisecond as the seed).
  await assertFails(updateDoc(ref(dbFor("member")), {
    title: "New", createdAt: Timestamp.fromMillis(Date.now() - 60_000)
  }));
  await assertFails(updateDoc(ref(dbFor("member")), {
    title: "New", type: "direct"
  }));
  await assertFails(updateDoc(ref(dbFor("caller")), {
    memberIds: ["caller", "callee"], lastMessage: "spoofed"
  }));
});

test("presence is family-readable, own-write exact-key server-time, own-delete", async () => {
  await seedBase();
  const callerDb = dbFor("caller");
  await assertSucceeds(setDoc(doc(callerDb, "presence/caller"), {
    lastSeenAt: serverTimestamp()
  }));
  await assertSucceeds(updateDoc(doc(callerDb, "presence/caller"), {
    lastSeenAt: serverTimestamp()
  }));
  await assertSucceeds(getDoc(doc(dbFor("callee"), "presence/caller")));
  // Cannot write or delete someone else's presence.
  await assertFails(setDoc(doc(dbFor("callee"), "presence/caller"), {
    lastSeenAt: serverTimestamp()
  }));
  // Exact keys only, and the timestamp must be the server time.
  await assertFails(setDoc(doc(callerDb, "presence/caller"), {
    lastSeenAt: serverTimestamp(), online: true
  }));
  await assertFails(setDoc(doc(callerDb, "presence/caller"), {}));
  await assertFails(setDoc(doc(callerDb, "presence/caller"), {
    lastSeenAt: Timestamp.fromMillis(Date.now() - 60_000)
  }));
  // A signed-in account without a family profile cannot publish presence.
  await assertFails(setDoc(doc(dbFor("stranger"), "presence/stranger"), {
    lastSeenAt: serverTimestamp()
  }));
  await assertFails(getDoc(doc(dbFor("stranger"), "presence/caller")));
  // Owner can delete (hide last-seen); another member cannot.
  await assertFails(deleteDoc(doc(dbFor("callee"), "presence/caller")));
  await assertSucceeds(deleteDoc(doc(callerDb, "presence/caller")));
});

// ---- old photo messages (sending removed v0.7.1) + lastMessageId preview ----

const imageUrlFor = (chatId, uid, messageId) =>
  "https://firebasestorage.googleapis.com/v0/b/chat-a447e.firebasestorage.app/o/"
  + `chats%2F${chatId}%2F${uid}%2F${messageId}.jpg?alt=media&token=test`;

function imagePayload(overrides = {}) {
  return {
    senderId: "caller",
    text: "📷 ဓာတ်ပုံ",
    type: "image",
    createdAt: serverTimestamp(),
    deliveredTo: ["caller"],
    seenBy: ["caller"],
    imageUrl: imageUrlFor("direct-1", "caller", "img1"),
    imagePath: "chats/direct-1/caller/img1.jpg",
    imageWidth: 1280,
    imageHeight: 960,
    ...overrides
  };
}

test("photo message create is denied; text create still allowed (v0.7.1)", async () => {
  await seedBase();
  const db = dbFor("caller");
  const ref = (id) => doc(db, `chats/direct-1/messages/${id}`);
  // Even a perfectly shaped old-style photo payload is now denied.
  await assertFails(setDoc(ref("img1"), imagePayload()));
  await assertFails(setDoc(ref("img2"), imagePayload({
    text: "မွေးနေ့",
    imageUrl: imageUrlFor("direct-1", "caller", "img2"),
    imagePath: "chats/direct-1/caller/img2.jpg"
  })));
  // Text messages may not smuggle image fields.
  await assertFails(setDoc(ref("text-img"), {
    senderId: "caller", text: "hi", type: "text",
    createdAt: serverTimestamp(), deliveredTo: ["caller"], seenBy: ["caller"],
    imageUrl: imageUrlFor("direct-1", "caller", "text-img"),
    imagePath: "chats/direct-1/caller/text-img.jpg",
    imageWidth: 10, imageHeight: 10
  }));
  // Plain text still works.
  await assertSucceeds(setDoc(ref("text-1"), {
    senderId: "caller", text: "မင်္ဂလာပါ", type: "text",
    createdAt: serverTimestamp(), deliveredTo: ["caller"], seenBy: ["caller"]
  }));
});

test("chat create accepts empty lastMessageId, rejects a spoofed one, old shape still works", async () => {
  await seedBase();
  const db = dbFor("caller");
  await assertSucceeds(setDoc(doc(db, "chats/with-id"),
    chatPayload({ lastMessageId: "" })));
  await assertFails(setDoc(doc(db, "chats/spoof-id"),
    chatPayload({ lastMessageId: "some-message" })));
  await assertSucceeds(setDoc(doc(db, "chats/old-shape"), chatPayload()));
});

async function seedPreviewChat(overrides = {}) {
  await seedBase();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await setDoc(doc(db, "chats/direct-1"), {
      type: "direct",
      memberIds: ["caller", "callee"],
      createdBy: "caller",
      createdAt: Timestamp.now(),
      lastMessage: "old text",
      lastMessageAt: Timestamp.fromMillis(Date.now() - 60_000),
      lastMessageSenderId: "caller",
      lastMessageId: "message-1",
      ...overrides
    });
    await setDoc(doc(db, "chats/direct-1/messages/message-1"), {
      senderId: "caller", text: "old text", type: "text",
      createdAt: Timestamp.now(),
      deliveredTo: ["caller"], seenBy: ["caller"]
    });
  });
}

test("send batch sets lastMessageId only for the sender's matching message", async () => {
  await seedPreviewChat();
  const db = dbFor("caller");
  const sendBatch = (messageId, preview, previewId) => {
    const batch = writeBatch(db);
    batch.set(doc(db, `chats/direct-1/messages/${messageId}`), {
      senderId: "caller", text: "hello", type: "text",
      createdAt: serverTimestamp(),
      deliveredTo: ["caller"], seenBy: ["caller"]
    });
    batch.update(doc(db, "chats/direct-1"), {
      lastMessage: preview,
      lastMessageAt: serverTimestamp(),
      lastMessageSenderId: "caller",
      lastMessageId: previewId
    });
    return batch.commit();
  };
  await assertSucceeds(sendBatch("msg-ok", "hello", "msg-ok"));
  // Preview text does not match the message it points at.
  await assertFails(sendBatch("msg-bad-text", "spoofed", "msg-bad-text"));
  // Preview points at a message that does not exist.
  await assertFails(sendBatch("msg-bad-id", "hello", "no-such-message"));
  // Old client: preview update without touching lastMessageId.
  await assertSucceeds(updateDoc(doc(db, "chats/direct-1"), {
    lastMessage: "from old client",
    lastMessageAt: serverTimestamp(),
    lastMessageSenderId: "caller"
  }));
  // Call preview clears the id.
  await assertSucceeds(updateDoc(doc(db, "chats/direct-1"), {
    lastMessage: "📞 အသံ ခေါ်ဆိုမှု",
    lastMessageAt: serverTimestamp(),
    lastMessageSenderId: "caller",
    lastMessageId: ""
  }));
});

test("edit/delete correct the preview only when lastMessageId matches", async () => {
  await seedPreviewChat();
  const db = dbFor("caller");
  const chatRef = doc(db, "chats/direct-1");
  const before = (await getDoc(chatRef)).data();
  // Edit transaction: message + preview, lastMessageAt untouched.
  await assertSucceeds(runTransaction(db, async (tx) => {
    const chat = await tx.get(chatRef);
    assert.equal(chat.data().lastMessageId, "message-1");
    tx.update(doc(db, "chats/direct-1/messages/message-1"), {
      text: "edited text", editedAt: serverTimestamp()
    });
    tx.update(chatRef, { lastMessage: "edited text" });
  }));
  const afterEdit = (await getDoc(chatRef)).data();
  assert.equal(afterEdit.lastMessage, "edited text");
  assert.equal(afterEdit.lastMessageAt.toMillis(), before.lastMessageAt.toMillis());
  // Standalone preview rewrite to arbitrary text is denied.
  await assertFails(updateDoc(chatRef, { lastMessage: "spoofed preview" }));
  // The other member cannot correct someone else's preview.
  await assertFails(updateDoc(doc(dbFor("callee"), "chats/direct-1"),
    { lastMessage: "edited text" }));
  // Delete transaction: placeholder in both places.
  await assertSucceeds(runTransaction(db, async (tx) => {
    await tx.get(chatRef);
    tx.update(doc(db, "chats/direct-1/messages/message-1"), {
      text: "ဖျက်ထားသော message",
      deletedAt: serverTimestamp(),
      deletedBy: "caller"
    });
    tx.update(chatRef, { lastMessage: "ဖျက်ထားသော message" });
  }));
  assert.equal((await getDoc(chatRef)).data().lastMessage, "ဖျက်ထားသော message");
});

test("photo caption edit corrects the prefixed preview; legacy chat without lastMessageId edits fine", async () => {
  await seedPreviewChat({
    lastMessage: "📷 old caption",
    lastMessageId: "img1"
  });
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "chats/direct-1/messages/img1"), {
      senderId: "caller", text: "old caption", type: "image",
      createdAt: Timestamp.now(),
      deliveredTo: ["caller"], seenBy: ["caller"],
      imageUrl: imageUrlFor("direct-1", "caller", "img1"),
      imagePath: "chats/direct-1/caller/img1.jpg",
      imageWidth: 1280, imageHeight: 960
    });
  });
  const db = dbFor("caller");
  await assertSucceeds(runTransaction(db, async (tx) => {
    await tx.get(doc(db, "chats/direct-1"));
    tx.update(doc(db, "chats/direct-1/messages/img1"), {
      text: "new caption", editedAt: serverTimestamp()
    });
    tx.update(doc(db, "chats/direct-1"), { lastMessage: "📷 new caption" });
  }));
  // Legacy chat doc (seedBase shape, no preview fields): plain edit works.
  await seedBase();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await setDoc(doc(context.firestore(), "chats/direct-1/messages/legacy-1"), {
      senderId: "caller", text: "legacy", type: "text",
      createdAt: Timestamp.now(),
      deliveredTo: ["caller"], seenBy: ["caller"]
    });
  });
  await assertSucceeds(updateDoc(
    doc(dbFor("caller"), "chats/direct-1/messages/legacy-1"),
    { text: "legacy edited", editedAt: serverTimestamp() }));
});

test("storage rules: old chat photos member-read + owner-delete, writes blocked; profile writes kept (static check)", async () => {
  // CI runs only the Firestore emulator, so storage.rules is guarded
  // textually (same approach as the profile-photo static check).
  const rules = await readFile(new URL("../storage.rules", import.meta.url), "utf8");
  assert.match(rules, /match \/chats\/\{chatId\}\/\{uid\}\/\{fileName\}/);
  assert.match(rules, /request\.auth\.uid in firestore\.get\(/);
  assert.match(rules, /allow create, update: if false;/);
  assert.match(rules, /allow delete: if request\.auth != null && request\.auth\.uid == uid;/);
  // Profile photo upload path is untouched.
  assert.match(rules, /match \/users\/\{uid\}\/profile\.jpg/);
  assert.match(rules, /request\.resource\.size < 5 \* 1024 \* 1024/);
});
