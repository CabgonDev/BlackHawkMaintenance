#!/usr/bin/env python3
"""Generate the IADS manual catalog from validated local PDFs, not stale hashes."""

import argparse
import hashlib
import json
from pathlib import Path
import sys

import fitz

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from build_fts_index import atomic_write_json, load_sources


def generate_manuals_json(source_root, manifest_path, output_json,
                          expected_count=4610, version=2026120801):
    sources = load_sources(source_root, "iads/manuals", manifest_path, expected_count)
    manuals = []
    for count, source in enumerate(sources, 1):
        with fitz.open(source.path) as document:
            if not document.is_pdf or document.needs_pass or document.page_count < 1:
                raise ValueError(f"Unreadable, encrypted or empty PDF: {source.path}")
            pages = document.page_count
        digest = hashlib.sha256()
        size = 0
        with source.path.open("rb") as stream:
            for block in iter(lambda: stream.read(1024 * 1024), b""):
                digest.update(block)
                size += len(block)
        if size <= 0:
            raise ValueError(f"Empty PDF: {source.path}")
        manuals.append({
            "id": source.id,
            "wpNumber": source.wp_number,
            "title": source.title,
            "fileName": source.path.name,
            "remotePath": source.remote_path,
            "localRelativePath": source.remote_path,
            "bytes": size,
            "sha256": digest.hexdigest(),
            "pages": pages,
        })
        if count % 100 == 0 or count == len(sources):
            print(f"[INFO] Validated and hashed {count}/{len(sources)} PDFs", flush=True)
    manuals.sort(key=lambda item: (int(item["wpNumber"]) if item["wpNumber"].isdigit() else 10**12,
                                   item["remotePath"], item["id"]))
    result = {"version": version, "package": "IADS", "totalCount": len(manuals), "manuals": manuals}
    payload_size = len((json.dumps(result, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8"))
    if version <= 0 or payload_size > 4 * 1024 * 1024:
        raise ValueError("Catalog version is invalid or catalog exceeds the Android 4 MiB limit")
    atomic_write_json(output_json, result)
    print(f"[OK] {output_json}: {len(manuals)} manuals, {payload_size} bytes", flush=True)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-root", type=Path, required=True)
    parser.add_argument("--manifest", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--expected-count", type=int, default=4610)
    parser.add_argument("--version", type=int, default=2026120801)
    args = parser.parse_args()
    try:
        generate_manuals_json(args.source_root, args.manifest, args.output, args.expected_count, args.version)
        return 0
    except (OSError, ValueError, RuntimeError) as error:
        print(f"[ERROR] {error}", file=sys.stderr, flush=True)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
