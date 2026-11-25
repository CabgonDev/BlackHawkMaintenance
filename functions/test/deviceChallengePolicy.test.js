const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const test = require("node:test");

const {
  createDeviceChallenge,
  isDeviceChallengeValid,
  deviceChallengeMessage,
  isLegacyDeviceProofAllowed,
} = require("../deviceChallengePolicy");

test("issues a cryptographically random nonce with a two-minute expiry", () => {
  const first = createDeviceChallenge({
    challengeId: "challenge-1",
    uid: "uid-1",
    purpose: "claim",
    keyId: "key-1",
    installIdHash: null,
    nowMillis: 1_000,
  });
  const second = createDeviceChallenge({
    challengeId: "challenge-2",
    uid: "uid-1",
    purpose: "claim",
    keyId: "key-1",
    installIdHash: null,
    nowMillis: 1_000,
  });

  assert.equal(Buffer.from(first.nonce, "base64url").length, 32);
  assert.notEqual(first.nonce, second.nonce);
  assert.equal(first.expiresAtMillis, 121_000);
  assert.equal(first.nonceHash, crypto.createHash("sha256").update(first.nonce).digest("hex"));
});

test("accepts a live challenge only for its bound identity and operation", () => {
  const challenge = createDeviceChallenge({
    challengeId: "challenge-1",
    uid: "uid-1",
    purpose: "rebind",
    keyId: "key-1",
    installIdHash: "install-1",
    nowMillis: 1_000,
  });
  const record = { ...challenge, consumedAt: null };
  const expected = {
    challengeId: "challenge-1",
    uid: "uid-1",
    purpose: "rebind",
    keyId: "key-1",
    installIdHash: "install-1",
  };

  assert.equal(isDeviceChallengeValid(record, expected, challenge.nonce, 2_000), true);
  assert.equal(isDeviceChallengeValid(record, { ...expected, uid: "other" }, challenge.nonce, 2_000), false);
  assert.equal(isDeviceChallengeValid(record, { ...expected, purpose: "claim" }, challenge.nonce, 2_000), false);
  assert.equal(isDeviceChallengeValid(record, expected, "wrong-nonce", 2_000), false);
});

test("rejects expired and consumed challenges", () => {
  const challenge = createDeviceChallenge({
    challengeId: "challenge-1",
    uid: "uid-1",
    purpose: "claim",
    keyId: "key-1",
    installIdHash: null,
    nowMillis: 1_000,
  });
  const expected = {
    challengeId: "challenge-1",
    uid: "uid-1",
    purpose: "claim",
    keyId: "key-1",
    installIdHash: null,
  };

  assert.equal(isDeviceChallengeValid({ ...challenge, consumedAt: null }, expected, challenge.nonce, 121_000), false);
  assert.equal(isDeviceChallengeValid({ ...challenge, consumedAt: 2_000 }, expected, challenge.nonce, 2_000), false);
});

test("accepts Firestore timestamp-shaped expiry values", () => {
  const challenge = createDeviceChallenge({
    challengeId: "challenge-1",
    uid: "uid-1",
    purpose: "claim",
    keyId: "key-1",
    installIdHash: null,
    nowMillis: 1_000,
  });
  const expected = {
    challengeId: "challenge-1",
    uid: "uid-1",
    purpose: "claim",
    keyId: "key-1",
    installIdHash: null,
  };
  assert.equal(isDeviceChallengeValid({
    ...challenge,
    expiresAtMillis: undefined,
    expiresAt: { toMillis: () => challenge.expiresAtMillis },
    consumedAt: null,
  }, expected, challenge.nonce, 2_000), true);
});

test("signature message includes every challenge binding", () => {
  assert.equal(
    deviceChallengeMessage({
      challengeId: "challenge-1",
      purpose: "release",
      nonce: "nonce-1",
      uid: "uid-1",
      keyId: "key-1",
      installIdHash: null,
    }),
    "blackhawk-device-v3:release:challenge-1:nonce-1:uid-1:key-1:-"
  );
});

test("legacy device proofs stop after the account completes the nonce migration", () => {
  assert.equal(isLegacyDeviceProofAllowed(null), true);
  assert.equal(isLegacyDeviceProofAllowed(549), true);
  assert.equal(isLegacyDeviceProofAllowed(550), false);
  assert.equal(isLegacyDeviceProofAllowed("invalid"), false);
});
