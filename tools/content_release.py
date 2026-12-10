#!/usr/bin/env python3
"""Build and publish a coherent PDF/catalog/FTS/parts release without rebuilding Android.

Only an explicit editorial allowlist is ingested. Publishing is local dry-run by
default; --apply uses Application Default Credentials and a conditional channel
transaction. The watch process must remain running for automatic publication.
"""

import argparse
import csv
from contextlib import closing
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import sqlite3
import sys
import tempfile
import time

import fitz

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from build_fts_index import ManualSource, atomic_write_json
from tools.generate_iads_parts_index import extract_manual, normalize_pn

MIN_APP_VERSION = 5101
MAX_CATALOG_BYTES = 4 * 1024 * 1024
MAX_LONG = 2**63 - 1
ALIASES = {
    "maintenance_repair_parts_and_special": "sikorsky/manuals/MAINTENANCE REPAIR PARTS AND SPECIAL.pdf",
    "avionics_repair_parts_and_special": "sikorsky/manuals/AVIONICS REPAIR PARTS AND SPECIAL.pdf",
    "tm55_2835_208_23p": "sikorsky/manuals/tm55-2835-208-23p.pdf",
}
PART_FIELDS = ("manual", "page", "fig", "cagec", "pn_raw", "pn_norm", "nsn", "desc",
               "item", "wp", "fig_label", "smr", "uoc", "qty")


def read_json(path):
    return json.loads(Path(path).read_text(encoding="utf-8-sig"))


def positive_int(value, label):
    if type(value) is not int or not 0 < value <= MAX_LONG:
        raise ValueError(f"{label} must be a positive 64-bit integer")
    return value


def storage_path(value, prefix):
    if (not isinstance(value, str) or not value.startswith(prefix) or value != value.strip()
            or len(value) <= len(prefix) or any(c in value for c in "\\%?#:")
            or any(ord(c) < 32 or ord(c) == 127 for c in value)
            or any(s in ("", ".", "..") for s in value.split("/"))):
        raise ValueError(f"Invalid Storage path under {prefix}: {value!r}")
    return value


def source_file(root, relative):
    if not isinstance(relative, str) or not relative or Path(relative).is_absolute() or ".." in Path(relative).parts:
        raise ValueError("Source path must be relative to the approved source root")
    path = (root / relative).resolve(strict=True)
    if not path.is_relative_to(root) or not path.is_file():
        raise ValueError("Source escapes the approved source root or is not a file")
    return path


def digest(path):
    h = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def artifact(path, remote):
    return {"storagePath": remote, "bytes": Path(path).stat().st_size, "sha256": digest(path)}


def verify_file(path, expected):
    if (not isinstance(expected, dict) or type(expected.get("bytes")) is not int
            or expected["bytes"] <= 0 or not re.fullmatch(r"[0-9a-f]{64}", str(expected.get("sha256", "")))
            or not Path(path).is_file() or Path(path).stat().st_size != expected["bytes"]
            or digest(path) != expected["sha256"]):
        raise ValueError(f"Artifact integrity mismatch: {Path(path).name}")


def approved_sources(source_root, source_manifest):
    root = Path(source_root).resolve(strict=True)
    manifest = read_json(source_manifest)
    package = manifest.get("package")
    if type(manifest.get("schemaVersion")) is not int or manifest["schemaVersion"] != 1 or package not in ("IADS", "SIKORSKY"):
        raise ValueError("Approved manifest requires schemaVersion=1 and an IADS/SIKORSKY package")
    entries = manifest.get("manuals")
    if not isinstance(entries, list) or not entries:
        raise ValueError("Approved manifest must contain all manuals in the release")
    paths, identities = set(), set()
    sources = []
    for entry in entries:
        if not isinstance(entry, dict):
            raise ValueError("Manual entry must be an object")
        remote = storage_path(entry.get("remotePath"), f"{package.lower()}/manuals/")
        if not remote.lower().endswith(".pdf"):
            raise ValueError("Manual logical path must end in .pdf")
        source = source_file(root, entry.get("source"))
        title = entry.get("title")
        identifier = entry.get("id", hashlib.sha1(remote.encode("utf-8")).hexdigest())
        if not isinstance(title, str) or not title.strip() or not isinstance(identifier, str) or not identifier.strip():
            raise ValueError("Manual title and ID must be nonempty strings")
        if remote.casefold() in paths or identifier in identities:
            raise ValueError("Duplicate manual logical path or ID")
        paths.add(remote.casefold())
        identities.add(identifier)
        mode = entry.get("partsMode")
        if mode not in ("none", "iads-rpstl", "approved-rows"):
            raise ValueError("Every manual must declare partsMode: none, iads-rpstl or approved-rows")
        if mode == "iads-rpstl" and package != "IADS":
            raise ValueError("The positioned IADS RPSTL extractor is only approved for IADS")
        rows_path = source_file(root, entry.get("partsRows")) if mode == "approved-rows" else None
        sources.append({**entry, "remotePath": remote, "title": title.strip(), "id": identifier,
                        "source_path": source, "rows_path": rows_path})
    return package, sources


def source_fingerprint(source_root, source_manifest, extra_files=()):
    """Hash approved inputs; size/mtime are checked around reads but are not identity."""
    package, sources = approved_sources(source_root, source_manifest)
    h = hashlib.sha256(Path(source_manifest).read_bytes())
    def update_file(path, name):
        before = Path(path).stat()
        h.update(str(name).encode("utf-8"))
        h.update(f"{before.st_size}:".encode("ascii"))
        h.update(digest(path).encode("ascii"))
        after = Path(path).stat()
        if (before.st_size, before.st_mtime_ns) != (after.st_size, after.st_mtime_ns):
            raise ValueError(f"Approved source changed during watch scan: {name}")
    for entry in sorted(sources, key=lambda e: e["remotePath"]):
        update_file(entry["source_path"], entry["remotePath"])
        if entry["rows_path"]:
            update_file(entry["rows_path"], entry["rows_path"].name)
    for path in extra_files:
        if path:
            update_file(path, Path(path).name)
    return package, h.hexdigest()


def _approved_rows(entry):
    path = entry["rows_path"]
    if path.suffix.lower() == ".csv":
        with path.open(encoding="utf-8-sig", newline="") as stream:
            rows = list(csv.DictReader(stream))
        for row in rows:
            try:
                row["page"] = int(row["page"])
                if row.get("fig"):
                    row["fig"] = int(row["fig"])
            except (KeyError, ValueError):
                raise ValueError("CSV parts page/figure must be integers") from None
        return rows
    rows = read_json(path)
    if not isinstance(rows, list):
        raise ValueError("Approved parts JSON must be a list")
    return rows


def _normalize_row(row, manual):
    if not isinstance(row, dict):
        raise ValueError("A parts row must be an object")
    page = row.get("page")
    pn = row.get("pn_raw")
    if type(page) is not int or not 1 <= page <= manual["pages"]:
        raise ValueError("Part page is outside the PDF physical page range")
    if not isinstance(pn, str) or not normalize_pn(pn):
        raise ValueError("A primary part number is required")
    if row.get("manual", manual["remotePath"]) != manual["remotePath"]:
        raise ValueError("Parts rows must belong to their approved source manual")
    result = {k: row.get(k) or None for k in PART_FIELDS}
    result.update(manual=manual["remotePath"], page=page, pn_raw=pn.strip(), pn_norm=normalize_pn(pn))
    result["wp"] = str(result["wp"] or manual.get("wpNumber") or "")
    if result["fig"] is not None and type(result["fig"]) is not int:
        raise ValueError("Part figure must be an integer or null")
    for key in set(PART_FIELDS) - {"page", "fig"}:
        if result[key] is not None and not isinstance(result[key], str):
            raise ValueError(f"Part field {key} must be a string or null")
    return result


def _base_rows(base_parts, base_parts_catalog, manuals, overridden):
    if base_parts is None:
        return []
    if base_parts_catalog is None:
        raise ValueError("Importing a base parts DB requires its matching PDF hash catalog")
    previous = {m["remotePath"]: m for m in read_json(base_parts_catalog)["manuals"]}
    current = {m["remotePath"]: m for m in manuals}
    result = []
    with closing(sqlite3.connect(Path(base_parts).resolve().as_uri() + "?mode=ro", uri=True)) as db:
        db.row_factory = sqlite3.Row
        for record in db.execute("SELECT * FROM parts"):
            row = dict(record)
            logical = ALIASES.get(row.get("manual"), row.get("manual"))
            if logical in overridden:
                continue
            if logical not in current or logical not in previous or previous[logical].get("sha256") != current[logical]["sha256"]:
                raise ValueError("Base parts PDF is missing or changed; regenerate its rows from the approved PDF")
            row["manual"] = logical
            result.append(_normalize_row(row, current[logical]))
    return result


def _build_parts(path, package, version, sources, manuals, base_parts, base_parts_catalog):
    by_path = {m["remotePath"]: m for m in manuals}
    overridden = {s["remotePath"] for s in sources if s["partsMode"] != "none"}
    rows = _base_rows(base_parts, base_parts_catalog, manuals, overridden)
    for source in sources:
        if source["partsMode"] == "none":
            continue
        if source["partsMode"] == "approved-rows":
            extracted = _approved_rows(source)
        else:
            extracted, coverage = extract_manual(ManualSource(source["source_path"], source["remotePath"],
                source["id"], str(source.get("wpNumber", "")), source["title"]))
            if coverage["rejectedRows"] or coverage["warnings"]:
                raise ValueError(f"RPSTL extraction needs editorial review: {source['remotePath']}")
        if not extracted:
            raise ValueError(f"Declared parts source has no primary rows: {source['remotePath']}")
        rows.extend(_normalize_row(row, by_path[source["remotePath"]]) for row in extracted)
    with closing(sqlite3.connect(path)) as db:
        db.executescript("""
            CREATE TABLE metadata(key TEXT PRIMARY KEY,value TEXT NOT NULL);
            CREATE TABLE manuals(manual TEXT PRIMARY KEY,wp TEXT NOT NULL,title TEXT NOT NULL,pages INTEGER NOT NULL);
            CREATE TABLE parts(id INTEGER PRIMARY KEY,manual TEXT NOT NULL,page INTEGER NOT NULL,fig INTEGER,
              cagec TEXT,pn_raw TEXT NOT NULL,pn_norm TEXT NOT NULL,nsn TEXT,desc TEXT,item TEXT,wp TEXT,
              fig_label TEXT,smr TEXT,uoc TEXT,qty TEXT);
            CREATE INDEX parts_pn_norm ON parts(pn_norm);
            CREATE INDEX parts_nsn ON parts(nsn);
            CREATE INDEX parts_manual_page ON parts(manual,page);
            CREATE VIRTUAL TABLE parts_fts USING fts5(pn_raw,pn_norm,nsn,desc,cagec,
              content='parts',content_rowid='id',tokenize='unicode61');
        """)
        db.executemany("INSERT INTO manuals VALUES(?,?,?,?)", [(m["remotePath"], str(m.get("wpNumber", "")), m["title"], m["pages"]) for m in manuals])
        db.executemany(f"INSERT INTO parts({','.join(PART_FIELDS)}) VALUES({','.join('?' for _ in PART_FIELDS)})",
                       [tuple(row[k] for k in PART_FIELDS) for row in rows])
        db.executemany("INSERT INTO metadata VALUES(?,?)", [("package", package), ("version", str(version)),
            ("schemaVersion", "1"), ("rows", str(len(rows)))])
        db.execute("INSERT INTO parts_fts(parts_fts) VALUES('rebuild')")
        db.execute("INSERT INTO parts_fts(parts_fts) VALUES('optimize')")
        db.execute("INSERT INTO parts_fts(parts_fts,rank) VALUES('integrity-check',1)")
        db.commit()


def build_release(source_root, source_manifest, output, *, version, min_app_version=MIN_APP_VERSION,
                  base_parts=None, base_parts_catalog=None):
    positive_int(version, "version")
    positive_int(min_app_version, "minAppVersionCode")
    if min_app_version < MIN_APP_VERSION:
        raise ValueError(f"Content releases require app version {MIN_APP_VERSION} or newer")
    inputs = (base_parts, base_parts_catalog)
    before_manifest = source_fingerprint(source_root, source_manifest, inputs)
    package, sources = approved_sources(source_root, source_manifest)
    initial_fingerprint = source_fingerprint(source_root, source_manifest, inputs)
    if before_manifest != initial_fingerprint or before_manifest[0] != package:
        raise ValueError("Approved manifest or inputs changed during initial validation")
    output = Path(output).resolve()
    if output.exists():
        raise ValueError("Output already exists; releases are immutable, choose a new output directory")
    output.parent.mkdir(parents=True, exist_ok=True)
    staging = Path(tempfile.mkdtemp(prefix=output.name + ".", suffix=".part", dir=output.parent))
    prefix = f"content/releases/{package.lower()}/{version}/"
    try:
        (staging / "pdfs").mkdir()
        manuals, coverage = [], []
        with closing(sqlite3.connect(staging / "query.db")) as db:
            db.execute("CREATE VIRTUAL TABLE pages_fts USING fts5(text,page UNINDEXED,manual UNINDEXED,tokenize='unicode61')")
            for source in sources:
                sha = digest(source["source_path"])
                local_pdf = staging / "pdfs" / (sha + ".pdf")
                if not local_pdf.exists():
                    shutil.copyfile(source["source_path"], local_pdf)
                indexed = 0
                empty = []
                with fitz.open(local_pdf) as document:
                    if not document.is_pdf or document.needs_pass or not document.page_count:
                        raise ValueError("Unreadable, password-protected or empty PDF")
                    for page_index, page in enumerate(document):
                        text = " ".join(page.get_text("text").split())
                        if not text:
                            empty.append(page_index + 1)
                            continue
                        if indexed == 0:
                            text = source["title"] + "\n" + text
                        db.execute("INSERT INTO pages_fts(text,page,manual) VALUES(?,?,?)", (text, page_index + 1, source["remotePath"]))
                        indexed += 1
                    pages = document.page_count
                if not indexed:
                    raise ValueError(f"Manual has no extractable text; apply OCR before publication: {source['remotePath']}")
                storage = f"{package.lower()}/manuals/objects/{sha}.pdf"
                manuals.append({"remotePath": source["remotePath"], "title": source["title"], "id": source["id"],
                    "localRelativePath": f"{package.lower()}/objects/{sha}.pdf", "storagePath": storage,
                    "bytes": local_pdf.stat().st_size, "sha256": sha, "pages": pages,
                    "wpNumber": str(source.get("wpNumber", ""))})
                coverage.append({"manual": source["remotePath"], "physicalPages": pages, "indexedPages": indexed, "pagesWithoutText": empty})
            db.execute("INSERT INTO pages_fts(pages_fts) VALUES('optimize')")
            db.commit()
        _build_parts(staging / "parts.db", package, version, sources, manuals, base_parts, base_parts_catalog)
        atomic_write_json(staging / "catalog.json", {"version": version, "package": package, "manuals": manuals})
        release = {"schemaVersion": 1, "package": package, "version": version, "minAppVersionCode": min_app_version,
            "catalog": artifact(staging / "catalog.json", prefix + "catalog.json"),
            "queryIndex": artifact(staging / "query.db", prefix + "query.db"),
            "partsIndex": artifact(staging / "parts.db", prefix + "parts.db")}
        atomic_write_json(staging / "release.json", release)
        atomic_write_json(staging / "coverage.json", {"files": coverage, "sourceFingerprint": initial_fingerprint[1]})
        validate_bundle(staging)
        if initial_fingerprint != source_fingerprint(source_root, source_manifest, inputs):
            raise ValueError("Approved source changed during build; retry once the files are stable")
        os.replace(staging, output)
        return release
    finally:
        if staging.exists():
            shutil.rmtree(staging)


def validate_bundle(directory):
    root = Path(directory).resolve(strict=True)
    release = read_json(root / "release.json")
    package = release.get("package")
    if package not in ("IADS", "SIKORSKY") or type(release.get("schemaVersion")) is not int or release["schemaVersion"] != 1:
        raise ValueError("Unsupported release package/schema")
    version = positive_int(release.get("version"), "version")
    if positive_int(release.get("minAppVersionCode"), "minAppVersionCode") < MIN_APP_VERSION:
        raise ValueError("Release app compatibility floor is too old")
    prefix = f"content/releases/{package.lower()}/{version}/"
    objects = []
    for key, filename in (("catalog", "catalog.json"), ("queryIndex", "query.db"), ("partsIndex", "parts.db")):
        value = release.get(key)
        verify_file(root / filename, value)
        if key == "catalog" and value["bytes"] > MAX_CATALOG_BYTES:
            raise ValueError("Release catalog exceeds the Android 4 MiB limit")
        if value.get("storagePath") != prefix + filename:
            raise ValueError("Release artifact path does not match its immutable version")
        objects.append((root / filename, value))
    catalog = read_json(root / "catalog.json")
    if catalog.get("package") != package or catalog.get("version") != version:
        raise ValueError("Catalog package/version differs from the release")
    by_path, ids, locals_ = {}, set(), set()
    catalog_manuals = catalog.get("manuals")
    if not isinstance(catalog_manuals, list) or not catalog_manuals:
        raise ValueError("Release catalog must contain a manual list")
    for manual in catalog_manuals:
        remote = storage_path(manual.get("remotePath"), f"{package.lower()}/manuals/")
        sha = manual.get("sha256")
        if not re.fullmatch(r"[0-9a-f]{64}", str(sha)):
            raise ValueError("Manual SHA-256 is invalid")
        if manual.get("storagePath") != f"{package.lower()}/manuals/objects/{sha}.pdf" or manual.get("localRelativePath") != f"{package.lower()}/objects/{sha}.pdf":
            raise ValueError("Manual object/cache path must be content addressed")
        identifier = manual.get("id")
        if not isinstance(identifier, str) or not identifier or not str(manual.get("title", "")).strip():
            raise ValueError("Manual title/ID missing")
        if remote.casefold() in by_path or identifier in ids:
            raise ValueError("Duplicate catalog manual/ID")
        # Identical bytes may intentionally be referenced by multiple logical manuals.
        by_path[remote.casefold()] = manual
        ids.add(identifier)
        verify_file(root / "pdfs" / (sha + ".pdf"), manual)
        with fitz.open(root / "pdfs" / (sha + ".pdf")) as pdf:
            if pdf.needs_pass or type(manual.get("pages")) is not int or pdf.page_count != manual["pages"] or pdf.page_count < 1:
                raise ValueError("Catalog physical page count differs from the PDF")
        if manual["storagePath"] not in locals_:
            objects.append((root / "pdfs" / (sha + ".pdf"), manual))
            locals_.add(manual["storagePath"])
    if not by_path:
        raise ValueError("Release catalog is empty")
    with closing(sqlite3.connect((root / "query.db").as_uri() + "?mode=ro", uri=True)) as db:
        if db.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
            raise ValueError("Query index integrity check failed")
        found = set()
        for manual, page in db.execute("SELECT manual,page FROM pages_fts"):
            meta = by_path.get(manual.casefold())
            if meta is None or manual != meta["remotePath"] or type(page) is not int or not 1 <= page <= meta["pages"]:
                raise ValueError("Query index references an absent manual or invalid physical page")
            found.add(manual.casefold())
        if found != set(by_path):
            raise ValueError("A manual has no searchable page; apply OCR before publication")
        db.execute("SELECT bm25(pages_fts) FROM pages_fts WHERE pages_fts MATCH ? LIMIT 1", ('"schema_validation"',)).fetchall()
    with closing(sqlite3.connect((root / "parts.db").as_uri() + "?mode=ro", uri=True)) as db:
        if db.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
            raise ValueError("Parts index integrity check failed")
        metadata = dict(db.execute("SELECT key,value FROM metadata"))
        if metadata.get("package") != package or metadata.get("version") != str(version) or metadata.get("schemaVersion") != "1":
            raise ValueError("Parts index package/schema/version differs from the release")
        part_manuals = {path: (title, pages) for path, wp, title, pages in
                        db.execute("SELECT manual,wp,title,pages FROM manuals")}
        expected_manuals = {meta["remotePath"]: (meta["title"], meta["pages"]) for meta in by_path.values()}
        if part_manuals != expected_manuals:
            raise ValueError("Parts index manual titles/page counts differ from the catalog")
        part_rows = list(db.execute("SELECT manual,page,pn_raw,pn_norm FROM parts"))
        if package == "IADS" and not part_rows:
            raise ValueError("IADS release requires approved RPSTL parts rows or a verified base index")
        for manual, page, pn, norm in part_rows:
            meta = by_path.get(manual.casefold())
            if meta is None or manual != meta["remotePath"] or type(page) is not int or not 1 <= page <= meta["pages"] or not pn or normalize_pn(pn) != norm:
                raise ValueError("Parts index references an absent manual, invalid page or malformed part number")
        db.execute("SELECT bm25(parts_fts) FROM parts_fts WHERE parts_fts MATCH ? LIMIT 1", ('"schema_validation"',)).fetchall()
    pointer = {"version": version, **artifact(root / "release.json", prefix + "release.json")}
    # Upload descriptor last; activation happens only after every object is verified.
    objects.append((root / "release.json", pointer))
    total_download_bytes = sum({expected["storagePath"]: expected["bytes"] for _, expected in objects}.values())
    if not 0 < total_download_bytes <= MAX_LONG:
        raise ValueError("Release download byte estimate is outside the supported integer range")
    pointer["downloadBytes"] = total_download_bytes
    return release, pointer, objects


class GoogleReleaseStore:
    """Actual cloud boundary, lazily initialized so local build/dry-run needs no credentials."""
    def __init__(self, project, bucket):
        from google.cloud import firestore, storage
        self.firestore = firestore
        self.bucket = storage.Client(project=project).bucket(bucket)
        self.db = firestore.Client(project=project)
        self.document = self.db.collection("ai_ota").document("channels")

    def read_channel(self):
        snapshot = self.document.get()
        if not snapshot.exists:
            raise ValueError("ai_ota/channels must already exist")
        return snapshot.to_dict(), snapshot.update_time

    def ensure_object(self, name, source, expected):
        from google.api_core.exceptions import PreconditionFailed
        verify_file(source, expected)
        blob = self.bucket.blob(name)
        blob.metadata = {"sha256": expected["sha256"]}
        try:
            blob.upload_from_filename(str(source), if_generation_match=0, checksum="crc32c", timeout=600)
        except PreconditionFailed:
            pass  # Existing immutable object must pass independent byte verification below.
        blob.reload(timeout=60)
        if blob.size != expected["bytes"]:
            raise ValueError("Existing immutable object has a different size")
        handle, target = tempfile.mkstemp(prefix="bhm-release-readback-", suffix=".part")
        os.close(handle)
        try:
            blob.download_to_filename(target, if_generation_match=int(blob.generation), checksum="crc32c", timeout=600)
            verify_file(target, expected)
        finally:
            Path(target).unlink(missing_ok=True)
        return {"storagePath": name, "generation": str(blob.generation)}

    def activate(self, channel, package, pointer, expected_revision):
        @self.firestore.transactional
        def commit(transaction):
            snapshot = self.document.get(transaction=transaction)
            if snapshot.update_time != expected_revision:
                raise ValueError("Concurrent channel update; rebuild or verify the new channel before retrying")
            data = snapshot.to_dict()
            previous = data.get(channel, {}).get("contentReleases", {}).get(package)
            if previous and int(previous["version"]) >= pointer["version"]:
                raise ValueError("Content release must advance; republish old bytes with a higher version to recover")
            field = f"{channel}.contentReleases.{package}"
            transaction.update(self.document, {field: pointer})
            data.setdefault(channel, {}).setdefault("contentReleases", {})[package] = pointer
            return data
        return commit(self.db.transaction())


def publish_release(directory, *, store=None, channel="stable", apply=False, receipt_dir=None):
    if not re.fullmatch(r"[a-z][a-z0-9_]{0,31}", channel):
        raise ValueError("Channel name must be a simple lowercase identifier")
    release, pointer, objects = validate_bundle(directory)
    receipt_dir = Path(receipt_dir or Path(directory) / "receipts" / str(time.time_ns()))
    receipt_dir.mkdir(parents=True, exist_ok=False)
    receipt = {"package": release["package"], "channel": channel, "pointer": pointer,
               "activated": False, "dryRun": not apply, "verifiedObjects": [], "objectCount": len(objects)}
    atomic_write_json(receipt_dir / "receipt.json", receipt)
    if not apply:
        return receipt
    if store is None:
        raise ValueError("An authenticated cloud store is required for --apply")
    try:
        before, revision = store.read_channel()
        atomic_write_json(receipt_dir / "channel-before.json", json.loads(json.dumps(before, default=str)))
        previous = before.get(channel, {}).get("contentReleases", {}).get(release["package"])
        if previous and int(previous["version"]) >= release["version"]:
            raise ValueError("Content release must advance")
        for source, expected in objects:
            receipt["verifiedObjects"].append(store.ensure_object(expected["storagePath"], source, expected))
            atomic_write_json(receipt_dir / "receipt.json", receipt)
        after = store.activate(channel, release["package"], pointer, revision)
        atomic_write_json(receipt_dir / "channel-after.json", json.loads(json.dumps(after, default=str)))
        receipt["activated"] = True
        atomic_write_json(receipt_dir / "receipt.json", receipt)
        return receipt
    except Exception as error:
        receipt["error"] = f"{type(error).__name__}: {error}"
        atomic_write_json(receipt_dir / "receipt.json", receipt)
        raise


def watch_releases(args, *, stop=None):
    """Serial watch loop. A new stable approved snapshot creates one monotonic release."""
    output_root = Path(args.output_root)
    output_root.mkdir(parents=True, exist_ok=True)
    state_file = output_root / "watch-state.json"
    state = read_json(state_file) if state_file.exists() else {}
    previous, stable_since = None, time.monotonic()
    while stop is None or not stop():
        try:
            package, fingerprint = source_fingerprint(args.source_root, args.source_manifest,
                                                      (args.base_parts, args.base_parts_catalog))
            current = (package, fingerprint)
            if current != previous:
                previous, stable_since = current, time.monotonic()
            completed_fingerprint = state.get("publishedFingerprint" if args.apply else "previewFingerprint")
            if fingerprint != completed_fingerprint and time.monotonic() - stable_since >= args.debounce:
                # Millisecond epoch is monotonic relative to locally published versions, even
                # when the wall clock moves backwards. Remote CAS is the final authority.
                preview = (state.get("previewFingerprint") == fingerprint and
                           state.get("package") == package and state.get("previewOutput"))
                output = Path(state["previewOutput"]) if preview else None
                if output is None or not output.is_dir():
                    version = max(int(time.time() * 1000), int(state.get("version", 0)) + 1)
                    output = output_root / f"{package.lower()}-{version}"
                    build_release(args.source_root, args.source_manifest, output, version=version,
                                  min_app_version=args.min_app_version, base_parts=args.base_parts,
                                  base_parts_catalog=args.base_parts_catalog)
                else:
                    version = int(read_json(output / "release.json")["version"])
                # Persist the complete verified candidate before touching the network. A
                # transient upload/credential failure must retry this immutable bundle,
                # not regenerate another full snapshot on the next polling cycle.
                state.update(package=package, version=version, previewFingerprint=fingerprint,
                             previewOutput=str(output.resolve()))
                atomic_write_json(state_file, state)
                store = GoogleReleaseStore(args.project, args.bucket) if args.apply else None
                result = publish_release(output, store=store, channel=args.channel, apply=args.apply)
                state.update(package=package, version=version)
                if args.apply and result["activated"]:
                    state.update(publishedFingerprint=fingerprint, publishedOutput=str(output.resolve()))
                else:
                    state.update(previewFingerprint=fingerprint, previewOutput=str(output.resolve()))
                state.update(lastRunActivated=result["activated"])
                atomic_write_json(state_file, state)
                print(json.dumps(state), flush=True)
        except Exception as error:
            # Cloud SDK transport errors do not inherit OSError. Keep the watcher alive
            # and preserve its verified preview; KeyboardInterrupt/SystemExit still exit.
            print(f"Watch kept previous release: {type(error).__name__}: {error}", file=sys.stderr, flush=True)
        time.sleep(args.interval)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    for name in ("build", "watch"):
        command = commands.add_parser(name)
        command.add_argument("--source-root", type=Path, required=True)
        command.add_argument("--source-manifest", type=Path, required=True)
        command.add_argument("--base-parts", type=Path)
        command.add_argument("--base-parts-catalog", type=Path)
        command.add_argument("--min-app-version", type=int, default=MIN_APP_VERSION)
        if name == "build":
            command.add_argument("--version", type=int, required=True)
            command.add_argument("--output", type=Path, required=True)
        else:
            command.add_argument("--output-root", type=Path, required=True)
            command.add_argument("--interval", type=float, default=60)
            command.add_argument("--debounce", type=float, default=10)
    publish = commands.add_parser("publish")
    publish.add_argument("--release-dir", type=Path, required=True)
    publish.add_argument("--receipt-dir", type=Path)
    for command in (publish, commands.choices["watch"]):
        command.add_argument("--project", default="blackhawk-maintenance")
        command.add_argument("--bucket", default="blackhawk-maintenance.firebasestorage.app")
        command.add_argument("--channel", default="stable")
        command.add_argument("--apply", action="store_true")
    args = parser.parse_args(argv)
    try:
        if args.command == "build":
            result = build_release(args.source_root, args.source_manifest, args.output, version=args.version,
                                   min_app_version=args.min_app_version, base_parts=args.base_parts,
                                   base_parts_catalog=args.base_parts_catalog)
        elif args.command == "publish":
            # All local validation precedes credential discovery or any remote operation.
            validate_bundle(args.release_dir)
            store = GoogleReleaseStore(args.project, args.bucket) if args.apply else None
            result = publish_release(args.release_dir, store=store, channel=args.channel,
                                     apply=args.apply, receipt_dir=args.receipt_dir)
        else:
            if args.interval <= 0 or args.debounce < 0:
                raise ValueError("Watch interval must be positive and debounce nonnegative")
            watch_releases(args)
            return 0
        print(json.dumps(result, ensure_ascii=False), flush=True)
        return 0
    except KeyboardInterrupt:
        return 130
    except Exception as error:
        print(f"Content release failed: {type(error).__name__}: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
