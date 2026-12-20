const {
  canAssignRole, canManageUsers, parseReason, parseRole, parseStatus, parseTargetUid,
} = require("./adminUserPolicy");
const { FieldValue } = require("firebase-admin/firestore");

async function verifiedCaller(admin, HttpsError, request) {
  if (!request?.auth?.uid) throw new HttpsError("unauthenticated", "Auth requerida.");
  const header = request.rawRequest?.headers?.authorization;
  const match = typeof header === "string" ? header.match(/^Bearer\s+(.+)$/i) : null;
  if (!match) throw new HttpsError("unauthenticated", "Auth requerida.");
  try {
    const verified = await admin.auth().verifyIdToken(match[1].trim(), true);
    if (verified.uid !== request.auth.uid) throw new Error("identity mismatch");
    return verified;
  } catch (_) {
    throw new HttpsError("unauthenticated", "Auth inválida.");
  }
}

/** Privileged handlers are isolated so their authorization and partial failures can be tested offline. */
function createAdminUserHandlers(admin, HttpsError, fieldValue = FieldValue) {
  const timestamp = () => fieldValue.serverTimestamp();

  function parse(request, kind) {
    try {
      const payload = request?.data;
      if (!payload || typeof payload !== "object" || Array.isArray(payload)) {
        throw new Error("Payload inválido.");
      }
      const allowed = kind === "role" ? ["targetUid", "role"] :
        kind === "suspend" ? ["targetUid", "reason"] :
        kind === "delete" ? ["targetUid"] : ["targetUid", "status", "reason"];
      if (Object.keys(payload).some(key => !allowed.includes(key))) throw new Error("Payload inválido.");
      return {
        targetUid: parseTargetUid(payload.targetUid),
        ...(kind === "role" ? { role: parseRole(payload.role) } : {}),
        ...(kind === "status" ? { status: parseStatus(payload.status) } : {}),
        ...(kind === "suspend" ? { status: "suspended" } : {}),
        reason: parseReason(payload.reason),
      };
    } catch (error) {
      throw new HttpsError("invalid-argument", error.message);
    }
  }

  async function mutate(request, kind) {
    const { uid } = await verifiedCaller(admin, HttpsError, request);
    const input = parse(request, kind);
    if (uid === input.targetUid) throw new HttpsError("failed-precondition", "No puedes administrarte a ti mismo.");
    const db = admin.firestore();
    const caller = db.collection("users").doc(uid);
    const target = db.collection("users").doc(input.targetUid);
    const audit = db.collection("admin_user_audit").doc();

    await db.runTransaction(async tx => {
      const [callerDoc, targetDoc] = await Promise.all([tx.get(caller), tx.get(target)]);
      const role = callerDoc.get("role");
      if (!callerDoc.exists || callerDoc.get("uid") !== uid ||
          callerDoc.get("status") !== "approved" || callerDoc.get("authSyncPending") === true ||
          callerDoc.get("deletionPending") === true || !canManageUsers(role)) {
        throw new HttpsError("permission-denied", "Sin permisos.");
      }
      if (!targetDoc.exists) throw new HttpsError("not-found", "Perfil no encontrado.");
      if (targetDoc.get("uid") !== input.targetUid) throw new HttpsError("failed-precondition", "Perfil inválido.");
      try {
        parseRole(targetDoc.get("role"));
        parseStatus(targetDoc.get("status"));
      } catch (_) {
        throw new HttpsError("failed-precondition", "Perfil inválido.");
      }
      if (role !== "developer" && targetDoc.get("role") === "developer") {
        throw new HttpsError("permission-denied", "Sin permisos para administrar developers.");
      }
      if (kind === "role" && !canAssignRole(role, input.role)) throw new HttpsError("permission-denied", "Sin permisos para asignar ese rol.");
      if (targetDoc.get("deletionPending") === true && kind !== "delete") {
        throw new HttpsError("failed-precondition", "La eliminación de esta cuenta está pendiente.");
      }
      if (targetDoc.get("authSyncPending") === true &&
          kind !== "delete" && (kind === "role" || targetDoc.get("status") !== input.status)) {
        throw new HttpsError("failed-precondition", "Reintenta primero el cambio de estado pendiente.");
      }

      const fields = { reviewedAt: timestamp(), reviewedBy: uid };
      // Re-evaluate device recovery after any administrative change to this account.
      if (targetDoc.get("deviceBindingReset")) fields.deviceBindingReset = fieldValue.delete();
      if (kind === "role") fields.role = input.role;
      else if (kind === "delete") {
        Object.assign(fields, { status: "rejected", deletionPending: true, deletionOperationId: audit.id });
      } else {
        Object.assign(fields, {
          status: input.status, authSyncPending: true, authSyncOperationId: audit.id,
          ...(input.status === "suspended" ? {
            suspendedAt: timestamp(), suspendedBy: uid, suspendReason: input.reason,
          } : {}),
        });
      }
      tx.update(target, fields);
      tx.set(audit, {
        action: kind, actorUid: uid, targetUid: input.targetUid, at: timestamp(),
        previousRole: targetDoc.get("role"), previousStatus: targetDoc.get("status"),
        ...(input.role ? { role: input.role } : {}),
        ...(input.status ? { status: input.status, reason: input.reason } : {}),
      });
    });

    if (kind === "role") return { ok: true };
    try {
      if (kind === "delete") {
        try {
          await admin.auth().deleteUser(input.targetUid);
        } catch (error) {
          if (error.code !== "auth/user-not-found") throw error;
        }
      } else {
        await admin.auth().updateUser(input.targetUid, { disabled: input.status === "suspended" });
        if (input.status !== "approved") await admin.auth().revokeRefreshTokens(input.targetUid);
      }
      await db.runTransaction(async tx => {
        const current = await tx.get(target);
        if (!current.exists) return;
        if (kind === "delete" && current.get("deletionOperationId") === audit.id) tx.delete(target);
        else if (kind !== "delete" && current.get("authSyncOperationId") === audit.id) tx.update(target, { authSyncPending: false });
      });
    } catch (_) {
      // The profile already denies access for suspension/deletion. Retrying the same action resumes Auth cleanup.
      throw new HttpsError("internal", "El perfil se actualizó; la sincronización de Auth sigue pendiente. Reintenta.");
    }
    return { ok: true };
  }

  return {
    setUserStatus: request => mutate(request, "status"),
    setUserRole: request => mutate(request, "role"),
    deleteUser: request => mutate(request, "delete"),
    suspendUser: request => mutate(request, "suspend"),
  };
}

module.exports = { createAdminUserHandlers, verifiedCaller };
