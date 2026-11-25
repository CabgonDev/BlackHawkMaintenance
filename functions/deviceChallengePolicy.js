const crypto = require("node:crypto");

const DEVICE_CHALLENGE_TTL_MS = 2 * 60 * 1000;
const DEVICE_CHALLENGE_VERSION_CODE = 550;

function createDeviceChallenge({
  challengeId,
  uid,
  purpose,
  keyId,
  installIdHash,
  nowMillis = Date.now(),
}) {
  const nonce = crypto.randomBytes(32).toString("base64url");
  const nonceHash = crypto.createHash("sha256").update(nonce).digest("hex");
  return {
    challengeId,
    uid,
    purpose,
    keyId,
    installIdHash,
    nonce,
    nonceHash,
    expiresAtMillis: nowMillis + DEVICE_CHALLENGE_TTL_MS,
  };
}

function deviceChallengeMessage({
  challengeId,
  purpose,
  nonce,
  uid,
  keyId,
  installIdHash,
}) {
  return `blackhawk-device-v3:${purpose}:${challengeId}:${nonce}:${uid}:${keyId}:${installIdHash || "-"}`;
}

function isDeviceChallengeValid(record, expected, nonce, nowMillis = Date.now()) {
  if (!record || !expected || typeof nonce !== "string" || !nonce) return false;
  if (record.consumedAt != null) return false;

  const expiresAtMillis = Number(
    record.expiresAtMillis != null
      ? record.expiresAtMillis
      : record.expiresAt?.toMillis?.()
  );
  if (!Number.isFinite(expiresAtMillis) || expiresAtMillis <= nowMillis) return false;

  const fieldsMatch = ["challengeId", "uid", "purpose", "keyId", "installIdHash"]
    .every((field) => record[field] === expected[field]);
  if (!fieldsMatch) return false;

  const nonceHash = crypto.createHash("sha256").update(nonce).digest("hex");
  return nonceHash === record.nonceHash;
}

function isLegacyDeviceProofAllowed(storedVersion) {
  const version = storedVersion == null ? 0 : Number(storedVersion);
  return Number.isSafeInteger(version) && version < DEVICE_CHALLENGE_VERSION_CODE;
}

module.exports = {
  DEVICE_CHALLENGE_TTL_MS,
  DEVICE_CHALLENGE_VERSION_CODE,
  createDeviceChallenge,
  deviceChallengeMessage,
  isLegacyDeviceProofAllowed,
  isDeviceChallengeValid,
};
