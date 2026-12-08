"""Build the page-level FTS5 contract consumed by the Android RAGIndex reader."""

import argparse
from dataclasses import dataclass
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import sqlite3
import sys
import tempfile

import fitz


PACKAGES = {
    "iads": {
        "pdf_dir": Path("app/src/main/assets/iads/manuals"),
        "out_db": Path("app/build/audit-iads-correction/blackhawk_iads_fts.db"),
        "asset_prefix": "iads/manuals",
    },
    "sikorsky": {
        "pdf_dir": Path("app/src/main/assets/sikorsky/manuals"),
        "out_db": Path("app/src/main/assets/sikorsky/index/blackhawk_sikorsky_fts.db"),
        "asset_prefix": "sikorsky/manuals",
    },
}


@dataclass(frozen=True)
class ManualSource:
    path: Path
    remote_path: str
    id: str
    wp_number: str = ""
    title: str = ""

    @property
    def search_metadata(self):
        return f"WP {self.wp_number} {self.title}".strip() if self.wp_number else ""


def validate_asset_prefix(prefix):
    if (not prefix or "\\" in prefix or ":" in prefix or "\x00" in prefix
            or prefix.startswith("/") or any(part in ("", ".", "..") for part in prefix.split("/"))):
        raise ValueError(f"Invalid Storage prefix: {prefix!r}")
    return prefix


def load_sources(pdf_dir, asset_prefix, manifest_path=None, expected_count=None):
    """Resolve an explicit manifest allowlist; never guess paths from a basename."""
    root = Path(pdf_dir).resolve(strict=True)
    if not root.is_dir():
        raise ValueError(f"PDF directory does not exist: {root}")
    prefix = validate_asset_prefix(asset_prefix)
    if manifest_path is None:
        entries = [(None, {"output_path": str(path)}) for path in sorted(root.glob("*.pdf"))]
    else:
        manifest = json.loads(Path(manifest_path).read_text(encoding="utf-8"))
        items = manifest.get("items")
        if not isinstance(items, dict):
            raise ValueError("The source manifest must contain an items object")
        entries = [(key, item) for key, item in items.items()
                   if isinstance(item, dict) and item.get("status") == "done"]

    sources = []
    filenames = set()
    source_paths = set()
    source_ids = set()
    for key, item in entries:
        raw_path = item.get("output_path")
        if not isinstance(raw_path, str) or not raw_path.strip() or "\x00" in raw_path:
            raise ValueError(f"Missing/invalid PDF path for manifest entry {key!r}")
        path = Path(raw_path)
        if ".." in path.parts:
            raise ValueError(f"PDF path traversal is not allowed: {raw_path}")
        path = (path if path.is_absolute() else root / path).resolve(strict=True)
        if not path.is_relative_to(root):
            raise ValueError(f"PDF is outside source root: {path}")
        if not path.is_file() or path.suffix.lower() != ".pdf":
            raise ValueError(f"Not a readable PDF file: {path}")
        filename = path.name
        if any(char in filename for char in ("\\", ":", "\x00")):
            raise ValueError(f"Invalid remote PDF filename: {filename!r}")
        remote = str(PurePosixPath(prefix) / filename)
        if filename.casefold() in filenames:
            raise ValueError(f"Duplicate remote filename: {filename}")
        if path in source_paths:
            raise ValueError(f"Duplicate source PDF: {path}")
        filenames.add(filename.casefold())
        source_paths.add(path)
        wp = str(item.get("wp_number") or "").strip()
        if manifest_path is not None and not wp:
            raise ValueError(f"Missing WP number for {filename}")
        title = re.sub(r"\s*\[WP\b[^\]]*\]\s*$", "", str(item.get("wp_name") or ""), flags=re.I).strip()
        title = " ".join(title.split()) or (f"WP {wp}: {path.stem}" if wp else path.stem)
        source_id = str(item.get("id") or key or hashlib.sha1(remote.encode("utf-8")).hexdigest()).strip()
        if not source_id or source_id in source_ids:
            raise ValueError(f"Empty or duplicate manual id for {filename}")
        source_ids.add(source_id)
        sources.append(ManualSource(path, remote, source_id, wp, title))

    if expected_count is not None and len(sources) != expected_count:
        raise ValueError(f"Expected {expected_count} completed PDFs, found {len(sources)}")
    if not sources:
        raise ValueError(f"No PDF files selected from: {root}")
    return sorted(sources, key=lambda source: (source.remote_path.casefold(), source.id))


def extract_pages_text(pdf_path):
    with fitz.open(pdf_path) as document:
        if not document.is_pdf or document.needs_pass or document.page_count < 1:
            raise ValueError(f"Unreadable, encrypted or empty PDF: {pdf_path}")
        for page_index in range(document.page_count):
            page = document.load_page(page_index)
            yield page_index + 1, page.get_text("text") or "", bool(page.get_images(full=True))


def atomic_write_json(output, value):
    output = Path(output)
    output.parent.mkdir(parents=True, exist_ok=True)
    payload = (json.dumps(value, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8")
    handle, temporary = tempfile.mkstemp(prefix=output.name + ".", suffix=".part", dir=output.parent)
    try:
        with os.fdopen(handle, "wb") as stream:
            stream.write(payload)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temporary, output)
    finally:
        Path(temporary).unlink(missing_ok=True)


def build_index(pdf_dir, asset_prefix, out_db, manifest_path=None,
                expected_count=None, coverage_report=None, progress_every=100):
    sources = load_sources(pdf_dir, asset_prefix, manifest_path, expected_count)
    out_db = Path(out_db)
    if out_db.resolve() in {source.path for source in sources}:
        raise ValueError("The output database must not replace a source PDF")
    out_db.parent.mkdir(parents=True, exist_ok=True)
    handle, temporary_name = tempfile.mkstemp(prefix=out_db.name + ".", suffix=".part", dir=out_db.parent)
    os.close(handle)
    temporary = Path(temporary_name)
    report = {"fileCount": len(sources), "physicalPages": 0, "indexedPages": 0,
              "emptyPages": 0, "imagePages": 0, "filesWithoutText": 0, "files": []}
    connection = None
    try:
        connection = sqlite3.connect(temporary)
        cursor = connection.cursor()
        cursor.execute("""
            CREATE VIRTUAL TABLE pages_fts USING fts5(
              text, page UNINDEXED, manual UNINDEXED, tokenize = 'unicode61'
            )
        """)
        for count, source in enumerate(sources, 1):
            coverage = {"manual": source.remote_path, "physicalPages": 0,
                        "indexedPages": 0, "emptyPages": [], "imagePages": []}
            metadata_pending = source.search_metadata
            for page_number, text, has_images in extract_pages_text(source.path):
                coverage["physicalPages"] += 1
                clean_text = " ".join(text.split())
                if has_images:
                    coverage["imagePages"].append(page_number)
                if not clean_text:
                    coverage["emptyPages"].append(page_number)
                    continue
                # Metadata augments real page text; it never turns a blank page into a hit.
                indexed_text = f"{metadata_pending}\n{clean_text}" if metadata_pending else clean_text
                metadata_pending = ""
                cursor.execute("INSERT INTO pages_fts(text,page,manual) VALUES(?,?,?)",
                               (indexed_text, page_number, source.remote_path))
                coverage["indexedPages"] += 1
            report["files"].append(coverage)
            report["physicalPages"] += coverage["physicalPages"]
            report["indexedPages"] += coverage["indexedPages"]
            report["emptyPages"] += len(coverage["emptyPages"])
            report["imagePages"] += len(coverage["imagePages"])
            if not coverage["indexedPages"]:
                report["filesWithoutText"] += 1
                print(f"[WARNING] No extractable text: {source.remote_path}", flush=True)
            if count % progress_every == 0 or count == len(sources):
                connection.commit()
                print(f"[INFO] {count}/{len(sources)} PDFs; {report['indexedPages']} text pages; "
                      f"{report['emptyPages']} pages without text", flush=True)
        if not report["indexedPages"]:
            raise RuntimeError("No nonblank PDF text pages were extracted; previous index preserved")
        cursor.execute("INSERT INTO pages_fts(pages_fts) VALUES('optimize')")
        connection.commit()
        if cursor.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
            raise RuntimeError("Generated SQLite database failed integrity_check")
        actual_rows = cursor.execute("SELECT count(*) FROM pages_fts").fetchone()[0]
        if actual_rows != report["indexedPages"]:
            raise RuntimeError("Generated page count does not match extraction coverage")
        connection.close()
        connection = None
        with temporary.open("r+b") as stream:
            os.fsync(stream.fileno())
        if coverage_report is not None:
            atomic_write_json(coverage_report, report)
        os.replace(temporary, out_db)
        if report["emptyPages"] or report["imagePages"]:
            print(f"[WARNING] {report['emptyPages']} pages have no extractable text; "
                  f"{report['imagePages']} pages contain images that may need OCR; "
                  f"{report['filesWithoutText']} PDFs are not searchable. See coverage report.", flush=True)
        print(f"[OK] {out_db}: {report['indexedPages']} indexed pages from "
              f"{report['physicalPages']} physical pages / {len(sources)} PDFs", flush=True)
        return report["indexedPages"]
    finally:
        if connection is not None:
            connection.close()
        temporary.unlink(missing_ok=True)
        Path(str(temporary) + "-journal").unlink(missing_ok=True)


def parse_args():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pdf_dir", "--source-root", dest="pdf_dir", type=Path)
    parser.add_argument("--asset_prefix", "--asset-prefix", dest="asset_prefix")
    parser.add_argument("--out_db", "--output", dest="out_db", type=Path)
    parser.add_argument("--manifest", type=Path)
    parser.add_argument("--expected-count", type=int)
    parser.add_argument("--coverage-report", type=Path)
    args = parser.parse_args()
    values = (args.pdf_dir, args.asset_prefix, args.out_db)
    if any(value is not None for value in values) and not all(value is not None for value in values):
        parser.error("--pdf_dir, --asset_prefix and --out_db must be provided together")
    if (args.manifest or args.expected_count is not None or args.coverage_report) and args.pdf_dir is None:
        parser.error("Manifest/coverage options require an explicit source directory and output")
    return args


def main():
    args = parse_args()
    try:
        if args.pdf_dir is not None:
            build_index(args.pdf_dir, args.asset_prefix, args.out_db, args.manifest,
                        args.expected_count, args.coverage_report)
        else:
            for name, package in PACKAGES.items():
                print(f"[INFO] Building {name} index...", flush=True)
                build_index(package["pdf_dir"], package["asset_prefix"], package["out_db"])
        return 0
    except (OSError, ValueError, RuntimeError, sqlite3.Error) as error:
        print(f"[ERROR] {error}", file=sys.stderr, flush=True)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
