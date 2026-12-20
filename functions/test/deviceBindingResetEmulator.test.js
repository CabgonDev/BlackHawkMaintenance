const test = require("node:test");
const assert = require("node:assert/strict");
const { createHash, generateKeyPairSync, randomUUID, sign } = require("node:crypto");
const { deviceChallengeMessage } = require("../deviceChallengePolicy");

const authHost = process.env.FIREBASE_AUTH_EMULATOR_HOST;
const dbHost = process.env.FIRESTORE_EMULATOR_HOST;
const project = process.env.GCLOUD_PROJECT;

// Use the local Auth and Firestore emulators and invoke the exported callable
// handlers directly. App Check attestation itself requires a real installation.
test("device change commits exactly once after a signed login and review", {
  skip: !authHost || !dbHost,
}, async () => {
  assert.match(project || "", /^demo-/);
  for (const host of [authHost, dbHost]) assert.match(host, /^(127\.0\.0\.1|localhost):\d+$/);
  const functions = require("../index");
  const admin = require("firebase-admin");
  const db = admin.firestore();
  const auth = admin.auth();
  const created = [];
  const challenges = [];
  const password = randomUUID();

  async function account(role) {
    const email = "reset-" + randomUUID() + "@example.test";
    const { uid } = await auth.createUser({ email, password });
    const ref = db.collection("users").doc(uid);
    created.push({ ref, uid });
    await ref.set({ uid, email, role, status: "approved" });
    return { email, uid, ref };
  }

  async function login(user) {
    const endpoint = "http://" + authHost + "/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=demo";
    const response = await fetch(endpoint, {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email: user.email, password, returnSecureToken: true }),
    });
    assert.equal(response.status, 200);
    const { idToken } = await response.json();
    const token = await auth.verifyIdToken(idToken);
    return { auth: { uid: user.uid, token }, rawRequest: { headers: { authorization: "Bearer " + idToken } } };
  }

  function installation() {
    const { privateKey, publicKey } = generateKeyPairSync("ec", { namedCurve: "prime256v1" });
    const bytes = publicKey.export({ format: "der", type: "spki" });
    return {
      privateKey, publicKey: bytes.toString("base64"),
      keyId: createHash("sha256").update(bytes).digest("hex"),
      installIdHash: createHash("sha256").update(randomUUID()).digest("hex"),
    };
  }

  async function proof(session, phone, purpose, extra = {}) {
    const { keyId, privateKey, publicKey, installIdHash } = phone;
    const { challengeId, nonce } = await functions.issueDeviceChallenge.run({
      ...session, data: { purpose, keyId, installIdHash },
    });
    challenges.push(db.collection("device_challenges").doc(challengeId));
    const message = deviceChallengeMessage({ purpose, challengeId, nonce, uid: session.auth.uid, keyId, installIdHash });
    const signature = sign("sha256", Buffer.from(message), privateKey).toString("base64");
    return { ...session, data: { keyId, publicKey, installIdHash, challengeId, nonce, signature, ...extra } };
  }

  try {
    const member = await account("user");
    const reviewer = await account("admin");
    const original = installation();
    const replacement = installation();
    const firstLogin = await login(member);
    const adminLogin = await login(reviewer);
    const currentKey = async () => (await member.ref.get()).get("deviceKeyId");
    await functions.claimDevice.run(await proof(firstLogin, original, "claim", { allowClaim: true }));
    const unauthorized = await proof(firstLogin, replacement, "claim", { allowClaim: true });
    await assert.rejects(functions.claimDevice.run(unauthorized), { code: "failed-precondition" });
    async function assertOriginalStillWorks(expectedStatus, options) {
      const access = await functions.claimDevice.run(await proof(firstLogin, original, "claim", options));
      assert.equal(access.keyId, original.keyId);
      assert.equal((await member.ref.get()).get("deviceBindingReset.status"), expectedStatus);
    }
    const submission = await proof(firstLogin, replacement, "reset");
    const { requestId, status } = await functions.requestDeviceBindingReset.run(submission);
    assert.equal(status, "pending");
    assert.equal(await currentKey(), original.keyId);
    await assertOriginalStillWorks("pending", { allowClaim: false });
    const pendingRetry = await proof(firstLogin, replacement, "claim", { allowClaim: true });
    await assert.rejects(functions.claimDevice.run(pendingRetry), error =>
      error.code === "failed-precondition" && error.details.resetStatus === "pending" &&
      error.details.resetFolio === requestId.slice(0, 8).toUpperCase());
    await assert.rejects(functions.requestDeviceBindingReset.run(submission), { code: "failed-precondition" });
    const pending = await db.collection("users").where("deviceBindingReset.status", "==", "pending").get();
    assert.ok(pending.docs.some(doc => doc.id === member.uid && doc.get("deviceBindingReset.requestId") === requestId));

    const review = { ...adminLogin, data: { targetUid: member.uid, requestId, decision: "approve" } };
    const outcomes = await Promise.allSettled([
      functions.adminReviewDeviceBindingReset.run(review), functions.adminReviewDeviceBindingReset.run(review),
    ]);
    assert.equal(outcomes.filter(r => r.status === "fulfilled").length, 1);
    assert.equal(await currentKey(), original.keyId);
    const grant = { allowClaim: true, resetRequestId: requestId };
    await assertOriginalStillWorks("approved", { allowClaim: false });
    await assertOriginalStillWorks("approved", grant);
    const retry = await login(member);
    await assert.rejects(functions.claimDevice.run(await proof(retry, installation(), "claim", grant)),
      { code: "failed-precondition" });
    const confirmation = await proof(retry, replacement, "claim", grant);
    const result = await functions.claimDevice.run(confirmation);
    assert.equal(result.keyId, replacement.keyId);
    assert.equal(await currentKey(), replacement.keyId);
    assert.equal((await member.ref.get()).get("deviceBindingReset"), undefined);
    await assert.rejects(functions.claimDevice.run(confirmation), { code: "failed-precondition" });
    await assert.rejects(functions.claimDevice.run(await proof(retry, original, "claim", { allowClaim: true })),
      { code: "failed-precondition" });
    assert.equal(await currentKey(), replacement.keyId);
    const audit = await db.collection("admin_user_audit").where("requestId", "==", requestId).get();
    assert.deepEqual(audit.docs.map(doc => doc.get("action")).sort(),
      ["device_reset_approve", "device_reset_consume", "device_reset_request"]);
  } finally {
    for (const { ref, uid } of created) {
      const audit = await db.collection("admin_user_audit").where("targetUid", "==", uid).get();
      await Promise.all(audit.docs.map(entry => entry.ref.delete()));
      await ref.delete();
      await auth.deleteUser(uid);
    }
    await Promise.all(challenges.map(ref => ref.delete()));
    await admin.app().delete();
  }
});
