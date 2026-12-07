const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_dev_01";
const BOB_UID = "bob_dev_02";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 5000) {
  return new Date(Date.now() - offsetMs);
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

async function seedAliceProject(projectId = "proj_1") {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    const ts = pastDate(10000);
    await db.doc(`users/${ALICE_UID}/projects/${projectId}`).set({
      userId: ALICE_UID,
      name: "Expense Tracker",
      description: "Mobile finance app",
      platformType: "ANDROID_APP",
      techStack: "Kotlin, Compose, HTML5",
      memorySummary: "Single-activity mobile app with dark theme.",
      architectureRules: "Use clean modular functions.",
      estimatedFullTokens: 3200,
      compressedMemoryTokens: 420,
      fileCount: 2,
      createdAt: ts,
      updatedAt: ts,
    });
  });
}

test("Unauthenticated users cannot read or write any VibeCode OS collection", async () => {
  await seedAliceProject("proj_1");
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  await assertFails(unauthDb.doc(`users/${ALICE_UID}`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/projects`).get());
  await assertFails(unauthDb.doc(`users/${ALICE_UID}/projects/proj_1`).get());
  await assertFails(
    unauthDb.doc(`users/${ALICE_UID}/projects/proj_2`).set({
      userId: ALICE_UID,
      name: "Hack",
      description: "",
      platformType: "WEB_PWA",
      techStack: "JS",
      memorySummary: "",
      architectureRules: "",
      estimatedFullTokens: 0,
      compressedMemoryTokens: 0,
      fileCount: 0,
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
});

test("UserProfile: owner can create and update allowed fields; ghost fields and cross-user reads fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastDate(10000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}`).set({
      userId: ALICE_UID,
      displayName: "Alice Dev",
      email: "alice@example.com",
      preferredModel: "gemini-4-hydrogen",
      tokensSavedTotal: 0,
      tokensUsedTotal: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Partial update: token metrics
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}`).update({
      tokensSavedTotal: 1450,
      tokensUsedTotal: 320,
      updatedAt: pastDate(1000),
    })
  );

  // Reject cross-user read/write
  await assertFails(bobDb.doc(`users/${ALICE_UID}`).get());
  await assertFails(bobDb.collection("users").get());

  // Reject shadow/ghost field injection
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}`).update({
      isAdmin: true,
      updatedAt: pastDate(500),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}`).update({
      displayName: "Future Alice",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("DevProject: owner create, list, action-scoped updates succeed; cross-user & bad payloads fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastDate(10000);

  // Mirror Kotlin ProjectRepository create payload (no @DocumentId id key)
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/projects/proj_alpha`).set({
      userId: ALICE_UID,
      name: "Vibe Notes",
      description: "Offline notes app",
      platformType: "ANDROID_APP",
      techStack: "Kotlin, Compose, WebView",
      memorySummary: "Initial scaffold",
      architectureRules: "Keep token footprint low.",
      estimatedFullTokens: 1500,
      compressedMemoryTokens: 200,
      fileCount: 3,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Mirror Kotlin list query on user-scoped subcollection
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/projects`).get());

  // Action: update GitHub Actions binding
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/projects/proj_alpha`).update({
      githubOwner: "alice-gh",
      githubRepo: "vibe-notes",
      githubBranch: "main",
      updatedAt: pastDate(2000),
    })
  );

  // Action: update compressed context memory metrics
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/projects/proj_alpha`).update({
      memorySummary: "Updated compact summary of 3 files.",
      architectureRules: "Dark obsidian theme + Compose M3.",
      estimatedFullTokens: 2100,
      compressedMemoryTokens: 260,
      fileCount: 3,
      updatedAt: pastDate(1000),
    })
  );

  // Reject immutable createdAt modification
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/projects/proj_alpha`).update({
      createdAt: pastDate(500),
      updatedAt: pastDate(500),
    })
  );

  // Reject @DocumentId 'id' leakage in create payload
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/projects/proj_bad`).set({
      id: "proj_bad",
      userId: ALICE_UID,
      name: "Bad",
      description: "",
      platformType: "ANDROID_APP",
      techStack: "",
      memorySummary: "",
      architectureRules: "",
      estimatedFullTokens: 0,
      compressedMemoryTokens: 0,
      fileCount: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reject Bob reading or modifying Alice's projects
  await assertFails(bobDb.collection(`users/${ALICE_UID}/projects`).get());
  await assertFails(bobDb.doc(`users/${ALICE_UID}/projects/proj_alpha`).get());
  await assertFails(
    bobDb.doc(`users/${ALICE_UID}/projects/proj_alpha`).update({
      name: "Hijacked",
      updatedAt: pastDate(500),
    })
  );
});

test("ProjectFile, ContextMemoryItem, AgentMessage: parent gate, ownership & partial updates enforced", async () => {
  await seedAliceProject("proj_1");
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastDate(8000);

  // ProjectFile create & update
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/projects/proj_1/files/file_index`).set({
      userId: ALICE_UID,
      projectId: "proj_1",
      path: "index.html",
      language: "html",
      content: "<h1>Hello VibeCode</h1>",
      summary: "Main entry UI screen",
      tokenEstimate: 12,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/projects/proj_1/files/file_index`).update({
      content: "<h1>Hello VibeCode v2</h1>",
      summary: "Updated entry UI screen",
      tokenEstimate: 14,
      updatedAt: pastDate(1000),
    })
  );

  // Orphaned file (missing parent project) must fail
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/projects/nonexistent_proj/files/file_orphan`).set({
      userId: ALICE_UID,
      projectId: "nonexistent_proj",
      path: "orphan.kt",
      language: "kotlin",
      content: "",
      summary: "",
      tokenEstimate: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // ContextMemoryItem create & pin toggle
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/projects/proj_1/memories/mem_1`).set({
      userId: ALICE_UID,
      projectId: "proj_1",
      category: "ARCHITECTURE",
      title: "State Pattern",
      fact: "Use unidirectional StateFlow with immutable UI state.",
      pinned: true,
      tokenCost: 14,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/projects/proj_1/memories/mem_1`).update({
      pinned: false,
      updatedAt: pastDate(1000),
    })
  );

  // AgentMessage create & appliedFilePath update
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/projects/proj_1/messages/msg_1`).set({
      userId: ALICE_UID,
      projectId: "proj_1",
      role: "ASSISTANT",
      agentRole: "MOBILE_DEV",
      mode: "AGENT",
      content: "Created live mobile app starter.",
      modelUsed: "gemini-4-hydrogen",
      tokensUsed: 420,
      tokensSaved: 2780,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/projects/proj_1/messages/msg_1`).update({
      appliedFilePath: "index.html",
      updatedAt: pastDate(500),
    })
  );

  // List subcollections as owner succeeds; cross-user fails
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/projects/proj_1/files`).get());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/projects/proj_1/memories`).get());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/projects/proj_1/messages`).get());

  await assertFails(bobDb.collection(`users/${ALICE_UID}/projects/proj_1/files`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/projects/proj_1/memories`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/projects/proj_1/messages`).get());
});
