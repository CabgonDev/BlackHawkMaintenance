const assert = require("node:assert/strict");
const test = require("node:test");
const { Timestamp, FieldValue } = require("firebase-admin/firestore");
const { createDeviceBindingResetHandlers, RESET_GRANT_TTL_MS } = require("../deviceBindingResetHandlers");

const oldKey = "a".repeat(64);
const newKey = "b".repeat(64);
const installIdHash = "c".repeat(64);
const oldInstall = "d".repeat(64);

function fixture() {
  const account = { uid: "account", role: "user", status: "approved", deviceKeyId: oldKey, deviceInstallIdHash: oldInstall };
  const actor = { uid: "manager", role: "admin", status: "approved" };
  const audit = [];
  const db = {
    collection: name => ({ doc: id => ({ name, id }) }),
    runTransaction: async work => work(tx),
  };
  const tx = {
    async get(ref) {
      const value = ref.id === "manager" ? actor : account;
      return { ref, exists: true, get: field => value[field] };
    },
    update(ref, fields) {
      assert.equal(ref.id, account.uid);
      const value = fields.deviceBindingReset;
      if (FieldValue.delete().isEqual(value)) delete account.deviceBindingReset;
      else account.deviceBindingReset = {
        ...value,
        ...(value.reviewedBy ? { reviewedAt: Timestamp.now() } : {}),
      };
    },
    set(ref, fields) {
      assert.equal(ref.name, "admin_user_audit");
      audit.push(fields);
    },
  };
  const handlers = createDeviceBindingResetHandlers({
    firestore: () => db,
    auth: () => ({
      async verifyIdToken(id, checkRevoked) {
        assert.equal(checkRevoked, true);
        if (id === "revoked") throw new Error("revoked");
        return { uid: id };
      },
    }),
  });
  const token = { uid: account.uid, auth_time: Math.floor(Date.now() / 1000), firebase: { sign_in_provider: "password" } };
  const user = () => tx.get(db.collection("users").doc(account.uid));
  const submit = async (overrides = {}) => handlers.submit(tx, await user(), {
    token, keyId: newKey, installIdHash, diagnosticId: "DVC-TEST", ...overrides,
  });
  const review = (requestId, decision = "approve", uid = "manager", extra = {}) => handlers.review({
    auth: { uid }, rawRequest: { headers: { authorization: "Bearer " + uid } },
    data: { targetUid: account.uid, requestId, decision, ...extra },
  });
  const consume = async (requestId, overrides = {}) => handlers.consume(tx, await user(), {
    requestId, token, keyId: newKey, installIdHash, challenge: { get: () => Timestamp.now() }, ...overrides,
  });
  const details = async (key = newKey) => handlers.conflictDetails(await user(), key, installIdHash);
  return { account, actor, audit, token, submit, review, consume, details };
}

test("request and approval preserve the binding and issue a single short-lived grant", async () => {
  const f = fixture();
  const receipt = await f.submit();
  assert.equal(receipt.status, "pending");
  assert.equal((await f.details()).resetStatus, "pending");
  assert.deepEqual(await f.details(oldKey), {});
  assert.deepEqual(await f.submit(), receipt);
  assert.equal(await f.consume(receipt.requestId), false);
  await assert.rejects(f.submit({ keyId: "e".repeat(64) }), { code: "already-exists" });
  const before = Date.now();
  await f.review(receipt.requestId);
  const expiration = f.account.deviceBindingReset.expiresAt.toMillis();
  assert.ok(expiration >= before + RESET_GRANT_TTL_MS && expiration <= Date.now() + RESET_GRANT_TTL_MS);
  assert.equal((await f.submit()).status, "approved");
  assert.equal(f.account.deviceKeyId, oldKey);
  assert.equal(await f.consume(receipt.requestId), true);
  assert.equal(await f.consume(receipt.requestId), false);
  assert.deepEqual(f.audit.map(a => a.action), ["device_reset_request", "device_reset_approve", "device_reset_consume"]);
});

test("a rejection cannot be reused to approve a later request", async () => {
  const f = fixture();
  const first = await f.submit();
  await f.review(first.requestId, "reject");
  assert.equal((await f.details()).resetStatus, "rejected");
  assert.equal(await f.consume(first.requestId), false);
  const next = await f.submit();
  assert.notEqual(next.requestId, first.requestId);
  await assert.rejects(f.review(first.requestId), { code: "failed-precondition" });
  assert.equal(f.account.deviceBindingReset.status, "pending");
  assert.equal(f.account.deviceKeyId, oldKey);
});

test("a grant requires the same active profile, previous binding, installation and fresh challenge", async () => {
  const f = fixture();
  const { requestId } = await f.submit();
  await f.review(requestId);
  for (const input of [{ keyId: oldKey }, { installIdHash: null }, { token: null }, { challenge: null }]) {
    assert.equal(await f.consume(requestId, input), false);
  }
  await assert.rejects(f.consume(requestId, { challenge: { get: () => Timestamp.fromMillis(1) } }),
    { code: "failed-precondition" });
  f.account.deviceKeyId = "e".repeat(64);
  assert.equal(await f.consume(requestId), false);
  f.account.deviceKeyId = oldKey;
  f.account.authSyncPending = true;
  assert.equal(await f.consume(requestId), false);
  f.account.authSyncPending = false;
  f.account.deviceBindingReset.expiresAt = Timestamp.fromMillis(Date.now() - 1);
  assert.equal((await f.details()).resetStatus, "expired");
  assert.equal(await f.consume(requestId), false);
  assert.notEqual((await f.submit()).requestId, requestId);
});

test("review requires current admin privileges, a non-revoked identity and an exact folio", async () => {
  const f = fixture();
  const { requestId } = await f.submit();
  await assert.rejects(f.review(requestId, "approve", "revoked"), { code: "unauthenticated" });
  await assert.rejects(f.review(requestId, "approve", "account"), { code: "permission-denied" });
  await assert.rejects(f.review(requestId, "approve", "manager", { role: "developer" }), { code: "invalid-argument" });
  f.actor.role = "moderator";
  await assert.rejects(f.review(requestId), { code: "permission-denied" });
  f.actor.role = "admin";
  f.account.role = "developer";
  await assert.rejects(f.review(requestId), { code: "permission-denied" });
  f.account.role = "user";
  f.account.deletionPending = true;
  await assert.rejects(f.review(requestId), { code: "permission-denied" });
  f.account.deletionPending = false;
  await f.review(requestId);
  f.actor.status = "suspended";
  await assert.rejects(f.consume(requestId), { code: "permission-denied" });
});

test("only a fresh password login with a real binding conflict can request a change", async () => {
  const f = fixture();
  for (const token of [{ ...f.token, auth_time: 1 }, { ...f.token, firebase: { sign_in_provider: "anonymous" } }]) {
    await assert.rejects(f.submit({ token }), { code: "failed-precondition" });
  }
  await assert.rejects(f.submit({ keyId: oldKey, installIdHash: oldInstall }), { code: "failed-precondition" });
  assert.equal((await f.submit({ keyId: oldKey })).status, "pending");
  f.account.status = "suspended";
  await assert.rejects(f.submit(), { code: "permission-denied" });
});
