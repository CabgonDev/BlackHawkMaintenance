#!/usr/bin/env python3
"""Regenerate small Python-producer bundles consumed by Android instrumentation.

Only synthetic PDFs/parts are generated; no real manuals or Firebase credentials.
The output is under androidTest assets and is not included in the release APK.
Existing output is never replaced unless --replace is passed explicitly.
"""

import argparse
import json
from pathlib import Path
import shutil
import sys
import tempfile

import fitz

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from tools.content_release import build_release, validate_bundle


DEFAULT_OUTPUT = Path(__file__).resolve().parents[1] / "app/src/androidTest/assets/content-release-fixtures"


def generate(output, replace=False):
    output = Path(output).resolve()
    targets = [output / name for name in ("sikorsky", "iads")]
    if any(path.exists() for path in targets) and not replace:
        raise ValueError("Fixture already exists; inspect changes and pass --replace to regenerate")
    output.mkdir(parents=True, exist_ok=True)
    results = []
    for package, target in zip(("SIKORSKY", "IADS"), targets):
        with tempfile.TemporaryDirectory(prefix="bhm-content-fixture-") as temp:
            root = Path(temp)
            source = root / "source"
            source.mkdir()
            filename = "New Release Manual.pdf" if package == "SIKORSKY" else "R00999-1-1520-237.pdf"
            with fitz.open() as document:
                page = document.new_page(width=300, height=400)
                page.insert_text((30, 50), "Release fixture cover", fontsize=12)
                page = document.new_page(width=300, height=400)
                page.insert_text((25, 45), "NEWVALVE PN-1234 maintenance fixture", fontsize=9)
                page.draw_rect(fitz.Rect(35, 95, 265, 345), color=None, fill=(0.12, 0.65, 0.35))
                document.save(source / filename)
            (source / "rows.json").write_text(json.dumps([
                {"page": 2, "pn_raw": "PN-1234", "cagec": "12345", "desc": "NEWVALVE fixture assembly",
                 "fig": 1, "item": "1", "wp": "2563", "fig_label": "00-1"}
            ]), encoding="utf-8")
            manifest = root / "approved.json"
            manifest.write_text(json.dumps({"schemaVersion": 1, "package": package, "manuals": [
                {"remotePath": package.lower() + "/manuals/" + filename,
                 "title": package + " release fixture manual", "id": package.lower() + "-release-fixture",
                 "source": filename, "partsMode": "approved-rows", "partsRows": "rows.json", "wpNumber": "2563"}
            ]}), encoding="utf-8")
            staged = root / "bundle"
            build_release(source, manifest, staged, version=21)
            _, pointer, _ = validate_bundle(staged)
            (staged / "pointer.json").write_text(json.dumps(pointer, indent=2) + "\n", encoding="utf-8")
            (staged / "coverage.json").unlink()
            size = sum(p.stat().st_size for p in staged.rglob("*") if p.is_file())
            if size >= 1024 * 1024:
                raise ValueError("Synthetic fixture must stay below 1 MiB")
            # The generated bundle is complete and validated before existing fixture removal.
            # Only these two explicit task-owned child paths are ever replaced.
            if target.exists():
                if target.parent != output or target.name not in ("sikorsky", "iads"):
                    raise ValueError("Unexpected fixture replacement target")
                shutil.rmtree(target)
            shutil.copytree(staged, target)
            results.append({"package": package, "directory": str(target), "bytes": size,
                            "downloadBytes": pointer["downloadBytes"], "version": 21})
    return results


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--replace", action="store_true")
    args = parser.parse_args(argv)
    try:
        print(json.dumps(generate(args.output, args.replace), indent=2))
        return 0
    except (OSError, ValueError, RuntimeError) as error:
        print(f"Fixture generation failed: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
