const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const MONITOR_UID = "monitor_alice_001";
const OTHER_UID = "other_bob_002";
const ROOM_ID = "LC8K4M2P9X7Q"; // 12-char secret capability token

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validCreatePayload(monitorUid = MONITOR_UID, label = "Home Cam") {
  const now = new Date(Date.now() - 2000);
  return {
    monitorUid,
    cameraConnected: false,
    label,
    status: "WAITING",
    cameraFacing: "BACK",
    audioEnabled: true,
    videoEnabled: true,
    offerCandidates: [],
    answerCandidates: [],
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

test("Only signed-in Monitor can create, list, and delete links", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const monitorDb = testEnv.authenticatedContext(MONITOR_UID).firestore();
  const otherDb = testEnv.authenticatedContext(OTHER_UID).firestore();

  // Unauthenticated CANNOT create, list, or delete
  await assertFails(
    unauthDb.collection("live_rooms").doc(ROOM_ID).set(validCreatePayload())
  );
  await assertFails(unauthDb.collection("live_rooms").get());
  await assertFails(unauthDb.collection("live_rooms").doc(ROOM_ID).delete());

  // Short/invalid code rejected even for signed-in Monitor
  await assertFails(
    monitorDb.collection("live_rooms").doc("SHORT123").set(validCreatePayload())
  );

  // Monitor creates valid 12-char link
  await assertSucceeds(
    monitorDb.collection("live_rooms").doc(ROOM_ID).set(validCreatePayload())
  );

  // Filtered list query matching Kotlin repository succeeds for Monitor
  await assertSucceeds(
    monitorDb.collection("live_rooms").where("monitorUid", "==", MONITOR_UID).get()
  );

  // Unfiltered list or another user's list fails
  await assertFails(monitorDb.collection("live_rooms").get());
  await assertFails(
    otherDb.collection("live_rooms").where("monitorUid", "==", MONITOR_UID).get()
  );

  // Another user CANNOT delete Monitor's room
  await assertFails(otherDb.collection("live_rooms").doc(ROOM_ID).delete());

  // Monitor deletes room cleanly
  await assertSucceeds(monitorDb.collection("live_rooms").doc(ROOM_ID).delete());
});

test("No-sign-in Camera phone can connect via secret 12-char link, post offer/ICE, and cannot hijack or delete", async () => {
  const monitorDb = testEnv.authenticatedContext(MONITOR_UID).firestore();
  const cameraDb = testEnv.unauthenticatedContext().firestore(); // NO sign-in!

  const roomRefMonitor = monitorDb.collection("live_rooms").doc(ROOM_ID);
  const roomRefCamera = cameraDb.collection("live_rooms").doc(ROOM_ID);

  await assertSucceeds(roomRefMonitor.set(validCreatePayload()));

  // Camera reads the exact room doc with the 12-char link code (no sign-in)
  await assertSucceeds(roomRefCamera.get());

  // Camera posts WebRTC offer & ICE candidates & turns live immediately
  await assertSucceeds(
    roomRefCamera.update({
      cameraConnected: true,
      status: "CONNECTING",
      offerSdp: "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\n",
      offerType: "offer",
      offerCandidates: ["0|0|candidate:1 1 UDP 2122252543 192.168.1.5 54321 typ host"],
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Monitor replies with SDP answer & flips camera
  await assertSucceeds(
    roomRefMonitor.update({
      answerSdp: "v=0\r\no=- 456 2 IN IP4 127.0.0.1\r\n",
      answerType: "answer",
      answerCandidates: ["0|0|candidate:2 1 UDP 2122252543 192.168.1.9 54322 typ host"],
      cameraFacing: "FRONT",
      status: "LIVE",
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Camera CANNOT overwrite answerSdp, monitorUid, label, createdAt, or inject ghost fields
  await assertFails(
    roomRefCamera.update({
      answerSdp: "tampered",
      updatedAt: new Date(Date.now() - 300),
    })
  );
  await assertFails(
    roomRefCamera.update({
      monitorUid: OTHER_UID,
      updatedAt: new Date(Date.now() - 300),
    })
  );
  await assertFails(
    roomRefCamera.update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 300),
    })
  );
  await assertFails(roomRefCamera.delete());

  // Camera leaves cleanly back to WAITING
  await assertSucceeds(
    roomRefCamera.update({
      cameraConnected: false,
      status: "WAITING",
      offerSdp: null,
      offerType: null,
      offerCandidates: [],
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // When Monitor closes the room, unauthenticated Camera cannot read or update it
  await assertSucceeds(
    roomRefMonitor.update({
      status: "CLOSED",
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(roomRefCamera.get());
  await assertFails(
    roomRefCamera.update({
      cameraConnected: true,
      status: "LIVE",
      updatedAt: new Date(Date.now() - 50),
    })
  );
});
