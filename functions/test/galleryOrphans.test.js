const assert = require("node:assert/strict");
const test = require("node:test");
const { auditGalleryOrphans } = require("../scripts/gallery-orphans");

const now = Date.parse("2026-11-24T18:00:00Z");
const old = "2026-11-22T18:00:00Z";
const generation = "9876543210123456789";
const orphanId = "OrphanPost1234567890";
const linkedId = "LinkedPost1234567890";
const original = `gallery/originals/${orphanId}.jpg`;

function makeFixture(files, linked = new Set()) {
  const calls = [];
  const objects = new Map(files.map(file => [file.name, file]));
  const db = {
    collection(name) {
      assert.equal(name, "gallery_posts");
      return {
        doc: id => ({
          async get() {
            calls.push(["read", id]);
            return { exists: linked.has(id) };
          }
        })
      };
    }
  };
  const bucket = {
    async *getFilesStream({ prefix }) {
      for (const file of files) {
        if (file.name.startsWith(prefix)) yield file;
      }
    },
    file(name, options) {
      return {
        async getMetadata() {
          calls.push(["metadata", name]);
          const file = objects.get(name);
          if (!file) throw Object.assign(new Error("missing"), { code: 404 });
          return [file.metadata];
        },
        async delete() {
          calls.push(["delete", name, options.preconditionOpts.ifGenerationMatch]);
          const file = objects.get(name);
          if (!file) throw Object.assign(new Error("missing"), { code: 404 });
          if (file.metadata.generation !== options.preconditionOpts.ifGenerationMatch) {
            throw Object.assign(new Error("changed"), { code: 412 });
          }
          objects.delete(name);
        },
        async exists() {
          calls.push(["exists", name]);
          return [objects.has(name)];
        }
      };
    }
  };
  return { db, bucket, calls, objects };
}

function object(name, metadata = {}) {
  return { name, metadata: { updated: old, generation, ...metadata } };
}

test("the default lists aged orphans but leaves files and linked posts intact", async () => {
  const linked = `gallery/thumbs/${linkedId}.jpg`;
  const fixture = makeFixture([
    object(original),
    object(linked),
    object(`gallery/display/${orphanId}.jpg`, { updated: "2026-11-24T12:00:00Z" }),
    object(`gallery/thumbs/nested/${orphanId}.jpg`),
    object(`gallery/display/${orphanId}.mp4`),
    object("gallery/originals/unrecognized.jpg"),
    object(`gallery/thumbs/${orphanId}.jpg`, { generation: undefined }),
    object(original + "\n")
  ], new Set([linkedId]));
  const reports = [];
  await auditGalleryOrphans({ ...fixture, now, report: result => reports.push(result) });
  assert.deepEqual(reports, [{ status: "candidate", name: original, generation }]);
  assert.equal(fixture.objects.size, 8);
  assert.deepEqual(fixture.calls, [["read", orphanId], ["read", linkedId]]);
});

test("apply deletes the reviewed generation and confirms the live path is absent", async () => {
  const fixture = makeFixture([object(original)]);
  const reports = [];
  await auditGalleryOrphans({ ...fixture, now, apply: true, report: result => reports.push(result) });
  assert.deepEqual(fixture.calls, [
    ["read", orphanId], ["metadata", original], ["delete", original, generation], ["exists", original]
  ]);
  assert.deepEqual(reports, [{ status: "deleted", name: original, generation }]);
});

test("a replacement generation survives a stale deletion attempt", async () => {
  const fixture = makeFixture([object(original)]);
  fixture.objects.set(original, object(original, { generation: "9876543210123456790" }));
  const reports = [];
  await auditGalleryOrphans({ ...fixture, now, apply: true, report: result => reports.push(result) });
  assert.equal(fixture.objects.size, 1);
  assert.deepEqual(fixture.calls, [["read", orphanId], ["metadata", original]]);
  assert.deepEqual(reports, [{ status: "changed", name: original, generation }]);
});

test("pass a generation precondition after the final metadata check", async () => {
  const fixture = makeFixture([object(original)]);
  const makeFile = fixture.bucket.file.bind(fixture.bucket);
  fixture.bucket.file = (name, options) => {
    const file = makeFile(name, options);
    if (!options) return file;
    return {
      async delete() {
        fixture.objects.set(original, object(original, { generation: "9876543210123456790" }));
        return file.delete();
      }
    };
  };
  const reports = [];
  await auditGalleryOrphans({ ...fixture, now, apply: true, report: result => reports.push(result) });
  assert.equal(fixture.objects.size, 1);
  assert.deepEqual(reports, [{ status: "changed", name: original, generation }]);
});

test("apply verifies a previously removed candidate as absent", async () => {
  const fixture = makeFixture([object(original)]);
  fixture.objects.delete(original);
  const reports = [];
  await auditGalleryOrphans({ ...fixture, now, apply: true, report: result => reports.push(result) });
  assert.deepEqual(reports, [{ status: "absent", name: original, generation }]);
  assert.deepEqual(fixture.calls, [["read", orphanId], ["metadata", original]]);
});

test("an unreadable Firestore document stops cleanup", async () => {
  const fixture = makeFixture([object(original)]);
  fixture.db.collection = () => ({
    doc: () => ({
      async get() { throw new Error("Firestore unavailable"); }
    })
  });
  await assert.rejects(auditGalleryOrphans({ ...fixture, now, apply: true }), /Firestore unavailable/);
  assert.equal(fixture.objects.size, 1);
});
