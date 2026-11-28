const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";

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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write any ScanVault collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("documents").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("folders").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("security").doc("vault").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("documents")
      .doc("doc_1")
      .set({
        userId: ALICE_UID,
        title: "Unauthorized",
        pageCount: 1,
        cipherUsed: "AES-256-GCM",
        vaultProtected: false,
        ocrWordCount: 0,
        tags: [],
        createdAt: new Date(Date.now() - 1000),
        updatedAt: new Date(Date.now() - 1000),
      })
  );
});

test("Authenticated owner: E2EE VaultSecurityConfig create, update, and invalid bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("security")
      .doc("vault")
      .set({
        userId: ALICE_UID,
        saltBase64: "c2FsdF8xMjM0NTY3ODkwMTI=",
        keyVerifierHash: "a".repeat(64),
        kdfIterations: 120000,
        cipherSuite: "AES-256-GCM",
        autoLockEnabled: true,
        createdAt: now,
        updatedAt: now,
      })
  );

  // Reject wrong configId
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("security")
      .doc("other")
      .set({
        userId: ALICE_UID,
        saltBase64: "c2FsdF8xMjM0NTY3ODkwMTI=",
        keyVerifierHash: "a".repeat(64),
        kdfIterations: 120000,
        cipherSuite: "AES-256-GCM",
        autoLockEnabled: true,
        createdAt: now,
        updatedAt: now,
      })
  );

  // Reject weak KDF iterations
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("security")
      .doc("vault")
      .update({
        kdfIterations: 1000,
        updatedAt: new Date(Date.now() - 500),
      })
  );

  // Valid update
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("security")
      .doc("vault")
      .update({
        autoLockEnabled: false,
        updatedAt: new Date(Date.now() - 500),
      })
  );
});

test("Authenticated owner: Folders, Documents, and Pages Kotlin-mirrored create/update/list", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  // Folder create & list (empty or populated)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("folders").get()
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("folders")
      .doc("folder_work")
      .set({
        userId: ALICE_UID,
        name: "Kontrak Kerja",
        colorHex: "#10B981",
        createdAt: created,
        updatedAt: created,
      })
  );

  // Document create (NO @DocumentId `id` field, optional null fields omitted)
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("documents")
      .doc("doc_101")
      .set({
        userId: ALICE_UID,
        title: "Surat Perjanjian",
        folderId: "folder_work",
        pageCount: 1,
        encryptedOcrText: "ZW5jcnlwdGVkX29jcg==",
        encryptedOcrIv: "MTIzNDU2Nzg5MDEy",
        cipherUsed: "AES-256-GCM",
        vaultProtected: true,
        ocrWordCount: 42,
        tags: ["kontrak", "penting"],
        cloudTarget: "FIRESTORE",
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject Ghost Field / @DocumentId `id` key
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("documents")
      .doc("doc_ghost")
      .set({
        id: "doc_ghost",
        userId: ALICE_UID,
        title: "Ghost",
        pageCount: 1,
        cipherUsed: "AES-256-GCM",
        vaultProtected: false,
        ocrWordCount: 0,
        tags: [],
        createdAt: created,
        updatedAt: created,
      })
  );

  // Page create referencing existing parent document
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("documents")
      .doc("doc_101")
      .collection("pages")
      .doc("page_1")
      .set({
        userId: ALICE_UID,
        documentId: "doc_101",
        pageIndex: 0,
        filterMode: "MAGIC_COLOR",
        rotationDegrees: 0,
        encryptedImageBase64: "aW1hZ2VfYnl0ZXM=",
        encryptedImageIv: "MTIzNDU2Nzg5MDEy",
        encryptedPageOcr: "b2Ny",
        encryptedPageOcrIv: "MTIzNDU2Nzg5MDEy",
        widthPx: 1240,
        heightPx: 1754,
        savedToGallery: true,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject orphan page when parent document does not exist
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("documents")
      .doc("nonexistent_doc")
      .collection("pages")
      .doc("page_orphan")
      .set({
        userId: ALICE_UID,
        documentId: "nonexistent_doc",
        pageIndex: 0,
        filterMode: "ORIGINAL",
        rotationDegrees: 0,
        widthPx: 1000,
        heightPx: 1400,
        savedToGallery: false,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Partial update on document metadata
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("documents")
      .doc("doc_101")
      .update({
        title: "Surat Perjanjian Final",
        folderId: "folder_work",
        tags: ["final"],
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Reject immutable createdAt tamper
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("documents")
      .doc("doc_101")
      .update({
        createdAt: new Date(Date.now() - 500),
        updatedAt: new Date(Date.now() - 500),
      })
  );

  // Reject future timestamp tamper
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("documents")
      .doc("doc_101")
      .update({
        cloudTarget: "GOOGLE_DRIVE",
        updatedAt: new Date(Date.now() + 60000),
      })
  );

  // List documents & pages
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("documents").get()
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("documents")
      .doc("doc_101")
      .collection("pages")
      .get()
  );
});

test("Cross-user isolation: Bob cannot read, list, update, or delete Alice's documents", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    const ts = new Date(Date.now() - 5000);
    await adminDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("documents")
      .doc("alice_secret")
      .set({
        userId: ALICE_UID,
        title: "Rahasia Alice",
        pageCount: 1,
        cipherUsed: "AES-256-GCM",
        vaultProtected: true,
        ocrWordCount: 10,
        tags: [],
        createdAt: ts,
        updatedAt: ts,
      });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("documents").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("documents")
      .doc("alice_secret")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("documents")
      .doc("alice_secret")
      .update({
        cloudTarget: "DROPBOX",
        updatedAt: new Date(Date.now() - 1000),
      })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("documents")
      .doc("alice_secret")
      .delete()
  );
});
