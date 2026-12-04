const assert = require("node:assert/strict");
const { randomBytes } = require("node:crypto");
const { before, after, test } = require("node:test");

const host = process.env.FIRESTORE_EMULATOR_HOST;
const project = process.env.GCLOUD_PROJECT || "demo-bhm-contracts";
const enabled = Boolean(host);
if (enabled) {
  assert.match(host, /^(127\.0\.0\.1|localhost):\d+$/);
  assert.match(project, /^demo-/);
}
const base = `http://${host}/v1/projects/${project}/databases/(default)/documents`;
const prefix = `projects/${project}/databases/(default)/documents`;
const suffix = randomBytes(6).toString("hex");
const actors = Object.fromEntries(["author", "reader", "moderator", "admin", "developer", "suspended"].map(name => [name, `${name}-${suffix}`]));
const created = new Set();
const id = () => randomBytes(10).toString("hex");
function token(uid) {
  const encode = value => Buffer.from(JSON.stringify(value)).toString("base64url");
  const now = Math.floor(Date.now() / 1000);
  return `${encode({ alg: "none", typ: "JWT" })}.${encode({ aud: project,
    iss: `https://securetoken.google.com/${project}`, sub: uid, user_id: uid, iat: now, exp: now + 3600,
    firebase: { sign_in_provider: "custom", identities: {} },
  })}.`;
}
function value(input) {
  if (input == null) return { nullValue: null };
  if (typeof input === "boolean") return { booleanValue: input };
  if (typeof input === "number") return { integerValue: String(input) };
  if (Array.isArray(input)) return { arrayValue: { values: input.map(value) } };
  return { stringValue: input };
}
function write(path, data, timestamps = []) {
  created.add(path);
  return { update: { name: `${prefix}/${path}`, fields: Object.fromEntries(Object.entries(data).map(([key, input]) => [key, value(input)])) },
    updateMask: { fieldPaths: Object.keys(data) },
    ...(timestamps.length ? { updateTransforms: timestamps.map(fieldPath => ({ fieldPath, setToServerValue: "REQUEST_TIME" })) } : {}),
  };
}
async function commit(writes, uid = "owner") {
  return fetch(`${base}:commit`, { method: "POST", headers: { Authorization: `Bearer ${uid === "owner" ? uid : token(uid)}`, "Content-Type": "application/json" }, body: JSON.stringify({ writes }) });
}
async function get(path, uid) { return fetch(`${base}/${path}`, { headers: { Authorization: `Bearer ${token(uid)}` } }); }
async function allow(response) { assert.ok(response.ok, `${response.status} ${await response.text()}`); }
async function deny(response) { assert.equal(response.status, 403, await response.text()); }
async function seed(path, data) { await allow(await commit([write(path, data)])); }
async function legacyProfile(fields = {}) {
  const uid = `legacy-${id()}-${suffix}`;
  await seed(`users/${uid}`, { uid, role: "user", status: "pending", email: "fixture@example.test",
    grado: "TECH", nombre: "Legacy fixture", matricula: "TEST", especialidad: "maintenance",
    reviewedAt: null, reviewedBy: null, rejectionReason: null, ...fields });
  return uid;
}
function legacyReview(uid, status, reviewer, fields = {}) {
  return write(`users/${uid}`, { status, reviewedBy: reviewer, ...fields }, ["reviewedAt"]);
}

before(async () => {
  if (!enabled) return;
  for (const [name, uid] of Object.entries(actors)) await seed(`users/${uid}`, {
    uid, role: ["moderator", "admin", "developer"].includes(name) ? name : "user", status: name === "suspended" ? "suspended" : "approved",
    grado: "TECH", nombre: name,
  });
});
after(async () => {
  if (!enabled) return;
  for (const path of created) await commit([{ delete: `${prefix}/${path}` }]);
});

test("registration binds UID and denies injected administrative fields", { skip: !enabled }, async () => {
  const uid = `new-${suffix}`;
  const profile = { uid, email: "fixture@example.test", grado: "TECH", nombre: "Fixture", matricula: "TEST", especialidad: "maintenance",
    role: "user", status: "pending", reviewedAt: null, reviewedBy: null, rejectionReason: null };
  await deny(await commit([write(`users/${uid}`, { ...profile, role: "developer" }, ["createdAt"])], uid));
  await deny(await commit([write(`users/${uid}`, { ...profile, deviceChallengeVersion: 550 }, ["createdAt"])], uid));
  await deny(await commit([write(`users/${uid}`, { ...profile, uid: "other" }, ["createdAt"])], uid));
  await allow(await commit([write(`users/${uid}`, profile, ["createdAt"])], uid));
  await allow(await commit([write(`users/${uid}`, { nombre: "Updated" })], uid));
  for (const fields of [{ role: "admin" }, { status: "approved" }, { uid: "other" }, { deviceKeyId: "injected" }]) {
    await deny(await commit([write(`users/${uid}`, fields)], uid));
    await deny(await commit([write(`users/${uid}`, fields)], actors.admin));
  }
  await deny(await commit([{ delete: `${prefix}/users/${uid}` }], actors.admin));
});

test("only an approved 5.6.2 admin client gets the narrow legacy review bridge", { skip: !enabled }, async () => {
  const legacyDeveloper = `legacy-developer-${suffix}`;
  const legacyAdmin = `legacy-admin-${suffix}`;
  const target = `legacy-target-${suffix}`;
  await seed(`users/${legacyDeveloper}`, { uid: legacyDeveloper, role: "developer", status: "approved", appVersionCode: 562, grado: "TECH", nombre: "Legacy Developer" });
  await seed(`users/${legacyAdmin}`, { uid: legacyAdmin, role: "admin", status: "approved", appVersionCode: 562, grado: "TECH", nombre: "Legacy Admin" });
  await seed(`users/${target}`, { uid: target, role: "user", status: "pending", email: "target@example.test", grado: "TECH", nombre: "Target", matricula: "T", especialidad: "maintenance", reviewedAt: null, reviewedBy: null, rejectionReason: null });

  await allow(await commit([write(`users/${target}`, { status: "approved", reviewedBy: legacyDeveloper }, ["reviewedAt"])], legacyDeveloper));
  await allow(await commit([write(`users/${target}`, { role: "moderator" })], legacyDeveloper));
  await deny(await commit([write(`users/${target}`, { role: "developer" })], legacyAdmin));

  const nonLegacyTarget = `nonlegacy-target-${suffix}`;
  await seed(`users/${nonLegacyTarget}`, { uid: nonLegacyTarget, role: "user", status: "pending", email: "target2@example.test", grado: "TECH", nombre: "Target 2", matricula: "T2", especialidad: "maintenance", reviewedAt: null, reviewedBy: null, rejectionReason: null });
  await deny(await commit([write(`users/${nonLegacyTarget}`, { status: "approved", reviewedBy: actors.admin }, ["reviewedAt"])], actors.admin));
  await deny(await commit([write(`users/${nonLegacyTarget}`, { role: "moderator" })], actors.admin));
});

test("legacy initial reviews preserve approved and suspended Auth lifecycle boundaries", { skip: !enabled }, async () => {
  const developer = await legacyProfile({ role: "developer", status: "approved", appVersionCode: 562 });
  const administrator = await legacyProfile({ role: "admin", status: "approved", appVersionCode: 562 });
  const pendingApproval = await legacyProfile();
  const pendingRejection = await legacyProfile();
  const rejected = await legacyProfile({ status: "rejected" });
  await allow(await commit([legacyReview(pendingApproval, "approved", administrator)], administrator));
  await allow(await commit([legacyReview(pendingRejection, "rejected", developer)], developer));
  await allow(await commit([legacyReview(rejected, "approved", developer)], developer));
  for (const status of ["approved", "suspended"]) {
    const target = await legacyProfile({ status });
    for (const nextStatus of ["approved", "rejected"]) {
      await deny(await commit([legacyReview(target, nextStatus, developer)], developer));
    }
  }
  for (const status of ["pending", "rejected", "suspended"]) {
    const target = await legacyProfile({ status });
    await deny(await commit([write(`users/${target}`, { role: "moderator" })], developer));
  }
  const approved = await legacyProfile({ status: "approved" });
  await allow(await commit([write(`users/${approved}`, { role: "moderator" })], administrator));
});

test("legacy admin cannot review or demote a Developer", { skip: !enabled }, async () => {
  const administrator = await legacyProfile({ role: "admin", status: "approved", appVersionCode: 562 });
  const developer = await legacyProfile({ role: "developer", status: "approved", appVersionCode: 562 });
  const pendingDeveloper = await legacyProfile({ role: "developer" });
  const approvedDeveloper = await legacyProfile({ role: "developer", status: "approved" });
  await deny(await commit([legacyReview(pendingDeveloper, "approved", administrator)], administrator));
  await deny(await commit([legacyReview(pendingDeveloper, "rejected", administrator)], administrator));
  await deny(await commit([write(`users/${approvedDeveloper}`, { role: "user" })], administrator));
  await allow(await commit([legacyReview(pendingDeveloper, "approved", developer)], developer));
  await allow(await commit([write(`users/${approvedDeveloper}`, { role: "admin" })], developer));
});

test("legacy review and role writes reject target transition flags and malformed profiles", { skip: !enabled }, async () => {
  const developer = await legacyProfile({ role: "developer", status: "approved", appVersionCode: 562 });
  for (const fields of [
    { authSyncPending: true }, { deletionPending: true },
    { authSyncPending: "false" }, { deletionPending: "false" },
    { uid: "another-profile" }, { role: "owner" }, { role: null },
    { status: "unknown" }, { status: null },
  ]) {
    const pending = await legacyProfile(fields);
    const approved = await legacyProfile({ status: "approved", ...fields });
    await deny(await commit([legacyReview(pending, "approved", developer)], developer));
    await deny(await commit([write(`users/${approved}`, { role: "moderator" })], developer));
  }
});

test("legacy review keeps self administration, attribution and field boundaries closed", { skip: !enabled }, async () => {
  const developer = await legacyProfile({ role: "developer", status: "approved", appVersionCode: 562 });
  const pending = await legacyProfile();
  await deny(await commit([legacyReview(developer, "rejected", developer)], developer));
  await deny(await commit([write(`users/${developer}`, { role: "admin" })], developer));
  await deny(await commit([legacyReview(pending, "approved", actors.author)], developer));
  await deny(await commit([write(`users/${pending}`, { status: "approved", reviewedBy: developer, reviewedAt: 1 })], developer));
  for (const fields of [{ uid: "different" }, { role: "admin" }, { deviceKeyId: "injected" }, { authSyncPending: false }]) {
    await deny(await commit([legacyReview(pending, "approved", developer, fields)], developer));
  }
  const approved = await legacyProfile({ status: "approved" });
  await deny(await commit([write(`users/${approved}`, { role: "moderator", deviceKeyId: "injected" })], developer));
  await deny(await commit([{ delete: `${prefix}/users/${approved}` }], developer));
});

test("profiles remain private while the approved admin tier can review them", { skip: !enabled }, async () => {
  await deny(await get(`users/${actors.author}`, actors.reader));
  await deny(await get(`users/${actors.author}`, actors.moderator));
  await allow(await get(`users/${actors.author}`, actors.admin));
  await deny(await get(`users/${actors.suspended}`, actors.suspended));
});

test("preflight owner cannot be forged, reassigned or read by another approved user", { skip: !enabled }, async () => {
  const path = `preflight_inspections/${id()}`;
  const data = { userId: actors.author, ownerUid: actors.author, fechaEpochMillis: 1, matricula: "TEST", nombre: "Fixture", completed: false, lastModified: 1, items: [] };
  await deny(await commit([write(path, { ...data, ownerUid: actors.reader })], actors.author));
  await allow(await commit([write(path, data)], actors.author));
  await allow(await get(path, actors.author));
  await deny(await get(path, actors.reader));
  await deny(await commit([write(path, { ownerUid: actors.reader, userId: actors.reader })], actors.reader));
  await deny(await commit([write(path, { userId: actors.reader })], actors.author));
  await deny(await commit([{ delete: `${prefix}/${path}` }], actors.reader));
});

test("preflight creator query works for current and legacy rows without listing another creator", { skip: !enabled }, async () => {
  const ownPath = `preflight_inspections/${id()}`;
  const foreignPath = `preflight_inspections/${id()}`;
  await seed(ownPath, { userId: actors.author, fechaEpochMillis: 1, matricula: "LEGACY", nombre: "Fixture", completed: false, lastModified: 1, items: [] });
  await seed(foreignPath, { userId: actors.reader, ownerUid: actors.reader, fechaEpochMillis: 1, matricula: "FOREIGN", nombre: "Fixture", completed: false, lastModified: 1, items: [] });
  async function query(uid, creator) {
    return fetch(`${base}:runQuery`, { method: "POST", headers: { Authorization: `Bearer ${token(uid)}`, "Content-Type": "application/json" },
      body: JSON.stringify({ structuredQuery: { from: [{ collectionId: "preflight_inspections" }],
        where: { fieldFilter: { field: { fieldPath: "userId" }, op: "EQUAL", value: { stringValue: creator } } } } }),
    });
  }
  const result = await query(actors.author, actors.author);
  assert.equal(result.status, 200);
  const rows = (await result.json()).flatMap(row => row.document ? [row.document.name] : []);
  assert.ok(rows.includes(`${prefix}/${ownPath}`));
  assert.ok(!rows.includes(`${prefix}/${foreignPath}`));
  await deny(await query(actors.reader, actors.author));
});

test("transitional Auth synchronization and deletion markers never grant approved access", { skip: !enabled }, async () => {
  for (const flag of ["authSyncPending", "deletionPending"]) {
    const uid = `transition-${flag}-${suffix}`;
    await seed(`users/${uid}`, { uid, role: "admin", status: "approved", [flag]: true });
    const path = `preflight_inspections/${id()}`;
    const data = { userId: uid, ownerUid: uid, fechaEpochMillis: 1, matricula: "TEST", nombre: "Fixture", completed: false, lastModified: 1, items: [] };
    await deny(await commit([write(path, data)], uid));
    await deny(await get(`users/${actors.author}`, uid));
  }
});

test("gallery moderation enforces each review tier and immutable media ownership", { skip: !enabled }, async () => {
  const postId = id();
  const path = `gallery_posts/${postId}`;
  const data = { uploaderUid: actors.author, status: "pending_moderator", mediaType: "image", storagePath: `gallery/originals/${postId}.jpg`,
    thumbPath: `gallery/thumbs/${postId}.jpg`, displayPath: `gallery/display/${postId}.jpg`, isDeleted: false,
    approvedAt: null, approvedByUid: null, approvedByName: null, rejectedAt: null, rejectedByUid: null, rejectedByName: null, rejectReason: null };
  await deny(await commit([write(path, { ...data, status: "approved" }, ["createdAt", "updatedAt"])], actors.author));
  await allow(await commit([write(path, data, ["createdAt", "updatedAt"])], actors.author));
  await deny(await commit([write(path, { status: "approved", approvedByUid: actors.moderator }, ["approvedAt", "updatedAt"])], actors.moderator));
  await allow(await commit([write(path, { status: "pending_admin" }, ["updatedAt"])], actors.moderator));
  await deny(await commit([write(path, { storagePath: "gallery/originals/foreign.jpg" }, ["updatedAt"])], actors.admin));
  await allow(await commit([write(path, { status: "approved", approvedByUid: actors.admin }, ["approvedAt", "updatedAt"])], actors.admin));
  await deny(await commit([write(path, { status: "rejected", rejectedByUid: actors.moderator, rejectReason: "Fixture" }, ["rejectedAt", "updatedAt"])], actors.moderator));
  await deny(await commit([{ delete: `${prefix}/${path}` }], actors.admin));
  await allow(await commit([write(path, { status: "deleting", isDeleted: true, deletionOperationId: postId }, ["updatedAt"])], actors.admin));
  await allow(await commit([{ delete: `${prefix}/${path}` }], actors.admin));
});

for (const type of ["40h", "120h", "480h"]) test(`${type} shared inspection enforces actor, lifecycle, progress deltas and deletion`, { skip: !enabled }, async () => {
  const inspectionId = id();
  const path = `inspection_${type}/${inspectionId}`;
  const itemPath = `${path}/items/item-000000`;
  const header = { datasetId: "shared-maintenance", createdByUid: actors.author, lastSavedByUid: actors.author,
    state: "creating", creationOperationId: inspectionId, expectedItemCount: 1, doneItems: 0, totalItems: 1, completed: false, lastModified: 1 };
  await deny(await commit([write(path, { ...header, createdByUid: actors.reader })], actors.author));
  await allow(await commit([write(path, header)], actors.author));
  await deny(await commit([write(itemPath, { orderIndex: 0, checked: false, progressIncluded: true, checkedByUid: null, checkedAt: null })], actors.reader));
  await allow(await commit([write(itemPath, { orderIndex: 0, checked: false, progressIncluded: true, checkedByUid: null, checkedAt: null })], actors.author));
  await allow(await commit([write(itemPath, { orderIndex: 0, checked: false, progressIncluded: true, checkedByUid: null, checkedAt: null })], actors.author));
  await deny(await commit([write(itemPath, { orderIndex: 1 })], actors.author));
  await allow(await commit([write(path, { state: "draft", lastModified: 2 })], actors.author));
  await deny(await commit([write(path, { doneItems: 1, completed: true, state: "ready_to_close", lastSavedByUid: actors.reader })], actors.reader));
  await allow(await commit([write(path, { lastSavedByUid: actors.moderator, lastModified: 3 })], actors.moderator));
  await deny(await commit([write(itemPath, { checked: true, checkedByUid: actors.author, checkedAt: 3 })], actors.reader));
  await deny(await commit([write(itemPath, { checked: true, checkedByUid: actors.reader, checkedAt: 3 })], actors.reader));
  await allow(await commit([
    write(itemPath, { checked: true, checkedByUid: actors.reader, checkedAt: 3 }),
    write(path, { doneItems: 1, completed: true, state: "ready_to_close", lastSavedByUid: actors.reader, lastChangedItemId: "item-000000" }),
  ], actors.reader));
  await allow(await commit([write(path, { state: "closed", closedByUid: actors.reader, closedAt: 4 })], actors.reader));
  await deny(await commit([write(itemPath, { checked: false, checkedByUid: null, checkedAt: null })], actors.author));
  await deny(await commit([write(path, { state: "deleting", deletionOperationId: inspectionId })], actors.reader));
  await deny(await commit([write(path, { state: "deleting", deletionOperationId: inspectionId, lastSavedByUid: actors.moderator })], actors.moderator));
  await allow(await commit([write(path, { state: "deleting", deletionOperationId: inspectionId, lastSavedByUid: actors.author })], actors.author));
  await allow(await commit([{ delete: `${prefix}/${itemPath}` }], actors.author));
  await deny(await commit([{ delete: `${prefix}/${path}` }], actors.author));
  await allow(await commit([write(path, { state: "deleted", deletedByUid: actors.author, lastSavedByUid: actors.author }, ["deletedAt"])], actors.author));
  await deny(await commit([write(path, header)], actors.author));
  await deny(await commit([write(path, { state: "draft", lastSavedByUid: actors.author })], actors.author));
  await deny(await commit([write(itemPath, { checked: true, checkedByUid: actors.author, checkedAt: 5 })], actors.author));
  for (const administrator of [actors.admin, actors.developer]) {
    const otherId = id();
    const otherPath = `inspection_${type}/${otherId}`;
    await seed(otherPath, { ...header, state: "draft", creationOperationId: otherId });
    await allow(await commit([write(otherPath, { state: "deleting", deletionOperationId: otherId, lastSavedByUid: administrator })], administrator));
    await deny(await commit([{ delete: `${prefix}/${otherPath}` }], administrator));
    await allow(await commit([write(otherPath, { state: "deleted", deletedByUid: administrator, lastSavedByUid: administrator }, ["deletedAt"])], administrator));
    await deny(await commit([write(otherPath, header)], administrator));
  }
});

test("En Ruta keeps shared reads and rejects forged editor attribution", { skip: !enabled }, async () => {
  const path = `en_ruta/${id()}`;
  await seed(path, { lastEditorUserId: actors.author, lastEditorProfileUid: actors.author, lastEditorGrade: "TECH", lastEditorName: "author", condition: "fixture" });
  await allow(await get(path, actors.reader));
  await deny(await commit([write(path, { lastEditorUserId: actors.author, lastEditorProfileUid: actors.author, lastEditorGrade: "TECH", lastEditorName: "author", condition: "changed" })], actors.reader));
  await deny(await commit([write(path, { lastEditorUserId: actors.reader, condition: "forged legacy attribution" })], actors.reader));
  await allow(await commit([write(path, { lastEditorUserId: actors.reader, lastEditorProfileUid: actors.reader, lastEditorGrade: "TECH", lastEditorName: "reader", condition: "changed" })], actors.reader));
  await deny(await commit([write(`${path}/unexpected/child`, { arbitrary: "denied" })], actors.admin));
  const recarga = { folio: "FIXTURE", recargaLitros: 902, ubicacion: "LOCAL", createdAt: 1 };
  await deny(await commit([write(`${path}/recargas/first`, { ...recarga, createdByUid: actors.author })], actors.author));
  await allow(await commit([write(`${path}/recargas/first`, recarga)], actors.reader));
  await allow(await commit([write(`${path}/recargas/first`, { folio: "shared edit" })], actors.author));
  await allow(await get(`${path}/recargas/first`, actors.author));
  await allow(await commit([{ delete: `${prefix}/${path}/recargas/first` }], actors.author));
  await allow(await commit([write(`${path}/recargas/replacement`, recarga)], actors.author));
  await deny(await commit([write(`en_ruta/${id()}/recargas/orphan`, recarga)], actors.author));
});
