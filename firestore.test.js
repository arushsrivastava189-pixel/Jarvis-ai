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

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user: cannot read or write tasks", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("tasks").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("tasks").doc("task_1").set({
      userId: ALICE_UID,
      title: "Unauthorized task",
      notes: "",
      priority: "NORMAL",
      category: "GENERAL",
      completed: false,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner: valid create, list, toggle completion, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const tasksCol = aliceDb.collection("users").doc(ALICE_UID).collection("tasks");

  await assertSucceeds(
    tasksCol.doc("task_1").set({
      userId: ALICE_UID,
      title: "Deploy HUD overlay",
      notes: "Ensure mic permission is granted",
      priority: "HIGH",
      category: "WORK",
      completed: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(tasksCol.get());

  await assertSucceeds(
    tasksCol.doc("task_1").update({
      completed: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(tasksCol.doc("task_1").delete());
});

test("Owner: shadow fields, invalid priority, @DocumentId id field, and createdAt tampering fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const tasksCol = aliceDb.collection("users").doc(ALICE_UID).collection("tasks");

  await assertFails(
    tasksCol.doc("task_id_leak").set({
      id: "task_id_leak",
      userId: ALICE_UID,
      title: "Should fail",
      notes: "",
      priority: "NORMAL",
      category: "GENERAL",
      completed: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    tasksCol.doc("task_bad_prio").set({
      userId: ALICE_UID,
      title: "Invalid priority",
      notes: "",
      priority: "ULTRA",
      category: "GENERAL",
      completed: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    tasksCol.doc("task_immutable").set({
      userId: ALICE_UID,
      title: "Immutable check",
      notes: "",
      priority: "LOW",
      category: "PERSONAL",
      completed: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    tasksCol.doc("task_immutable").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Cross-user isolation: Bob cannot read, modify, or delete Alice's tasks", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(ALICE_UID).collection("tasks").doc("alice_task").set({
      userId: ALICE_UID,
      title: "Secret mission",
      notes: "",
      priority: "CRITICAL",
      category: "WORK",
      completed: false,
      createdAt: new Date(Date.now() - 5000),
      updatedAt: new Date(Date.now() - 5000),
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceTasksForBob = bobDb.collection("users").doc(ALICE_UID).collection("tasks");

  await assertFails(aliceTasksForBob.get());
  await assertFails(aliceTasksForBob.doc("alice_task").get());
  await assertFails(
    aliceTasksForBob.doc("alice_task").update({
      completed: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(aliceTasksForBob.doc("alice_task").delete());
});
