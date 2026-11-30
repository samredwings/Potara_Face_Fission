from pathlib import Path
import unittest


SOURCE = Path(__file__).parents[1] / "app/src/main/java/com/facefusion/mobile/ModelDownload.kt"


class ModelManifestSafetyTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.code = SOURCE.read_text(encoding="utf-8")

    def test_manifest_body_is_bounded_before_json_parsing(self):
        self.assertIn("MAX_MANIFEST_BYTES", self.code)
        self.assertIn("readManifest(connection.inputStream)", self.code)
        self.assertNotIn("connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }", self.code)

    def test_manifest_file_size_must_be_positive(self):
        self.assertIn("require(bytes > 0)", self.code)

    def test_manifest_checksum_must_be_a_sha256_hex_digest(self):
        self.assertIn('Regex("[0-9a-fA-F]{64}")', self.code)

    def test_manifest_remote_paths_cannot_escape_repository_layout(self):
        self.assertIn("remote.split('/')", self.code)
        self.assertIn('segment != ".."', self.code)
        self.assertIn('!remote.startsWith("/")', self.code)

    def test_manifest_local_filenames_must_be_unique(self):
        self.assertIn("entries.map { it.name }.distinct().size == entries.size", self.code)


if __name__ == "__main__":
    unittest.main()
