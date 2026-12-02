const assert = require("node:assert/strict");
const test = require("node:test");
const { buildPlan, sha256, verifyArtifacts, applyPlan, collectInventory } = require("../scripts/inspection-metadata");

function snapshot() {
  return { format: 1, project: "demo-metadata", inspections: [{ path: "inspection_40h/legacy", updateTime: { seconds: 10, nanoseconds: 5 },
    header: { state: "draft", doneItems: 0, totalItems: 1, completed: false },
    items: [{ id: "item", data: { checked: false, progressIncluded: true }, updateTime: { seconds: 10, nanoseconds: 0 } }] }] };
}
function artifacts(mapping) {
  const source = snapshot();
  const snapshotBytes = Buffer.from(JSON.stringify(source));
  const plan = buildPlan(source, mapping, sha256(snapshotBytes));
  plan.reviewed = true;
  const planBytes = Buffer.from(JSON.stringify(plan));
  return { source, snapshotBytes, plan, planBytes, expectedPlanSha256: sha256(planBytes) };
}
test("inventory reads every collection and child item without writing", async () => {
  let childrenRead = 0;
  const db = { collection: name => ({ get: async () => ({ docs: [{ ref: { path: `${name}/legacy`, collection: () => ({ get: async () => { childrenRead++; return { docs: [{ id: "item", data: () => ({ checked: true }), updateTime: { seconds: 1, nanoseconds: 2 } }] }; } }) },
    data: () => ({ state: "draft" }), updateTime: { seconds: 1, nanoseconds: 1 } }] }) }) };
  const inventory = await collectInventory(db, "demo-metadata");
  assert.equal(inventory.inspections.length, 3);
  assert.equal(childrenRead, 3);
  assert.equal(inventory.inspections[0].items.length, 1);
});
test("missing creator is unresolved until an explicit mapping with evidence exists", () => {
  assert.equal(buildPlan(snapshot(), {}, "hash").unresolved.length, 1);
  const plan = buildPlan(snapshot(), { "inspection_40h/legacy": { createdByUid: "resolved-owner", evidence: "signed work record" } }, "hash");
  assert.deepEqual(plan.changes[0].fields, { datasetId: "shared-maintenance", createdByUid: "resolved-owner" });
  assert.equal(plan.reviewed, false);
  assert.equal(plan.inventory[0].computed.doneItems, 0);
  const existing = snapshot();
  existing.inspections[0].header.createdByUid = "historical-owner";
  const resolved = buildPlan(existing, { "inspection_40h/legacy": { createdByUid: "replacement", evidence: "must not override" } }, "hash");
  assert.deepEqual(resolved.changes[0].fields, { datasetId: "shared-maintenance" });
});
test("reviewed artifacts require exact bytes and reject unknown fields or invented changes", () => {
  const a = artifacts({ "inspection_40h/legacy": { createdByUid: "owner", evidence: "record" } });
  assert.equal(verifyArtifacts(a).changes.length, 1);
  assert.throws(() => verifyArtifacts({ ...a, expectedPlanSha256: "0".repeat(64) }), /plan checksum/);
  assert.throws(() => verifyArtifacts({ ...a, snapshotBytes: Buffer.from("changed") }), /snapshot checksum/);
  const unreviewedBytes = Buffer.from(JSON.stringify({ ...a.plan, reviewed: false }));
  assert.throws(() => verifyArtifacts({ ...a, planBytes: unreviewedBytes, expectedPlanSha256: sha256(unreviewedBytes) }), /Review a matching/);
  const tampered = { ...a.plan, changes: [{ ...a.plan.changes[0], fields: { status: "approved" } }] };
  const planBytes = Buffer.from(JSON.stringify(tampered));
  assert.throws(() => verifyArtifacts({ ...a, planBytes, expectedPlanSha256: sha256(planBytes) }), /metadata fields/);
});
test("apply uses the reviewed updateTime and preserves unknown fields and checklist data", async () => {
  const a = artifacts({ "inspection_40h/legacy": { createdByUid: "owner", evidence: "record" } });
  const writes = [];
  const doc = a.source.inspections[0];
  const db = { doc: path => ({ get: async () => ({ exists: true, data: () => doc.header, updateTime: doc.updateTime }),
    collection: () => ({ get: async () => ({ docs: doc.items.map(item => ({ id: item.id, data: () => item.data, updateTime: item.updateTime })) }) }),
    update: async (fields, precondition) => writes.push({ path, fields, precondition }) }) };
  await applyPlan({ ...a, db });
  assert.equal(writes.length, 1);
  assert.deepEqual(Object.keys(writes[0].fields).sort(), ["createdByUid", "datasetId"]);
  assert.equal(writes[0].precondition.lastUpdateTime.seconds, 10);
  assert.equal(writes[0].precondition.lastUpdateTime.nanoseconds, 5);
  doc.updateTime = { seconds: 11, nanoseconds: 0 };
  await assert.rejects(applyPlan({ ...a, db }), /changed since inventory/);
  assert.equal(writes.length, 1);
});
