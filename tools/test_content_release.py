"""Publication contract: real PDFs/SQLite, immutable objects and an atomic channel pointer."""

from copy import deepcopy
from contextlib import closing
import hashlib
import json
from pathlib import Path
import sqlite3
import tempfile
import unittest
from argparse import Namespace
from unittest.mock import patch

import fitz

try:
    from tools.content_release import build_release, publish_release, validate_bundle, source_fingerprint
except ImportError:
    build_release = publish_release = validate_bundle = source_fingerprint = None


class MemoryStore:
    """Small stateful remote store; activation preserves unrelated content and rejects races."""
    def __init__(self):
        self.channel = {"stable": {"config": {"apk": "untouched"}, "indexes": {"IADS": {"version": 7}}}}
        self.revision = 1
        self.objects = {}
        self.race = False
        self.corrupt = False

    def read_channel(self):
        return deepcopy(self.channel), self.revision

    def ensure_object(self, name, source, expected):
        data = Path(source).read_bytes()
        if name in self.objects and self.objects[name] != data:
            raise ValueError("Immutable object already has different bytes")
        self.objects[name] = data
        if self.race:
            self.channel["concurrent"] = "retained"
            self.revision += 1
            self.race = False
        if self.corrupt or hashlib.sha256(self.objects[name]).hexdigest() != expected["sha256"]:
            raise ValueError("Readback integrity failed")
        return {"generation": "1", "storagePath": name}

    def activate(self, channel, package, pointer, expected_revision):
        if self.revision != expected_revision:
            raise ValueError("Concurrent channel update")
        target = self.channel.setdefault(channel, {}).setdefault("contentReleases", {})
        previous = target.get(package)
        if previous and previous["version"] >= pointer["version"]:
            raise ValueError("Content release must advance")
        target[package] = deepcopy(pointer)
        self.revision += 1
        return deepcopy(self.channel)


class ContentReleaseTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.source = self.root / "source"
        self.source.mkdir()
        self.pdf("First.pdf", ["Rotor original words"])
        self.entries = [{"remotePath": "sikorsky/manuals/First.pdf", "title": "Rotor Manual",
                         "source": "First.pdf", "partsMode": "none"}]
        self.manifest = self.root / "approved.json"
        self.write_manifest()

    def pdf(self, name, pages):
        with fitz.open() as doc:
            for text in pages:
                page = doc.new_page()
                if text:
                    page.insert_text((50, 70), text)
            doc.save(self.source / name)

    def write_manifest(self, package="SIKORSKY"):
        self.manifest.write_text(json.dumps({"schemaVersion": 1, "package": package,
                                              "manuals": self.entries}), encoding="utf-8")

    def build(self, version=1, name="release", **kwargs):
        self.assertIsNotNone(build_release, "Content release builder is not implemented")
        output = self.root / name
        build_release(self.source, self.manifest, output, version=version, **kwargs)
        return output

    def test_added_manual_becomes_searchable_with_real_page_and_published_title(self):
        old = self.build()
        self.pdf("New Manual.pdf", ["Cover", "NEWVALVE repair torque 42 Nm"])
        self.entries.append({"remotePath": "sikorsky/manuals/New Manual.pdf", "title": "New Valve Manual",
                             "source": "New Manual.pdf", "partsMode": "none"})
        self.write_manifest()
        new = self.build(2, "second")
        with closing(sqlite3.connect(old / "query.db")) as db:
            self.assertEqual([], db.execute("SELECT page FROM pages_fts WHERE pages_fts MATCH 'NEWVALVE'").fetchall())
        with closing(sqlite3.connect(new / "query.db")) as db:
            self.assertEqual([("sikorsky/manuals/New Manual.pdf", 2)],
                             db.execute("SELECT manual,page FROM pages_fts WHERE pages_fts MATCH 'NEWVALVE'").fetchall())
        catalog = json.loads((new / "catalog.json").read_text(encoding="utf-8"))
        item = next(x for x in catalog["manuals"] if x["title"] == "New Valve Manual")
        self.assertTrue(item["storagePath"].startswith("sikorsky/manuals/objects/"))
        self.assertEqual(2, item["pages"])
        self.assertEqual("sikorsky/objects/" + item["sha256"] + ".pdf", item["localRelativePath"])

    def test_approved_parts_row_from_new_manual_is_searchable_and_has_logical_path(self):
        self.entries[0].update(partsMode="approved-rows", partsRows="rows.json")
        (self.source / "rows.json").write_text(json.dumps([{"page": 1, "pn_raw": "NEW-1234",
                                                              "cagec": "12345", "desc": "Valve"}]), encoding="utf-8")
        self.write_manifest()
        output = self.build()
        with closing(sqlite3.connect(output / "parts.db")) as db:
            self.assertEqual([("sikorsky/manuals/First.pdf", 1, "NEW1234")],
                             db.execute("SELECT manual,page,pn_norm FROM parts").fetchall())
            self.assertEqual(1, db.execute("SELECT count(*) FROM parts_fts WHERE parts_fts MATCH 'NEW1234'").fetchone()[0])

    def test_base_sikorsky_parts_rows_survive_when_their_pdf_hash_is_unchanged(self):
        logical = "sikorsky/manuals/MAINTENANCE REPAIR PARTS AND SPECIAL.pdf"
        self.entries[0]["remotePath"] = logical
        self.write_manifest()
        manual = {"remotePath": logical, "sha256": hashlib.sha256(
            (self.source / "First.pdf").read_bytes()).hexdigest()}
        base_catalog = self.root / "base-catalog.json"
        base_catalog.write_text(json.dumps({"manuals": [manual]}), encoding="utf-8")
        base_db = self.root / "base-parts.db"
        with closing(sqlite3.connect(base_db)) as db:
            db.executescript("""
                CREATE TABLE parts(id INTEGER PRIMARY KEY,manual TEXT,page INTEGER,fig INTEGER,cagec TEXT,
                    pn_raw TEXT,pn_norm TEXT,nsn TEXT,desc TEXT);
                CREATE VIRTUAL TABLE parts_fts USING fts5(pn_norm,pn_raw,nsn,desc,
                    content='parts',content_rowid='id');
                INSERT INTO parts VALUES(1,'maintenance_repair_parts_and_special',1,1,
                    '12345','OLD-123','OLD123',NULL,'Old preserved item');
                INSERT INTO parts_fts(parts_fts) VALUES('rebuild');
            """)
            db.commit()
        output = self.build(base_parts=base_db, base_parts_catalog=base_catalog)
        with closing(sqlite3.connect(output / "parts.db")) as db:
            self.assertEqual([("sikorsky/manuals/MAINTENANCE REPAIR PARTS AND SPECIAL.pdf", "OLD123")],
                             db.execute("SELECT manual,pn_norm FROM parts").fetchall())

    def test_changed_base_pdf_cannot_carry_stale_parts_rows(self):
        self.entries[0]["remotePath"] = "sikorsky/manuals/MAINTENANCE REPAIR PARTS AND SPECIAL.pdf"
        self.write_manifest()
        manual = {"remotePath": self.entries[0]["remotePath"], "sha256": "0" * 64}
        base_catalog = self.root / "base-catalog.json"
        base_catalog.write_text(json.dumps({"manuals": [manual]}), encoding="utf-8")
        base_db = self.root / "base-parts.db"
        with closing(sqlite3.connect(base_db)) as db:
            db.execute("CREATE TABLE parts(id INTEGER PRIMARY KEY,manual TEXT,page INTEGER,fig INTEGER,cagec TEXT,pn_raw TEXT,pn_norm TEXT,nsn TEXT,desc TEXT)")
            db.execute("INSERT INTO parts VALUES(1,'maintenance_repair_parts_and_special',1,1,'12345','OLD-123','OLD123',NULL,'Old')")
            db.commit()
        with self.assertRaisesRegex(ValueError, "changed"):
            self.build(base_parts=base_db, base_parts_catalog=base_catalog)

    def test_positioned_iads_rpstl_source_uses_the_existing_audited_extractor(self):
        iads_root = self.root / "iads"
        iads_root.mkdir()
        pdf = iads_root / "R00008-1-1520-237.pdf"
        with fitz.open() as doc:
            page = doc.new_page()
            for x, text in [(55, "ITEM"), (84, "SMR"), (127, "NSN"), (224, "CAGEC"),
                            (267, "PART NO"), (367, "DESCRIPTION"), (550, "QTY")]:
                page.insert_text((x, 70), text, fontsize=8)
            for x, text in [(55, "1"), (84, "PAOZZ"), (127, "1234-56-789-0123"),
                            (224, "12345"), (267, "NEW-PN-7788"), (367, "ROTOR VALVE"), (550, "1")]:
                page.insert_text((x, 100), text, fontsize=8)
            doc.save(pdf)
        manifest = self.root / "iads-approved.json"
        manifest.write_text(json.dumps({"schemaVersion": 1, "package": "IADS", "manuals": [
            {"remotePath": "iads/manuals/R00008-1-1520-237.pdf", "title": "RPSTL WP2563",
             "source": "R00008-1-1520-237.pdf", "wpNumber": "2563", "partsMode": "iads-rpstl"}]}), encoding="utf-8")
        output = self.root / "iads-release"
        build_release(iads_root, manifest, output, version=2)
        with closing(sqlite3.connect(output / "parts.db")) as db:
            row = db.execute("SELECT manual,page,pn_norm,wp FROM parts").fetchone()
            self.assertEqual(("iads/manuals/R00008-1-1520-237.pdf", 1, "NEWPN7788", "2563"), row)

    def test_out_of_range_parts_and_unreadable_pdf_do_not_publish_output(self):
        self.entries[0].update(partsMode="approved-rows", partsRows="rows.json")
        (self.source / "rows.json").write_text('[{"page":2,"pn_raw":"BAD123"}]', encoding="utf-8")
        self.write_manifest()
        with self.assertRaises(ValueError):
            self.build()
        self.assertFalse((self.root / "release").exists())

    def test_blank_or_scanned_only_manual_requires_ocr_instead_of_silent_missing_search(self):
        self.pdf("Blank.pdf", [""])
        self.entries[0]["source"] = "Blank.pdf"
        self.write_manifest()
        with self.assertRaisesRegex(ValueError, "(?i)text|ocr"):
            self.build()

    def test_duplicate_identity_and_source_traversal_are_rejected(self):
        self.entries.append(dict(self.entries[0]))
        self.write_manifest()
        with self.assertRaises(ValueError):
            self.build()
        self.entries.pop()
        self.entries[0]["source"] = "../approved.json"
        self.write_manifest()
        with self.assertRaises(ValueError):
            self.build()

    def test_bundle_hash_tampering_is_detected_before_any_remote_upload(self):
        output = self.build()
        (output / "query.db").write_bytes(b"tampered")
        store = MemoryStore()
        with self.assertRaises(ValueError):
            publish_release(output, store=store, apply=True, receipt_dir=self.root / "receipt")
        self.assertEqual({}, store.objects)
        self.assertNotIn("contentReleases", store.channel["stable"])

    def test_release_catalog_over_android_limit_is_rejected_before_publication(self):
        output = self.build()
        catalog_file = output / "catalog.json"
        payload = catalog_file.read_bytes() + b" " * (4 * 1024 * 1024)
        catalog_file.write_bytes(payload)
        release_file = output / "release.json"
        release = json.loads(release_file.read_text(encoding="utf-8"))
        release["catalog"].update(bytes=len(payload), sha256=hashlib.sha256(payload).hexdigest())
        release_file.write_text(json.dumps(release), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "4 MiB"):
            validate_bundle(output)

    def test_publication_activates_all_artifacts_together_and_preserves_other_channel_fields(self):
        output = self.build()
        _, expected_pointer, objects = validate_bundle(output)
        unique_object_bytes = sum({expected["storagePath"]: expected["bytes"] for _, expected in objects}.values())
        self.assertEqual(unique_object_bytes, expected_pointer["downloadBytes"])
        store = MemoryStore()
        before = deepcopy(store.channel)
        receipt = publish_release(output, store=store, apply=True, receipt_dir=self.root / "receipt")
        self.assertTrue(receipt["activated"])
        self.assertEqual(before["stable"]["config"], store.channel["stable"]["config"])
        self.assertEqual(before["stable"]["indexes"], store.channel["stable"]["indexes"])
        pointer = store.channel["stable"]["contentReleases"]["SIKORSKY"]
        self.assertEqual(1, pointer["version"])
        self.assertEqual(unique_object_bytes, pointer["downloadBytes"])
        self.assertIn(pointer["storagePath"], store.objects)
        self.assertTrue((self.root / "receipt" / "channel-before.json").is_file())

    def test_concurrent_publication_does_not_replace_channel_pointer(self):
        output = self.build()
        store = MemoryStore()
        store.race = True
        with self.assertRaisesRegex(ValueError, "Concurrent"):
            publish_release(output, store=store, apply=True, receipt_dir=self.root / "receipt")
        self.assertNotIn("contentReleases", store.channel["stable"])
        self.assertEqual("retained", store.channel["concurrent"])

    def test_readback_failure_never_activates_and_dry_run_has_no_side_effects(self):
        output = self.build()
        store = MemoryStore()
        result = publish_release(output, store=store, receipt_dir=self.root / "dry")
        self.assertFalse(result["activated"])
        self.assertEqual({}, store.objects)
        store.corrupt = True
        with self.assertRaises(ValueError):
            publish_release(output, store=store, apply=True, receipt_dir=self.root / "real")
        self.assertNotIn("contentReleases", store.channel["stable"])

    def test_watch_fingerprint_includes_approved_pdf_content_not_unapproved_files(self):
        self.assertIsNotNone(source_fingerprint, "Watch fingerprint is not implemented")
        before = source_fingerprint(self.source, self.manifest)
        self.pdf("Unapproved.pdf", ["Unapproved"])
        self.assertEqual(before, source_fingerprint(self.source, self.manifest))
        path = self.source / "First.pdf"
        path.unlink()
        self.pdf("First.pdf", ["Changed approved text"])
        self.assertNotEqual(before, source_fingerprint(self.source, self.manifest))

    def test_watch_detects_same_size_content_change_even_if_mtime_is_preserved(self):
        before = source_fingerprint(self.source, self.manifest)
        path = self.source / "First.pdf"
        stat = path.stat()
        contents = bytearray(path.read_bytes())
        contents[-1] ^= 1
        path.write_bytes(contents)
        self.assertEqual(stat.st_size, path.stat().st_size)
        import os
        os.utime(path, ns=(stat.st_atime_ns, stat.st_mtime_ns))
        self.assertEqual(stat.st_mtime_ns, path.stat().st_mtime_ns)
        self.assertNotEqual(before, source_fingerprint(self.source, self.manifest))

    def test_iads_with_only_nonparts_manual_requires_base_parts_or_approved_rows(self):
        self.entries[0]["remotePath"] = "iads/manuals/OnlyProcedures.pdf"
        self.entries[0]["partsMode"] = "none"
        self.write_manifest(package="IADS")
        with self.assertRaisesRegex(ValueError, "IADS release requires"):
            self.build()

    def test_watch_dry_run_preview_is_reused_and_activated_when_restarted_with_apply(self):
        output_root = self.root / "watch-output"
        output_root.mkdir()

        def run_once(args):
            calls = 0
            def stop():
                nonlocal calls
                calls += 1
                return calls > 1
            from tools.content_release import watch_releases
            with patch("tools.content_release.time.sleep", return_value=None):
                watch_releases(args, stop=stop)

        args = Namespace(source_root=self.source, source_manifest=self.manifest, base_parts=None,
            base_parts_catalog=None, output_root=output_root, interval=1, debounce=0,
            min_app_version=5101, project="test", bucket="test", channel="stable", apply=False)
        run_once(args)
        state_path = output_root / "watch-state.json"
        state = json.loads(state_path.read_text(encoding="utf-8"))
        preview = state["previewOutput"]
        self.assertNotIn("publishedFingerprint", state)
        store = MemoryStore()
        args.apply = True
        with patch("tools.content_release.GoogleReleaseStore", return_value=store), \
             patch("tools.content_release.build_release", side_effect=AssertionError("must reuse dry-run bundle")):
            run_once(args)
        state = json.loads(state_path.read_text(encoding="utf-8"))
        self.assertEqual(preview, state["publishedOutput"])
        self.assertEqual(state["previewFingerprint"], state["publishedFingerprint"])
        self.assertEqual(state["version"], store.channel["stable"]["contentReleases"]["SIKORSKY"]["version"])

    def test_watch_retries_transient_cloud_failure_without_rebuilding_verified_bundle(self):
        from tools.content_release import watch_releases
        output_root = self.root / "watch-transient"
        args = Namespace(source_root=self.source, source_manifest=self.manifest, base_parts=None,
            base_parts_catalog=None, output_root=output_root, interval=1, debounce=0,
            min_app_version=5101, project="test", bucket="test", channel="stable", apply=True)

        class TransientCloudFailure(Exception):
            """Like google.api_core.exceptions.ServiceUnavailable, not an OSError."""

        store = MemoryStore()
        first = True
        def cloud_factory(*_):
            nonlocal first
            if first:
                first = False
                raise TransientCloudFailure("503 retry fixture")
            return store
        calls = 0
        def stop():
            nonlocal calls
            calls += 1
            return calls > 2
        from tools.content_release import build_release as real_builder
        with patch("tools.content_release.GoogleReleaseStore", side_effect=cloud_factory), \
             patch("tools.content_release.build_release", wraps=real_builder) as builder, \
             patch("tools.content_release.time.sleep", return_value=None):
            watch_releases(args, stop=stop)
        state = json.loads((output_root / "watch-state.json").read_text(encoding="utf-8"))
        self.assertTrue(state["lastRunActivated"])
        self.assertEqual(1, builder.call_count)
        self.assertIn("publishedFingerprint", state)
        self.assertEqual(state["version"], store.channel["stable"]["contentReleases"]["SIKORSKY"]["version"])


if __name__ == "__main__":
    unittest.main()
