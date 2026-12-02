const fs = require("node:fs/promises");
const { createHash } = require("node:crypto");
const { parseArgs } = require("node:util");
const { Timestamp } = require("firebase-admin/firestore");
const COLLECTIONS = ["inspection_40h", "inspection_120h", "inspection_480h"];
const DATASET = "shared-maintenance";
const sha256 = bytes => createHash("sha256").update(bytes).digest("hex");
const stamp = value => ({ seconds: value.seconds, nanoseconds: value.nanoseconds });
const canonical = value => JSON.stringify(normalize(value));
function normalize(value) {
  if (value == null || typeof value !== "object") return value;
  if (typeof value.toMillis === "function" && Number.isInteger(value.nanoseconds)) return { __timestamp: stamp(value) };
  if (value.path && value.firestore) return { __reference: value.path };
  if (Buffer.isBuffer(value)) return { __bytes: value.toString("base64") };
  if (Array.isArray(value)) return value.map(normalize);
  return Object.fromEntries(Object.keys(value).sort().map(key => [key, normalize(value[key])]));
}
async function inspectionSnapshot(ref, headerSnapshot) {
  const header = headerSnapshot || await ref.get();
  if (!header.exists && header.exists !== undefined) throw new Error(`Missing inspection ${ref.path}`);
  const items = await ref.collection("items").get();
  return {
    path: ref.path, updateTime: stamp(header.updateTime), header: normalize(header.data()),
    items: items.docs.map(doc => ({ id: doc.id, data: normalize(doc.data()), updateTime: stamp(doc.updateTime) })).sort((a, b) => a.id.localeCompare(b.id)),
  };
}
async function collectInventory(db, project) {
  const inspections = [];
  for (const collection of COLLECTIONS) {
    const headers = await db.collection(collection).get();
    for (const header of headers.docs) inspections.push(await inspectionSnapshot(header.ref, header));
  }
  return { format: 1, project, capturedAt: new Date().toISOString(), inspections };
}
function summary(record) {
  const progress = record.items.filter(item => item.data.progressIncluded !== false);
  return { path: record.path, state: record.header.state || null, stored: {
    totalItems: record.header.totalItems ?? null, doneItems: record.header.doneItems ?? null, completed: record.header.completed ?? null,
  }, computed: { totalItems: progress.length, doneItems: progress.filter(item => item.data.checked === true).length },
  metadataMissing: ["datasetId", "createdByUid"].filter(key => !record.header[key]) };
}
function buildPlan(snapshot, mappings, snapshotSha256) {
  const changes = [];
  const unresolved = [];
  for (const record of snapshot.inspections) {
    const missing = summary(record).metadataMissing;
    if (!missing.length) continue;
    if (record.header.datasetId && record.header.datasetId !== DATASET) {
      unresolved.push({ path: record.path, reason: "different explicit dataset" }); continue;
    }
    const fields = {};
    if (!record.header.datasetId) fields.datasetId = DATASET;
    let evidence = "existing immutable creator";
    if (!record.header.createdByUid) {
      const mapping = mappings[record.path];
      if (!mapping || typeof mapping.createdByUid !== "string" || !mapping.createdByUid.trim() ||
          mapping.createdByUid.length > 128 || /[\/\u0000-\u001f]/.test(mapping.createdByUid) ||
          typeof mapping.evidence !== "string" || !mapping.evidence.trim()) {
        unresolved.push({ path: record.path, reason: "explicit creator mapping and evidence required" }); continue;
      }
      fields.createdByUid = mapping.createdByUid.trim(); evidence = mapping.evidence.trim();
    }
    changes.push({ path: record.path, updateTime: record.updateTime, recordSha256: sha256(canonical(record)), fields, evidence });
  }
  return { format: 1, project: snapshot.project, reviewed: false, snapshotSha256,
    inventory: snapshot.inspections.map(summary), changes, unresolved };
}
function verifyArtifacts({ snapshotBytes, planBytes, expectedPlanSha256 }) {
  if (!/^[a-f0-9]{64}$/.test(expectedPlanSha256 || "") || sha256(planBytes) !== expectedPlanSha256) throw new Error("Reviewed plan checksum mismatch.");
  const plan = JSON.parse(planBytes);
  if (sha256(snapshotBytes) !== plan.snapshotSha256) throw new Error("Reviewed snapshot checksum mismatch.");
  const snapshot = JSON.parse(snapshotBytes);
  if (plan.format !== 1 || snapshot.format !== 1 || plan.project !== snapshot.project || plan.reviewed !== true) throw new Error("Review a matching format-1 plan before apply.");
  const paths = new Set();
  for (const change of plan.changes) {
    if (!/^(inspection_40h|inspection_120h|inspection_480h)\/[^/]+$/.test(change.path) || paths.has(change.path)) throw new Error("Invalid or duplicate inspection path.");
    paths.add(change.path);
    const record = snapshot.inspections.find(value => value.path === change.path);
    if (!record || sha256(canonical(record)) !== change.recordSha256 || canonical(record.updateTime) !== canonical(change.updateTime)) throw new Error("Snapshot record mismatch.");
    const keys = Object.keys(change.fields);
    if (!keys.length || keys.some(key => !["datasetId", "createdByUid"].includes(key)) ||
        keys.some(key => record.header[key] != null && record.header[key] !== "") ||
        (change.fields.datasetId != null && change.fields.datasetId !== DATASET) ||
        (change.fields.createdByUid != null && (typeof change.fields.createdByUid !== "string" || !change.fields.createdByUid.trim() || change.fields.createdByUid.length > 128 || /[\/\u0000-\u001f]/.test(change.fields.createdByUid))) ||
        typeof change.evidence !== "string" || !change.evidence.trim()) throw new Error("Only missing metadata fields with explicit evidence can be backfilled.");
    const time = change.updateTime;
    if (!Number.isSafeInteger(time?.seconds) || !Number.isInteger(time?.nanoseconds) || time.nanoseconds < 0 || time.nanoseconds >= 1e9) throw new Error("Invalid updateTime precondition.");
  }
  return plan;
}
async function applyPlan({ db, snapshotBytes, planBytes, expectedPlanSha256, report = () => {} }) {
  const plan = verifyArtifacts({ snapshotBytes, planBytes, expectedPlanSha256 });
  const results = [];
  for (const change of plan.changes) {
    const ref = db.doc(change.path);
    const current = await inspectionSnapshot({ path: change.path, get: () => ref.get(), collection: name => ref.collection(name) });
    if (sha256(canonical(current)) !== change.recordSha256) throw new Error(`${change.path} changed since inventory; regenerate and review. No further changes applied.`);
    await ref.update(change.fields, { lastUpdateTime: new Timestamp(change.updateTime.seconds, change.updateTime.nanoseconds) });
    const result = { path: change.path, status: "applied", fields: Object.keys(change.fields), reviewedPlanSha256: expectedPlanSha256 };
    results.push(result); report(result);
  }
  return results;
}
async function main(args) {
  const { values } = parseArgs({ args, options: {
    project: { type: "string" }, out: { type: "string" }, mapping: { type: "string" }, snapshot: { type: "string" }, plan: { type: "string" },
    "plan-sha256": { type: "string" }, "dry-run": { type: "boolean", default: true }, apply: { type: "boolean", default: false }, help: { type: "boolean" },
  } });
  if (values.help) { console.log("Inventory (read-only): --project PROJECT --out PREFIX [--mapping FILE]; Apply: --project PROJECT --apply --snapshot FILE --plan FILE --plan-sha256 REVIEWED_SHA256"); return; }
  if (!/^[a-z][a-z0-9-]+[a-z0-9]$/.test(values.project || "")) throw new Error("Explicit --project is required.");
  const { initializeApp } = require("firebase-admin/app");
  const { getFirestore } = require("firebase-admin/firestore");
  if (values.apply) {
    if (!values.snapshot || !values.plan) throw new Error("Apply requires reviewed snapshot and plan files.");
    const snapshotBytes = await fs.readFile(values.snapshot);
    const planBytes = await fs.readFile(values.plan);
    const artifacts = { snapshotBytes, planBytes, expectedPlanSha256: values["plan-sha256"] };
    const plan = verifyArtifacts(artifacts);
    if (plan.project !== values.project) throw new Error("Project differs from reviewed snapshot.");
    const app = initializeApp({ projectId: values.project });
    try { await applyPlan({ ...artifacts, db: getFirestore(app), report: result => console.log(JSON.stringify(result)) }); }
    finally { await app.delete(); }
    return;
  }
  if (!values.out) throw new Error("Read-only inventory requires --out PREFIX; existing artifacts are never overwritten.");
  const app = initializeApp({ projectId: values.project });
  try {
    const snapshot = await collectInventory(getFirestore(app), values.project);
    const snapshotBytes = Buffer.from(JSON.stringify(snapshot, null, 2));
    const mappings = values.mapping ? JSON.parse(await fs.readFile(values.mapping, "utf8")) : {};
    const plan = buildPlan(snapshot, mappings, sha256(snapshotBytes));
    await fs.writeFile(`${values.out}.snapshot.json`, snapshotBytes, { flag: "wx" });
    await fs.writeFile(`${values.out}.plan.json`, JSON.stringify(plan, null, 2), { flag: "wx" });
    console.log(JSON.stringify({ mode: "dry-run", inspections: snapshot.inspections.length, resolved: plan.changes.length, unresolved: plan.unresolved.length, snapshotSha256: sha256(snapshotBytes) }));
  } finally { await app.delete(); }
}
if (require.main === module) main(process.argv.slice(2)).catch(error => { console.error(error.message); process.exitCode = 1; });
module.exports = { sha256, collectInventory, buildPlan, verifyArtifacts, applyPlan };
