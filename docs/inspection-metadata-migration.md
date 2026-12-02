# Reviewed inspection metadata migration

`functions/scripts/inspection-metadata.js` does not deploy rules or Functions. Its default mode is an inventory with **no Firestore writes**. It reads every header in `inspection_40h`, `inspection_120h`, and `inspection_480h` and every child item. The snapshot retains unknown header/item fields, nanosecond update times and item IDs. The plan includes the current state, stored counters, computed counters, missing metadata, resolved changes and unresolved records. Counter/state discrepancies are reported for review; this metadata tool never rewrites operational progress or checklist data.

Run inventory only after choosing the intended project explicitly and an access-controlled output directory outside the Git index:

```powershell
node functions/scripts/inspection-metadata.js --project blackhawk-maintenance --dry-run --out C:\secure-audit\bhm-inspections-20261202 --mapping C:\secure-audit\creator-mapping.json
```

This command is an example, not evidence of an executed production inventory. The tool writes `.snapshot.json` and `.plan.json` with exclusive creation and refuses to overwrite existing artifacts. Omit `--mapping` for an initial inventory. Missing creators remain `unresolved`; the tool never derives a creator from the last editor, supervisor, Auth account order, or the person running it.

The mapping file is a JSON object keyed by exact collection/document path. Each value must contain `createdByUid` and nonempty `evidence` explaining the independently resolved historical identity. Existing creator values are preserved even if a mapping supplies a different UID. A different explicit dataset is unresolved. Review all unresolved records and counter/state discrepancies independently; missing or inconsistent operational fields may need a separately reviewed migration before candidate rules can permit editing.

To apply only the resolved metadata changes:

1. Keep the original snapshot unchanged, retain a separate verified backup, and review every `changes` entry against its mapping/evidence. Confirm project, paths, existing fields and update times. Resolve conflicting records by obtaining a new inventory.
2. Change `reviewed` to `true` in the reviewed plan, then compute **the SHA-256 of the exact final plan bytes** with `Get-FileHash -Algorithm SHA256`. Retain that digest alongside the review record.
3. Execute only after explicit authorization for those concrete writes:

```powershell
$reviewedSha = (Get-FileHash C:\secure-audit\bhm-inspections-20261202.plan.json -Algorithm SHA256).Hash.ToLowerInvariant()
node functions/scripts/inspection-metadata.js --project blackhawk-maintenance --apply --snapshot C:\secure-audit\bhm-inspections-20261202.snapshot.json --plan C:\secure-audit\bhm-inspections-20261202.plan.json --plan-sha256 $reviewedSha
```

Apply verifies the plan checksum, snapshot checksum, matching project, reviewed flag, record checksum and exact update time. It reads the live header and all items again and stops at the first changed record. Each update uses Firestore's `lastUpdateTime` precondition, and only missing `datasetId='shared-maintenance'` and explicitly resolved `createdByUid` can change. It prints a per-document receipt containing the reviewed plan hash. If one update fails, earlier receipts may already represent successful changes; retain them and generate a new inventory. There is no automatic rollback or forced overwrite. Unknown creators stay untouched. A rollback requires its own reviewed plan using the original snapshot and fresh update-time conditions.

Offline fixture validation:

```powershell
node --test functions/test/inspectionMetadata.test.js
```

Read-only production inventory was captured at `2026-12-02T02:51:23.733Z` for `blackhawk-maintenance`: **2 inspections, 902 items, 2 headers missing metadata, 0 resolved changes and 2 unresolved creators at that time**. The inventory itself made no production writes or inferred UIDs. Artifacts are retained in the authorized pre-change backup under `inspection-inventory/2026-12-02T02-51-23-737Z.{snapshot,plan,receipt}.json`. Snapshot SHA-256: `9aba0173467bc80dcb7af27da080ad73489add06f09a6d45ccfce18869f8a142`; unreviewed plan SHA-256: `024f072c56de65723ff6e8fff5f1f3701dc24bfe52ac82d6fe2637d20dbba231`.

The user subsequently identified those two inspections as test data and explicitly authorized their deletion. Both headers and 902 items were snapshotted and their absence verified under `pre-v570-v580-implementation-20261202-012438-893Z/delete-authorized-test-inspections-20261202-030914-719Z`. No metadata backfill was applied. The earlier inventory is historical evidence and must not be applied to deleted records; obtain a fresh read-only inventory before any cloud activation. All approved users retain shared read/edit access; `createdByUid` restricts only deletion, alongside Admin/Developer privileges.

`AdminCallableEmulatorTest` in `app/src/androidTest/.../data/user/` exercises the Android callable SDK against the dev/staging demo project, with a test-only App Check provider returning Emulator Suite's reserved local token. It checks real approval, missing Auth and a revoked cached session. Its expired-token case uses the callable HTTP wire contract because the public Android Auth SDK refreshes expired tokens before sending them. After the synthetic API-key fix, it passed **2/2** on the physical device (`app/build/audit-v5100/physical-callable-sdk.log`); the complete fixture suite passed **29/29** there. This does not prove production App Check attestation or backend deployment.
