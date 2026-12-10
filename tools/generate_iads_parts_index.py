#!/usr/bin/env python3
"""Build the offline IADS RPSTL parts index from the approved PDF allowlist.

The PDF text is positioned by table column, not by line order. In particular,
an absent NSN must not shift CAGE/part/description into the wrong fields.
Every SMR anchor, rejected row, pagination repeat and physical page is audited.
"""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import sqlite3
import sys
import tempfile

import fitz

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from build_fts_index import atomic_write_json, load_sources


VERSION = 2026120801
RPSTL_FILE = re.compile(r"^R\d{5}-(?:1|11)-1520-237\.pdf$", re.I)
# Validate position and neighbouring columns rather than a vocabulary of source
# codes: these PDFs include PR and PZ source codes as well as legacy codes.
SMR = re.compile(r"[A-Z]{5}")
CAGE = re.compile(r"[A-Z0-9]{5}")
FIGURE = re.compile(r"\bFIGURE\s+(\d{2}-\d+[A-Z]?)\b", re.I)


def normalize_pn(value):
    return re.sub(r"[^A-Z0-9]", "", value.upper())


def clean_text(words):
    """Join positioned words in reading order without importing other cells."""
    lines = {}
    for word in sorted(words, key=lambda w: (round(w[1], 1), w[0])):
        key = round(word[1], 1)
        lines.setdefault(key, []).append(word[4])
    return " ".join(" ".join(line) for line in lines.values()).strip()


def canonical_nsn(value):
    compact = re.sub(r"[-\s]", "", value)
    if re.fullmatch(r"\d{13}", compact):
        return f"{compact[:4]}-{compact[4:6]}-{compact[6:9]}-{compact[9:]}"
    return value or None


def _description(value):
    return " ".join(value.partition("UOC:")[0].replace("\ufffd", "").split()).lstrip(" \u2022\u00b7")


def _matching_fragment(first, second):
    # The clipped copy can lose commas/hyphens in the PDF text layer.
    first = normalize_pn(_description(first))
    second = normalize_pn(_description(second))
    return bool(first and second and (first.startswith(second) or second.startswith(first)))


def _uoc_codes(description):
    value = description.partition("UOC:")[2].partition("UI:")[0]
    return set(re.findall(r"\b(?!UOC\b)[A-Z0-9]{3}\b", value.upper()))


def _compatible_optional(first, second):
    return not first or not second or first == second


def _cell(words, left, right, top, bottom):
    # A word's left edge determines its column, allowing a long PN or a
    # truncated description to extend beyond the nominal right boundary.
    return [w for w in words if left - 1 <= w[0] < right - 1 and top - 1 <= w[1] < bottom - 1]


def _header(words):
    names = {"ITEM", "SMR", "NSN", "CAGEC", "PART", "DESCRIPTION", "QTY"}
    for word in words:
        if word[4] != "SMR":
            continue
        aligned = {w[4]: w for w in words if abs(w[1] - word[1]) < 2 and w[4] in names}
        if names <= aligned.keys():
            return aligned
    return None


def _layout(smr, cage):
    scale = (cage[0] - smr[0]) / 140.0
    return {"item": smr[0] - 40 * scale, "smr": smr[0],
            "nsn": smr[0] + 43 * scale, "cagec": cage[0],
            "pn": smr[0] + 183 * scale, "desc": smr[0] + 283 * scale,
            "qty": smr[0] + 448 * scale}


def extract_manual(source):
    """Return primary table rows and explicit coverage for one approved WP."""
    rows = []
    report = {"manual": source.remote_path, "wp": source.wp_number, "title": source.title,
              "physicalPages": 0, "tableHeaderPages": [], "tablePages": [],
              "candidateRows": 0, "indexedRows": 0, "paginationDuplicates": 0,
              "rejectedRows": [], "warnings": [], "pagesWithoutRows": []}
    is_intro = "RPSTL" in source.title.upper() and "INTRODUCTION" in source.title.upper()
    is_bulk = source.title.upper() == "BULK MATERIALS"
    table_started = False
    fig_label = None
    last_layout = None
    with fitz.open(source.path) as document:
        if not document.is_pdf or document.needs_pass or not len(document):
            raise ValueError(f"Unreadable, encrypted or empty PDF: {source.path}")
        report["physicalPages"] = len(document)
        for index, page in enumerate(document):
            page_no = index + 1
            text = page.get_text()
            words = [w for w in page.get_text("words") if 38 <= w[1] < 765]
            if is_intro:
                continue
            if fig_label is None and not is_bulk:
                match = FIGURE.search(text)
                if match:
                    fig_label = match.group(1).upper()
            header = _header(words)
            if header:
                table_started = True
                report["tableHeaderPages"].append(page_no)
            if not table_started:
                report["pagesWithoutRows"].append(page_no)
                continue
            # The table moves horizontally between pages, so derive its
            # geometry anew from SMR and CAGE anchors on each page.
            anchors = []
            for word in words:
                if not SMR.fullmatch(word[4]) or not 35 <= word[0] <= 160:
                    continue
                if header and word[1] <= header["SMR"][1]:
                    continue
                cages = [w for w in words if abs(w[1] - word[1]) < 2
                         and 100 <= w[0] - word[0] <= 190 and CAGE.fullmatch(w[4])]
                report["candidateRows"] += 1
                if not cages:
                    report["rejectedRows"].append({"page": page_no, "y": round(word[1], 2),
                                                   "smr": word[4], "reason": "missing_aligned_cage"})
                    continue
                cage = min(cages, key=lambda w: abs(w[0] - word[0] - 140))
                anchors.append((word, cage, _layout(word, cage)))
            anchors.sort(key=lambda a: a[0][1])
            # The description column has variable width. QTY is the last
            # numeric/V cell on a row; its actual x position excludes it from
            # the description even in the narrower -11 tables.
            quantities = []
            for word, cage, row_layout in anchors:
                aligned = [w for w in words if abs(w[1] - word[1]) < 2
                           and w[0] > row_layout["desc"] + 80
                           and re.fullmatch(r"\d+|V", w[4])]
                if aligned:
                    quantities.append(max(aligned, key=lambda w: w[0])[0])
            if quantities:
                for _, _, row_layout in anchors:
                    row_layout["qty"] = min(quantities)
            layout = anchors[0][2] if anchors else last_layout
            if layout and rows and rows[-1]["_last_page"] == page_no - 1 and not header:
                top_end = anchors[0][0][1] if anchors else 766
                continuation = clean_text(_cell(words, layout["desc"], layout["qty"] - 3, 38, top_end))
                if continuation and "END OF FIGURE" not in continuation:
                    rows[-1]["desc"] = (rows[-1]["desc"] + " " + continuation).strip()
                    rows[-1]["_last_page"] = page_no
            for anchor_index, (word, cage, layout) in enumerate(anchors):
                top = word[1]
                bottom = anchors[anchor_index + 1][0][1] if anchor_index + 1 < len(anchors) else 766
                pn_words = _cell(words, layout["pn"], layout["desc"] - 2, top, bottom)
                raw_pn = clean_text(pn_words)
                if not raw_pn or not normalize_pn(raw_pn):
                    report["rejectedRows"].append({"page": page_no, "y": round(top, 2),
                                                   "smr": word[4], "reason": "missing_primary_part_number"})
                    continue
                nsn_raw = clean_text(_cell(words, layout["nsn"], layout["cagec"] - 3, top, bottom))
                item = clean_text(_cell(words, layout["item"], layout["smr"] - 2, top, min(top + 4, bottom))) or None
                desc = clean_text(_cell(words, layout["desc"], layout["qty"] - 3, top, bottom))
                desc = desc.split("END OF FIGURE", 1)[0].strip()
                quantities = [w for w in words if abs(w[1] - top) < 2
                              and w[0] >= layout["qty"] - 1 and re.fullmatch(r"\d+|V", w[4])]
                quantity = max(quantities, key=lambda w: w[0])[4] if quantities else None
                row = {"manual": source.remote_path, "page": page_no,
                       "fig": int(fig_label.split("-", 1)[1].rstrip("ABCDEFGHIJKLMNOPQRSTUVWXYZ")) if fig_label else None,
                       "cagec": cage[4], "pn_raw": raw_pn, "pn_norm": normalize_pn(raw_pn),
                       "nsn": canonical_nsn(nsn_raw), "desc": desc, "item": item,
                       "wp": source.wp_number, "fig_label": fig_label, "smr": word[4],
                       "qty": quantity, "_y": top, "_last_page": page_no}
                if nsn_raw and not re.fullmatch(r"\d{4}-\d{2}-\d{3}-\d{4}", row["nsn"]):
                    report["warnings"].append({"page": page_no, "item": item, "reason": "nonstandard_nsn", "raw": nsn_raw})
                # IADS prints a clipped row at the page bottom and repeats it
                # on the next page. Preserve repeated item numbers elsewhere.
                previous = rows[-1] if rows else None
                keys = ("item", "smr", "cagec", "pn_norm", "nsn")
                if (previous and anchor_index == 0 and previous["_last_page"] >= page_no - 1
                        and previous["page"] < page_no and previous["_y"] > 690
                        and all(previous[k] == row[k] for k in keys)
                        and _matching_fragment(previous["desc"], row["desc"])
                        and _compatible_optional(_uoc_codes(previous["desc"]), _uoc_codes(row["desc"]))
                        and _compatible_optional(previous["qty"], row["qty"])):
                    if len(previous["desc"]) > len(row["desc"]):
                        row["desc"] = previous["desc"]
                    if not row["qty"]:
                        row["qty"] = previous["qty"]
                    rows[-1] = row
                    report["paginationDuplicates"] += 1
                else:
                    rows.append(row)
            if anchors:
                report["tablePages"].append(page_no)
                last_layout = anchors[-1][2]
            else:
                report["pagesWithoutRows"].append(page_no)
        report["kind"] = "introduction" if is_intro else ("deleted" if not rows and "was deleted" in text.lower() else "parts")
        report["indexedRows"] = len(rows)
    for row in rows:
        row.pop("_y")
        row.pop("_last_page")
        description, _, uoc = row["desc"].partition("UOC:")
        row["uoc"] = " ".join(uoc.split()) or None
        row["desc"] = _description(description)
    return rows, report


def build_parts_index(source_root, manifest_path, output, coverage_report=None,
                      expected_count=4610, expected_rpstl_count=1374, version=VERSION):
    sources = load_sources(source_root, "iads/manuals", manifest_path, expected_count)
    selected = [s for s in sources if RPSTL_FILE.fullmatch(s.path.name)]
    if expected_rpstl_count is not None and len(selected) != expected_rpstl_count:
        raise ValueError(f"Expected {expected_rpstl_count} RPSTL PDFs, found {len(selected)}")
    if not selected or version <= 0:
        raise ValueError("RPSTL selection is empty or version is invalid")
    output = Path(output)
    if output.resolve() in {s.path for s in sources}:
        raise ValueError("Output must not replace a source PDF")
    output.parent.mkdir(parents=True, exist_ok=True)
    handle, name = tempfile.mkstemp(prefix=output.name + ".", suffix=".part", dir=output.parent)
    os.close(handle)
    temporary = Path(name)
    report = {"package": "IADS", "version": version, "fileCount": len(selected),
              "physicalPages": 0, "candidateRows": 0, "indexedRows": 0,
              "paginationDuplicates": 0, "rejectedRows": 0, "warningCount": 0, "files": []}
    connection = None
    try:
        connection = sqlite3.connect(temporary)
        connection.executescript("""
            CREATE TABLE metadata(key TEXT PRIMARY KEY,value TEXT NOT NULL);
            CREATE TABLE manuals(manual TEXT PRIMARY KEY,wp TEXT NOT NULL,title TEXT NOT NULL,pages INTEGER NOT NULL);
            CREATE TABLE parts(id INTEGER PRIMARY KEY,manual TEXT NOT NULL,page INTEGER NOT NULL CHECK(page>=1),
                fig INTEGER,cagec TEXT,pn_raw TEXT NOT NULL,pn_norm TEXT NOT NULL,nsn TEXT,desc TEXT,
                item TEXT,wp TEXT,fig_label TEXT,smr TEXT,uoc TEXT,qty TEXT,FOREIGN KEY(manual) REFERENCES manuals(manual));
            CREATE INDEX parts_pn_norm ON parts(pn_norm);
            CREATE INDEX parts_nsn ON parts(nsn);
            CREATE INDEX parts_manual_page ON parts(manual,page);
            CREATE VIRTUAL TABLE parts_fts USING fts5(pn_raw,pn_norm,nsn,desc,cagec,
                content='parts',content_rowid='id',tokenize='unicode61');
        """)
        fields = ("manual", "page", "fig", "cagec", "pn_raw", "pn_norm", "nsn", "desc", "item", "wp", "fig_label", "smr", "uoc", "qty")
        for index, source in enumerate(sorted(selected, key=lambda s: (int(s.wp_number), s.remote_path)), 1):
            rows, coverage = extract_manual(source)
            connection.execute("INSERT INTO manuals VALUES(?,?,?,?)", (source.remote_path, source.wp_number, source.title, coverage["physicalPages"]))
            connection.executemany(f"INSERT INTO parts({','.join(fields)}) VALUES({','.join('?' for _ in fields)})",
                                   [tuple(row[k] for k in fields) for row in rows])
            report["files"].append(coverage)
            for key in ("physicalPages", "candidateRows", "indexedRows", "paginationDuplicates"):
                report[key] += coverage[key]
            report["rejectedRows"] += len(coverage["rejectedRows"])
            report["warningCount"] += len(coverage["warnings"])
            if index % 100 == 0 or index == len(selected):
                print(f"[INFO] {index}/{len(selected)} RPSTL PDFs; {report['indexedRows']} parts; {report['rejectedRows']} rejected anchors", flush=True)
        if not report["indexedRows"]:
            raise ValueError("No primary part rows extracted; previous output preserved")
        connection.execute("INSERT INTO parts_fts(parts_fts) VALUES('rebuild')")
        connection.execute("INSERT INTO parts_fts(parts_fts) VALUES('optimize')")
        connection.executemany("INSERT INTO metadata VALUES(?,?)", [("package", "IADS"), ("version", str(version)),
                               ("schemaVersion", "1"), ("rows", str(report["indexedRows"])),
                               ("extraction", "positioned-primary-rpstl-columns")])
        connection.execute(f"PRAGMA user_version={version}")
        connection.commit()
        if connection.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
            raise ValueError("Generated parts database failed integrity_check")
        if connection.execute("SELECT count(*) FROM parts p JOIN manuals m ON p.manual=m.manual WHERE p.page>m.pages").fetchone()[0]:
            raise ValueError("Extracted part page exceeds PDF page count")
        connection.execute("INSERT INTO parts_fts(parts_fts,rank) VALUES('integrity-check',1)")
        connection.commit()
        report["withNsn"] = connection.execute("SELECT count(*) FROM parts WHERE nsn IS NOT NULL").fetchone()[0]
        report["withoutNsn"] = report["indexedRows"] - report["withNsn"]
        report["uniquePnCage"] = connection.execute("SELECT count(*) FROM (SELECT DISTINCT pn_norm,cagec FROM parts)").fetchone()[0]
        connection.close()
        connection = None
        with temporary.open("r+b") as stream:
            os.fsync(stream.fileno())
        report["databaseSha256"] = hashlib.sha256(temporary.read_bytes()).hexdigest()
        if coverage_report:
            atomic_write_json(coverage_report, report)
        os.replace(temporary, output)
        print(f"[OK] {output}: {report['indexedRows']} parts; SHA256 {report['databaseSha256']}", flush=True)
        return report
    finally:
        if connection:
            connection.close()
        temporary.unlink(missing_ok=True)
        Path(str(temporary) + "-journal").unlink(missing_ok=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-root", type=Path, required=True)
    parser.add_argument("--manifest", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--coverage-report", type=Path)
    parser.add_argument("--expected-count", type=int, default=4610)
    parser.add_argument("--expected-rpstl-count", type=int, default=1374)
    parser.add_argument("--version", type=int, default=VERSION)
    args = parser.parse_args()
    try:
        build_parts_index(args.source_root, args.manifest, args.output, args.coverage_report,
                          args.expected_count, args.expected_rpstl_count, args.version)
    except (OSError, ValueError, RuntimeError, sqlite3.Error) as error:
        print(f"[ERROR] {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
