const assert = require("node:assert/strict");
const test = require("node:test");
const functions = require("../index");

test("diagnostic reads v2 request auth and returns no account information", async () => {
  assert.deepEqual(await functions.pingAuth.run({ auth: null, data: {} }), { hasAuth: false });
  assert.deepEqual(await functions.pingAuth.run({ auth: { uid: "private-account" }, data: { token: "secret" } }), { hasAuth: true });
});

test("all administrative callable exports reject missing v2 auth", async () => {
  for (const name of ["adminSuspendUser", "adminSetUserStatus", "adminSetUserRole", "adminDeleteUser"]) {
    await assert.rejects(functions[name].run({ auth: null, data: {} }), { code: "unauthenticated" });
  }
});
