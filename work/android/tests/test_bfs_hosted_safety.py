from pathlib import Path
import unittest


SOURCE = Path(__file__).parents[1] / "app/src/main/java/com/facefusion/mobile/BfsHosted.kt"


class HostedBfsSafetyTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.code = SOURCE.read_text(encoding="utf-8")

    def test_source_photo_copy_is_bounded_while_streaming(self):
        self.assertIn("copyBounded(input, it, MAX_IMAGE_BYTES, isCancelled)", self.code)
        self.assertNotIn("input.copyTo(it)", self.code)

    def test_upload_copy_checks_cancellation_and_size_limit(self):
        self.assertIn("upload(reference, targetFile, isCancelled)", self.code)
        self.assertIn("copyBounded(input, output, MAX_IMAGE_BYTES, isCancelled)", self.code)

    def test_result_download_is_stream_bounded_not_read_all_at_once(self):
        self.assertIn("readBounded(input, MAX_IMAGE_BYTES, isCancelled)", self.code)
        self.assertNotIn("input.readBytes()", self.code)

    def test_result_url_is_restricted_to_the_trusted_space_host(self):
        self.assertIn('resolveResultUrl(result.getString("url"))', self.code)
        self.assertIn("https", self.code)
        self.assertIn("BASE_HOST", self.code)
        self.assertIn("resolved.port == -1 || resolved.port == 443", self.code)
        self.assertIn("instanceFollowRedirects = false", self.code)

    def test_gradio_event_stream_has_a_hard_size_limit(self):
        self.assertIn("MAX_EVENT_STREAM_BYTES", self.code)
        self.assertIn("BoundedInputStream(", self.code)
        self.assertIn("events.inputStream, MAX_EVENT_STREAM_BYTES, isCancelled", self.code)
        self.assertIn("total <= maxBytes", self.code)

    def test_gradio_event_id_is_validated_before_path_construction(self):
        self.assertIn('Regex("[A-Za-z0-9_-]{1,128}")', self.code)

    def test_all_gradio_connections_disable_redirects(self):
        self.assertIn("instanceFollowRedirects = false", self.code)
        self.assertIn("private fun open(path: String, method: String)", self.code)
        open_body = self.code.split("private fun open(path: String, method: String)", 1)[1].split("private fun HttpURLConnection.readResponse", 1)[0]
        self.assertIn("instanceFollowRedirects = false", open_body)

    def test_http_connections_are_disconnected(self):
        self.assertGreaterEqual(self.code.count("disconnect()"), 4)


if __name__ == "__main__":
    unittest.main()
