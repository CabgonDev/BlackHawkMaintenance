const functions = { https: require("firebase-functions/v2/https") };
const { onDocumentCreated, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const admin = require("firebase-admin");
const { FieldValue, Timestamp } = require("firebase-admin/firestore");
const crypto = require("crypto");
const {
  DEVICE_CHALLENGE_VERSION_CODE,
  createDeviceChallenge,
  deviceChallengeMessage,
  isLegacyDeviceProofAllowed,
  isDeviceChallengeValid,
} = require("./deviceChallengePolicy");
const { createAdminUserHandlers } = require("./adminUserHandlers");
const { createDeviceBindingResetHandlers } = require("./deviceBindingResetHandlers");
const { createDeveloperNotificationHandlers } = require("./developerNotificationHandlers");

admin.initializeApp();
const deviceResets = createDeviceBindingResetHandlers(admin);
const developerNotifications = createDeveloperNotificationHandlers(admin, functions.https.HttpsError);

exports.registerDeveloperNotificationInstallation = functions.https.onCall(
  { enforceAppCheck: true }, developerNotifications.registerInstallation
);
exports.unregisterDeveloperNotificationInstallation = functions.https.onCall(
  { enforceAppCheck: true }, developerNotifications.unregisterInstallation
);
exports.notifyDeveloperOnNewUser = onDocumentCreated(
  "users/{uid}", developerNotifications.notifyNewUser
);
exports.notifyDeveloperOnDeviceReset = onDocumentUpdated(
  "users/{uid}", developerNotifications.notifyDeviceReset
);

function boundedText(value, fallback, maxLength) {
  const text = typeof value === "string" ? value.trim() : "";
  if (!text || text.length > maxLength || /[\r\n]/.test(text)) return fallback;
  return text;
}

function normalizeDiagnosticId(value) {
  const text = typeof value === "string" ? value.trim() : "";
  return /^[A-Za-z0-9_-]{4,32}$/.test(text)
    ? text
    : crypto.randomBytes(6).toString("hex");
}

function deviceBindingError(code, message, reason, diagnosticId, details = {}) {
  return new functions.https.HttpsError(code, message, {
    ...details,
    reason,
    diagnosticId: normalizeDiagnosticId(diagnosticId),
  });
}


/**
 * Stores a sanitized, authenticated diagnostic event so an administrator can
 * investigate a remote installation without requiring logcat access.
 */
// This endpoint intentionally relies on Firebase Auth instead of App Check so it can
// report App Check failures from remote installations. It accepts metadata only.
exports.recordDeviceDiagnostic = functions.https.onCall({enforceAppCheck: false}, async (request) => {
  const auth = request?.auth;
  if (!auth?.uid) {
    throw new functions.https.HttpsError("unauthenticated", "Auth requerida.");
  }

  const payload = request.data && typeof request.data === "object" ? request.data : {};
  const diagnosticId = normalizeDiagnosticId(payload.clientDiagnosticId);
  const operation = boundedText(payload.operation, "unknown", 24);
  const stage = boundedText(payload.stage, "unknown", 32);
  const errorCode = boundedText(payload.errorCode, "UNKNOWN", 64);
  const reason = boundedText(payload.reason, "unknown", 64);
  const appVersionName = boundedText(payload.appVersionName, "unknown", 100);
  const appVersionCode = Number(payload.appVersionCode);

  if (!["claim", "rebind", "release", "reset"].includes(operation) ||
      !Number.isSafeInteger(appVersionCode) || appVersionCode < 1 || appVersionCode > 100000000) {
    throw new functions.https.HttpsError("invalid-argument", "Diagnóstico inválido.");
  }

  await admin.firestore().collection("device_diagnostics").add({
    diagnosticId,
    operation,
    stage,
    errorCode,
    reason,
    allowClaim: payload.allowClaim === true,
    hasLocalKey: payload.hasLocalKey === true,
    hasLocalBinding: payload.hasLocalBinding === true,
    hasInstallId: payload.hasInstallId === true,
    appVersionCode,
    appVersionName,
    createdAt: FieldValue.serverTimestamp(),
  });

  console.log("[recordDeviceDiagnostic] saved", {
    diagnosticId,
    operation,
    stage,
    errorCode,
    reason,
  });
  return { ok: true, diagnosticId };
});

exports.pingAuth = functions.https.onCall({enforceAppCheck: true}, async (request) => {
  // Diagnostic only. Never echo tokens, UID values, or arbitrary payload keys.
  return {
    hasAuth: !!request?.auth,
  };
});

exports.issueDeviceChallenge = functions.https.onCall({enforceAppCheck: true}, async (request) => {
  const auth = request?.auth;
  const payload = request.data && typeof request.data === "object" ? request.data : {};
  const diagnosticId = normalizeDiagnosticId(payload.diagnosticId);
  const purpose = typeof payload.purpose === "string" ? payload.purpose.trim() : "";
  const keyId = typeof payload.keyId === "string" ? payload.keyId.trim() : "";
  const installIdHash = payload.installIdHash == null ? null : String(payload.installIdHash).trim().toLowerCase();

  console.log("[issueDeviceChallenge] entered", {
    diagnosticId,
    purpose,
    authValid: Boolean(auth?.uid),
  });

  if (!auth?.uid) {
    throw new functions.https.HttpsError("unauthenticated", "Auth requerida.", {
      reason: "missing-auth",
      diagnosticId,
    });
  }

  console.log("[issueDeviceChallenge] authenticated", {
    diagnosticId,
    purpose,
  });
  if (!["claim", "rebind", "release", "reset"].includes(purpose) || !/^[0-9a-f]{64}$/.test(keyId)) {
    throw new functions.https.HttpsError("invalid-argument", "Desafío de dispositivo inválido.");
  }
  if (installIdHash !== null && !/^[0-9a-f]{64}$/.test(installIdHash)) {
    throw new functions.https.HttpsError("invalid-argument", "Identificador de instalación inválido.");
  }

  const challengeId = crypto.randomUUID();
  const challenge = createDeviceChallenge({
    challengeId,
    uid: auth.uid,
    purpose,
    keyId,
    installIdHash,
  });
  await admin.firestore().collection("device_challenges").doc(challengeId).set({
    challengeId: challenge.challengeId,
    uid: challenge.uid,
    purpose: challenge.purpose,
    keyId: challenge.keyId,
    installIdHash: challenge.installIdHash,
    diagnosticId,
    nonceHash: challenge.nonceHash,
    expiresAt: Timestamp.fromMillis(challenge.expiresAtMillis),
    createdAt: FieldValue.serverTimestamp(),
    consumedAt: null,
  });
  return {
    challengeId: challenge.challengeId,
    nonce: challenge.nonce,
    expiresAtMillis: challenge.expiresAtMillis,
  };
});

async function loadDeviceChallenge(request, purpose, keyId, installIdHash) {
  const payload = request.data && typeof request.data === "object" ? request.data : {};
  const challengeId = typeof payload.challengeId === "string" ? payload.challengeId.trim() : "";
  const nonce = typeof payload.nonce === "string" ? payload.nonce.trim() : "";
  if (!challengeId || !nonce) {
    throw new functions.https.HttpsError("invalid-argument", "Desafío de dispositivo requerido.");
  }
  const ref = admin.firestore().collection("device_challenges").doc(challengeId);
  const snapshot = await ref.get();
  const record = snapshot.exists ? snapshot.data() : null;
  const expected = {
    challengeId,
    uid: request.auth.uid,
    purpose,
    keyId,
    installIdHash: installIdHash || null,
  };
  if (!isDeviceChallengeValid(record, expected, nonce)) {
    throw new functions.https.HttpsError("failed-precondition", "Desafío de dispositivo expirado o inválido.");
  }
  return { ref, record, nonce, challengeId };
}

function verifyDeviceSignature(publicKeyBytes, signatureBytes, challenge) {
  const verifier = crypto.createVerify("SHA256");
  const message = typeof challenge === "string" ? challenge : deviceChallengeMessage(challenge);
  verifier.update(message, "utf8");
  verifier.end();
  return verifier.verify(
    { key: publicKeyBytes, format: "der", type: "spki" },
    signatureBytes
  );
}

function legacyDeviceChallenge(purpose, uid, publicKey, installIdHash) {
  if (purpose === "claim") {
    return installIdHash
      ? `blackhawk-device-v2:${uid}:${publicKey}:${installIdHash}`
      : `blackhawk-device-v1:${uid}:${publicKey}`;
  }
  if (purpose === "rebind") {
    return `blackhawk-device-rebind-v1:${uid}:${publicKey}:${installIdHash}`;
  }
  return `blackhawk-device-release-v1:${uid}:${publicKey}`;
}

async function legacyProofStillAllowed(uid) {
  try {
    const userDoc = await admin.firestore().collection("users").doc(uid).get();
    if (!userDoc.exists) return false;
    return isLegacyDeviceProofAllowed(userDoc.get("deviceChallengeVersion"));
  } catch (_) {
    return false;
  }
}

async function verifyDeviceProof(request, {
  purpose,
  keyId,
  installIdHash,
  publicKey,
  publicKeyBytes,
  signatureBytes,
}) {
  const payload = request.data && typeof request.data === "object" ? request.data : {};
  const hasChallengeId = typeof payload.challengeId === "string" && payload.challengeId.trim();
  const hasNonce = typeof payload.nonce === "string" && payload.nonce.trim();
  if (hasChallengeId || hasNonce) {
    if (!hasChallengeId || !hasNonce) {
      throw new functions.https.HttpsError("invalid-argument", "Desafío de dispositivo incompleto.");
    }
    const challenge = await loadDeviceChallenge(request, purpose, keyId, installIdHash);
    const validSignature = verifyDeviceSignature(publicKeyBytes, signatureBytes, {
      challengeId: challenge.challengeId,
      purpose,
      nonce: challenge.nonce,
      uid: request.auth.uid,
      keyId,
      installIdHash,
    });
    if (!validSignature) {
      throw new functions.https.HttpsError("permission-denied", "Prueba de dispositivo inválida.");
    }
    return challenge;
  }

  if (!(await legacyProofStillAllowed(request.auth.uid))) {
    throw new functions.https.HttpsError("failed-precondition", "La prueba estática de dispositivo ya no está permitida.");
  }
  const legacyMessage = legacyDeviceChallenge(purpose, request.auth.uid, publicKey, installIdHash);
  if (!verifyDeviceSignature(publicKeyBytes, signatureBytes, legacyMessage)) {
    throw new functions.https.HttpsError("permission-denied", "Prueba de dispositivo inválida.");
  }
  return null;
}

/**
 * Binds one non-exportable Android Keystore public key to an approved account.
 * The UID always comes from Firebase Auth; it is never accepted from JSON.
 */
async function claimOrRequestReset(request, requestReset) {
  const purpose = requestReset ? "reset" : "claim";
  const data = request.data;
  const auth = request.auth;
  const payload = data && typeof data === "object" ? data : {};
  const diagnosticId = normalizeDiagnosticId(payload.diagnosticId);
  const logClaimDevice = (event, fields = {}) => {
    console.log(`[${requestReset ? "requestDeviceBindingReset" : "claimDevice"}] ${event}`, { diagnosticId, ...fields });
  };

  logClaimDevice("request received", {
    authValid: Boolean(auth?.uid),
  });

  if (!auth?.uid) {
    logClaimDevice("rejected", { reason: "unauthenticated" });
    throw new functions.https.HttpsError("unauthenticated", "Auth requerida.", {
      reason: "unauthenticated",
      diagnosticId,
    });
  }

  const publicKey = typeof payload.publicKey === "string" ? payload.publicKey.trim() : "";
  const signature = typeof payload.signature === "string" ? payload.signature.trim() : "";
  const keyId = typeof payload.keyId === "string" ? payload.keyId.trim() : "";
  const installIdHash = typeof payload.installIdHash === "string" ? payload.installIdHash.trim().toLowerCase() : null;
  const allowClaim = payload.allowClaim === true;
  const resetRequestId = payload.resetRequestId;
  if (requestReset && Object.keys(payload).some(key =>
    !["publicKey", "signature", "keyId", "installIdHash", "diagnosticId", "challengeId", "nonce"].includes(key))) {
    throw new functions.https.HttpsError("invalid-argument", "Solicitud inválida.");
  }
  if (requestReset || resetRequestId != null) {
    if (!payload.challengeId || !payload.nonce || typeof payload.challengeId !== "string" ||
        typeof payload.nonce !== "string" || !payload.challengeId.trim() || !payload.nonce.trim() ||
        (!requestReset && (!allowClaim || typeof resetRequestId !== "string" || resetRequestId.length !== 36))) {
      throw new functions.https.HttpsError("invalid-argument", "El restablecimiento requiere un desafío nuevo.");
    }
  }

  logClaimDevice("payload parsed", {
    hasPublicKey: Boolean(publicKey),
    publicKeyLength: publicKey.length,
    hasSignature: Boolean(signature),
    signatureLength: signature.length,
    hasKeyId: Boolean(keyId),
    keyIdLength: keyId.length,
    allowClaim,
  });

  if (!publicKey || !signature || !keyId || publicKey.length > 4096 || signature.length > 1024) {
    logClaimDevice("rejected", { reason: "incomplete-proof" });
    throw new functions.https.HttpsError("invalid-argument", "Prueba de dispositivo incompleta.");
  }
  if (installIdHash && !/^[0-9a-f]{64}$/.test(installIdHash)) {
    logClaimDevice("rejected", { reason: "invalid-install-id" });
    throw new functions.https.HttpsError("invalid-argument", "Identificador de instalación inválido.");
  }

  let publicKeyBytes;
  let signatureBytes;
  try {
    publicKeyBytes = Buffer.from(publicKey, "base64");
    signatureBytes = Buffer.from(signature, "base64");
    if (publicKeyBytes.length < 32 || signatureBytes.length < 32) throw new Error("short proof");
  } catch (_) {
    logClaimDevice("rejected", { reason: "invalid-base64-proof" });
    throw new functions.https.HttpsError("invalid-argument", "Prueba de dispositivo inválida.");
  }

  const calculatedKeyId = crypto.createHash("sha256").update(publicKeyBytes).digest("hex");
  if (calculatedKeyId !== keyId) {
    logClaimDevice("rejected", { reason: "key-id-mismatch" });
    throw deviceBindingError(
      "invalid-argument",
      "Identificador de dispositivo inválido.",
      "key-id-mismatch",
      diagnosticId
    );
  }

  const deviceChallenge = await verifyDeviceProof(request, {
    purpose, keyId, installIdHash, publicKey, publicKeyBytes, signatureBytes,
  });

  logClaimDevice("proof verified", { allowClaim });
  const token = requestReset || resetRequestId != null ? await deviceResets.verifyLogin(request) : null;
  const userRef = admin.firestore().collection("users").doc(auth.uid);
  try {
    const result = await admin.firestore().runTransaction(async (tx) => {
      const [userDoc, challengeDoc] = deviceChallenge
        ? await Promise.all([tx.get(userRef), tx.get(deviceChallenge.ref)])
        : [await tx.get(userRef), null];
      if (!userDoc.exists) {
        logClaimDevice("rejected", { reason: "profile-not-found" });
        throw new functions.https.HttpsError("not-found", "Perfil no encontrado.");
      }
      if (!deviceChallenge && !isLegacyDeviceProofAllowed(userDoc.get("deviceChallengeVersion"))) {
        throw new functions.https.HttpsError("failed-precondition", "La prueba estática de dispositivo ya no está permitida.");
      }
      if (deviceChallenge && (!challengeDoc?.exists || !isDeviceChallengeValid(
        challengeDoc.data(),
        { challengeId: deviceChallenge.challengeId, uid: auth.uid, purpose, keyId, installIdHash },
        deviceChallenge.nonce
      ))) {
        throw new functions.https.HttpsError("failed-precondition", "Desafío de dispositivo expirado o reutilizado.");
      }

      const profileUid = String(userDoc.get("uid") || "").trim();
      const status = String(userDoc.get("status") || "").trim().toLowerCase();
      if (profileUid !== auth.uid || status !== "approved") {
        logClaimDevice("rejected", {
          reason: "profile-not-authorized",
          profileUidMatches: profileUid === auth.uid,
          status,
        });
        throw deviceBindingError(
          "permission-denied",
          "Cuenta no autorizada.",
          "profile-not-authorized",
          diagnosticId
        );
      }

      if (userDoc.get("authSyncPending") === true || userDoc.get("deletionPending") === true) {
        throw deviceBindingError("permission-denied", "Cuenta no autorizada.", "profile-not-authorized", diagnosticId);
      }

      if (requestReset) {
        const result = deviceResets.submit(tx, userDoc, { token, keyId, installIdHash, diagnosticId });
        tx.update(deviceChallenge.ref, { consumedAt: FieldValue.serverTimestamp() });
        return result;
      }

      const storedKeyId = String(userDoc.get("deviceKeyId") || "").trim();
      const storedInstallIdHash = String(userDoc.get("deviceInstallIdHash") || "").trim().toLowerCase();
      const differentKey = storedKeyId && storedKeyId !== keyId;
      const differentInstall = storedKeyId === keyId && storedInstallIdHash &&
        installIdHash && storedInstallIdHash !== installIdHash;
      const replacing = Boolean(differentKey || differentInstall);
      if (replacing && !await deviceResets.consume(tx, userDoc, {
        token, requestId: resetRequestId, keyId, installIdHash, challenge: challengeDoc,
      })) {
        const reason = differentKey ? "different-device-already-bound" : "install-continuity-mismatch";
        logClaimDevice("rejected", { reason });
        throw deviceBindingError("failed-precondition",
          differentKey ? "Dispositivo no autorizado." : "Instalación no autorizada.", reason, diagnosticId,
          deviceResets.conflictDetails(userDoc, keyId, installIdHash));
      }
      if (!storedKeyId && !allowClaim) {
        logClaimDevice("rejected", { reason: "claim-not-allowed" });
        throw deviceBindingError(
            "failed-precondition",
            "La cuenta aún no tiene dispositivo vinculado.",
            "claim-not-allowed",
            diagnosticId
          );
      }

      const update = {
        deviceKeyId: keyId,
        devicePublicKey: publicKey,
        deviceLastSeenAt: FieldValue.serverTimestamp(),
      };
      if (installIdHash) update.deviceInstallIdHash = installIdHash;
      if (!storedKeyId || replacing) update.deviceClaimedAt = FieldValue.serverTimestamp();
      if (replacing) {
        update.deviceReboundAt = FieldValue.serverTimestamp();
        if (!installIdHash) update.deviceInstallIdHash = FieldValue.delete();
      }
      if (!storedKeyId && userDoc.get("deviceBindingReset")) update.deviceBindingReset = FieldValue.delete();
      if (deviceChallenge) update.deviceChallengeVersion = DEVICE_CHALLENGE_VERSION_CODE;
      tx.set(userRef, update, { merge: true });
      if (deviceChallenge) {
        tx.update(deviceChallenge.ref, { consumedAt: FieldValue.serverTimestamp() });
      }
      return { ok: true, keyId };
    });
    logClaimDevice("request succeeded");
    return result;
  } catch (error) {
    logClaimDevice("request failed", {
      code: error?.code || "internal",
    });
    if (error instanceof functions.https.HttpsError) throw error;
    console.error("[claimDevice] transaction failed");
    throw new functions.https.HttpsError("internal", "No se pudo validar el dispositivo.");
  }
}

exports.claimDevice = functions.https.onCall({enforceAppCheck: true},
  request => claimOrRequestReset(request, false));
exports.requestDeviceBindingReset = functions.https.onCall({enforceAppCheck: true},
  request => claimOrRequestReset(request, true));
exports.adminReviewDeviceBindingReset = functions.https.onCall({enforceAppCheck: true}, deviceResets.review);

/**
 * Records the authenticated app installation's version and most recent
 * presence. The UID and timestamp are always server-controlled; the client
 * can only report its build metadata for its own approved profile.
 */
exports.reportAppPresence = functions.https.onCall({enforceAppCheck: true}, async (request) => {
  const data = request?.data;
  const auth = request?.auth;
  if (!auth?.uid) {
    throw new functions.https.HttpsError("unauthenticated", "Auth requerida.");
  }

  const payload = data && typeof data === "object" ? data : {};
  const appVersionCode = payload.appVersionCode;
  const appVersionName = typeof payload.appVersionName === "string"
    ? payload.appVersionName.trim()
    : "";

  if (!Number.isSafeInteger(appVersionCode) || appVersionCode < 1 || appVersionCode > 100000000) {
    throw new functions.https.HttpsError("invalid-argument", "Versión de aplicación inválida.");
  }
  if (!appVersionName || appVersionName.length > 100) {
    throw new functions.https.HttpsError("invalid-argument", "Nombre de versión inválido.");
  }

  const userRef = admin.firestore().collection("users").doc(auth.uid);
  try {
    const userDoc = await userRef.get();
    if (!userDoc.exists) {
      throw new functions.https.HttpsError("not-found", "Perfil no encontrado.");
    }

    const profileUid = String(userDoc.get("uid") || "").trim();
    const status = String(userDoc.get("status") || "").trim().toLowerCase();
    if (profileUid !== auth.uid || status !== "approved") {
      throw new functions.https.HttpsError("permission-denied", "Cuenta no autorizada.");
    }

    await userRef.set({
      appVersionCode,
      appVersionName,
      appLastSeenAt: FieldValue.serverTimestamp(),
    }, { merge: true });
  } catch (error) {
    if (error instanceof functions.https.HttpsError) throw error;
    console.error("[reportAppPresence] request failed");
    throw new functions.https.HttpsError("internal", "No se pudo registrar la versión de la aplicación.");
  }

  return { ok: true };
});

/**
 * Releases the authenticated account's device binding after proving possession
 * of the currently bound Android Keystore key.
 */
exports.releaseDevice = functions.https.onCall({enforceAppCheck: true}, async (request) => {
  const auth = request.auth;
  if (!auth?.uid) {
    throw new functions.https.HttpsError("unauthenticated", "Auth requerida.");
  }

  const payload = request.data && typeof request.data === "object" ? request.data : {};
  const diagnosticId = normalizeDiagnosticId(payload.diagnosticId);
  const publicKey = typeof payload.publicKey === "string" ? payload.publicKey.trim() : "";
  const signature = typeof payload.signature === "string" ? payload.signature.trim() : "";
  const keyId = typeof payload.keyId === "string" ? payload.keyId.trim() : "";

  if (!publicKey || !signature || !keyId || publicKey.length > 4096 || signature.length > 1024) {
    throw new functions.https.HttpsError("invalid-argument", "Prueba de dispositivo incompleta.");
  }

  let publicKeyBytes;
  let signatureBytes;
  try {
    publicKeyBytes = Buffer.from(publicKey, "base64");
    signatureBytes = Buffer.from(signature, "base64");
    if (publicKeyBytes.length < 32 || signatureBytes.length < 32) throw new Error("short proof");
  } catch (_) {
    throw new functions.https.HttpsError("invalid-argument", "Prueba de dispositivo inválida.");
  }

  const calculatedKeyId = crypto.createHash("sha256").update(publicKeyBytes).digest("hex");
  if (calculatedKeyId !== keyId) {
    throw new functions.https.HttpsError("invalid-argument", "Identificador de dispositivo inválido.");
  }

  const deviceChallenge = await verifyDeviceProof(request, {
    purpose: "release", keyId, installIdHash: null, publicKey, publicKeyBytes, signatureBytes,
  });

  const userRef = admin.firestore().collection("users").doc(auth.uid);
  try {
    await admin.firestore().runTransaction(async (tx) => {
      const [userDoc, challengeDoc] = deviceChallenge
        ? await Promise.all([tx.get(userRef), tx.get(deviceChallenge.ref)])
        : [await tx.get(userRef), null];
      if (!userDoc.exists) throw new functions.https.HttpsError("not-found", "Perfil no encontrado.");
      if (!deviceChallenge && !isLegacyDeviceProofAllowed(userDoc.get("deviceChallengeVersion"))) {
        throw new functions.https.HttpsError("failed-precondition", "La prueba estática de dispositivo ya no está permitida.");
      }
      if (deviceChallenge && (!challengeDoc?.exists || !isDeviceChallengeValid(
        challengeDoc.data(),
        { challengeId: deviceChallenge.challengeId, uid: auth.uid, purpose: "release", keyId, installIdHash: null },
        deviceChallenge.nonce
      ))) {
        throw new functions.https.HttpsError("failed-precondition", "Desafío de dispositivo expirado o reutilizado.");
      }

      const profileUid = String(userDoc.get("uid") || "").trim();
      const status = String(userDoc.get("status") || "").trim().toLowerCase();
      if (profileUid !== auth.uid || status !== "approved") {
        throw deviceBindingError(
          "permission-denied",
          "Cuenta no autorizada.",
          "profile-not-authorized",
          diagnosticId
        );
      }

      const storedKeyId = String(userDoc.get("deviceKeyId") || "").trim();
      const storedPublicKey = String(userDoc.get("devicePublicKey") || "").trim();
      if (!storedKeyId) {
        if (deviceChallenge) {
          tx.update(userRef, { deviceChallengeVersion: DEVICE_CHALLENGE_VERSION_CODE });
          tx.update(deviceChallenge.ref, { consumedAt: FieldValue.serverTimestamp() });
        }
        return;
      }
      if (storedKeyId !== keyId || storedPublicKey !== publicKey) {
        throw deviceBindingError(
            "failed-precondition",
            "Dispositivo no autorizado.",
            "different-device-already-bound",
            diagnosticId
          );
      }

      tx.update(userRef, {
        deviceBindingReset: FieldValue.delete(),
        deviceKeyId: FieldValue.delete(),
        devicePublicKey: FieldValue.delete(),
        deviceClaimedAt: FieldValue.delete(),
        deviceLastSeenAt: FieldValue.delete(),
        deviceInstallIdHash: FieldValue.delete(),
        deviceReboundAt: FieldValue.delete(),
        ...(deviceChallenge ? { deviceChallengeVersion: DEVICE_CHALLENGE_VERSION_CODE } : {}),
      });
      if (deviceChallenge) {
        tx.update(deviceChallenge.ref, { consumedAt: FieldValue.serverTimestamp() });
      }
    });
  } catch (error) {
    if (error instanceof functions.https.HttpsError) throw error;
    console.error("[releaseDevice] transaction failed");
    throw new functions.https.HttpsError("internal", "No se pudo desvincular el dispositivo.");
  }

  return { ok: true };
});

/**
 * Rotates a lost installation key after a clean reinstall. This endpoint is
 * deliberately separate from claimDevice: it requires a recent password
 * authentication and the continuity hash recorded by the previous key.
 */
exports.rebindDevice = functions.https.onCall({enforceAppCheck: true}, async (request) => {
  const auth = request.auth;
  const payload = request.data && typeof request.data === "object" ? request.data : {};
  const diagnosticId = normalizeDiagnosticId(payload.diagnosticId);
  const logRebind = (event, fields = {}) => console.log(`[rebindDevice] ${event}`, { diagnosticId, ...fields });
  logRebind("request received", { authValid: Boolean(auth?.uid) });
  if (!auth?.uid) {
    throw new functions.https.HttpsError("unauthenticated", "Auth requerida.");
  }

  const authTime = Number(auth.token?.auth_time || 0);
  const nowSeconds = Math.floor(Date.now() / 1000);
  if (!Number.isSafeInteger(authTime) || nowSeconds - authTime > 10 * 60 || authTime > nowSeconds + 60) {
    throw deviceBindingError(
      "failed-precondition",
      "Vuelve a iniciar sesión con tu contraseña.",
      "recent-auth-required",
      diagnosticId
    );
  }
  const provider = String(auth.token?.firebase?.sign_in_provider || "");
  logRebind("auth checked", { recentAuth: nowSeconds - authTime <= 10 * 60, passwordProvider: provider === "password" });
  if (provider !== "password") {
    throw deviceBindingError(
      "failed-precondition",
      "La recuperación requiere contraseña.",
      "password-auth-required",
      diagnosticId
    );
  }

  const publicKey = typeof payload.publicKey === "string" ? payload.publicKey.trim() : "";
  const signature = typeof payload.signature === "string" ? payload.signature.trim() : "";
  const keyId = typeof payload.keyId === "string" ? payload.keyId.trim() : "";
  const installIdHash = typeof payload.installIdHash === "string" ? payload.installIdHash.trim().toLowerCase() : "";
  if (!publicKey || !signature || !keyId || !/^[0-9a-f]{64}$/.test(installIdHash) ||
      publicKey.length > 4096 || signature.length > 1024) {
    throw new functions.https.HttpsError("invalid-argument", "Prueba de recuperación incompleta.");
  }

  let publicKeyBytes;
  let signatureBytes;
  try {
    publicKeyBytes = Buffer.from(publicKey, "base64");
    signatureBytes = Buffer.from(signature, "base64");
    if (publicKeyBytes.length < 32 || signatureBytes.length < 32) throw new Error("short proof");
  } catch (_) {
    throw new functions.https.HttpsError("invalid-argument", "Prueba de recuperación inválida.");
  }

  const calculatedKeyId = crypto.createHash("sha256").update(publicKeyBytes).digest("hex");
  if (calculatedKeyId !== keyId) {
    throw new functions.https.HttpsError("invalid-argument", "Identificador de dispositivo inválido.");
  }

  const deviceChallenge = await verifyDeviceProof(request, {
    purpose: "rebind", keyId, installIdHash, publicKey, publicKeyBytes, signatureBytes,
  });

  const userRef = admin.firestore().collection("users").doc(auth.uid);
  try {
    await admin.firestore().runTransaction(async (tx) => {
      const [userDoc, challengeDoc] = deviceChallenge
        ? await Promise.all([tx.get(userRef), tx.get(deviceChallenge.ref)])
        : [await tx.get(userRef), null];
      if (!userDoc.exists) throw new functions.https.HttpsError("not-found", "Perfil no encontrado.");
      if (!deviceChallenge && !isLegacyDeviceProofAllowed(userDoc.get("deviceChallengeVersion"))) {
        throw new functions.https.HttpsError("failed-precondition", "La prueba estática de dispositivo ya no está permitida.");
      }
      if (deviceChallenge && (!challengeDoc?.exists || !isDeviceChallengeValid(
        challengeDoc.data(),
        { challengeId: deviceChallenge.challengeId, uid: auth.uid, purpose: "rebind", keyId, installIdHash },
        deviceChallenge.nonce
      ))) {
        throw new functions.https.HttpsError("failed-precondition", "Desafío de dispositivo expirado o reutilizado.");
      }

      const profileUid = String(userDoc.get("uid") || "").trim();
      const status = String(userDoc.get("status") || "").trim().toLowerCase();
      if (profileUid !== auth.uid || status !== "approved") {
        throw deviceBindingError(
          "permission-denied",
          "Cuenta no autorizada.",
          "profile-not-authorized",
          diagnosticId
        );
      }

      const storedKeyId = String(userDoc.get("deviceKeyId") || "").trim();
      const storedInstallIdHash = String(userDoc.get("deviceInstallIdHash") || "").trim().toLowerCase();
      logRebind("continuity checked", {
        hasStoredKey: Boolean(storedKeyId),
        hasStoredInstallId: Boolean(storedInstallIdHash),
        continuityMatch: Boolean(storedInstallIdHash) && storedInstallIdHash === installIdHash,
      });
      if (!storedKeyId || !storedInstallIdHash || storedInstallIdHash !== installIdHash) {
        throw deviceBindingError(
          "failed-precondition",
          "La instalación anterior no tiene continuidad verificable. Solicita un restablecimiento al administrador.",
          "install-continuity-mismatch",
          diagnosticId
        );
      }

      const previousRebind = userDoc.get("deviceReboundAt");
      const previousMillis = previousRebind?.toMillis?.() || 0;
      if (previousMillis && Date.now() - previousMillis < 60 * 60 * 1000) {
        throw deviceBindingError(
          "resource-exhausted",
          "Espera antes de volver a recuperar el dispositivo.",
          "rebind-cooldown",
          diagnosticId
        );
      }

      tx.set(userRef, {
        deviceKeyId: keyId,
        devicePublicKey: publicKey,
        deviceInstallIdHash: installIdHash,
        deviceLastSeenAt: FieldValue.serverTimestamp(),
        deviceReboundAt: FieldValue.serverTimestamp(),
        deviceBindingReset: FieldValue.delete(),
        ...(deviceChallenge ? { deviceChallengeVersion: DEVICE_CHALLENGE_VERSION_CODE } : {}),
      }, { merge: true });
      if (deviceChallenge) {
        tx.update(deviceChallenge.ref, { consumedAt: FieldValue.serverTimestamp() });
      }
    });
  } catch (error) {
    if (error instanceof functions.https.HttpsError) throw error;
    console.error("[rebindDevice] transaction failed");
    throw new functions.https.HttpsError("internal", "No se pudo recuperar el dispositivo.");
  }

  logRebind("request succeeded");
  return { ok: true, keyId };
});

const adminUserHandlers = createAdminUserHandlers(admin, functions.https.HttpsError);
exports.adminSuspendUser = functions.https.onCall({enforceAppCheck: true}, adminUserHandlers.suspendUser);
exports.adminSetUserStatus = functions.https.onCall({enforceAppCheck: true}, adminUserHandlers.setUserStatus);
exports.adminSetUserRole = functions.https.onCall({enforceAppCheck: true}, adminUserHandlers.setUserRole);
exports.adminDeleteUser = functions.https.onCall({enforceAppCheck: true}, adminUserHandlers.deleteUser);
