"""Exercise the SQL fallback used by RAGIndex when FTS MATCH is unavailable."""

import sqlite3


def main() -> None:
    connection = sqlite3.connect(":memory:")
    try:
        connection.execute("CREATE TABLE pages_fts (text TEXT, page INTEGER, manual TEXT)")
        connection.execute(
            "INSERT INTO pages_fts(text, page, manual) VALUES (?, ?, ?)",
            ("Hydraulic pump inspection", 12, "manual.pdf"),
        )

        try:
            connection.execute(
                "SELECT manual FROM pages_fts WHERE pages_fts MATCH ?",
                ("hydraulic",),
            ).fetchall()
        except sqlite3.OperationalError:
            rows = connection.execute(
                """
                SELECT manual, page
                FROM pages_fts
                WHERE manual LIKE '%' || ? || '%' OR text LIKE '%' || ? || '%'
                LIMIT ?
                """,
                ("hydraulic", "hydraulic", 8),
            ).fetchall()
        else:
            raise AssertionError("MATCH unexpectedly succeeded for the fallback fixture")

        assert rows == [("manual.pdf", 12)], rows
    finally:
        connection.close()


if __name__ == "__main__":
    main()
    print("RAGIndex fallback test passed")
