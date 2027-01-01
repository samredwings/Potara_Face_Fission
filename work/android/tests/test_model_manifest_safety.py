from pathlib import Path
import unittest


SOURCE = Path(__file__).parents[1] / "app/src/main/java/com/potara/facefission/ModelDownload.kt"
POLICY = Path(__file__).parents[1] / "app/src/main/java/com/potara/facefission/ModelManifestPolicy.kt"


class ModelManifestSafetyTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.code = SOURCE.read_text(encoding="utf-8")
        cls.policy = POLICY.read_text(encoding="utf-8")

    def test_manifest_body_is_bounded_before_json_parsing(self):
        self.assertIn("MAX_MANIFEST_BYTES", self.code)
        self.assertIn("readManifest(connection.inputStream)", self.code)
        self.assertNotIn("connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }", self.code)

    def test_manifest_file_size_must_be_positive(self):
        self.assertIn("require(bytes > 0)", self.policy)

    def test_manifest_checksum_must_be_a_sha256_hex_digest(self):
        self.assertIn('Regex("[0-9a-fA-F]{64}")', self.policy)

    def test_manifest_remote_paths_cannot_escape_repository_layout(self):
        self.assertIn("remote.split('/')", self.policy)
        self.assertIn('segment != ".."', self.policy)
        self.assertIn('!remote.startsWith("/")', self.policy)

    def test_manifest_local_filenames_must_be_unique(self):
        self.assertIn("entries.map { it.name }.distinct().size == entries.size", self.policy)

    def test_weight_urls_use_the_manifest_immutable_source_revision(self):
        self.assertIn('MODEL_SOURCE_REVISION = "bf745b3de393a947270a109c10d4d7dfaadbfe26"', self.code)
        self.assertIn('"$REPO/resolve/$MODEL_SOURCE_REVISION/"', self.code)

    def test_manifest_fetch_uses_an_immutable_git_commit_url(self):
        self.assertIn('MODEL_MANIFEST_REVISION = "2ef619ec38fe96398bcf37a5b423a4bb54b3d269"', self.code)
        self.assertIn('https://raw.githubusercontent.com/samredwings/Potara_Face_Fission/2ef619ec38fe96398bcf37a5b423a4bb54b3d269/models/manifest-v2.json', self.code)

    def test_partial_responses_validate_the_requested_offset_and_manifest_total(self):
        self.assertIn("validatePartialResponse(conn, from, e.bytes, e.name)", self.code)
        self.assertIn('getHeaderField("Content-Range")', self.code)
        self.assertIn("rangeStart != requestedFrom", self.code)
        self.assertIn("rangeEnd != expectedBytes - 1L", self.code)
        self.assertIn("rangeTotal != expectedBytes", self.code)

    def test_partial_response_validation_happens_before_opening_the_part_file(self):
        fetch = self.code.split("private fun fetch(", 1)[1].split("private fun verifyAndCommit", 1)[0]
        self.assertLess(
            fetch.index("validatePartialResponse(conn, from, e.bytes, e.name)"),
            fetch.index("FileOutputStream(part"),
        )

    def test_partial_content_length_must_match_the_advertised_range(self):
        self.assertIn('getHeaderField("Content-Length")', self.code)
        self.assertIn("contentLength != rangeLength", self.code)

    def test_download_stream_cannot_write_past_the_manifest_size(self):
        fetch = self.code.split("private fun fetch(", 1)[1].split("private fun verifyAndCommit", 1)[0]
        self.assertIn("var written = from", fetch)
        self.assertIn("n.toLong() > e.bytes - written", fetch)
        self.assertLess(fetch.index("n.toLong() > e.bytes - written"), fetch.index("out.write(buf, 0, n)"))

    def test_size_mismatch_diagnostic_records_actual_length_before_deleting_part(self):
        verify = self.code.split("private fun verifyAndCommit", 1)[1]
        self.assertIn("val actualBytes = part.length()", verify)
        self.assertIn("part.delete()", verify)
        self.assertIn("got $actualBytes", verify)

    def test_ignored_range_replacement_length_is_checked_before_partial_is_deleted(self):
        fetch = self.code.split("private fun fetch(", 1)[1].split("private fun validatePartialResponse", 1)[0]
        self.assertIn('getHeaderField("Content-Length")', fetch)
        self.assertIn("responseLength != e.bytes", fetch)
        full_response = fetch.split("HttpURLConnection.HTTP_OK -> {", 1)[1].split("else -> return", 1)[0]
        self.assertLess(full_response.index("responseLength != e.bytes"), full_response.index("part.delete()"))

    def test_short_partial_files_are_retained_for_the_next_resume_attempt(self):
        verify = self.code.split("private fun verifyAndCommit", 1)[1]
        self.assertIn("if (actualBytes > e.bytes) part.delete()", verify)
        self.assertIn("got $actualBytes", verify)


if __name__ == "__main__":
    unittest.main()


class ModelDownloadCancellationSafetyTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = (Path(__file__).parents[1] /
                      "app/src/main/java/com/potara/facefission/ModelDownload.kt").read_text(encoding="utf-8")

    def test_cancel_disconnects_the_active_manifest_or_model_http_connection(self):
        self.assertIn("activeConnection?.disconnect()", self.source)
        manifest = self.source.split("fun manifestFor(", 1)[1].split("private fun readManifest", 1)[0]
        self.assertIn("activeConnection = connection", manifest)
        self.assertIn('if (cancelled) error("Cancelled")', manifest)
        fetch = self.source.split("private fun fetch(", 1)[1].split("private fun validatePartialResponse", 1)[0]
        self.assertIn("activeConnection = conn", fetch)
        self.assertIn("if (cancelled) {", fetch)
        self.assertIn('if (cancelled) return "Cancelled"', fetch)
        self.assertIn("if (activeConnection === conn) activeConnection = null", fetch)
