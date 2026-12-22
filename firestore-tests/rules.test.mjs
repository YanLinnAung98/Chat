import test, { after, before } from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment
} from "@firebase/rules-unit-testing";
import {
  doc,
  getDoc,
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

test("storage rules restrict profile photos to jpeg/png/webp (static check)", async () => {
  // CI runs only the Firestore emulator, so storage.rules cannot be
  // exercised here; guard the content-type restriction textually instead.
  const rules = await readFile(new URL("../storage.rules", import.meta.url), "utf8");
  assert.match(rules, /contentType\.matches\('image\/\(jpeg\|png\|webp\)'\)/);
  assert.doesNotMatch(rules, /image\/\.\*/);
});
