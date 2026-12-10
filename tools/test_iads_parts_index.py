"""Coordinate-based RPSTL extraction and the Android parts database contract."""

from contextlib import closing
import json
import os
from pathlib import Path
import sqlite3
import subprocess
import sys
import tempfile
import unittest

import fitz


REPO = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(REPO))
from build_fts_index import ManualSource

try:
    from tools.generate_iads_parts_index import extract_manual
except ImportError:
    extract_manual = None


class IadsPartsIndexTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.pdf_path = self.root / "R00008-1-1520-237.pdf"
        self.manifest = self.root / "manifest.json"
        self.output = self.root / "parts.db"
        self.coverage = self.root / "coverage.json"
        self.fixture(self.pdf_path)
        self.items = {"fixture": {"status": "done", "output_path": str(self.pdf_path),
                                 "wp_number": "2563", "wp_name": "Figure 00-8 Tail Pylon Routing [WP 2563]"}}
        self.write_manifest()

    def write_manifest(self):
        self.manifest.write_text(json.dumps({"items": self.items}), encoding="utf-8")

    @staticmethod
    def row(page, y, item, smr, nsn, cage, pn, description, shift=0, qty="1"):
        for x, value in [(55, item), (84, smr), (127, nsn), (224, cage),
                         (267, pn), (367, description), (550, qty)]:
            if value:
                page.insert_text((x + shift, y), value, fontsize=8)

    @classmethod
    def fixture(cls, path):
        with fitz.open() as d:
            p = d.new_page()
            p.insert_text((70, 70), "FIGURE 00-8 TAIL PYLON ROUTING")
            p.insert_text((70, 100), "Figure 00-8. Tail Pylon Routing. (Sheet 1 of 1)")
            p = d.new_page()
            for x, text in [(55, "ITEM"), (84, "SMR"), (127, "NSN"), (224, "CAGEC"),
                            (267, "PART NO"), (367, "DESCRIPTION"), (550, "QTY")]:
                p.insert_text((x, 70), text, fontsize=8)
            cls.row(p, 100, "1+", "MOOZZ", "", "89305", "300833-1101-0101-21", "INSULATION SLEEVING")
            p.insert_text((367, 110), "/MAKE FROM CAGE 81343, PN M23053/4-303-0/", fontsize=8)
            cls.row(p, 730, "2", "PAOZA", "5935-01-190-7604", "81349", "D38999/26WA35PN", "CONNECTOR,PLUG")
            p = d.new_page()
            # The next page moves the table 25pt right. The previous row is
            # printed again in full after being clipped at a page boundary.
            cls.row(p, 65, "2", "PAOZA", "5935-01-190-7604", "81349", "D38999/26WA35PN", "CONNECTOR,PLUG,ELECTRICAL", 25)
            cls.row(p, 110, "2", "PAOZA", "5935-01-196-1873", "81349", "D38999/26WB35PN", "CONNECTOR,PLUG,ELECTRICAL", 25)
            cls.row(p, 160, "", "PAOZZ", "5320-00-117-6826", "80205", "MS20470AD4-4", "RIVET,SOLID NOT ILLUSTRATED", 25)
            cls.row(p, 720, "3", "MOOZZ", "", "89305", "091625-005", "SLEEVING,MARKED /MAKE FROM", 25)
            p = d.new_page()
            p.insert_text((367, 55), "INSULATION SLEEVING, CAGE 81343,", fontsize=8)
            p.insert_text((367, 65), "PN M23053/5-306-9 6 IN. MIN/", fontsize=8)
            cls.row(p, 110, "4", "PAOZZ", "5310-00-595-6211", "80205", "MS15795-803", "WASHER,FLAT")
            p.insert_text((367, 150), "END OF FIGURE", fontsize=8)
            d.save(path)

    def source(self):
        return ManualSource(self.pdf_path, "iads/manuals/" + self.pdf_path.name,
                            "fixture", "2563", "Figure 00-8 Tail Pylon Routing")

    def extract(self):
        self.assertIsNotNone(extract_manual, "RPSTL coordinate extractor is not implemented")
        return extract_manual(self.source())

    def run_generator(self, expected=1):
        return subprocess.run([sys.executable, str(REPO / "tools/generate_iads_parts_index.py"),
                               "--source-root", str(self.root), "--manifest", str(self.manifest),
                               "--output", str(self.output), "--coverage-report", str(self.coverage),
                               "--expected-count", str(expected), "--expected-rpstl-count", "1"],
                              capture_output=True, text=True, cwd=REPO)

    def test_extracts_columns_preserving_missing_nsn_and_embedded_part_references(self):
        rows, report = self.extract()
        row = next(r for r in rows if r["item"] == "1+")
        self.assertEqual(("89305", "300833-1101-0101-21", None, 2, "00-8"),
                         (row["cagec"], row["pn_raw"], row["nsn"], row["page"], row["fig_label"]))
        self.assertIn("M23053/4-303-0", row["desc"])
        self.assertNotIn("M2305343030", [r["pn_norm"] for r in rows])
        self.assertEqual(4, report["physicalPages"])

    def test_merges_only_pagination_duplicates_preserving_variants_and_unillustrated_parts(self):
        rows, report = self.extract()
        connector = [r for r in rows if r["pn_raw"] == "D38999/26WA35PN"]
        self.assertEqual(1, len(connector))
        self.assertEqual(3, connector[0]["page"])
        self.assertIn("ELECTRICAL", connector[0]["desc"])
        self.assertEqual(2, len([r for r in rows if r["item"] == "2"]))
        self.assertEqual(1, len([r for r in rows if not r["item"] and r["pn_raw"] == "MS20470AD4-4"]))
        self.assertEqual(1, report["paginationDuplicates"])

    def test_joins_description_continuation_without_adding_referenced_pn_as_primary(self):
        rows, _ = self.extract()
        row = next(r for r in rows if r["pn_raw"] == "091625-005")
        self.assertEqual(3, row["page"])
        self.assertIn("PN M23053/5-306-9 6 IN. MIN/", row["desc"])
        self.assertEqual(6, len(rows))

    def test_same_unillustrated_part_in_distinct_assemblies_across_page_boundary_is_preserved(self):
        with fitz.open() as d:
            p = d.new_page()
            for x, text in [(55, "ITEM"), (84, "SMR"), (127, "NSN"), (224, "CAGEC"),
                            (267, "PART NO"), (367, "DESCRIPTION"), (550, "QTY")]:
                p.insert_text((x, 70), text, fontsize=8)
            self.row(p, 720, "", "PAOZZ", "5320-00-117-6938", "80205", "MS20426AD3-4", "RIVET,SOLID U/O FIRST ASSEMBLY")
            p = d.new_page()
            self.row(p, 60, "", "PAOZZ", "5320-00-117-6938", "80205", "MS20426AD3-4", "RIVET,SOLID U/O SECOND ASSEMBLY")
            d.save(self.root / "variant.pdf")
        (self.root / "variant.pdf").replace(self.pdf_path)
        rows, report = self.extract()
        self.assertEqual(2, len(rows))
        self.assertEqual(0, report["paginationDuplicates"])

    def boundary_fixture(self, first_uoc, second_uoc, first_qty="1", second_qty="1"):
        with fitz.open() as d:
            p = d.new_page()
            for x, text in [(55, "ITEM"), (84, "SMR"), (127, "NSN"), (224, "CAGEC"),
                            (267, "PART NO"), (367, "DESCRIPTION"), (550, "QTY")]:
                p.insert_text((x, 70), text, fontsize=8)
            self.row(p, 720, "", "PAOZZ", "5320-00-937-5448", "80205", "NAS1738B5-5", "RIVET,BLIND", qty=first_qty)
            p.insert_text((367, 730), first_uoc, fontsize=8)
            p = d.new_page()
            self.row(p, 60, "", "PAOZZ", "5320-00-937-5448", "80205", "NAS1738B5-5", "RIVET,BLIND", qty=second_qty)
            p.insert_text((367, 70), second_uoc, fontsize=8)
            d.save(self.root / "boundary.pdf")
        (self.root / "boundary.pdf").replace(self.pdf_path)

    def test_preserves_same_part_and_description_when_nonempty_uoc_differs(self):
        self.boundary_fixture("UOC: E60 L60 U60", "UOC: E60 H6L L60 U60")
        rows, report = self.extract()
        self.assertEqual(2, len(rows))
        self.assertEqual(0, report["paginationDuplicates"])

    def test_preserves_same_part_description_and_uoc_when_quantities_differ(self):
        self.boundary_fixture("UOC: E60 L60 U60", "UOC: E60 L60 U60", "V", "2")
        rows, report = self.extract()
        self.assertEqual(["V", "2"], [r["qty"] for r in rows])
        self.assertEqual(0, report["paginationDuplicates"])

    def test_deduplicates_matching_uoc_codes_even_if_repeated_or_reordered(self):
        self.boundary_fixture("UOC: E60 L60 U60", "UOC: U60 E60 L60 L60")
        rows, report = self.extract()
        self.assertEqual(1, len(rows))
        self.assertEqual("1", rows[0]["qty"])
        self.assertEqual(1, report["paginationDuplicates"])

    def test_builds_searchable_database_with_manual_provenance_and_one_based_pages(self):
        result = self.run_generator()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        with closing(sqlite3.connect(self.output)) as db:
            self.assertEqual("ok", db.execute("PRAGMA integrity_check").fetchone()[0])
            self.assertEqual((6, 2, 4), db.execute("SELECT count(*),min(page),max(page) FROM parts").fetchone())
            self.assertEqual(("iads/manuals/" + self.pdf_path.name, "2563", 4), db.execute(
                "SELECT manual,wp,pages FROM manuals").fetchone())
            self.assertEqual(1, db.execute("SELECT count(*) FROM parts WHERE pn_norm='D3899926WA35PN'").fetchone()[0])
            self.assertGreater(db.execute("SELECT count(*) FROM parts_fts WHERE parts_fts MATCH 'WASHER'").fetchone()[0], 0)
            self.assertEqual("IADS", db.execute("SELECT value FROM metadata WHERE key='package'").fetchone()[0])
        report = json.loads(self.coverage.read_text(encoding="utf-8"))
        self.assertEqual((1, 6, 0), (report["fileCount"], report["indexedRows"], report["rejectedRows"]))

    def test_manifest_allowlist_ignores_skipped_and_non_rpstl_files(self):
        ignored = self.root / "R99999-1-1520-237.pdf"
        self.fixture(ignored)
        self.items["ignored"] = {"status": "skipped", "output_path": str(ignored)}
        g = self.root / "G00001-1-1520-237.pdf"
        self.fixture(g)
        self.items["g"] = {"status": "done", "output_path": str(g), "wp_number": "0002", "wp_name": "General"}
        self.write_manifest()
        result = self.run_generator(expected=2)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        with closing(sqlite3.connect(self.output)) as db:
            self.assertEqual(1, db.execute("SELECT count(*) FROM manuals").fetchone()[0])

    def test_failure_preserves_existing_database_and_report(self):
        self.output.write_bytes(b"previous database")
        self.coverage.write_bytes(b"previous report")
        self.pdf_path.write_bytes(b"not a PDF")
        result = self.run_generator()
        self.assertNotEqual(0, result.returncode)
        self.assertEqual(b"previous database", self.output.read_bytes())
        self.assertEqual(b"previous report", self.coverage.read_bytes())
        self.assertFalse(list(self.root.glob("*.part")))


@unittest.skipUnless(os.environ.get("IADS_SOURCE_ROOT"), "Set IADS_SOURCE_ROOT for the approved real corpus fixtures")
class IadsRealPartsFixtureTest(unittest.TestCase):
    def source(self, name, wp, title):
        return ManualSource(Path(os.environ["IADS_SOURCE_ROOT"]) / name,
                            "iads/manuals/" + name, name, wp, title)

    def test_real_tail_pylon_boundary_and_primary_fields(self):
        self.assertIsNotNone(extract_manual)
        rows, _ = extract_manual(self.source("R00008-1-1520-237.pdf", "2563", "Figure 00-8 Tail Pylon Routing"))
        matches = [r for r in rows if r["pn_raw"] == "D38999/26WA35PN"]
        self.assertEqual(1, len(matches))
        self.assertEqual(("17", "81349", "5935-01-190-7604", 6),
                         tuple(matches[0][k] for k in ("item", "cagec", "nsn", "page")))
        self.assertEqual(1, len([r for r in rows if r["pn_raw"] == "AS21919WDG06"]))
        self.assertEqual("CONNECTOR,PLUG,ELECTRICAL", matches[0]["desc"])
        self.assertEqual("L60 U60", matches[0]["uoc"])

    def test_real_electronic_variants_and_bulk_pn_with_spaces(self):
        self.assertIsNotNone(extract_manual)
        rows, _ = extract_manual(self.source("R00001-11-1520-237.pdf", "4481", "Figure 00-1 Electronic Configuration"))
        self.assertEqual({"70099-19000-135", "70099-19100-225"},
                         {r["pn_raw"] for r in rows if r["item"] == "2"})
        self.assertTrue(next(r for r in rows if r["item"] == "1")["desc"].startswith("MISSION EQUIPMENT SEE WP"))
        bulk, _ = extract_manual(self.source("R01180-1-1520-237.pdf", "3807", "BULK MATERIALS"))
        self.assertEqual("ASTM D329", next(r for r in bulk if r["item"] == "3")["pn_raw"])
        self.assertTrue(all(r["fig"] is None for r in bulk))
        self.assertIn("1726", {r["item"] for r in bulk})

    def test_real_replaced_parts_have_individual_pn_and_nsn_and_smaller_tables_are_extracted(self):
        self.assertIsNotNone(extract_manual)
        rows, _ = extract_manual(self.source("R00024-1-1520-237.pdf", "2579", "Figure 02-3 Door Installation, Nose Section"))
        self.assertEqual({"70217-01010-042", "70217-01010-043", "70217-01010-044", "70217-01010-045", "A100768-101"},
                         {r["pn_raw"] for r in rows if r["item"] == "5"})
        replaced = next(r for r in rows if r["pn_raw"] == "70217-01010-042")
        self.assertEqual(("PROFF", "1560-01-244-6332"), (replaced["smr"], replaced["nsn"]))
        self.assertNotIn("\ufffd", replaced["desc"])
        narrow, report = extract_manual(self.source("R00581-1-1520-237.pdf", "3166", "Figure 09-50 Harness Assembly, Lower Console"))
        self.assertIn("70552-01105-053", {r["pn_raw"] for r in narrow})
        self.assertGreater(len(narrow), 50)
        self.assertFalse(report["rejectedRows"])

    def test_real_page_boundary_preserves_different_quantity_or_applicability(self):
        self.assertIsNotNone(extract_manual)
        fixtures = [
            ("R00028-1-1520-237.pdf", "2583", "NAS1738B5-5", [(6, "6"), (7, "5")]),
            ("R00037-1-1520-237.pdf", "2592", "MS20470AD3-4", [(8, "V"), (9, "2")]),
            ("R00486-1-1520-237.pdf", "3071", "11978", [(7, "1"), (8, "2")]),
            ("R00123-1-1520-237.pdf", "2679", "38950-00912-102", [(4, "1"), (5, "1")]),
        ]
        for name, wp, pn, expected in fixtures:
            with self.subTest(wp=wp, pn=pn):
                rows, _ = extract_manual(self.source(name, wp, "Figure source"))
                actual = {(r["page"], r["qty"]) for r in rows if r["pn_raw"] == pn}
                self.assertTrue(set(expected) <= actual, (expected, actual))


if __name__ == "__main__":
    unittest.main()
