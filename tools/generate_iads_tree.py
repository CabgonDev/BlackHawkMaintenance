"""Build the offline Manuals navigation index from an IADS export.

Run python tools/generate_iads_tree.py <outputs-directory> after updating the catalog.
Rows in tree order: depth + folder name, or depth + WP + logical PDF path.
Only truncated catalog titles need the two extra fields (old and complete title).
"""
import argparse
import json
import re
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets/iads"


def build_index(tree, documents, manuals):
    catalog = {manual["wpNumber"]: manual for manual in manuals}
    if len(catalog) != len(manuals) or len({m["remotePath"] for m in manuals}) != len(manuals):
        raise ValueError("Duplicate WP or PDF path")

    # Both exports follow the same depth-first order. Keep repeated paths distinct.
    # Splitting on '/' would split some actual titles and create spurious levels.
    entries = []
    for document in documents:
        match = re.fullmatch(r"(.+?)\s+\[WP (\d+)\]", document["full_path"])
        if not match:
            raise ValueError(f"Missing WP in {document['full_path']}")
        entries.append(match.groups())
    paths = {path for path, _ in entries}
    pending = iter(entries)

    def visit(node, depth):
        name = node["name"]
        key = node["full_path"] + "/" + name
        row = [str(depth)]
        if key in paths:
            path, wp = next(pending, (None, None))
            if path != key or wp not in catalog:
                raise ValueError(f"Inconsistent tree or WP at {key}")
            manual = catalog.pop(wp)
            row.extend([wp, manual["remotePath"]])
            if name != manual["title"]:
                row.extend([manual["title"], name])
        children = []
        for child in node.get("children", []):
            children.extend(visit(child, depth + 1))
        if len(row) == 1:
            if not children:
                return []
            row.append(name)
        elif children:
            raise ValueError(f"PDF also contains other PDFs at {key}")
        if any(not value or re.search(r"[\t\r\n]", value) for value in row):
            raise ValueError(f"Invalid TSV field at {key}")
        return ["\t".join(row), *children]

    rows = visit(tree, 0)
    if catalog or next(pending, None) or not rows:
        raise ValueError("Tree, PDF export and bundled catalog must cover the same WPs")
    return "\n".join(rows) + "\n"


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("export", type=Path)
    parser.add_argument("--output", type=Path, default=ASSETS / "manuals_tree.tsv")
    args = parser.parse_args()
    roots = json.loads((args.export / "iads_tree_structure.json").read_text("utf-8"))["tree"]
    documents = json.loads((args.export / "iads_items_pdf_only.json").read_text("utf-8"))
    manuals = json.loads((ASSETS / "iads_manuals_manifest.json").read_text("utf-8"))["manuals"]
    root, = roots
    content = build_index(root, documents, manuals)
    args.output.write_text(content, encoding="utf-8", newline="\n")
    print(f"{len(manuals)} PDFs, {len(content.splitlines()) - len(manuals)} folders")
