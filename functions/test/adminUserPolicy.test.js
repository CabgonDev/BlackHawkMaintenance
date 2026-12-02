const assert = require("node:assert/strict");
const test = require("node:test");

const {
  parseStatus,
  parseRole,
  parseTargetUid,
  parseReason,
  canManageUsers,
  canAssignRole,
} = require("../adminUserPolicy");

test("accepts only bounded user status values", () => {
  assert.equal(parseStatus(" approved "), "approved");
  assert.equal(parseStatus("rejected"), "rejected");
  assert.equal(parseStatus("suspended"), "suspended");
  assert.throws(() => parseStatus("unknown"), /status inválido/);
});

test("accepts only supported roles", () => {
  assert.equal(parseRole(" moderator "), "moderator");
  assert.throws(() => parseRole("owner"), /role inválido/);
});

test("bounds target UID and optional reason", () => {
  assert.equal(parseTargetUid(" uid-123 "), "uid-123");
  assert.throws(() => parseTargetUid(""), /targetUid es requerido/);
  assert.throws(() => parseTargetUid("x".repeat(129)), /targetUid inválido/);
  assert.equal(parseReason("  motivo  "), "motivo");
  assert.equal(parseReason(undefined), "");
  assert.throws(() => parseReason("x".repeat(501)), /reason inválido/);
});

test("restricts role administration to approved admin tiers", () => {
  assert.equal(canManageUsers("admin"), true);
  assert.equal(canManageUsers("developer"), true);
  assert.equal(canManageUsers("moderator"), false);
  assert.equal(canAssignRole("admin", "moderator"), true);
  assert.equal(canAssignRole("admin", "developer"), false);
  assert.equal(canAssignRole("developer", "developer"), true);
});
