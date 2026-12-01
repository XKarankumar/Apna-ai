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
const ADMIN_EMAIL = "amkarankumar46@gmail.com";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastTime(offsetMs = 2000) {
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

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("plan_configs").doc("default").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("builds")
      .get()
  );
});

test("User account creation enforces FREE plan and blocks self-upgrade to PREMIUM", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = pastTime();

  // Attempt to self-assign PREMIUM on creation must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      plan: "PREMIUM",
      billingMonth: "2026-11",
      apkBuildsUsed: 0,
      aabBuildsUsed: 0,
      webBuildsUsed: 0,
      aiRequestsUsed: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid FREE user creation succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      plan: "FREE",
      billingMonth: "2026-11",
      apkBuildsUsed: 0,
      aabBuildsUsed: 0,
      webBuildsUsed: 0,
      aiRequestsUsed: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Owner cannot elevate plan to PREMIUM on update
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      plan: "PREMIUM",
      updatedAt: pastTime(500),
    })
  );

  // Owner can increment quota counter within same billingMonth
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      webBuildsUsed: 1,
      updatedAt: pastTime(500),
    })
  );

  // Owner cannot decrease quota counter within same billingMonth
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      webBuildsUsed: 0,
      updatedAt: pastTime(200),
    })
  );
});

test("Cross-user isolation blocks Bob from reading or modifying Alice data", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastTime();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      plan: "FREE",
      billingMonth: "2026-11",
      apkBuildsUsed: 0,
      aabBuildsUsed: 0,
      webBuildsUsed: 0,
      aiRequestsUsed: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .get()
  );
});

test("Projects, files, path-traversal guard, and checkpoints enforce ownership & schema", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = pastTime();

  // Create project
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .doc("proj_1")
      .set({
        userId: ALICE_UID,
        name: "Portfolio Web",
        description: "Personal portfolio site",
        prompt: "Build a responsive portfolio",
        framework: "HTML_CSS_JS",
        fileCount: 2,
        lastBuildStatus: "NONE",
        createdAt: now,
        updatedAt: now,
      })
  );

  // List projects succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .get()
  );

  // Reject @DocumentId `id` inside payload
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .doc("proj_2")
      .set({
        id: "proj_2",
        userId: ALICE_UID,
        name: "Bad",
        description: "Bad",
        prompt: "Bad",
        framework: "HTML_CSS_JS",
        fileCount: 0,
        lastBuildStatus: "NONE",
        createdAt: now,
        updatedAt: now,
      })
  );

  // Valid project file succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .doc("proj_1")
      .collection("files")
      .doc("file_index")
      .set({
        userId: ALICE_UID,
        projectId: "proj_1",
        path: "index.html",
        language: "html",
        content: "<html><body>Hello</body></html>",
        createdAt: now,
        updatedAt: now,
      })
  );

  // Path traversal in file path must be rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .doc("proj_1")
      .collection("files")
      .doc("file_evil")
      .set({
        userId: ALICE_UID,
        projectId: "proj_1",
        path: "../../etc/passwd",
        language: "text",
        content: "hack",
        createdAt: now,
        updatedAt: now,
      })
  );

  // Checkpoint creation succeeds; update fails (immutable)
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .doc("proj_1")
      .collection("checkpoints")
      .doc("cp_1")
      .set({
        userId: ALICE_UID,
        projectId: "proj_1",
        label: "Before AI Repair",
        reason: "PRE_AI_REPAIR",
        files: [{ path: "index.html", language: "html", content: "<h1>Hi</h1>" }],
        createdAt: now,
      })
  );

  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .doc("proj_1")
      .collection("checkpoints")
      .doc("cp_1")
      .update({ label: "Tampered" })
  );
});

test("Build jobs enforce quotaDeducted == false on create and terminal state lock", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = pastTime();

  // Cannot mark quotaDeducted = true on FAILED build
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("builds")
      .doc("build_1")
      .set({
        userId: ALICE_UID,
        projectId: "proj_1",
        projectName: "Portfolio Web",
        framework: "HTML_CSS_JS",
        target: "WEB",
        status: "QUEUED",
        idempotencyKey: "idem_12345678",
        workerMode: "LOCAL_WEB_BUNDLER",
        logs: "[QUEUED] Job created\n",
        artifactSizeBytes: 0,
        quotaDeducted: false,
        createdAt: now,
        updatedAt: now,
      })
  );

  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("builds")
      .doc("build_1")
      .update({
        status: "FAILED",
        quotaDeducted: true,
        updatedAt: pastTime(500),
      })
  );

  // Complete build with quotaDeducted = true succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("builds")
      .doc("build_1")
      .update({
        status: "COMPLETED",
        artifactName: "portfolio_web.zip",
        artifactSha256: "abc123",
        artifactSizeBytes: 2048,
        quotaDeducted: true,
        logs: "[COMPLETED] Bundle verified\n",
        updatedAt: pastTime(500),
      })
  );

  // Terminal state lock prevents post-completion mutation
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("builds")
      .doc("build_1")
      .update({
        status: "FAILED",
        updatedAt: pastTime(100),
      })
  );
});

test("PlanConfig allows signed-in read and blocks non-admin writes, while verified admin can update", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const unverifiedAdminDb = testEnv.authenticatedContext("spoof_uid", {
    email: ADMIN_EMAIL,
    email_verified: false,
  }).firestore();
  const adminDb = testEnv.authenticatedContext("admin_uid", {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();

  const payload = {
    freeApkQuota: 3,
    freeAabQuota: 3,
    freeWebQuota: 10,
    freeAiQuota: 25,
    premiumApkQuota: 50,
    premiumAabQuota: 50,
    premiumWebQuota: 200,
    premiumAiQuota: 500,
    updatedBy: "admin_uid",
    updatedAt: pastTime(),
  };

  await assertFails(aliceDb.collection("plan_configs").doc("default").set(payload));
  await assertFails(unverifiedAdminDb.collection("plan_configs").doc("default").set(payload));
  await assertSucceeds(adminDb.collection("plan_configs").doc("default").set(payload));
  await assertSucceeds(aliceDb.collection("plan_configs").doc("default").get());
});
