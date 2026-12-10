const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_director_01";
const BOB_UID = "bob_director_02";
const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validUserPayload(uid) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    displayName: "Director Tariq",
    language: "ar",
    preferredEngineId: "gemini_motion",
    dailyAiCalls: 0,
    createdAt: now,
    updatedAt: now,
  };
}

function validProjectPayload(uid) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    title: "سقوط الأندلس",
    prompt: "اصنع فيلماً تاريخياً عن سقوط الأندلس مدته 10 دقائق",
    targetDurationSec: 600,
    actualDurationSec: 0,
    aspectRatio: "16:9",
    status: "PLANNING",
    storyline: "ملحمة تاريخية عن آخر أيام غرناطة.",
    worldBuilding: "قصر الحمراء في القرن الخامس عشر، إضاءة ذهبية دافئة.",
    musicMood: "Epic Orchestral Oud",
    language: "ar",
    createdAt: now,
    updatedAt: now,
  };
}

function validCharacterPayload(uid, projectId) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    projectId,
    name: "الأمير زياد",
    role: "Protagonist",
    ageAppearance: "35 years old",
    facialFeatures: "Sharp jawline, olive skin, dark intense eyes, short neat beard",
    hairStyleColor: "Dark wavy hair beneath silver-embroidered turban",
    outfit: "Deep crimson Andalusian velvet tunic with bronze armor plates",
    voiceStyle: "Deep authoritative Classical Arabic",
    voicePitch: 0.9,
    voiceRate: 0.95,
    visualSeedPrompt: "consistent character portrait, Andalusian noble warrior, 35yo, crimson velvet armor",
    createdAt: now,
    updatedAt: now,
  };
}

function validScenePayload(uid, projectId) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    projectId,
    orderIndex: 0,
    title: "فجر غرناطة الأخير",
    cinematicPrompt: "Wide aerial crane shot over Alhambra palace at golden sunrise",
    location: "قصر الحمراء - بهو السباع",
    cameraMovement: "Aerial Crane",
    dialogue: "لن نسلم مفتاح المدينة ما دامت فينا روح.",
    narration: "في ربيع عام ١٤٩٢، كانت غرناطة تقف على أعتاب التاريخ.",
    soundEffects: "Wind, distant war drums, echoing footsteps",
    subtitleText: "في ربيع عام ١٤٩٢، كانت غرناطة تقف على أعتاب التاريخ.",
    durationSec: 12,
    trimStartMs: 0,
    trimEndMs: 12000,
    transitionType: "FADE",
    engineId: "gemini_motion",
    status: "PENDING",
    characterIds: ["char_1"],
    retryCount: 0,
    createdAt: now,
    updatedAt: now,
  };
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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated access is strictly denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).set(validUserPayload(ALICE_UID)));
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("projects").get());
});

test("Owner can create, read, and partially update user profile and project", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRef = aliceDb.collection("users").doc(ALICE_UID);
  await assertSucceeds(userRef.set(validUserPayload(ALICE_UID)));
  await assertSucceeds(userRef.update({ language: "en", dailyAiCalls: 3, updatedAt: new Date(Date.now() - 500) }));

  const projRef = userRef.collection("projects").doc("proj_andalus_01");
  await assertSucceeds(projRef.set(validProjectPayload(ALICE_UID)));
  await assertSucceeds(userRef.collection("projects").get());
  await assertSucceeds(projRef.update({ status: "GENERATING", actualDurationSec: 120, updatedAt: new Date(Date.now() - 500) }));
});

test("Cross-user reads and writes are rejected", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(BOB_UID).set(validUserPayload(BOB_UID));
    await db.collection("users").doc(BOB_UID).collection("projects").doc("bob_proj").set(validProjectPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("projects").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("projects").doc("bob_proj").update({ title: "Hijacked" }));
});

test("Subcollections enforce parent project existence, valid schema, and reject ghost/id fields", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRef = aliceDb.collection("users").doc(ALICE_UID);
  const projId = "proj_01";
  const projRef = userRef.collection("projects").doc(projId);

  // Orphaned scene without parent project must fail
  await assertFails(projRef.collection("scenes").doc("scene_1").set(validScenePayload(ALICE_UID, projId)));

  await assertSucceeds(projRef.set(validProjectPayload(ALICE_UID)));

  // Character CRUD
  const charRef = projRef.collection("characters").doc("char_1");
  await assertSucceeds(charRef.set(validCharacterPayload(ALICE_UID, projId)));
  await assertSucceeds(charRef.update({ outfit: "Black cloak", updatedAt: new Date(Date.now() - 300) }));

  // Scene CRUD
  const sceneRef = projRef.collection("scenes").doc("scene_1");
  await assertSucceeds(sceneRef.set(validScenePayload(ALICE_UID, projId)));
  await assertSucceeds(sceneRef.update({ status: "COMPLETED", videoClipPath: "/data/clips/s1.mp4", updatedAt: new Date(Date.now() - 300) }));

  // Reject ghost `id` field (conflicts with @DocumentId)
  await assertFails(
    projRef.collection("scenes").doc("scene_2").set({
      ...validScenePayload(ALICE_UID, projId),
      id: "scene_2",
    })
  );

  // Reject immutable createdAt modification on update
  await assertFails(
    sceneRef.update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Reject future timestamp
  await assertFails(
    projRef.collection("scenes").doc("scene_future").set({
      ...validScenePayload(ALICE_UID, projId),
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Chat messages & Production Jobs
  await assertSucceeds(
    projRef.collection("chatMessages").doc("msg_1").set({
      userId: ALICE_UID,
      projectId: projId,
      role: "user",
      text: "اجعل المشهد الأول أكثر واقعية",
      createdAt: new Date(Date.now() - 1000),
    })
  );
  // Chat messages are immutable once written
  await assertFails(projRef.collection("chatMessages").doc("msg_1").update({ text: "tampered" }));

  const jobRef = projRef.collection("productionJobs").doc("job_1");
  await assertSucceeds(
    jobRef.set({
      userId: ALICE_UID,
      projectId: projId,
      sceneId: "scene_1",
      taskType: "VIDEO",
      status: "QUEUED",
      progress: 0,
      retryCount: 0,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(jobRef.update({ status: "COMPLETED", progress: 100, updatedAt: new Date(Date.now() - 300) }));
});
