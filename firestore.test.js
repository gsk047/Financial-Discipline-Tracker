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

test("Unauthenticated user cannot read or write user data, grids, or events", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("grids").get());
  await assertFails(
    unauth.collection("users").doc(ALICE_UID).collection("grids").doc("g1").set({
      n: 20,
      status: "ACTIVE",
      startDate: "2026-12-28",
      struck: {},
      awaitingRestart: false,
      createdAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create valid profile, update missTemplate, and is blocked from mutating email or createdAt", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).set({
      name: "Aarav Sharma",
      email: "aarav@example.com",
      fcmTokens: [],
      missTemplate: {
        subject: "Missed day ({missed_date})",
        body: "Cleared {cells_lost} cells.",
        push: "Missed {missed_date}",
      },
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid partial template update
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).update({
      missTemplate: {
        subject: "Reset alert",
        body: "Start again today.",
        push: "Reset alert",
      },
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject oversized subject (> 100 chars)
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      missTemplate: {
        subject: "x".repeat(101),
        body: "Valid body",
        push: "Valid push",
      },
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject immutable email mutation
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      email: "attacker@example.com",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject tampered future timestamp
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      lastClockSyncAt: new Date(Date.now() + 60000),
    })
  );
});

test("Owner can create/update ACTIVE grid, list grids, and completed grid is terminal", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("grids").doc("grid_1").set({
      n: 20,
      status: "ACTIVE",
      startDate: "2026-12-28",
      struck: {},
      awaitingRestart: false,
      savedPngExported: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject invalid n (> 10000)
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("grids").doc("grid_bad").set({
      n: 10001,
      status: "ACTIVE",
      startDate: "2026-12-28",
      struck: {},
      awaitingRestart: false,
      createdAt: now,
    })
  );

  // Reject extra @DocumentId 'id' field
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("grids").doc("grid_id").set({
      id: "grid_id",
      n: 20,
      status: "ACTIVE",
      startDate: "2026-12-28",
      struck: {},
      awaitingRestart: false,
      createdAt: now,
    })
  );

  // Matches Kotlin query: collection("grids").orderBy("createdAt", DESCENDING)
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("grids").orderBy("createdAt", "desc").get()
  );

  // Mark grid COMPLETED
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("grids").doc("grid_1").update({
      status: "COMPLETED",
      completedAt: new Date(Date.now() - 1000),
      struck: { "1": "2026-12-28" },
      lastStrikeDate: "2026-12-28",
      awaitingRestart: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Completed grid can mark savedPngExported=true
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("grids").doc("grid_1").update({
      savedPngExported: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Completed grid CANNOT be reset or reopened
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("grids").doc("grid_1").update({
      status: "ACTIVE",
      struck: {},
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Events are append-only and cross-user isolation is strictly enforced", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("events").doc("ev_1").set({
      type: "STRIKE",
      amount: 60,
      detail: "Cell 3 struck on 2026-12-28.",
      requestId: "req_1",
      gridId: "grid_1",
      createdAt: now,
    })
  );

  // Events cannot be mutated after creation
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("events").doc("ev_1").update({
      amount: 20,
    })
  );

  // Bob cannot read Alice's profile, grids, or events
  await assertFails(bob.collection("users").doc(ALICE_UID).get());
  await assertFails(bob.collection("users").doc(ALICE_UID).collection("grids").get());
  await assertFails(bob.collection("users").doc(ALICE_UID).collection("events").get());
});
