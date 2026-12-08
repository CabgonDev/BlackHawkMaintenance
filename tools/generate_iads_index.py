#!/usr/bin/env python3
"""Build IADS PDFs through the existing page-level FTS generator."""

import argparse
from pathlib import Path
import sqlite3
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from build_fts_index import build_index


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-root", type=Path, required=True)
    parser.add_argument("--manifest", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--expected-count", type=int, default=4610)
    parser.add_argument("--coverage-report", type=Path, required=True)
    args = parser.parse_args()
    try:
        build_index(args.source_root, "iads/manuals", args.output, args.manifest,
                    args.expected_count, args.coverage_report)
        return 0
    except (OSError, ValueError, RuntimeError, sqlite3.Error) as error:
        print(f"[ERROR] {error}", file=sys.stderr, flush=True)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
