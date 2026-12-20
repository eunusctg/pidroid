const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write notes or AI history", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(db.collection(`users/${ALICE_UID}/notes`).get());
  await assertFails(db.collection(`users/${ALICE_UID}/ai_history`).get());
  await assertFails(
    db.doc(`users/${ALICE_UID}/notes/note_1`).set({
      userId: ALICE_UID,
      title: "Unauth note",
      body: "blocked",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    db.doc(`users/${ALICE_UID}/ai_history/entry_1`).set({
      userId: ALICE_UID,
      prompt: "hi",
      response: "blocked",
      model: "gemini-4-hydrogen",
      createdAt: now,
    })
  );
});

test("Owner can create, list, get, partially update, and delete notes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);
  const ref = aliceDb.doc(`users/${ALICE_UID}/notes/note_1`);

  // Kotlin payload omits @DocumentId `id`
  await assertSucceeds(
    ref.set({
      userId: ALICE_UID,
      title: "Discourse port",
      body: "Runs on 8094 via Caddy reverse proxy.",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(ref.get());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/notes`).get());

  // Partial update preserves userId and createdAt
  await assertSucceeds(
    ref.update({
      title: "Discourse & MyBB",
      body: "Discourse 8094, MyBB 8087",
      updatedAt: updated,
    })
  );

  // Immutable createdAt mutation rejected
  await assertFails(
    ref.update({
      createdAt: updated,
      updatedAt: updated,
    })
  );

  // Extra ghost field rejected
  await assertFails(
    ref.update({
      title: "Hijack",
      isAdmin: true,
      updatedAt: updated,
    })
  );

  // `@DocumentId` id field rejected on create
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/notes/note_2`).set({
      id: "note_2",
      userId: ALICE_UID,
      title: "Bad payload",
      body: "Has id field",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/notes/note_3`).set({
      userId: ALICE_UID,
      title: "Future",
      body: "Tampered clock",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Oversized title rejected
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/notes/note_4`).set({
      userId: ALICE_UID,
      title: "a".repeat(121),
      body: "Too long",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(ref.delete());
});

test("Cross-user access is denied for notes and AI history", async () => {
  const created = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc(`users/${BOB_UID}/notes/bob_note`).set({
      userId: BOB_UID,
      title: "Bob server",
      body: "secret",
      createdAt: created,
      updatedAt: created,
    });
    await db.doc(`users/${BOB_UID}/ai_history/bob_ai`).set({
      userId: BOB_UID,
      prompt: "How to secure SSH?",
      response: "Use keys.",
      model: "gemini-4-hydrogen",
      createdAt: created,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.doc(`users/${BOB_UID}/notes/bob_note`).get());
  await assertFails(aliceDb.collection(`users/${BOB_UID}/notes`).get());
  await assertFails(
    aliceDb.doc(`users/${BOB_UID}/notes/bob_note`).update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceDb.doc(`users/${BOB_UID}/notes/bob_note`).delete());
  await assertFails(aliceDb.doc(`users/${BOB_UID}/ai_history/bob_ai`).get());
  await assertFails(aliceDb.collection(`users/${BOB_UID}/ai_history`).get());
  await assertFails(aliceDb.doc(`users/${BOB_UID}/ai_history/bob_ai`).delete());
});

test("Owner can create, list, and delete AI history entries, but updates are denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const ref = aliceDb.doc(`users/${ALICE_UID}/ai_history/entry_1`);

  await assertSucceeds(
    ref.set({
      userId: ALICE_UID,
      prompt: "Best lightweight wiki?",
      response: "DokuWiki runs on PHP + flat files with minimal RAM.",
      model: "gemini-4-hydrogen",
      createdAt: created,
    })
  );
  await assertSucceeds(ref.get());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/ai_history`).get());

  // Spoofed userId rejected
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/ai_history/entry_2`).set({
      userId: BOB_UID,
      prompt: "Spoof",
      response: "Denied",
      model: "gemini-4-hydrogen",
      createdAt: created,
    })
  );

  // Updates are immutable
  await assertFails(ref.update({ response: "Tampered" }));

  // Owner can delete
  await assertSucceeds(ref.delete());
});

test("Default-deny blocks arbitrary collections", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.doc("public/config").get());
  await assertFails(aliceDb.doc("public/config").set({ a: 1 }));
});
