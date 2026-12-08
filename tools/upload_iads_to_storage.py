#!/usr/bin/env python3
"""Verify every physical IADS PDF against Storage; optionally sync differences.

Requires google-cloud-storage and google-crc32c, using existing Application
Default Credentials. The default is read-only. Examples:

    python tools/upload_iads_to_storage.py --source-dir C:/path/to/IADS --report verification.json
    python tools/upload_iads_to_storage.py --source-dir C:/path/to/IADS --sync --backup-dir C:/path/to/backup --report verification.json

The source manifest annotates the search corpus; PDFs outside it are verified
and synchronized too. No remote objects are deleted. Existing objects require
a verified local backup before replacement or metadata repair.
"""

import argparse
import base64
import concurrent.futures
import hashlib
import json
import sys
from collections import Counter
from pathlib import Path

import google_crc32c


DEFAULT_BUCKET = "blackhawk-maintenance.firebasestorage.app"
PREFIX = "iads/manuals/"
REPORT_METADATA = {"sha256", "file_size", "id", "wp_number", "wp_name", "source", "manifest_member"}


def calculate_checksums(path):
    path = Path(path)
    before = path.stat()
    sha256 = hashlib.sha256()
    md5 = hashlib.md5()
    crc32c = google_crc32c.Checksum()
    count = 0
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            count += len(block)
            sha256.update(block)
            md5.update(block)
            crc32c.update(block)
    after = path.stat()
    if before.st_mtime_ns != after.st_mtime_ns or before.st_size != count or after.st_size != count:
        raise ValueError(f"Source changed while hashing: {path}")
    return {
        "bytes": count,
        "sha256": sha256.hexdigest(),
        "md5": base64.b64encode(md5.digest()).decode("ascii"),
        "crc32c": base64.b64encode(crc32c.digest()).decode("ascii"),
    }


def source_files(directory):
    directory = Path(directory).resolve(strict=True)
    if not directory.is_dir():
        raise ValueError("Source must be a directory")
    files = sorted((p for p in directory.iterdir() if p.is_file() and p.suffix.lower() == ".pdf"), key=lambda p: p.name)
    if not files:
        raise ValueError("No PDF files found in source directory")
    if any(p.resolve().parent != directory for p in files):
        raise ValueError("PDF source must stay within the source directory")
    return files


def remote_record(blob):
    return {
        "name": blob.name,
        "size": blob.size,
        "generation": str(blob.generation),
        "metageneration": str(blob.metageneration),
        "md5_hash": blob.md5_hash,
        "crc32c": blob.crc32c,
        "content_type": blob.content_type,
        "metadata": {k: v for k, v in (blob.metadata or {}).items() if k in REPORT_METADATA},
    }


def compare_remote(local, remote):
    if remote is None:
        return "missing"
    if local["bytes"] != remote["size"]:
        return "replace"
    checks = [local[left] == remote[right] for left, right in (("md5", "md5_hash"), ("crc32c", "crc32c")) if remote.get(right)]
    if not checks:
        return "unverified"
    if not all(checks):
        return "replace"
    if (remote.get("metadata") or {}).get("sha256", "").lower() != local["sha256"]:
        return "metadata"
    return "verified"


def backup_object(bucket, blob, remote, backup_dir):
    if backup_dir is None:
        raise ValueError("--backup-dir is required before modifying an existing object")
    root = Path(backup_dir).resolve()
    target = (root / remote["generation"] / remote["name"]).resolve()
    if not target.is_relative_to(root):
        raise ValueError("Object backup path escapes backup directory")
    target.parent.mkdir(parents=True, exist_ok=True)
    if not target.exists():
        blob.download_to_filename(str(target), if_generation_match=int(remote["generation"]), checksum="crc32c", timeout=120)
    checksums = calculate_checksums(target)
    if checksums["bytes"] != remote["size"] or any(
        remote.get(right) and checksums[left] != remote[right]
        for left, right in (("md5", "md5_hash"), ("crc32c", "crc32c"))
    ):
        raise ValueError("Object backup failed checksum verification")
    metadata_path = target.with_suffix(target.suffix + ".metadata.json")
    if not metadata_path.exists():
        metadata_path.write_text(json.dumps({"bucket": bucket.name, **remote}, indent=2, ensure_ascii=False), encoding="utf-8")
    return target


def synchronize_file(bucket, local, remote, backup_dir):
    action = compare_remote(local, remote)
    if action == "verified":
        return remote
    if action == "unverified":
        raise ValueError("Remote object lacks byte checksums; inspect it before synchronization")
    current = calculate_checksums(local["path"])
    if current != {key: local[key] for key in current}:
        raise ValueError("Source changed after verification")
    blob = bucket.blob(local["remote_path"])
    if remote is not None:
        backup_object(bucket, blob, remote, backup_dir)
        blob.reload(timeout=30)
        if int(blob.generation) != int(remote["generation"]) or int(blob.metageneration) != int(remote["metageneration"]):
            raise ValueError("Remote object changed after verification")
    blob.metadata = {**(blob.metadata or {}), **local.get("manifest_metadata", {}), "sha256": local["sha256"], "file_size": str(local["bytes"])}
    if action == "metadata":
        blob.patch(if_generation_match=int(remote["generation"]), if_metageneration_match=int(remote["metageneration"]), timeout=60)
    else:
        blob.upload_from_filename(local["path"], content_type="application/pdf", if_generation_match=int(remote["generation"]) if remote else 0, checksum="crc32c", timeout=300)
    blob.reload(timeout=30)
    result = remote_record(blob)
    if compare_remote(local, result) != "verified":
        raise ValueError("Storage readback metadata/checksums do not match the source")
    if action != "metadata":
        data = blob.download_as_bytes(if_generation_match=int(blob.generation), checksum="crc32c", timeout=300)
        if hashlib.sha256(data).hexdigest() != local["sha256"]:
            raise ValueError("Storage readback SHA-256 does not match the source")
    return result


def load_manifest(path):
    if not path.is_file():
        return {}
    source = json.loads(path.read_text(encoding="utf-8"))
    result = {}
    for identifier, entry in source.get("items", {}).items():
        if entry.get("status") == "done" and entry.get("output_path"):
            filename = entry["output_path"].replace("\\", "/").rsplit("/", 1)[-1]
            if filename in result:
                raise ValueError(f"Duplicate manifest PDF filename: {filename}")
            result[filename] = {"id": identifier, "wp_number": str(entry.get("wp_number", "")), "wp_name": str(entry.get("wp_name", ""))}
    return result


def verify_directory(source_dir, manifest_path, bucket, *, sync=False, backup_dir=None, workers=4):
    files = source_files(source_dir)
    manifest = load_manifest(Path(manifest_path))
    absent_sources = sorted(set(manifest) - {path.name for path in files})
    if absent_sources:
        raise ValueError(f"Manifest source PDFs are missing: {absent_sources}")
    cloud = {blob.name: remote_record(blob) for blob in bucket.list_blobs(prefix=PREFIX, timeout=120)}

    def inspect(path):
        return {"path": str(path), "file_name": path.name, "remote_path": PREFIX + path.name, "in_done_manifest": path.name in manifest, "manifest_metadata": manifest.get(path.name, {}), **calculate_checksums(path)}

    records = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as pool:
        for local in pool.map(inspect, files):
            remote = cloud.get(local["remote_path"])
            status = compare_remote(local, remote)
            row = {**local, "before": status, "status": status, "remote": remote}
            if sync and status != "verified":
                try:
                    row["remote"] = synchronize_file(bucket, local, remote, backup_dir)
                    row["status"] = "verified"
                except Exception as error:
                    row.update(status="error", error_type=type(error).__name__)
            records.append(row)
            if len(records) % 500 == 0:
                print(f"Verified {len(records)}/{len(files)} source PDFs", flush=True)
    summary = {"bucket": bucket.name, "prefix": PREFIX, "sync": sync, "physical_count": len(records), "manifest_count": len(manifest), "source_bytes": sum(row["bytes"] for row in records), "status_counts": dict(Counter(row["status"] for row in records)), "before_counts": dict(Counter(row["before"] for row in records)), "outside_manifest": [row["file_name"] for row in records if not row["in_done_manifest"]], "cloud_extra_names": sorted(set(cloud) - {row["remote_path"] for row in records})}
    return {"summary": summary, "files": records}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--source-dir", type=Path, default=Path.home() / "OneDrive/Desktop/IADS")
    parser.add_argument("--manifest", type=Path, help="Source .iads_manifest.json; defaults to the source directory")
    parser.add_argument("--bucket", default=DEFAULT_BUCKET)
    parser.add_argument("--report", type=Path, required=True)
    parser.add_argument("--backup-dir", type=Path)
    parser.add_argument("--workers", type=int, default=4)
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--sync", action="store_true", help="Create missing PDFs and repair differences conditionally")
    modes.add_argument("--dry-run", action="store_true", help="Explicit read-only verification (the default)")
    parser.add_argument("--yes", "-y", action="store_true", help=argparse.SUPPRESS)
    args = parser.parse_args(argv)
    if args.workers < 1 or args.workers > 32:
        parser.error("--workers must be between 1 and 32")
    try:
        from google.cloud import storage

        client = storage.Client()
        report = verify_directory(args.source_dir, args.manifest or args.source_dir / ".iads_manifest.json", client.bucket(args.bucket), sync=args.sync, backup_dir=args.backup_dir, workers=args.workers)
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
        print(json.dumps(report["summary"], ensure_ascii=False))
        return 0 if report["summary"]["status_counts"] == {"verified": report["summary"]["physical_count"]} else 1
    except Exception as error:
        print(f"Verification failed: {type(error).__name__}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
