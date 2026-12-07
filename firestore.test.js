const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_carrier_1";
const BOB_UID = "bob_carrier_2";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validRoutePayload(uid, now = new Date(Date.now() - 5000)) {
  return {
    userId: uid,
    title: "NP1821167 — Saturday Delivery",
    regionHint: "Fort Myers, FL",
    rawHeaderNotes: "Winding Pines - 0674; Springs @ Cape Coral - #1590",
    sourceType: "PHOTOS",
    pageCount: 1,
    optimizationMode: "ORIGINAL",
    originalDistanceMiles: 18.4,
    optimizedDistanceMiles: 14.2,
    originalMinutes: 42,
    optimizedMinutes: 31,
    stopCount: 1,
    completedCount: 0,
    createdAt: now,
    updatedAt: now,
  };
}

function validStopPayload(uid, routeId, now = new Date(Date.now() - 5000)) {
  return {
    routeId,
    userId: uid,
    originalOrder: 0,
    optimizedOrder: 0,
    rawLine: "XL -- <HENDRY CREEK DR",
    shorthandCode: "XL",
    turnInstruction: "Turn left at cross street onto Hendry Creek Dr (from left)",
    streetName: "HENDRY CREEK DR",
    approachDirection: "LEFT",
    gateCode: "#1590",
    deliveryNote: "Winding Pines goes to doors",
    prdCount: 12,
    srvCount: 2,
    drwCount: 1,
    latitude: 26.5123,
    longitude: -81.8842,
    geocoded: true,
    completed: false,
    confidence: "HIGH",
    createdAt: now,
    updatedAt: now,
  };
}

function validRulePayload(uid, now = new Date(Date.now() - 5000)) {
  return {
    userId: uid,
    token: "XL",
    meaning: "Turn left at cross street",
    turnBehavior: "LEFT",
    exampleLine: "XL -- <HENDRY CREEK DR",
    source: "USER_MANUAL",
    createdAt: now,
    updatedAt: now,
  };
}

function validTrainerMessagePayload(uid, now = new Date(Date.now() - 5000), includeProposal = true) {
  const base = {
    userId: uid,
    role: "MODEL",
    text: "Got it! I mapped VL to Veer Left and stay on the main highway.",
    ruleApplied: false,
    createdAt: now,
    updatedAt: now,
  };
  if (includeProposal) {
    base.proposedRuleToken = "VL";
    base.proposedRuleMeaning = "Veer left onto highway";
    base.proposedRuleBehavior = "VEER_LEFT";
    base.proposedRuleExample = "VL -- SR-45";
  }
  return base;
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

test("Unauthenticated requests are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/routes`).get());
  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/routes`).doc("route_1").set(validRoutePayload(ALICE_UID))
  );
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/languageRules`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/trainerMessages`).get());
});

test("Cross-user isolation blocks Bob from reading or writing Alice's data", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc(`users/${ALICE_UID}/routes/route_1`).set(validRoutePayload(ALICE_UID));
    await db.doc(`users/${ALICE_UID}/routes/route_1/stops/stop_1`).set(validStopPayload(ALICE_UID, "route_1"));
    await db.doc(`users/${ALICE_UID}/languageRules/rule_1`).set(validRulePayload(ALICE_UID));
    await db.doc(`users/${ALICE_UID}/trainerMessages/msg_1`).set(validTrainerMessagePayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection(`users/${ALICE_UID}/routes`).get());
  await assertFails(bobDb.doc(`users/${ALICE_UID}/routes/route_1`).get());
  await assertFails(bobDb.doc(`users/${ALICE_UID}/routes/route_1`).update({ title: "Hijacked" }));
  await assertFails(bobDb.doc(`users/${ALICE_UID}/routes/route_1/stops/stop_1`).get());
  await assertFails(bobDb.doc(`users/${ALICE_UID}/languageRules/rule_1`).get());
  await assertFails(bobDb.doc(`users/${ALICE_UID}/trainerMessages/msg_1`).get());
});

test("Owner can atomically batch-create Route + Stops and perform partial updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const batch = aliceDb.batch();
  const routeRef = aliceDb.doc(`users/${ALICE_UID}/routes/route_batch_1`);
  const stopRef = aliceDb.doc(`users/${ALICE_UID}/routes/route_batch_1/stops/stop_1`);
  batch.set(routeRef, validRoutePayload(ALICE_UID));
  batch.set(stopRef, validStopPayload(ALICE_UID, "route_batch_1"));
  await assertSucceeds(batch.commit());

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/routes`).get());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/routes/route_batch_1/stops`).get());

  // Partial update on route (optimizationMode + completedCount)
  await assertSucceeds(
    routeRef.update({
      optimizationMode: "OPTIMIZED_FASTEST",
      completedCount: 1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Partial update on stop (completed = true)
  await assertSucceeds(
    stopRef.update({
      completed: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Security rules reject ghost fields, @DocumentId id key, orphan stops, and future timestamps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  // Reject @DocumentId 'id' inside payload
  const withId = { ...validRoutePayload(ALICE_UID), id: "route_bad" };
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/routes/route_bad`).set(withId));

  // Reject ghost field
  const withGhost = { ...validRoutePayload(ALICE_UID), isAdmin: true };
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/routes/route_ghost`).set(withGhost));

  // Reject future timestamp
  const futurePayload = validRoutePayload(ALICE_UID, new Date(Date.now() + 60000));
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/routes/route_future`).set(futurePayload));

  // Reject orphan stop without parent route
  await assertFails(
    aliceDb
      .doc(`users/${ALICE_UID}/routes/nonexistent_route/stops/stop_orphan`)
      .set(validStopPayload(ALICE_UID, "nonexistent_route"))
  );

  // Reject immutable createdAt mutation on update
  await assertSucceeds(aliceDb.doc(`users/${ALICE_UID}/routes/route_imm`).set(validRoutePayload(ALICE_UID)));
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/routes/route_imm`).update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
});

test("LanguageRule and TrainerMessage CRUD enforce schema, optional keys, and updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  const ruleRef = aliceDb.doc(`users/${ALICE_UID}/languageRules/rule_xl`);
  await assertSucceeds(ruleRef.set(validRulePayload(ALICE_UID)));
  await assertSucceeds(
    ruleRef.update({
      meaning: "Sharp left at cross street",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // TrainerMessage with optional proposal keys omitted (nulls filtered in Kotlin)
  const msgMinimalRef = aliceDb.doc(`users/${ALICE_UID}/trainerMessages/msg_user_1`);
  await assertSucceeds(
    msgMinimalRef.set(validTrainerMessagePayload(ALICE_UID, new Date(Date.now() - 3000), false))
  );

  // TrainerMessage with proposal keys present + ruleApplied toggle
  const msgModelRef = aliceDb.doc(`users/${ALICE_UID}/trainerMessages/msg_model_1`);
  await assertSucceeds(
    msgModelRef.set(validTrainerMessagePayload(ALICE_UID, new Date(Date.now() - 2000), true))
  );
  await assertSucceeds(
    msgModelRef.update({
      ruleApplied: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject invalid enum on TrainerMessage
  const badMsg = validTrainerMessagePayload(ALICE_UID, new Date(Date.now() - 2000), false);
  badMsg.role = "SYSTEM";
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/trainerMessages/msg_bad`).set(badMsg));
});
