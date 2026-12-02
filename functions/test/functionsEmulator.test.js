const assert = require("node:assert/strict");
const { test } = require("node:test");
const { randomBytes } = require("node:crypto");

const host = process.env.FUNCTIONS_EMULATOR_HOST;
const project = process.env.GCLOUD_PROJECT || "demo-bhm-contracts";
const enabled = Boolean(host);
if (enabled) {
  assert.match(host, /^(127\.0\.0\.1|localhost):\d+$/);
  assert.match(project, /^demo-/);
}

async function call(name, body, headers = {}) {
  return fetch(`http://${host}/${project}/us-central1/${name}`, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...headers },
    body: JSON.stringify(body),
  });
}

test("Functions emulator rejects unauthenticated administrative callables", { skip: !enabled }, async () => {
  for (const name of ["adminSuspendUser", "adminSetUserStatus", "adminSetUserRole", "adminDeleteUser"]) {
    const response = await call(name, { data: { targetUid: "fixture", status: "approved" } });
    const body = await response.text();
    assert.equal(response.status, 401, `${name}: ${body}`);
    assert.match(body, /UNAUTHENTICATED|Auth requerida/);
  }
});

test("Functions emulator does not expose pingAuth without callable authentication", { skip: !enabled }, async () => {
  const response = await call("pingAuth", { data: { secret: "must-not-echo" } });
  assert.equal(response.status, 401);
  assert.match(await response.text(), /UNAUTHENTICATED/);
});

test("administrative runtime updates a real emulator account and rejects expired, disabled and revoked tokens", {
  skip: !enabled || !process.env.FIREBASE_AUTH_EMULATOR_HOST || !process.env.FIRESTORE_EMULATOR_HOST,
}, async () => {
  for (const localHost of [process.env.FIREBASE_AUTH_EMULATOR_HOST, process.env.FIRESTORE_EMULATOR_HOST]) {
    assert.match(localHost, /^(127\.0\.0\.1|localhost):\d+$/);
  }
  const admin = require("firebase-admin");
  const app = admin.initializeApp({ projectId: project }, `functions-contract-${randomBytes(8).toString("hex")}`);
  const auth = app.auth();
  const db = app.firestore();
  const unique = randomBytes(8).toString("hex");
  const caller = await auth.createUser({ email: `caller-${unique}@example.test`, password: "local-fixture-password" });
  const target = await auth.createUser({ email: `target-${unique}@example.test`, password: "local-fixture-password" });
  try {
    const signIn = await fetch(`http://${process.env.FIREBASE_AUTH_EMULATOR_HOST}/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=local-fixture-key`, {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email: caller.email, password: "local-fixture-password", returnSecureToken: true }),
    });
    assert.equal(signIn.status, 200);
    const { idToken } = await signIn.json();
    await db.collection("users").doc(caller.uid).set({ uid: caller.uid, role: "admin", status: "approved" });
    await db.collection("users").doc(target.uid).set({ uid: target.uid, role: "user", status: "pending" });
    // The emulator reserves this App Check bypass token; it never leaves loopback.
    const headers = { Authorization: `Bearer ${idToken}`, "X-Firebase-AppCheck": "owner" };
    const approved = await call("adminSetUserStatus", { data: { targetUid: target.uid, status: "approved" } }, headers);
    assert.equal(approved.status, 200, await approved.text());
    assert.equal((await db.collection("users").doc(target.uid).get()).get("authSyncPending"), false);
    const invalid = await call("adminSetUserStatus", { data: { targetUid: target.uid, status: "invalid" } }, headers);
    assert.equal(invalid.status, 400);
    const parts = idToken.split(".");
    const claims = JSON.parse(Buffer.from(parts[1], "base64url").toString());
    claims.exp = Math.floor(Date.now() / 1000) - 1;
    const expiredToken = `${parts[0]}.${Buffer.from(JSON.stringify(claims)).toString("base64url")}.`;
    const expired = await call("adminSetUserRole", { data: { targetUid: target.uid, role: "moderator" } }, { ...headers, Authorization: `Bearer ${expiredToken}` });
    assert.equal(expired.status, 401);
    await auth.updateUser(caller.uid, { disabled: true });
    const disabled = await call("adminSetUserRole", { data: { targetUid: target.uid, role: "moderator" } }, headers);
    assert.equal(disabled.status, 401);
    await auth.updateUser(caller.uid, { disabled: false });
    const expiredAuthTime = { ...JSON.parse(Buffer.from(parts[1], "base64url").toString()), auth_time: 1 };
    const oldToken = `${parts[0]}.${Buffer.from(JSON.stringify(expiredAuthTime)).toString("base64url")}.`;
    await auth.revokeRefreshTokens(caller.uid);
    const revoked = await call("adminSetUserRole", { data: { targetUid: target.uid, role: "moderator" } }, { ...headers, Authorization: `Bearer ${oldToken}` });
    assert.equal(revoked.status, 401);
  } finally {
    for (const uid of [caller.uid, target.uid]) {
      await db.collection("users").doc(uid).delete();
      await auth.deleteUser(uid);
    }
    const audit = await db.collection("admin_user_audit").where("actorUid", "==", caller.uid).get();
    for (const doc of audit.docs) await doc.ref.delete();
    await app.delete();
  }
});
