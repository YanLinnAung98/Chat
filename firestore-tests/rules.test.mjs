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
