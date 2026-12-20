const assert = require("node:assert/strict");
const test = require("node:test");
const { HttpsError } = require("firebase-functions/v2/https");
const { createDeveloperNotificationHandlers } = require("../developerNotificationHandlers");

function fixture() {
  const profiles = new Map([
    ["developer", { uid: "developer", role: "developer", status: "approved", email: "dev@example.com" }],
    ["admin", { uid: "admin", role: "admin", status: "approved", email: "admin@example.com" }],
    ["user", { uid: "user", role: "user", status: "pending", email: "new@example.com", nombre: "New User" }],
  ]);
  const installations = new Map();
  const receipts = new Map();
  const sends = [];

  function storeFor(collection) {
    if (collection === "users") return profiles;
    if (collection === "developer_notification_installations") return installations;
    return receipts;
  }

  function ref(collection, id) {
    return {
      collectionName: collection,
      id,
      async get() { return snapshot(this); },
      async set(value) {
        const store = storeFor(collection);
        store.set(id, { ...(store.get(id) || {}), ...value });
      },
      async delete() {
        storeFor(collection).delete(id);
      },
    };
  }

  function snapshot(reference) {
    const value = storeFor(reference.collectionName).get(reference.id);
    return {
      exists: value != null,
      id: reference.id,
      get: key => value?.[key],
      data: () => value,
      ref: reference,
    };
  }

  const db = {
    collection(name) {
      return {
        doc(id) { return ref(name, id); },
        async get() {
          return {
            docs: [...storeFor(name).entries()].map(([id, value]) => ({
              ...snapshot(ref(name, id)),
              get: key => value[key],
            })),
          };
        },
      };
    },
    async runTransaction(work) {
      const writes = [];
      const result = await work({
        get: async reference => snapshot(reference),
        create: (reference, value) => writes.push(() => {
          const store = storeFor(reference.collectionName);
          assert.equal(store.has(reference.id), false);
          store.set(reference.id, value);
        }),
      });
      writes.forEach(write => write());
      return result;
    },
  };

  const admin = {
    firestore: () => db,
    auth: () => ({
      async verifyIdToken(token, checkRevoked) {
        assert.equal(checkRevoked, true);
        if (token === "developer-token") return { uid: "developer" };
        if (token === "admin-token") return { uid: "admin" };
        throw new Error("invalid token");
      },
    }),
    messaging: () => ({
      async sendEachForMulticast(message) {
        const identifiers = message.fids;
        sends.push(message);
        return {
          successCount: identifiers.length,
          responses: identifiers.map(() => ({ success: true })),
        };
      },
    }),
  };
  const handlers = createDeveloperNotificationHandlers(admin, HttpsError, {
    serverTimestamp: () => "server-time",
  });
  const request = (data = {}, token = "developer-token") => ({
    auth: { uid: token === "admin-token" ? "admin" : "developer" },
    data,
    rawRequest: { headers: { authorization: `Bearer ${token}` } },
  });
  const userSnapshot = id => ({
    id,
    exists: true,
    data: () => profiles.get(id),
  });
  return { handlers, profiles, installations, receipts, sends, request, userSnapshot };
}

test("approved developers and administrators can register FIDs", async () => {
  const f = fixture();
  const developerFid = "fid-" + "a".repeat(24);
  const adminFid = "fid-" + "b".repeat(24);
  assert.deepEqual(
    await f.handlers.registerInstallation(f.request({ fid: developerFid, platform: "android" })),
    { ok: true }
  );
  assert.deepEqual(
    await f.handlers.registerInstallation(f.request({ fid: adminFid, platform: "android" }, "admin-token")),
    { ok: true }
  );
  assert.equal(f.installations.size, 2);

  const ordinary = fixture();
  ordinary.profiles.set("developer", { uid: "developer", role: "user", status: "approved" });
  await assert.rejects(
    ordinary.handlers.registerInstallation(
      ordinary.request({ fid: "fid-" + "c".repeat(24), platform: "android" })
    ),
    { code: "permission-denied" }
  );
});

test("new pending users notify registered FIDs once", async () => {
  const f = fixture();
  await f.handlers.registerInstallation(
    f.request({ fid: "fid-" + "a".repeat(24), platform: "android" })
  );
  await f.handlers.registerInstallation(
    f.request({ fid: "fid-" + "b".repeat(24), platform: "android" }, "admin-token")
  );
  assert.deepEqual((await f.handlers.notifyNewUser({ data: f.userSnapshot("user") })).sent, 2);
  assert.equal(f.sends.filter(message => message.fids).length, 1);
  assert.equal((await f.handlers.notifyNewUser({ data: f.userSnapshot("user") })).duplicate, true);

  f.profiles.get("user").status = "approved";
  assert.equal(await f.handlers.notifyNewUser({ data: f.userSnapshot("user") }), null);
});

test("a reset transition to pending notifies registered FIDs", async () => {
  const f = fixture();
  await f.handlers.registerInstallation(
    f.request({ fid: "fid-" + "a".repeat(24), platform: "android" }, "admin-token")
  );
  const before = f.profiles.get("user");
  const after = {
    ...before,
    deviceBindingReset: { status: "pending", requestId: "request-123", diagnosticId: "DVC-1234" },
  };
  const event = {
    params: { uid: "user" },
    data: {
      before: { data: () => before },
      after: { exists: true, id: "user", data: () => after },
    },
  };
  assert.deepEqual((await f.handlers.notifyDeviceReset(event)).sent, 1);
  assert.equal(f.sends[0].data.kind, "device_reset");
  assert.ok(f.sends[0].fids);
  assert.equal((await f.handlers.notifyDeviceReset(event)).duplicate, true);

  const stillPending = { ...after, email: "changed@example.com" };
  assert.equal(await f.handlers.notifyDeviceReset({ ...event, data: {
    before: { data: () => after },
    after: { exists: true, id: "user", data: () => stillPending },
  } }), null);
});

test("demoted administrators no longer receive notifications", async () => {
  const f = fixture();
  const adminFid = "fid-" + "a".repeat(24);
  await f.handlers.registerInstallation(
    f.request({ fid: adminFid, platform: "android" }, "admin-token")
  );
  f.profiles.get("admin").role = "user";

  const result = await f.handlers.notifyNewUser({ data: f.userSnapshot("user") });
  assert.deepEqual(result, { sent: 0, duplicate: false });
  assert.equal(f.sends.length, 0);
});

test("unregistering a FID removes only that installation", async () => {
  const f = fixture();
  const fid = "fid-" + "a".repeat(24);
  await f.handlers.registerInstallation(
    f.request({ fid, platform: "android" }, "admin-token")
  );
  assert.equal(f.installations.size, 1);
  assert.deepEqual(
    await f.handlers.unregisterInstallation(
      f.request({ fid, platform: "android" }, "admin-token")
    ),
    { ok: true }
  );
  assert.equal(f.installations.size, 0);
});
