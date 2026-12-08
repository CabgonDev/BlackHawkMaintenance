"""Regression checks for IADS byte verification and guarded Storage writes."""

import base64
import hashlib
import tempfile
import unittest
from pathlib import Path

from tools import upload_iads_to_storage as uploader


class VerificationDecisionsTest(unittest.TestCase):
    def setUp(self):
        self.local = {
            "bytes": 5,
            "sha256": "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            "md5": "XUFAKrxLKna5cZ2REBfFkg==",
            "crc32c": "mnG7TA==",
        }
        self.remote = {
            "size": 5,
            "md5_hash": "XUFAKrxLKna5cZ2REBfFkg==",
            "crc32c": "mnG7TA==",
            "metadata": {"sha256": self.local["sha256"]},
        }

    def test_missing_object_needs_create(self):
        self.assertEqual(uploader.compare_remote(self.local, None), "missing")

    def test_same_bytes_and_correct_sha_are_verified(self):
        self.assertEqual(uploader.compare_remote(self.local, self.remote), "verified")

    def test_stale_sha_is_metadata_repair_not_content_replacement(self):
        self.remote["metadata"]["sha256"] = "0" * 64
        self.assertEqual(uploader.compare_remote(self.local, self.remote), "metadata")

    def test_matching_size_and_claimed_sha_do_not_hide_bad_content(self):
        self.remote["md5_hash"] = "different"
        self.assertEqual(uploader.compare_remote(self.local, self.remote), "replace")

    def test_no_transport_checksum_is_not_verified_by_metadata(self):
        self.remote["md5_hash"] = None
        self.remote["crc32c"] = None
        self.assertEqual(uploader.compare_remote(self.local, self.remote), "unverified")

    def test_hashes_are_calculated_from_bytes(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "example.pdf"
            path.write_bytes(b"hello")
            result = uploader.calculate_checksums(path)
        for field, expected in self.local.items():
            self.assertEqual(result[field], expected)


class SourceSelectionTest(unittest.TestCase):
    def test_all_physical_pdfs_include_file_outside_manifest(self):
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory)
            (source / "R00001.pdf").write_bytes(b"pdf")
            (source / "loepwp.pdf").write_bytes(b"pdf")
            (source / "ignored.txt").write_text("ignore")
            files = uploader.source_files(source)
            self.assertEqual([path.name for path in files], ["R00001.pdf", "loepwp.pdf"])


class FakeBlob:
    """Storage boundary double that rejects unguarded/concurrent mutations."""

    def __init__(self, data=None, generation=40):
        self.data = data
        self.generation = generation
        self.metageneration = 1
        self.name = "iads/manuals/example.pdf"
        self.content_type = "application/pdf"
        self.metadata = {"sha256": "0" * 64}
        self.refresh()

    def refresh(self):
        self.size = len(self.data or b"")
        self.md5_hash = base64.b64encode(hashlib.md5(self.data or b"").digest()).decode()
        self.crc32c = None

    def download_to_filename(self, filename, *, if_generation_match, **kwargs):
        if if_generation_match != self.generation:
            raise RuntimeError("generation changed")
        Path(filename).write_bytes(self.data)

    def upload_from_filename(self, filename, *, if_generation_match, **kwargs):
        expected = self.generation if self.data is not None else 0
        if if_generation_match != expected:
            raise RuntimeError("generation changed")
        self.data = Path(filename).read_bytes()
        self.generation += 1
        self.refresh()

    def patch(self, *, if_generation_match, if_metageneration_match, **kwargs):
        if (if_generation_match, if_metageneration_match) != (self.generation, self.metageneration):
            raise RuntimeError("generation changed")
        self.metageneration += 1

    def reload(self, **kwargs):
        self.refresh()

    def download_as_bytes(self, *, if_generation_match, **kwargs):
        if if_generation_match != self.generation:
            raise RuntimeError("generation changed")
        return self.data


class FakeBucket:
    name = "test-bucket"

    def __init__(self, blob):
        self.object = blob

    def blob(self, name):
        return self.object


class SynchronizationTest(unittest.TestCase):
    def test_replacement_requires_backup_and_preserves_remote_without_it(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "example.pdf"
            path.write_bytes(b"new")
            local = {**uploader.calculate_checksums(path), "path": str(path), "remote_path": "iads/manuals/example.pdf"}
            blob = FakeBlob(b"old")
            with self.assertRaisesRegex(ValueError, "backup"):
                uploader.synchronize_file(FakeBucket(blob), local, uploader.remote_record(blob), None)
            self.assertEqual(blob.data, b"old")

    def test_replacement_saves_original_bytes_before_conditional_write(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            path = root / "example.pdf"
            path.write_bytes(b"new")
            local = {**uploader.calculate_checksums(path), "path": str(path), "remote_path": "iads/manuals/example.pdf"}
            blob = FakeBlob(b"old")
            uploader.synchronize_file(FakeBucket(blob), local, uploader.remote_record(blob), root / "backup")
            self.assertEqual(blob.data, b"new")
            self.assertEqual((root / "backup/40/iads/manuals/example.pdf").read_bytes(), b"old")

    def test_concurrent_remote_change_aborts_without_overwriting(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            path = root / "example.pdf"
            path.write_bytes(b"new")
            local = {**uploader.calculate_checksums(path), "path": str(path), "remote_path": "iads/manuals/example.pdf"}
            blob = FakeBlob(b"old")
            snapshot = uploader.remote_record(blob)
            blob.generation = 41
            with self.assertRaisesRegex(RuntimeError, "generation changed"):
                uploader.synchronize_file(FakeBucket(blob), local, snapshot, root / "backup")
            self.assertEqual(blob.data, b"old")


if __name__ == "__main__":
    unittest.main()
