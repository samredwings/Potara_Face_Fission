from pathlib import Path
import unittest


SOURCE = Path(__file__).parents[1] / "app/src/main/java/com/facefusion/mobile/BfsHosted.kt"


class HostedBfsSafetyTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.code = SOURCE.read_text(encoding="utf-8")

    def test_service_contract_is_checked_before_any_photo_copy_or_upload(self):
        self.assertIn("verifyApiContract(token, isCancelled)", self.code)
        swap_body = self.code.split("suspend fun swap(", 1)[1].split("private fun upload(", 1)[0]
        self.assertLess(swap_body.index("verifyApiContract(token, isCancelled)"), swap_body.index("contentResolver.openInputStream"))
        self.assertLess(swap_body.index("verifyApiContract(token, isCancelled)"), swap_body.index("upload(reference, targetFile, token, isCancelled)"))

    def test_space_revision_is_pinned_and_checked_before_config_or_upload(self):
        self.assertIn('EXPECTED_SPACE_REVISION = "eae055aaafa6f4f0c0bea9b1e02975c3f2882092"', self.code)
        preflight = self.code.split("private fun verifyApiContract", 1)[1].split("private fun hasChoice", 1)[0]
        self.assertLess(preflight.index("openHubRevision(token)"), preflight.index('open("/config", "GET", token)'))
        self.assertIn('optString("sha")', preflight)
        self.assertIn('actualRevision != EXPECTED_SPACE_REVISION', preflight)
        swap_body = self.code.split("suspend fun swap(", 1)[1].split("private fun verifyApiContract", 1)[0]
        self.assertLess(swap_body.index("verifyApiContract(token, isCancelled)"), swap_body.index("contentResolver.openInputStream"))

    def test_service_contract_requires_expected_space_and_gradio_api_prefix(self):
        self.assertIn('private const val SPACE_ID = "hugging-apps/bfs-best-face-swap"', self.code)
        self.assertIn('config.optString("space_id") != SPACE_ID', self.code)
        self.assertIn('config.optString("api_prefix") != "/gradio_api"', self.code)

    def test_service_contract_checks_ordered_input_and_output_component_types(self):
        self.assertIn('private val EXPECTED_INPUT_TYPES = listOf(', self.code)
        self.assertIn('"image", "image", "radio", "dropdown", "slider", "slider", "slider", "checkbox", "textbox"', self.code)
        self.assertIn('"Reference Face", "Target Image (Body/Scene)", "Base model", "Resolution"', self.code)
        self.assertIn('"Inference Steps", "BFS LoRA strength", "Seed", "Randomize seed", "Prompt"', self.code)
        self.assertIn('private val EXPECTED_OUTPUT_TYPES = listOf("imageslider", "number")', self.code)
        self.assertIn('it.optString("api_name") == "face_swap"', self.code)

    def test_service_contract_config_fetch_uses_the_existing_bounded_response_reader(self):
        self.assertIn('private const val MAX_RESPONSE_BYTES = 1024L * 1024L', self.code)
        preflight = self.code.split("private fun verifyApiContract", 1)[1].split("private fun hasChoice", 1)[0]
        self.assertIn('open("/config", "GET", token)', preflight)
        self.assertIn('connection.readResponse(isCancelled)', preflight)

    def test_service_contract_checks_the_values_sent_by_the_android_client(self):
        self.assertIn('hasChoice(baseModelProps, "Turbo · Viggle 6-step")', self.code)
        self.assertIn('hasChoice(resolutionProps, "1536")', self.code)

    def test_source_photo_copy_is_bounded_while_streaming(self):
        self.assertIn("copyBounded(input, it, MAX_IMAGE_BYTES, isCancelled)", self.code)
        self.assertNotIn("input.copyTo(it)", self.code)

    def test_upload_copy_checks_cancellation_and_size_limit(self):
        self.assertIn("upload(reference, targetFile, token, isCancelled)", self.code)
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
        self.assertIn("private fun open(path: String, method: String, token: String?)", self.code)
        open_body = self.code.split("private fun open(path: String, method: String, token: String?)", 1)[1].split("private fun HttpURLConnection.readResponse", 1)[0]
        self.assertIn("instanceFollowRedirects = false", open_body)

    def test_http_connections_are_disconnected(self):
        self.assertGreaterEqual(self.code.count("disconnect()"), 4)


class HostedBfsMemoryLifecycleTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.main = (Path(__file__).parents[1] /
                    "app/src/main/java/com/facefusion/mobile/MainActivity.kt").read_text(encoding="utf-8")
        cls.route = cls.main.split("private fun runBfsHosted()", 1)[1].split("private fun runSwap()", 1)[0]
        cls.release = cls.main.split("private suspend fun releaseNativePipelineForHostedSwap()", 1)[1].split("private fun runBfsHosted()", 1)[0]

    def test_hosted_inference_releases_the_local_native_pipeline_before_upload(self):
        self.assertIn("releaseNativePipelineForHostedSwap()", self.route)
        self.assertLess(self.route.index("releaseNativePipelineForHostedSwap()"), self.route.index("BfsHosted.swap("))
        self.assertLess(self.release.index('PipeGuard.acquire("hosted-bfs"'), self.release.index("invalidatePreview()"))
        self.assertLess(self.release.index("invalidatePreview()"), self.release.index("NativePipe.release()"))
        self.assertLess(self.release.index("NativePipe.release()"), self.release.index("PipeGuard.release()"))

    def test_hosted_result_does_not_claim_the_local_native_pipeline_is_warm(self):
        success = self.route.split("result.onSuccess { image ->", 1)[1].split(".onFailure", 1)[0]
        self.assertIn("previewWarm = false", success)
        self.assertNotIn("previewWarm = true", success)

    def test_failed_guard_acquisition_does_not_clear_the_current_preview_early(self):
        before_wait = self.route.split("lifecycleScope.launch {", 1)[0]
        self.assertNotIn("preview = null", before_wait)
        self.assertNotIn("previewWarm = false", before_wait)

if __name__ == "__main__":
    unittest.main()


    def test_upload_reports_bounded_byte_progress_for_both_photos(self):
        upload = self.code.split("private fun upload(", 1)[1].split("private fun runJob(", 1)[0]
        self.assertIn("onUploadProgress", upload)
        self.assertIn("totalUploadBytes", upload)
        self.assertIn("uploadedBytes", upload)
        self.assertIn("onUploadProgress(uploadedBytes, totalUploadBytes)", upload)
        self.assertIn("lastUploadPercent", self.code)
