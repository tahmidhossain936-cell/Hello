const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_1001";
const BOB_UID = "bob_uid_2002";
const EVE_UID = "eve_uid_3003";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(msOffset = 2000) {
  return new Date(Date.now() - msOffset);
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("usernames").get());
  await assertFails(unauth.collection("privateChats").get());
  await assertFails(unauth.collection("groups").get());
  await assertFails(unauth.collection("calls").get());
  await assertFails(unauth.collection("transfers").get());
  await assertFails(unauth.collection("statuses").get());
});

test("User profile & PII isolation: owner can write/read private info; others blocked from PII", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice Rahman",
      username: "alice_r",
      about: "Available",
      online: true,
      publicIdentityKey: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtestkey1234567890",
      lastSeen: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("private")
      .doc("info")
      .set({
        uid: ALICE_UID,
        phoneNumber: "+8801711000000",
        email: "alice@example.com",
        privacyLastSeen: "EVERYONE",
        privacyPhoto: "EVERYONE",
        privacyAbout: "EVERYONE",
        readReceiptsEnabled: true,
        updatedAt: now,
      })
  );

  // Bob can get Alice's public profile directly by UID, cannot list all users, and cannot read private info
  await assertSucceeds(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").get());
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("private")
      .doc("info")
      .get()
  );

  // Shadow update with ghost field must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      about: "Updated",
      isVerified: true,
      updatedAt: pastDate(500),
    })
  );
});

test("Username directory search works when signed in and blocks hijacking", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    aliceDb.collection("usernames").doc("alice_r").set({
      uid: ALICE_UID,
      username: "alice_r",
      displayName: "Alice Rahman",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    bobDb
      .collection("usernames")
      .where("username", ">=", "alice")
      .where("username", "<=", "alice\uf8ff")
      .limit(20)
      .get()
  );

  await assertFails(
    bobDb.collection("usernames").doc("alice_r").update({
      displayName: "Hijacked",
      updatedAt: pastDate(500),
    })
  );
});

test("Private chat & E2EE messages enforce membership, sender integrity, and tiered updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const now = pastDate(5000);
  const chatId = `${ALICE_UID}_${BOB_UID}`;

  await assertSucceeds(
    aliceDb.collection("privateChats").doc(chatId).set({
      memberUids: [ALICE_UID, BOB_UID],
      createdBy: ALICE_UID,
      lastMessagePreview: "",
      lastMessageSenderId: ALICE_UID,
      lastMessageType: "TEXT",
      lastMessageAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb
      .collection("privateChats")
      .doc(chatId)
      .collection("messages")
      .doc("msg_1")
      .set({
        senderId: ALICE_UID,
        memberUids: [ALICE_UID, BOB_UID],
        ciphertext: "YmFzZTY0Y2lwaGVydGV4dA==",
        iv: "MTIzNDU2Nzg5MDEy",
        senderPublicKey: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtestkey1234567890",
        encrypted: true,
        messageType: "TEXT",
        forwarded: false,
        edited: false,
        deleted: false,
        status: "SENT",
        createdAt: now,
        updatedAt: now,
      })
  );

  // Filtered query succeeds for Bob; unfiltered fails; Eve is denied
  await assertSucceeds(
    bobDb
      .collection("privateChats")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  await assertSucceeds(
    bobDb
      .collection("privateChats")
      .doc(chatId)
      .collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .orderBy("createdAt")
      .get()
  );
  await assertFails(eveDb.collection("privateChats").doc(chatId).get());
  await assertFails(
    eveDb
      .collection("privateChats")
      .doc(chatId)
      .collection("messages")
      .doc("msg_1")
      .get()
  );

  // Bob can mark READ or react, but cannot edit Alice's ciphertext
  await assertSucceeds(
    bobDb
      .collection("privateChats")
      .doc(chatId)
      .collection("messages")
      .doc("msg_1")
      .update({
        status: "READ",
        reactions: { [BOB_UID]: "👍" },
        updatedAt: pastDate(500),
      })
  );
  await assertFails(
    bobDb
      .collection("privateChats")
      .doc(chatId)
      .collection("messages")
      .doc("msg_1")
      .update({
        ciphertext: "tampered",
        updatedAt: pastDate(500),
      })
  );
});

test("Group permissions enforce admin-only messaging and block non-members", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const now = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("groups").doc("grp_1").set({
      name: "Core Team",
      description: "Engineering",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      adminUids: [ALICE_UID],
      inviteCode: "HELLO123",
      adminOnlyMessaging: true,
      adminOnlyEditInfo: true,
      allowMemberInvites: false,
      lastMessagePreview: "Group created",
      lastMessageSenderName: "Alice",
      lastMessageAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Non-admin Bob cannot send message when adminOnlyMessaging == true
  await assertFails(
    bobDb
      .collection("groups")
      .doc("grp_1")
      .collection("messages")
      .doc("gmsg_1")
      .set({
        groupId: "grp_1",
        senderId: BOB_UID,
        senderName: "Bob",
        memberUids: [ALICE_UID, BOB_UID],
        ciphertext: "Hi",
        iv: "",
        encrypted: false,
        messageType: "TEXT",
        forwarded: false,
        edited: false,
        deleted: false,
        readByUids: [BOB_UID],
        createdAt: pastDate(500),
        updatedAt: pastDate(500),
      })
  );

  // Admin Alice can send message
  await assertSucceeds(
    aliceDb
      .collection("groups")
      .doc("grp_1")
      .collection("messages")
      .doc("gmsg_2")
      .set({
        groupId: "grp_1",
        senderId: ALICE_UID,
        senderName: "Alice",
        memberUids: [ALICE_UID, BOB_UID],
        ciphertext: "Welcome to Core Team",
        iv: "",
        encrypted: false,
        messageType: "TEXT",
        forwarded: false,
        edited: false,
        deleted: false,
        readByUids: [ALICE_UID],
        createdAt: pastDate(500),
        updatedAt: pastDate(500),
      })
  );

  await assertFails(eveDb.collection("groups").doc("grp_1").get());
});

test("Calls & P2P transfers enforce participant isolation and terminal state locks", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const now = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("calls").doc("call_1").set({
      callerId: ALICE_UID,
      callerName: "Alice",
      receiverId: BOB_UID,
      receiverName: "Bob",
      memberUids: [ALICE_UID, BOB_UID],
      callType: "VIDEO",
      state: "RINGING",
      offerSdp: "v=0...",
      durationSeconds: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(eveDb.collection("calls").doc("call_1").get());

  await assertSucceeds(
    bobDb.collection("calls").doc("call_1").update({
      state: "ENDED",
      durationSeconds: 42,
      updatedAt: pastDate(500),
    })
  );

  // Terminal state lock: once ENDED, further updates must fail
  await assertFails(
    aliceDb.collection("calls").doc("call_1").update({
      state: "ACTIVE",
      updatedAt: pastDate(200),
    })
  );

  await assertSucceeds(
    aliceDb.collection("transfers").doc("tr_1").set({
      chatId: `${ALICE_UID}_${BOB_UID}`,
      senderId: ALICE_UID,
      receiverId: BOB_UID,
      memberUids: [ALICE_UID, BOB_UID],
      fileName: "report.pdf",
      mimeType: "application/pdf",
      fileSize: 204800,
      sha256: "abc123",
      transferType: "FILE",
      status: "OFFERED",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(eveDb.collection("transfers").doc("tr_1").get());
});
