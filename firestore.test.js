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

function validProfilePayload(uid, ts) {
  return {
    userId: uid,
    displayName: "Budi Santoso",
    email: "budi@kantor.id",
    department: "Teknologi",
    jobTitle: "Software Engineer",
    workStartHour: 9,
    workStartMinute: 0,
    workEndHour: 17,
    workEndMinute: 0,
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Unauthenticated user: cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, past)));
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("attendances").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("leaveRequests").get());
});

test("UserProfile: owner create, partial update, and security boundaries", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, created))
  );

  // Valid update of shift and role
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      department: "Produk & Desain",
      jobTitle: "Lead Engineer",
      workStartHour: 8,
      workStartMinute: 30,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field / immutable createdAt / cross-user access
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ jobTitle: "Hacked", updatedAt: new Date(Date.now() - 500) }));
});

test("AttendanceRecord: check-in, check-out, note edit, and strict immutability", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const checkInMs = Date.now() - 3600 * 1000;
  const dateKey = "2026-11-26";

  // Check-in payload (mirrors Kotlin Repository, NO `id` key)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("attendances").doc(dateKey).set({
      userId: ALICE_UID,
      dateKey: dateKey,
      checkInTimeMs: checkInMs,
      workMode: "WFO",
      status: "ON_TIME",
      note: "Kantor Pusat Lt. 4",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject `@DocumentId` id field in write payload
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("attendances").doc("2026-11-27").set({
      id: "2026-11-27",
      userId: ALICE_UID,
      dateKey: "2026-11-27",
      checkInTimeMs: checkInMs,
      workMode: "WFH",
      status: "ON_TIME",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Edit note while working
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("attendances").doc(dateKey).update({
      note: "Meeting klien lantai 2",
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Check-out partial update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("attendances").doc(dateKey).update({
      checkOutTimeMs: checkInMs + 28800000,
      checkOutNote: "Semua tugas selesai",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject second check-out (already checked out)
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("attendances").doc(dateKey).update({
      checkOutTimeMs: checkInMs + 30000000,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject checkInTimeMs tampering
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("attendances").doc(dateKey).update({
      checkInTimeMs: checkInMs - 10000,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future server timestamp spoofing
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("attendances").doc("2026-11-28").set({
      userId: ALICE_UID,
      dateKey: "2026-11-28",
      checkInTimeMs: checkInMs,
      workMode: "WFO",
      status: "ON_TIME",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Query alignment (mirrors Kotlin observeAttendances)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("attendances").orderBy("checkInTimeMs", "desc").get()
  );

  // Cross-user isolation
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("attendances").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("attendances").doc(dateKey).get());
});

test("LeaveRequest: submit, edit reason, cancel terminal lock, and cross-user isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("leaveRequests").doc("req_1").set({
      userId: ALICE_UID,
      leaveType: "IZIN",
      startDate: "2026-11-28",
      endDate: "2026-11-29",
      reason: "Keperluan keluarga mendadak",
      status: "DIAJUKAN",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cannot create with pre-approved status
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("leaveRequests").doc("req_bad").set({
      userId: ALICE_UID,
      leaveType: "CUTI",
      startDate: "2026-12-01",
      endDate: "2026-12-02",
      reason: "Liburan akhir tahun",
      status: "DISETUJUI",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cannot create when endDate < startDate
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("leaveRequests").doc("req_bad_dates").set({
      userId: ALICE_UID,
      leaveType: "CUTI",
      startDate: "2026-12-05",
      endDate: "2026-12-01",
      reason: "Tanggal terbalik",
      status: "DIAJUKAN",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Edit reason while DIAJUKAN
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("leaveRequests").doc("req_1").update({
      reason: "Acara keluarga di luar kota",
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Cancel leave request
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("leaveRequests").doc("req_1").update({
      status: "DIBATALKAN",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Terminal state lock: cannot edit once DIBATALKAN
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("leaveRequests").doc("req_1").update({
      reason: "Ingin ubah setelah batal",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user isolation
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("leaveRequests").get());
});
