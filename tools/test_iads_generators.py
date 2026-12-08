"""Real PDF fixtures for the index/catalog contract consumed by Android."""

import base64
import hashlib
from contextlib import closing
import json
from pathlib import Path
import sqlite3
import subprocess
import sys
import tempfile
import unittest

import fitz


REPO = Path(__file__).resolve().parents[1]


class IadsGeneratorsTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.source = self.root / "source"
        self.source.mkdir()
        self.pdf(self.source / "G00001.pdf", ["Rotor description", "", "Torque procedure 42 Nm", ""])
        with fitz.open(self.source / "G00001.pdf") as document:
            document[3].insert_image(document[3].rect, stream=base64.b64decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/bWcAAAAASUVORK5CYII="
            ))
            document.save(self.source / "image-page.pdf")
        (self.source / "image-page.pdf").replace(self.source / "G00001.pdf")
        self.pdf(self.source / "ignored.pdf", ["DO NOT INDEX skipped"])
        self.pdf(self.source / "loepwp.pdf", ["DO NOT INDEX extra"])
        self.manifest = self.root / "manifest.json"
        self.items = {
            "source-override-id": {
                "status": "done", "output_path": str(self.source / "G00001.pdf"),
                "wp_number": "0002", "wp_name": "Rotor description [WP 0002]",
                "sha256": "obsolete source digest",
            },
            "ignored": {"status": "skipped", "output_path": str(self.source / "ignored.pdf")},
        }
        self.write_manifest()
        self.db = self.root / "output.db"
        self.catalog = self.root / "catalog.json"
        self.coverage = self.root / "coverage.json"

    @staticmethod
    def pdf(path, pages):
        path.parent.mkdir(parents=True, exist_ok=True)
        with fitz.open() as document:
            for text in pages:
                page = document.new_page()
                if text:
                    page.insert_text((50, 50), text)
            document.save(path)

    def write_manifest(self):
        self.manifest.write_text(json.dumps({"items": self.items}), encoding="utf-8")

    def run_tool(self, tool, *args):
        return subprocess.run(
            [sys.executable, str(REPO / tool), *map(str, args)],
            cwd=REPO, capture_output=True, text=True,
        )

    def index(self, expected_count=1):
        return self.run_tool(
            "build_fts_index.py", "--pdf_dir", self.source,
            "--asset_prefix", "iads/manuals", "--out_db", self.db,
            "--manifest", self.manifest, "--expected-count", expected_count,
            "--coverage-report", self.coverage,
        )

    def json_catalog(self, expected_count=1):
        return self.run_tool(
            "tools/generate_iads_manuals_json.py", "--source-root", self.source,
            "--manifest", self.manifest, "--output", self.catalog,
            "--expected-count", expected_count,
        )

    def test_manifest_limits_real_page_search_and_preserves_physical_page_numbers(self):
        result = self.index()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        with closing(sqlite3.connect(self.db)) as connection:
            rows = connection.execute("SELECT text,page,manual FROM pages_fts ORDER BY page").fetchall()
            self.assertEqual([1, 3], [row[1] for row in rows])
            self.assertEqual({"iads/manuals/G00001.pdf"}, {row[2] for row in rows})
            self.assertIn("Torque procedure 42 Nm", rows[1][0])
            self.assertEqual(1, connection.execute(
                "SELECT page FROM pages_fts WHERE pages_fts MATCH ?", ('"0002"',)
            ).fetchone()[0])
            self.assertEqual(3, connection.execute(
                "SELECT page FROM pages_fts WHERE pages_fts MATCH ?", ('"Torque"',)
            ).fetchone()[0])
            self.assertEqual(1, connection.execute(
                "SELECT page FROM pages_fts WHERE pages_fts MATCH ?", ('"0002"',)
            ).fetchone()[0])
            self.assertEqual(0, connection.execute(
                "SELECT count(*) FROM pages_fts WHERE pages_fts MATCH ?", ('"skipped" OR "extra"',)
            ).fetchone()[0])
        report = json.loads(self.coverage.read_text(encoding="utf-8"))
        self.assertEqual((1, 4, 2, 2, 1), (
            report["fileCount"], report["physicalPages"], report["indexedPages"], report["emptyPages"], report["imagePages"]
        ))
        self.assertEqual([2, 4], report["files"][0]["emptyPages"])
        self.assertEqual([4], report["files"][0]["imagePages"])

    def test_catalog_recomputes_integrity_and_keeps_source_id_with_nonempty_fallback_title(self):
        self.items["source-override-id"]["wp_name"] = " [WP 0002]"
        self.write_manifest()
        result = self.json_catalog()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        catalog = json.loads(self.catalog.read_text(encoding="utf-8"))
        self.assertEqual((2026120801, "IADS", 1), (
            catalog["version"], catalog["package"], catalog["totalCount"]
        ))
        manual = catalog["manuals"][0]
        self.assertEqual("source-override-id", manual["id"])
        self.assertEqual("WP 0002: G00001", manual["title"])
        self.assertEqual("iads/manuals/G00001.pdf", manual["remotePath"])
        self.assertEqual(manual["remotePath"], manual["localRelativePath"])
        contents = (self.source / "G00001.pdf").read_bytes()
        self.assertEqual(len(contents), manual["bytes"])
        self.assertEqual(hashlib.sha256(contents).hexdigest(), manual["sha256"])
        previous = self.catalog.read_bytes()
        self.assertEqual(0, self.json_catalog().returncode)
        self.assertEqual(previous, self.catalog.read_bytes())

    def test_failure_preserves_existing_db_and_catalog(self):
        self.db.write_bytes(b"previous database")
        self.catalog.write_bytes(b"previous catalog")
        (self.source / "G00001.pdf").write_bytes(b"corrupt PDF")
        self.assertNotEqual(0, self.index().returncode)
        self.assertNotEqual(0, self.json_catalog().returncode)
        self.assertEqual(b"previous database", self.db.read_bytes())
        self.assertEqual(b"previous catalog", self.catalog.read_bytes())
        self.assertEqual([], list(self.root.glob("*.part*")))

    def test_existing_directory_generator_preserves_output_when_pdf_is_corrupt(self):
        self.db.write_bytes(b"previous database")
        (self.source / "G00001.pdf").write_bytes(b"corrupt PDF")
        result = self.run_tool(
            "build_fts_index.py", "--pdf_dir", self.source,
            "--asset_prefix", "iads/manuals", "--out_db", self.db,
        )
        self.assertNotEqual(0, result.returncode)
        self.assertTrue(self.db.is_file(), "Failed generation deleted the previous database")
        self.assertEqual(b"previous database", self.db.read_bytes())

    def test_manifest_count_mismatch_is_rejected_before_replacing_outputs(self):
        self.db.write_bytes(b"previous database")
        result = self.index(expected_count=2)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("Expected 2", result.stdout + result.stderr)
        self.assertEqual(b"previous database", self.db.read_bytes())

    def test_outside_source_path_is_rejected_without_basename_fallback(self):
        outside = self.root / "G00001.pdf"
        self.pdf(outside, ["outside"])
        self.items["source-override-id"]["output_path"] = str(outside)
        self.write_manifest()
        result = self.index()
        self.assertNotEqual(0, result.returncode)
        self.assertIn("outside source root", result.stdout + result.stderr)

    def test_duplicate_remote_filename_is_rejected(self):
        second = self.source / "nested" / "G00001.pdf"
        self.pdf(second, ["second"])
        self.items["second"] = dict(self.items["source-override-id"], output_path=str(second))
        self.write_manifest()
        result = self.index(expected_count=2)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("Duplicate remote filename", result.stdout + result.stderr)

    def test_blank_pdf_is_reported_without_inventing_searchable_pages(self):
        blank = self.source / "blank.pdf"
        self.pdf(blank, [""])
        self.items["blank"] = {"status": "done", "output_path": str(blank), "wp_number": "9999"}
        self.write_manifest()
        result = self.index(expected_count=2)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        report = json.loads(self.coverage.read_text(encoding="utf-8"))
        self.assertEqual((2, 5, 2, 3, 1, 1), (
            report["fileCount"], report["physicalPages"], report["indexedPages"],
            report["emptyPages"], report["imagePages"], report["filesWithoutText"],
        ))
        self.assertIn("may need OCR", result.stdout)
        with closing(sqlite3.connect(self.db)) as connection:
            self.assertEqual(0, connection.execute(
                "SELECT count(*) FROM pages_fts WHERE pages_fts MATCH ?", ('"9999"',)
            ).fetchone()[0])

    def test_iads_wrapper_delegates_to_page_index_generator(self):
        result = self.run_tool(
            "tools/generate_iads_index.py", "--source-root", self.source,
            "--manifest", self.manifest, "--output", self.db,
            "--expected-count", 1, "--coverage-report", self.coverage,
        )
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        with closing(sqlite3.connect(self.db)) as connection:
            self.assertEqual(2, connection.execute("SELECT count(*) FROM pages_fts").fetchone()[0])


if __name__ == "__main__":
    unittest.main()
