const { randomUUID } = require("node:crypto");
const { FieldValue, Timestamp } = require("firebase-admin/firestore");
const { HttpsError } = require("firebase-functions/v2/https");
const { verifiedCaller } = require("./adminUserHandlers");
const { USER_ROLES, canManageUsers, canAssignRole, parseTargetUid } = require("./adminUserPolicy");

const RESET_GRANT_TTL_MS = 10 * 60 * 1000;
const ID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const HASH_PATTERN = /^[a-f0-9]{64}$/;

function activeProfile(doc, uid) {
  return doc.exists && doc.get("uid") === uid && doc.get("status") === "approved" &&
    USER_ROLES.has(doc.get("role")) && doc.get("authSyncPending") !== true &&
    doc.get("deletionPending") !== true;
}

function canReview(actor, actorUid, target) {
  const role = actor.get("role");
  return actorUid !== target.get("uid") && activeProfile(actor, actorUid) &&
    canManageUsers(role) && canAssignRole(role, target.get("role"));
}

function matchesCurrentBinding(reset, doc) {
  return reset && reset.requesterUid === doc.get("uid") && reset.role === doc.get("role") &&
    reset.previousKeyId === doc.get("deviceKeyId") &&
    reset.previousInstallIdHash === (doc.get("deviceInstallIdHash") || null);
}

function matchesCandidate(reset, keyId, installIdHash) {
  return reset.requestedKeyId === keyId && reset.requestedInstallIdHash === installIdHash;
}

function requireRecentPassword(token) {
  const authenticatedAt = token?.auth_time;
  const now = Math.floor(Date.now() / 1000);
  if (token?.firebase?.sign_in_provider !== "password" || !Number.isSafeInteger(authenticatedAt) ||
      authenticatedAt > now + 60 || now - authenticatedAt > 600) {
    throw new HttpsError("failed-precondition", "Inicia sesión de nuevo con tu contraseña.",
      { reason: "recent-auth-required" });
  }
}

function parseReview(data) {
  if (!data || typeof data !== "object" || Array.isArray(data) ||
      Object.keys(data).some(key => !["targetUid", "requestId", "decision"].includes(key)) ||
      typeof data.requestId !== "string" || !ID_PATTERN.test(data.requestId) ||
      !["approve", "reject"].includes(data.decision)) {
    throw new HttpsError("invalid-argument", "Revisión inválida.");
  }
  try {
    return { ...data, targetUid: parseTargetUid(data.targetUid) };
  } catch (_) {
    throw new HttpsError("invalid-argument", "Usuario inválido.");
  }
}

// Only the signed device flow calls submit/consume, inside the transaction that
// rechecks the challenge. The profile carries one outstanding request, while
// admin_user_audit retains the history after the grant has been consumed.
function createDeviceBindingResetHandlers(admin) {
  const db = () => admin.firestore();
  const timestamp = () => FieldValue.serverTimestamp();

  function audit(tx, action, actorUid, reset) {
    tx.set(db().collection("admin_user_audit").doc(), {
      action, actorUid, targetUid: reset.requesterUid, requestId: reset.requestId,
      diagnosticId: reset.diagnosticId, requestedKeyId: reset.requestedKeyId, at: timestamp(),
    });
  }

  async function verifyLogin(request) {
    const token = await verifiedCaller(admin, HttpsError, request);
    requireRecentPassword(token);
    return token;
  }

  function submit(tx, user, { token, keyId, installIdHash, diagnosticId }) {
    requireRecentPassword(token);
    if (!activeProfile(user, token.uid)) throw new HttpsError("permission-denied", "Cuenta no autorizada.");
    const previousKeyId = user.get("deviceKeyId");
    const previousInstallIdHash = user.get("deviceInstallIdHash") || null;
    if (!HASH_PATTERN.test(previousKeyId) || !HASH_PATTERN.test(keyId) ||
        (installIdHash !== null && !HASH_PATTERN.test(installIdHash)) ||
        (previousKeyId === keyId &&
          (!previousInstallIdHash || !installIdHash || previousInstallIdHash === installIdHash))) {
      throw new HttpsError("failed-precondition", "No hay un conflicto de dispositivo que restablecer.");
    }
    const current = user.get("deviceBindingReset");
    if (matchesCurrentBinding(current, user) && (current.status === "pending" ||
        (current.status === "approved" && current.expiresAt?.toMillis() > Date.now()))) {
      if (!matchesCandidate(current, keyId, installIdHash)) {
        throw new HttpsError("already-exists", "Hay una solicitud activa para otra instalación.",
          { reason: "other-reset-pending" });
      }
      return { ok: true, requestId: current.requestId, status: current.status };
    }
    const reset = {
      requestId: randomUUID(), requesterUid: token.uid, role: user.get("role"),
      previousKeyId, previousInstallIdHash, requestedKeyId: keyId,
      requestedInstallIdHash: installIdHash, diagnosticId, status: "pending", requestedAt: timestamp(),
    };
    tx.update(user.ref, { deviceBindingReset: reset });
    audit(tx, "device_reset_request", token.uid, reset);
    return { ok: true, requestId: reset.requestId, status: reset.status };
  }

  async function review(request) {
    const { uid } = await verifiedCaller(admin, HttpsError, request);
    const { targetUid, requestId, decision } = parseReview(request.data);
    if (uid === targetUid) throw new HttpsError("permission-denied", "No puedes revisar tu propia solicitud.");
    const users = db().collection("users");
    return db().runTransaction(async tx => {
      const [actor, target] = await Promise.all([tx.get(users.doc(uid)), tx.get(users.doc(targetUid))]);
      if (!activeProfile(target, targetUid) || !canReview(actor, uid, target)) {
        throw new HttpsError("permission-denied", "Sin permisos para revisar esta solicitud.");
      }
      const reset = target.get("deviceBindingReset");
      if (!matchesCurrentBinding(reset, target) || reset.requestId !== requestId || reset.status !== "pending") {
        throw new HttpsError("failed-precondition", "La solicitud cambió o ya fue revisada.");
      }
      const approved = decision === "approve";
      const status = approved ? "approved" : "rejected";
      tx.update(target.ref, { deviceBindingReset: {
        ...reset, status, reviewedBy: uid, reviewedAt: timestamp(),
        expiresAt: approved ? Timestamp.fromMillis(Date.now() + RESET_GRANT_TTL_MS) : null,
      } });
      audit(tx, approved ? "device_reset_approve" : "device_reset_reject", uid, reset);
      return { ok: true, requestId, status };
    });
  }

  function conflictDetails(user, keyId, installIdHash) {
    const reset = user.get("deviceBindingReset");
    if (!matchesCurrentBinding(reset, user) || !matchesCandidate(reset, keyId, installIdHash)) return {};
    const expired = reset.status === "approved" && !(reset.expiresAt?.toMillis() > Date.now());
    return { resetStatus: expired ? "expired" : reset.status, resetFolio: reset.requestId.slice(0, 8).toUpperCase() };
  }

  async function consume(tx, user, { token, requestId, keyId, installIdHash, challenge }) {
    if (!token || !challenge || !activeProfile(user, token.uid)) return false;
    const reset = user.get("deviceBindingReset");
    if (!matchesCurrentBinding(reset, user) || reset.status !== "approved" ||
        reset.requestId !== requestId || !matchesCandidate(reset, keyId, installIdHash) ||
        !reset.reviewedBy || !(reset.expiresAt?.toMillis() > Date.now())) return false;
    requireRecentPassword(token);
    const reviewedAt = reset.reviewedAt?.toMillis();
    if (!(challenge.get("createdAt")?.toMillis() >= reviewedAt) ||
        !(token.auth_time >= Math.floor(reviewedAt / 1000))) {
      throw new HttpsError("failed-precondition", "Vuelve a iniciar sesión después de la aprobación.",
        { reason: "recent-auth-required" });
    }
    const reviewer = await tx.get(db().collection("users").doc(reset.reviewedBy));
    if (!canReview(reviewer, reset.reviewedBy, user)) {
      throw new HttpsError("permission-denied", "La autorización administrativa ya no es válida.");
    }
    audit(tx, "device_reset_consume", token.uid, reset);
    tx.update(user.ref, { deviceBindingReset: FieldValue.delete() });
    return true;
  }

  return { verifyLogin, submit, review, consume, conflictDetails };
}

module.exports = { createDeviceBindingResetHandlers, RESET_GRANT_TTL_MS };
