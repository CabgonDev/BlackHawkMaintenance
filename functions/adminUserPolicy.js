const MAX_UID_LENGTH = 128;
const MAX_REASON_LENGTH = 500;

const USER_STATUSES = new Set(["pending", "approved", "rejected", "suspended"]);
const USER_ROLES = new Set(["user", "moderator", "admin", "developer"]);

function parseTargetUid(value) {
  const uid = typeof value === "string" ? value.trim() : "";
  if (!uid) throw new Error("targetUid es requerido.");
  if (uid.length > MAX_UID_LENGTH || /[\/\u0000-\u001f]/.test(uid)) throw new Error("targetUid inválido.");
  return uid;
}

function parseReason(value) {
  if (value == null) return "";
  if (typeof value !== "string") throw new Error("reason inválido.");
  const reason = value.trim();
  if (reason.length > MAX_REASON_LENGTH) throw new Error("reason inválido.");
  return reason;
}

function parseStatus(value) {
  const status = typeof value === "string" ? value.trim().toLowerCase() : "";
  if (!USER_STATUSES.has(status)) throw new Error("status inválido.");
  return status;
}

function parseRole(value) {
  const role = typeof value === "string" ? value.trim().toLowerCase() : "";
  if (!USER_ROLES.has(role)) throw new Error("role inválido.");
  return role;
}

function canManageUsers(role) {
  return role === "admin" || role === "developer";
}

function canAssignRole(callerRole, targetRole) {
  return callerRole === "developer" || (callerRole === "admin" && targetRole !== "developer");
}

module.exports = {
  MAX_REASON_LENGTH,
  MAX_UID_LENGTH,
  USER_ROLES,
  USER_STATUSES,
  canAssignRole,
  canManageUsers,
  parseReason,
  parseRole,
  parseStatus,
  parseTargetUid,
};
