const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const admin = require("firebase-admin");
const { rebindDevice } = require("../index");

const uid = "negative-test-user";
const installIdHash = "a".repeat(64);
const { privateKey, publicKey } = crypto.generateKeyPairSync("ec", { namedCurve: "prime256v1" });
const publicKeyBytes = publicKey.export({ type: "spki", format: "der" });
const publicKeyBase64 = publicKeyBytes.toString("base64");
const keyId = crypto.createHash("sha256").update(publicKeyBytes).digest("hex");

function signedPayload(hash = installIdHash) {
  const challenge = `blackhawk-device-rebind-v1:${uid}:${publicKeyBase64}:${hash}`;
  const signer = crypto.createSign("SHA256");
  signer.update(challenge, "utf8");
  signer.end();
  return {
    publicKey: publicKeyBase64,
    signature: signer.sign(privateKey).toString("base64"),
    keyId,
    installIdHash: hash,
  };
}

function auth({ authTime = Math.floor(Date.now() / 1000), provider = "password" } = {}) {
  return { uid, token: { auth_time: authTime, firebase: { sign_in_provider: provider } } };
}

async function expectCode(name, request, expectedCode) {
  await assert.rejects(
    () => rebindDevice.run(request),
    (error) => {
      assert.equal(error.code, expectedCode, `${name}: unexpected code`);
      return true;
    },
    `${name}: request unexpectedly succeeded`
  );
  console.log(`PASS ${name}: ${expectedCode}`);
}

async function main() {
  await expectCode("unauthenticated", { data: {}, auth: null }, "unauthenticated");
  await expectCode(
    "missing continuity hash",
    { data: { ...signedPayload(), installIdHash: "" }, auth: auth() },
    "invalid-argument"
  );
  await expectCode(
    "stale password authentication",
    { data: signedPayload(), auth: auth({ authTime: Math.floor(Date.now() / 1000) - 601 }) },
    "failed-precondition"
  );
  await expectCode(
    "unsupported authentication provider",
    { data: signedPayload(), auth: auth({ provider: "google.com" }) },
    "failed-precondition"
  );

  const originalFirestore = admin.firestore;
  Object.defineProperty(admin, "firestore", {
    configurable: true,
    writable: true,
    value: () => ({
    collection: () => ({ doc: () => ({}) }),
    runTransaction: async (work) => work({
      get: async () => ({
        exists: true,
        get: (field) => ({
          uid,
          status: "approved",
          deviceKeyId: "previous-key",
          deviceInstallIdHash: "b".repeat(64),
        }[field]),
      }),
      set: () => undefined,
    }),
    }),
  });
  try {
    await expectCode(
      "different installation hash",
      { data: signedPayload(), auth: auth() },
      "failed-precondition"
    );
  } finally {
    Object.defineProperty(admin, "firestore", {
      configurable: true,
      writable: true,
      value: originalFirestore,
    });
  }
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
