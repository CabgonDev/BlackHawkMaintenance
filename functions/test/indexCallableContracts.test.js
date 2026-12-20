const assert = require("node:assert/strict");
const test = require("node:test");
const functions = require("../index");

test("diagnostic reads v2 request auth and returns no account information", async () => {
  assert.deepEqual(await functions.pingAuth.run({ auth: null, data: {} }), { hasAuth: false });
  assert.deepEqual(await functions.pingAuth.run({ auth: { uid: "private-account" }, data: { token: "secret" } }), { hasAuth: true });
});

test("remote device diagnostics require authentication and validate operation", async () => {
  await assert.rejects(
    () => functions.recordDeviceDiagnostic.run({ auth: null, data: {} }),
    { code: "unauthenticated" }
  );
  await assert.rejects(
    () => functions.recordDeviceDiagnostic.run({
      auth: { uid: "private-account" },
      data: { operation: "invalid", appVersionCode: 550 }
    }),
    { code: "invalid-argument" }
  );
});

test("account and reset callables reject missing v2 auth", async () => {
  for (const name of ["adminSuspendUser", "adminSetUserStatus", "adminSetUserRole", "adminDeleteUser",
    "adminReviewDeviceBindingReset", "requestDeviceBindingReset"]) {
    await assert.rejects(functions[name].run({ auth: null, data: {} }), { code: "unauthenticated" });
  }
});
