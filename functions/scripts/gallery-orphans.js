const { parseArgs } = require("node:util");

const GALLERY_PREFIXES = ["gallery/originals/", "gallery/thumbs/", "gallery/display/"];
const ORIGINAL_PATH = /^gallery\/originals\/([A-Za-z0-9]{20})\.(?:jpg|png|webp|mp4|mov)$/;
const DERIVATIVE_PATH = /^gallery\/(?:thumbs|display)\/([A-Za-z0-9]{20})\.jpg$/;
const GRACE_PERIOD_MS = 24 * 60 * 60 * 1000;

async function auditGalleryOrphans({ db, bucket, apply = false, now = Date.now(), report = () => {} }) {
  const posts = db.collection("gallery_posts");
  const cutoff = now - GRACE_PERIOD_MS;
  const counts = { candidate: 0, deleted: 0, absent: 0, changed: 0 };

  for (const prefix of GALLERY_PREFIXES) {
    for await (const file of bucket.getFilesStream({ prefix })) {
      const match = ORIGINAL_PATH.exec(file.name) ?? DERIVATIVE_PATH.exec(file.name);
      if (!match || match[0] !== file.name) continue;

      const { generation, updated } = file.metadata ?? {};
      const updatedAt = Date.parse(updated);
      if (typeof generation !== "string" || !/^[1-9][0-9]*$/.test(generation) ||
          !Number.isFinite(updatedAt) || updatedAt > cutoff) continue;

      // A Firestore read failure aborts the sweep. Every existing post, including tombstones, keeps its files.
      const post = await posts.doc(match[1]).get();
      if (post.exists !== false) continue;

      const status = apply ? await removeOrphan(bucket, file.name, generation, cutoff) : "candidate";
      counts[status]++;
      report({ status, name: file.name, generation });
    }
  }

  return counts;
}

async function removeOrphan(bucket, name, generation, cutoff) {
  const liveFile = bucket.file(name);
  let current;
  try {
    [current] = await liveFile.getMetadata();
  } catch (error) {
    if (error.code === 404) return "absent";
    throw error;
  }
  const updatedAt = Date.parse(current.updated);
  if (current.generation !== generation || !Number.isFinite(updatedAt) || updatedAt > cutoff) {
    return "changed";
  }

  // Match the live generation from the listing without converting the 64-bit generation to a JS number.
  const preconditionOpts = { ifGenerationMatch: generation };
  if (typeof current.metageneration === "string" && /^[1-9][0-9]*$/.test(current.metageneration)) {
    preconditionOpts.ifMetagenerationMatch = current.metageneration;
  }
  const conditionalFile = bucket.file(name, { preconditionOpts });
  let status = "deleted";
  try {
    await conditionalFile.delete();
  } catch (error) {
    if (error.code === 412) return "changed";
    if (error.code !== 404) throw error;
    status = "absent";
  }

  const [exists] = await liveFile.exists();
  return exists ? "changed" : status;
}

async function main(args) {
  const { values } = parseArgs({
    args,
    options: {
      project: { type: "string" },
      bucket: { type: "string" },
      apply: { type: "boolean" },
      help: { type: "boolean", short: "h" }
    }
  });
  if (values.help) {
    console.log("Usage: node functions/scripts/gallery-orphans.js --project PROJECT --bucket BUCKET [--apply]");
    console.log("Lists unlinked Gallery objects aged at least 24 hours. Use --apply to delete candidates.");
    return;
  }

  const { project, bucket, apply = false } = values;
  if (!project || !/^[a-z][a-z0-9-]+[a-z0-9]$/.test(project) ||
      ![`${project}.firebasestorage.app`, `${project}.appspot.com`].includes(bucket)) {
    throw new Error("Provide --project and its Firebase Storage bucket with --bucket.");
  }

  const { initializeApp } = require("firebase-admin/app");
  const { getFirestore } = require("firebase-admin/firestore");
  const { getStorage } = require("firebase-admin/storage");
  const app = initializeApp({ projectId: project, storageBucket: bucket });
  console.log(JSON.stringify({ project, bucket, apply, graceHours: 24 }));
  const counts = await auditGalleryOrphans({
    db: getFirestore(app),
    bucket: getStorage(app).bucket(),
    apply,
    report: result => console.log(JSON.stringify(result))
  });
  console.log(JSON.stringify({ counts }));
}

if (require.main === module) {
  main(process.argv.slice(2)).catch(error => {
    console.error(error.message);
    process.exitCode = 1;
  });
}

module.exports = { auditGalleryOrphans };
