const assert = require("node:assert/strict");
const { randomBytes } = require("node:crypto");
const { after, before, test } = require("node:test");

// Run only against local emulators; this suite never uses cloud credentials.
const firestoreHost = process.env.FIRESTORE_EMULATOR_HOST;
const storageHost = process.env.FIREBASE_STORAGE_EMULATOR_HOST;
const enabled = Boolean(firestoreHost && storageHost);
const project = process.env.GCLOUD_PROJECT || "demo-bhm-gallery-v570";
if (enabled) {
  assert.match(project, /^demo-/);
  for (const host of [firestoreHost, storageHost]) assert.match(host, /^(127\.0\.0\.1|localhost):\d+$/);
}
const bucket = `${project}.appspot.com`;
const documents = `http://${firestoreHost}/v1/projects/${project}/databases/(default)/documents`;
const objects = `http://${storageHost}/v0/b/${bucket}/o`;
const suffix = randomBytes(6).toString("hex");
const actors = Object.fromEntries(["author", "reader", "moderator", "admin", "suspended"].map(name => [name, `gallery-${name}-${suffix}`]));
const createdDocuments = new Set();
const createdObjects = new Set();

function token(uid) {
  const encode = value => Buffer.from(JSON.stringify(value)).toString("base64url");
  const now = Math.floor(Date.now() / 1000);
  return `${encode({ alg: "none", typ: "JWT" })}.${encode({
    aud: project, iss: `https://securetoken.google.com/${project}`, sub: uid, user_id: uid,
    iat: now, exp: now + 3600, auth_time: now,
    firebase: { sign_in_provider: "custom", identities: {} },
  })}.`;
}

function fields(values) {
  return Object.fromEntries(Object.entries(values).map(([key, value]) => [key,
    typeof value === "boolean" ? { booleanValue: value } : { stringValue: value },
  ]));
}

async function seedDocument(path, data) {
  createdDocuments.add(path);
  const response = await fetch(`${documents}/${path}`, {
    method: "PATCH", headers: { Authorization: "Bearer owner", "Content-Type": "application/json" },
    body: JSON.stringify({ fields: fields(data) }),
  });
  assert.equal(response.status, 200, await response.text());
}

async function upload(path, uid, metadata, owner = false) {
  const boundary = `gallery-${suffix}`;
  const objectMetadata = { name: path, contentType: "image/jpeg", ...(metadata && { metadata }) };
  const body = `--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${JSON.stringify(objectMetadata)}\r\n` +
    `--${boundary}\r\nContent-Type: image/jpeg\r\n\r\nfixture\r\n--${boundary}--\r\n`;
  const response = await fetch(`${objects}?uploadType=multipart&name=${encodeURIComponent(path)}`, {
    method: "POST", headers: { ...(owner ? { Authorization: "Bearer owner" } : uid ? { Authorization: `Firebase ${token(uid)}` } : {}),
      "Content-Type": `multipart/related; boundary=${boundary}`, "X-Goog-Upload-Protocol": "multipart" }, body,
  });
  if (response.ok) createdObjects.add(path);
  return response;
}

async function access(path, uid, method = "GET") {
  return fetch(`${objects}/${encodeURIComponent(path)}${method === "GET" ? "?alt=media" : ""}`, {
    method, headers: uid ? { Authorization: `Firebase ${token(uid)}` } : {},
  });
}

async function allowed(response) { assert.ok(response.ok, `${response.status}: ${await response.text()}`); }
async function denied(response) { assert.equal(response.status, 403, await response.text()); }

before(async () => {
  if (!enabled) return;
  for (const [name, uid] of Object.entries(actors)) {
    const role = ["moderator", "admin"].includes(name) ? name : "user";
    await seedDocument(`users/${uid}`, { uid, role, status: name === "suspended" ? "suspended" : "approved" });
  }
});

after(async () => {
  if (!enabled) return;
  for (const path of createdObjects) await fetch(`${objects}/${encodeURIComponent(path)}`, { method: "DELETE", headers: { Authorization: "Bearer owner" } });
  for (const path of createdDocuments) await fetch(`${documents}/${path}`, { method: "DELETE", headers: { Authorization: "Bearer owner" } });
});

test("gallery upload requires truthful owner and post metadata", { skip: !enabled }, async () => {
  const id = randomBytes(10).toString("hex");
  await denied(await upload(`gallery/originals/${id}.jpg`, actors.author));
  await denied(await upload(`gallery/originals/${id}.jpg`, actors.author, { ownerUid: actors.reader, postId: id }));
  await denied(await upload(`gallery/originals/${id}.jpg`, actors.author, { ownerUid: actors.author, postId: "foreign" }));
  await allowed(await upload(`gallery/originals/${id}.jpg`, actors.author, { ownerUid: actors.author, postId: id }));
});

test("unauthenticated clients cannot upload or read gallery media", { skip: !enabled }, async () => {
  const id = randomBytes(10).toString("hex");
  const path = `gallery/originals/${id}.jpg`;
  const metadata = { ownerUid: actors.author, postId: id };
  await denied(await upload(path, null, metadata));
  await allowed(await upload(path, actors.author, metadata));
  await denied(await access(path, null));
});

test("gallery objects cannot be overwritten even by their uploader", { skip: !enabled }, async () => {
  const id = randomBytes(10).toString("hex");
  const path = `gallery/originals/${id}.jpg`;
  await allowed(await upload(path, actors.author, { ownerUid: actors.author, postId: id }));
  await denied(await upload(path, actors.author, { ownerUid: actors.author, postId: id }));
  await denied(await upload(path, actors.reader, { ownerUid: actors.reader, postId: id }));
});

test("gallery uploads require approval and canonical image variants", { skip: !enabled }, async () => {
  const id = randomBytes(10).toString("hex");
  const metadata = { ownerUid: actors.author, postId: id };
  await denied(await upload(`gallery/thumbs/${id}.png`, actors.author, metadata));
  await denied(await upload(`gallery/display/${id}.jpg/child`, actors.author, metadata));
  await denied(await upload(`gallery/thumbs/${id}.jpg`, actors.suspended, { ownerUid: actors.suspended, postId: id }));
  await allowed(await upload(`gallery/thumbs/${id}.jpg`, actors.author, metadata));
  await allowed(await upload(`gallery/display/${id}.jpg`, actors.author, metadata));
});

test("pending and unlinked media are private to their author and moderators", { skip: !enabled }, async () => {
  const id = randomBytes(10).toString("hex");
  const path = `gallery/originals/${id}.jpg`;
  await allowed(await upload(path, actors.author, { ownerUid: actors.author, postId: id }));
  await denied(await access(path, actors.reader));
  await allowed(await access(path, actors.author));
  await allowed(await access(path, actors.moderator));
  await seedDocument(`gallery_posts/${id}`, { uploaderUid: actors.author, status: "pending_moderator", isDeleted: false, storagePath: path });
  await denied(await access(path, actors.reader));
  await seedDocument(`gallery_posts/${id}`, { uploaderUid: actors.author, status: "approved", isDeleted: false, storagePath: path });
  await allowed(await access(path, actors.reader));
  await denied(await access(path, actors.suspended));
});

test("even administrators delete media only through its matching tombstone", { skip: !enabled }, async () => {
  const id = randomBytes(10).toString("hex");
  const path = `gallery/originals/${id}.jpg`;
  await allowed(await upload(path, actors.author, { ownerUid: actors.author, postId: id }));
  await denied(await access(path, actors.admin, "DELETE"));
  await seedDocument(`gallery_posts/${id}`, { uploaderUid: actors.author, status: "deleting", isDeleted: true, deletionOperationId: id, storagePath: path });
  await denied(await access(path, actors.author, "DELETE"));
  await denied(await access(path, actors.moderator, "DELETE"));
  await denied(await access(path, actors.reader));
  await allowed(await access(path, actors.admin, "DELETE"));
});

test("retrying an absent Gallery object requires the exact authorized deletion tombstone", { skip: !enabled }, async () => {
  const id = randomBytes(10).toString("hex");
  const original = `gallery/originals/${id}.jpg`;
  const thumbnail = `gallery/thumbs/${id}.jpg`;
  const display = `gallery/display/${id}.jpg`;
  const tombstone = { uploaderUid: actors.author, status: "deleting", isDeleted: true,
    deletionOperationId: id, storagePath: original, thumbPath: thumbnail, displayPath: display };
  await denied(await access(original, actors.admin, "DELETE"));
  await seedDocument(`gallery_posts/${id}`, { ...tombstone, status: "approved", isDeleted: false });
  await denied(await access(original, actors.admin, "DELETE"));
  await seedDocument(`gallery_posts/${id}`, { ...tombstone, deletionOperationId: "different-operation" });
  await denied(await access(original, actors.admin, "DELETE"));
  await seedDocument(`gallery_posts/${id}`, { ...tombstone, storagePath: `gallery/originals/${id}.png` });
  await denied(await access(original, actors.admin, "DELETE"));
  await seedDocument(`gallery_posts/${id}`, tombstone);
  for (const caller of [null, actors.author, actors.reader, actors.moderator, actors.suspended]) {
    await denied(await access(original, caller, "DELETE"));
  }
  for (const path of [original, thumbnail, display]) {
    const response = await access(path, actors.admin, "DELETE");
    assert.equal(response.status, 404, await response.text());
  }
});

test("existing media without metadata stays readable and deletable through its real post", { skip: !enabled }, async () => {
  const id = randomBytes(10).toString("hex");
  const path = `gallery/originals/${id}.jpg`;
  await allowed(await upload(path, actors.admin, undefined, true));
  await denied(await access(path, actors.reader));
  await seedDocument(`gallery_posts/${id}`, { uploaderUid: actors.author, status: "approved", isDeleted: false, storagePath: path });
  await allowed(await access(path, actors.reader));
  await seedDocument(`gallery_posts/${id}`, { uploaderUid: actors.author, status: "deleting", isDeleted: true, deletionOperationId: id, storagePath: path });
  await allowed(await access(path, actors.admin, "DELETE"));
});

test("a publication cannot expose or delete another uploader's media", { skip: !enabled }, async () => {
  const id = randomBytes(10).toString("hex");
  const path = `gallery/originals/${id}.jpg`;
  await allowed(await upload(path, actors.author, { ownerUid: actors.author, postId: id }));
  await seedDocument(`gallery_posts/${id}`, { uploaderUid: actors.reader, status: "approved", isDeleted: false, storagePath: path });
  await denied(await access(path, actors.reader));
  await seedDocument(`gallery_posts/${id}`, { uploaderUid: actors.reader, status: "deleting", isDeleted: true, deletionOperationId: id, storagePath: path });
  await denied(await access(path, actors.admin, "DELETE"));
});

test("accounts with administrative operations pending cannot access gallery", { skip: !enabled }, async () => {
  for (const flag of ["authSyncPending", "deletionPending"]) {
    const id = randomBytes(10).toString("hex");
    const path = `gallery/originals/${id}.jpg`;
    await seedDocument(`users/${actors.author}`, { uid: actors.author, role: "user", status: "approved", [flag]: true });
    await denied(await upload(path, actors.author, { ownerUid: actors.author, postId: id }));
    await seedDocument(`users/${actors.author}`, { uid: actors.author, role: "user", status: "approved", authSyncPending: false, deletionPending: false });
  }
});
