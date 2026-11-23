"""Build FTS5 indexes from the manuals available in the repository."""

import argparse
import sqlite3
import sys
from pathlib import Path

import fitz


PACKAGES = {
    "iads": {
        "pdf_dir": Path("app/src/main/assets/iads/manuals"),
        "out_db": Path("app/src/main/assets/iads/index/blackhawk_iads_fts.db"),
        "asset_prefix": "iads/manuals",
    },
    "sikorsky": {
        "pdf_dir": Path("app/src/main/assets/sikorsky/manuals"),
        "out_db": Path("app/src/main/assets/sikorsky/index/blackhawk_sikorsky_fts.db"),
        "asset_prefix": "sikorsky/manuals",
    },
}


def extract_pages_text(pdf_path: Path):
    document = fitz.open(pdf_path)
    try:
        for page_index in range(document.page_count):
            page = document.load_page(page_index)
            text = page.get_text("text") or ""
            yield page_index + 1, text.strip()
    finally:
        document.close()


def build_index(pdf_dir: Path, asset_prefix: str, out_db: Path) -> int:
    if not pdf_dir.is_dir():
        raise FileNotFoundError(f"PDF directory does not exist: {pdf_dir}")

    pdfs = sorted(pdf_dir.glob("*.pdf"))
    if not pdfs:
        raise RuntimeError(f"No PDF files found in: {pdf_dir}")

    out_db.parent.mkdir(parents=True, exist_ok=True)
    if out_db.exists():
        out_db.unlink()

    connection = sqlite3.connect(out_db)
    success = False
    try:
        cursor = connection.cursor()
        cursor.execute(
            """
            CREATE VIRTUAL TABLE pages_fts USING fts5(
              text,
              page UNINDEXED,
              manual UNINDEXED,
              tokenize = 'unicode61'
            );
            """
        )

        total_rows = 0
        for pdf in pdfs:
            print(f"[INFO] Indexing: {pdf.name}")
            for page_number, text in extract_pages_text(pdf):
                if not text:
                    continue
                clean_text = " ".join(text.split())
                cursor.execute(
                    "INSERT INTO pages_fts(text, page, manual) VALUES (?, ?, ?)",
                    (clean_text, page_number, f"{asset_prefix}/{pdf.name}"),
                )
                total_rows += 1
            connection.commit()

        if total_rows == 0:
            raise RuntimeError(f"No text rows extracted from PDFs in: {pdf_dir}")

        cursor.execute("INSERT INTO pages_fts(pages_fts) VALUES('optimize');")
        connection.commit()
        print(f"[OK] {out_db.name}: {total_rows} pages indexed.")
        success = True
        return total_rows
    finally:
        connection.close()
        if not success and out_db.exists():
            out_db.unlink()


def parse_args():
    parser = argparse.ArgumentParser(
        description="Build one FTS5 index from a directory of PDF manuals."
    )
    parser.add_argument("--pdf_dir", type=Path)
    parser.add_argument("--asset_prefix")
    parser.add_argument("--out_db", type=Path)
    args = parser.parse_args()

    values = (args.pdf_dir, args.asset_prefix, args.out_db)
    if any(value is not None for value in values) and not all(value is not None for value in values):
        parser.error("--pdf_dir, --asset_prefix and --out_db must be provided together")
    return args


def main() -> int:
    args = parse_args()
    try:
        if args.pdf_dir is not None:
            build_index(args.pdf_dir, args.asset_prefix, args.out_db)
        else:
            for name, package in PACKAGES.items():
                print(f"[INFO] Building {name} index...")
                build_index(
                    package["pdf_dir"],
                    package["asset_prefix"],
                    package["out_db"],
                )
        print("[DONE] FTS indexes generated successfully.")
        return 0
    except (FileNotFoundError, OSError, RuntimeError, sqlite3.Error) as error:
        print(f"[ERROR] {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
