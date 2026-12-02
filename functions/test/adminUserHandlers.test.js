const assert = require("node:assert/strict");
const test = require("node:test");
const { HttpsError } = require("firebase-functions/v2/https");
const { createAdminUserHandlers } = require("../adminUserHandlers");

function fixture({ caller = {}, target = {}, authError = null } = {}) {
  const profiles = new Map([
    ["caller", { uid: "caller", role: "admin", status: "approved", ...caller }],
    ["target", { uid: "target", role: "user", status: "pending", ...target }],
  ]);
  const audit = new Map();
  const calls = [];
  let nextAuditId = 0;
  function ref(collection, id) {
    return { collectionName: collection, id };
  }
  function snapshot(reference) {
    const value = (reference.collectionName === "users" ? profiles : audit).get(reference.id);
    return { exists: value != null, get: key => value?.[key], data: () => value };
  }
  const db = {
    collection: name => ({ doc: id => ref(name, id || `audit-${++nextAuditId}`) }),
    async runTransaction(work) {
      const writes = [];
      const result = await work({
        get: async reference => snapshot(reference),
        update: (reference, fields) => writes.push(() => {
          const store = reference.collectionName === "users" ? profiles : audit;
          assert.equal(store.has(reference.id), true);
          store.set(reference.id, { ...store.get(reference.id), ...fields });
        }),
        set: (reference, fields) => writes.push(() => {
          const store = reference.collectionName === "users" ? profiles : audit;
          store.set(reference.id, fields);
        }),
        delete: reference => writes.push(() => profiles.delete(reference.id)),
      });
      writes.forEach(write => write());
      return result;
    },
  };
  const firestore = Object.assign(() => db, {
    FieldValue: { serverTimestamp: () => "server-time" },
  });
  const admin = {
    firestore,
    auth: () => ({
      async verifyIdToken(token, checkRevoked) {
        calls.push(["verify", token, checkRevoked]);
        if (token === "revoked") throw new Error("revoked token");
        return { uid: "caller" };
      },
      async updateUser(uid, fields) {
        calls.push(["updateUser", uid, fields]);
        if (authError) throw authError;
      },
      async revokeRefreshTokens(uid) { calls.push(["revoke", uid]); },
      async deleteUser(uid) {
        calls.push(["deleteUser", uid]);
        if (authError) throw authError;
      },
    }),
  };
  const handlers = createAdminUserHandlers(admin, HttpsError, firestore.FieldValue);
  const request = (data = {}, token = "valid") => ({
    auth: { uid: "caller" },
    data: { targetUid: "target", ...data },
    rawRequest: { headers: { authorization: `Bearer ${token}` } },
  });
  return { ...handlers, profiles, audit, calls, request };
}

test("privileged handlers require request auth and a non-revoked bearer", async () => {
  const f = fixture();
  await assert.rejects(f.setUserStatus({ data: {} }), { code: "unauthenticated" });
  await assert.rejects(f.setUserStatus(f.request({ status: "approved" }, "revoked")), { code: "unauthenticated" });
  assert.equal(f.audit.size, 0);
  assert.deepEqual(f.calls[0], ["verify", "revoked", true]);
});

test("suspension uses v2 auth, writes a server audit, disables and revokes", async () => {
  const f = fixture();
  assert.deepEqual(await f.suspendUser(f.request({ reason: "  review  " })), { ok: true });
  assert.equal(f.profiles.get("target").status, "suspended");
  assert.equal(f.profiles.get("target").suspendedBy, "caller");
  assert.equal(f.profiles.get("target").suspendReason, "review");
  assert.equal(f.profiles.get("target").authSyncPending, false);
  assert.equal([...f.audit.values()][0].actorUid, "caller");
  assert.ok(f.calls.some(call => call[0] === "updateUser" && call[2].disabled === true));
  assert.ok(f.calls.some(call => call[0] === "revoke"));
});

test("invalid payloads and unapproved or mismatched callers cannot change profiles", async () => {
  for (const caller of [{ status: "pending" }, { role: "moderator" }, { uid: "other" }]) {
    const f = fixture({ caller });
    await assert.rejects(f.setUserStatus(f.request({ status: "approved" })), { code: "permission-denied" });
    assert.equal(f.profiles.get("target").status, "pending");
  }
  const f = fixture();
  await assert.rejects(f.setUserStatus(f.request({ status: "bad" })), { code: "invalid-argument" });
  await assert.rejects(f.suspendUser(f.request({ reason: "x".repeat(501) })), { code: "invalid-argument" });
  await assert.rejects(f.setUserStatus(f.request({ targetUid: "missing", status: "approved" })), { code: "not-found" });
  await assert.rejects(f.setUserRole(f.request({ targetUid: "caller", role: "user" })), { code: "failed-precondition" });
});

test("admins cannot promote to developer or manage an existing developer", async () => {
  const f = fixture();
  await assert.rejects(f.setUserRole(f.request({ role: "developer" })), { code: "permission-denied" });
  const protectedTarget = fixture({ target: { role: "developer" } });
  await assert.rejects(protectedTarget.suspendUser(protectedTarget.request()), { code: "permission-denied" });
  assert.equal(protectedTarget.audit.size, 0);
});

test("a developer can assign a role without changing device binding", async () => {
  const f = fixture({ caller: { role: "developer" }, target: { deviceKeyId: "bound-key" } });
  assert.deepEqual(await f.setUserRole(f.request({ role: "admin" })), { ok: true });
  assert.equal(f.profiles.get("target").role, "admin");
  assert.equal(f.profiles.get("target").deviceKeyId, "bound-key");
});

test("auth failure leaves status fail-closed and explicitly pending for retry", async () => {
  const f = fixture({ authError: new Error("unavailable") });
  await assert.rejects(f.suspendUser(f.request()), { code: "internal" });
  assert.equal(f.profiles.get("target").status, "suspended");
  assert.equal(f.profiles.get("target").authSyncPending, true);
});

test("deleting first closes profile access, removes Auth, then deletes profile", async () => {
  const f = fixture();
  assert.deepEqual(await f.deleteUser(f.request()), { ok: true });
  assert.equal(f.profiles.has("target"), false);
  assert.ok(f.calls.some(call => call[0] === "deleteUser"));
  assert.equal(f.audit.size, 1);
  const failed = fixture({ authError: new Error("unavailable") });
  await assert.rejects(failed.deleteUser(failed.request()), { code: "internal" });
  assert.equal(failed.profiles.get("target").status, "rejected");
  assert.equal(failed.profiles.get("target").deletionPending, true);
});

test("deletion can recover a pending status whose Auth account was already removed", async () => {
  const f = fixture({ authError: Object.assign(new Error("missing Auth account"), { code: "auth/user-not-found" }) });
  await assert.rejects(f.suspendUser(f.request()), { code: "internal" });
  assert.equal(f.profiles.get("target").authSyncPending, true);
  await assert.rejects(f.setUserRole(f.request({ role: "moderator" })), { code: "failed-precondition" });
  await assert.rejects(f.setUserStatus(f.request({ status: "approved" })), { code: "failed-precondition" });
  assert.deepEqual(await f.deleteUser(f.request()), { ok: true });
  assert.equal(f.profiles.has("target"), false);
  assert.equal(f.audit.size, 2);
});
