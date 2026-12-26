from pathlib import Path
import re
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "app/src/main/cpp"
JAVA = ROOT / "app/src/main/java/com/facefusion/mobile"
UI = JAVA / "ui/SwapScreen.kt"


def read(path):
    return path.read_text(encoding="utf-8")


class AuditRemediationTests(unittest.TestCase):
    def test_host_native_buffer_layout_regressions(self):
        with tempfile.TemporaryDirectory() as temp:
            binary = Path(temp) / "ffjni_buffer_test"
            subprocess.run([
                "c++", "-std=c++17", "-Wall", "-Wextra", "-Werror",
                "-I", str(CPP), str(ROOT / "tests/ffjni_buffer_test.cpp"),
                "-o", str(binary),
            ], check=True, capture_output=True, text=True)
            subprocess.run([str(binary)], check=True, capture_output=True, text=True)

    def test_jni_exception_guard_catches_native_exceptions_and_fallback_failure(self):
        with tempfile.TemporaryDirectory() as temp:
            binary = Path(temp) / "ffjni_guard_test"
            subprocess.run([
                "c++", "-std=c++17", "-Wall", "-Wextra", "-Werror",
                "-I", str(CPP), str(ROOT / "tests/ffjni_guard_test.cpp"),
                "-o", str(binary),
            ], check=True, capture_output=True, text=True)
            subprocess.run([str(binary)], check=True, capture_output=True, text=True)

    def test_every_jni_export_has_an_exception_boundary_and_array_reads_are_checked(self):
        source = read(CPP / "ffjni.cpp")
        exports = [
            block for block in source.split("JNIEXPORT")[1:]
            if "Java_com_facefusion_mobile_NativePipe_" in block
        ]
        self.assertGreaterEqual(len(exports), 60)
        for block in exports:
            symbol = re.search(r"Java_com_facefusion_mobile_NativePipe_(\\w+)", block)
            name = symbol.group(1) if symbol else "<unknown>"
            self.assertRegex(block, r"ffjni::guarded(?:Void)?\\s*\\(", name)
            array_reads = len(re.findall(
                r"Get(?:Byte|Float|Int|Short|Long|Boolean)ArrayRegion", block
            ))
            checked_reads = block.count("checkArrayRead(")
            self.assertGreaterEqual(checked_reads, array_reads, name)

    def test_p0_frame_ingress_entrypoints_validate_lengths_before_reading(self):
        source = read(CPP / "ffjni.cpp")
        expected = {
            "setSource": ("checkBgrArray", 1),
            "addSource": ("checkBgrArray", 1),
            "setPortrait": ("checkBgrArray", 1),
            "portraitFrame": ("checkBgrArray", 2),
            "processFrame": ("checkBgrArray", 1),
            "processFrameAt": ("checkBgrArray", 1),
            "argbToBgr": ("checkArrayLength", 1),
            "bgrToArgb": ("checkBgrArray", 1),
            "bgrToImagePlanes": ("checkBgrArray", 1),
        }
        for symbol, (validator, minimum_count) in expected.items():
            marker = "Java_com_facefusion_mobile_NativePipe_" + symbol
            start = source.rfind("JNIEXPORT", 0, source.index(marker))
            end = source.find("JNIEXPORT", source.index(marker))
            block = source[start:end if end >= 0 else len(source)]
            self.assertGreaterEqual(block.count(validator + "("), minimum_count, symbol)
            first_read = min(
                (pos for token in ("GetByteArrayRegion(", "GetIntArrayRegion(")
                 if (pos := block.find(token)) >= 0),
                default=-1,
            )
            self.assertGreater(first_read, -1, symbol)
            self.assertLess(block.index(validator + "("), first_read, symbol)

    def test_api_decode_policy_caps_pixels_before_bitmap_allocation(self):
        source = read(JAVA / "ApiServer.kt")
        self.assertIn("MAX_DECODE_PIXELS = 16_000_000L", source)
        self.assertIn("ApiImageDecodePolicy.sampleSize(info.size.width, info.size.height)", source)
        self.assertIn("d.setTargetSampleSize(sampleSize)", source)
        self.assertIn("respond(out, 413", source)

    def test_api_video_uploads_use_per_request_files_and_single_upload_admission(self):
        source = read(JAVA / "ApiServer.kt")
        read_request = source.split("private fun readRequest(", 1)[1].split(
            "private fun authorizeRequest(", 1
        )[0]
        swap_video = source.split("private fun swapVideo(", 1)[1].split(
            "// ------------------------------------------------------------------ pipeline", 1
        )[0]
        self.assertIn('File.createTempFile("api_in_"', read_request)
        self.assertIn('videoRequestPermit.tryAcquire()', read_request)
        self.assertIn("videoPermitTransferred = true", read_request)
        self.assertIn('File.createTempFile("api_out_"', swap_video)
        self.assertIn("if (outFile.exists() && !outFile.delete())", swap_video)
        self.assertIn("if (req.bodyFile == null) inFile.delete()", swap_video)

    def test_i420_conversion_rejects_odd_or_overflowing_dimensions_before_allocation(self):
        source = read(CPP / "ffjni.cpp")
        body = source.split("Java_com_facefusion_mobile_NativePipe_bgrToI420", 1)[1]
        body = body.split("}  // extern", 1)[0]
        self.assertIn("checkedI420ByteCount", body)
        self.assertLess(body.index("checkedI420ByteCount"), body.index("std::vector<uint8_t> bgr"))
        self.assertIn("checkBgrArray", body)

    def test_all_video_encoder_paths_obey_even_yuv420_dimensions(self):
        feed = read(JAVA / "EncoderFeed.kt")
        self.assertIn("cropBgrToEven", feed)
        self.assertIn("internal fun yuv420Alignment", feed)
        self.assertIn("internal fun alignDownTo420", feed)
        recorder = read(JAVA / "LiveRecorder.kt")
        self.assertIn("queueBgrFrame(enc, ix, cropBgrToEven", recorder)
        video = read(JAVA / "VideoSwapper.kt")
        self.assertIn("encWidthAlignment = yuv420Alignment", video)
        self.assertIn("alignDownTo420(o.first", video)
        portrait = read(JAVA / "PortraitVideo.kt")
        self.assertIn("alignDownTo420(v, a)", portrait)

    def test_video_swapper_owns_all_media_resources_with_exception_safe_scope(self):
        source = read(JAVA / "VideoSwapper.kt")
        self.assertIn("MediaResourceScope", source)
        self.assertIn("resources.close()", source)
        self.assertRegex(source, r"finally\s*\{[^}]*resources\.close\(\)")
        self.assertIn("NativePipe.setTrackPeriod(0)", source)
        self.assertIn("muxer.stop()", source)

    def test_audio_decoder_bounds_pcm_growth_and_releases_codec_on_failure(self):
        source = read(JAVA / "AudioDecoder.kt")
        self.assertRegex(source, r"MAX_PCM_BYTES\s*=\s*32\s*\*\s*1024\s*\*\s*1024")
        self.assertIn("AudioDecodeBudget", source)
        decode = source.split("fun decode(", 1)[1].split("private fun toShorts", 1)[0]
        self.assertIn("ownedCodec?.release()", decode)
        self.assertIn("extractor.setDataSource(path)", decode)
        self.assertIn("codec.release()", decode)

    def test_bfs_supports_both_official_modes_and_the_full_adjustment_contract(self):
        source = read(JAVA / "BfsHosted.kt")
        for value in (
            '"Turbo · Viggle 6-step"', '"Base · Qwen-Image-2.1"',
            'DEFAULT_TURBO_STEPS = 6', 'DEFAULT_BASE_STEPS = 30',
            'DEFAULT_RESOLUTION = 1536', 'DEFAULT_LORA_SCALE = 1.0f',
            'DEFAULT_RANDOMIZE_SEED = true', '"1024"', '"2048"',
            'BFS_LORA_FILE = "bfs_head_v1.1_qwen_2.1.safetensors"',
            'TURBO_LORA_FILE = "Qwen-Image-2.1-viggle-turbo-v0.2.1-6step-lora-r256.safetensors"',
        ):
            self.assertIn(value, source)
        for value in ("options.baseModel", "options.resolution", "options.steps",
                      "options.loraScale", "options.prompt"):
            self.assertIn(value, source)
        self.assertIn("onBfsSwap: (BfsHosted.Options)", read(UI))
        self.assertIn("Quick / Turbo · Viggle 6-step",
                      read(ROOT / "app/src/main/res/values/strings.xml"))
        self.assertIn("Quality / Base · Qwen-Image-2.1",
                      read(ROOT / "app/src/main/res/values/strings.xml"))

    def test_bfs_checks_complete_live_choices_before_upload(self):
        source = read(JAVA / "BfsHosted.kt")
        self.assertIn("hasChoice(baseModelProps, BASE)", source)
        for resolution in ("1024", "1536", "2048"):
            self.assertIn(f'hasChoice(resolutionProps, "{resolution}")', source)
        swap = source.split("suspend fun swap(", 1)[1].split("private fun verifyApiContract", 1)[0]
        self.assertLess(swap.index("verifyApiContract(token, settings, isCancelled)"),
                        swap.index("referenceFace.compress"))

    def test_bfs_only_sends_personal_token_to_hub_metadata_not_public_space(self):
        source = read(JAVA / "BfsHosted.kt")
        open_fn = source.split("private fun open(path:", 1)[1].split(
            "private fun HttpURLConnection.readResponse", 1)[0]
        self.assertNotIn("Authorization", open_fn)
        hub = source.split("private fun openHubRevision", 1)[1].split(
            "private fun open(path:", 1)[0]
        self.assertIn('BfsHostedAuthPolicy.authorizationHeader(url.host, token)', hub)
        policy = source.split("internal object BfsHostedAuthPolicy", 1)[1].split("object BfsHosted", 1)[0]
        self.assertIn('private const val HUB_HOST = "huggingface.co"', policy)
        self.assertIn('host.equals(HUB_HOST, ignoreCase = true)', policy)
        self.assertIn('"Bearer $it"', policy)
        result_download = source.split("val result = try {", 1)[1].split("require(resultConnection.responseCode", 1)[0]
        self.assertIn('BfsHostedAuthPolicy.authorizationHeader(resultConnection.url.host, token)', result_download)

    def test_bfs_result_decode_checks_dimensions_before_pixel_allocation(self):
        source = read(JAVA / "BfsHosted.kt")
        self.assertIn("ResultImagePolicy.sampleSize", source)
        self.assertIn("inJustDecodeBounds = true", source)
        self.assertIn("inSampleSize = sample", source)
        self.assertIn("MAX_RESULT_PIXELS = 16_000_000L", source)

    def test_api_worker_queue_is_bounded_and_http_headers_have_absolute_deadline(self):
        source = read(JAVA / "ApiServer.kt")
        self.assertIn("ThreadPoolExecutor", source)
        self.assertIn("ArrayBlockingQueue(MAX_QUEUED_CONNECTIONS)", source)
        self.assertIn("HEADER_TIMEOUT_MS", source)
        self.assertIn("headerDeadline", source)
        self.assertIn("408", source)

    def test_bounded_data_sync_workers_handle_android_15_timeout(self):
        for name in ("DownloadService.kt", "BatchService.kt"):
            source = read(JAVA / name)
            self.assertIn("onTimeout(startId: Int, fgsType: Int)", source, name)
        api_server = read(JAVA / "ApiServer.kt")
        self.assertIn("fun requestStop()", api_server)
        manifest = read(ROOT / "app/src/main/AndroidManifest.xml")
        self.assertIn('android:name=".ApiService"', manifest)
        self.assertIn('android:foregroundServiceType="specialUse"', manifest)
        self.assertIn('android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE', manifest)

    def test_native_jni_image_entrypoints_validate_dimensions_before_image_allocation(self):
        source = read(CPP / "ffjni.cpp")
        for symbol in ("assignFaceAt", "contentScore", "detectFaces", "setReferenceFaceAt",
                       "addLipReferenceFaceAt", "resizeBgr", "rotateBgr"):
            block = source.split("Java_com_facefusion_mobile_NativePipe_" + symbol, 1)[1]
            block = block.split("JNIEXPORT", 1)[0]
            self.assertIn("checkBgrArray", block, symbol)
        yuv = source.split("Java_com_facefusion_mobile_NativePipe_yuvToBgr", 1)[1]
        self.assertIn("checkedPlaneSpan", yuv)
        live = source.split("Java_com_facefusion_mobile_NativePipe_liveFrame", 1)[1]
        self.assertIn("checkedPlaneSpan", live)

    def test_native_pipeline_checks_every_model_output_shape_before_indexing(self):
        source = read(CPP / "ffpipe.cpp")
        self.assertIn("requireOutputElements", source)
        self.assertIn("requireOutputAtLeast", source)
        for expected in ("8400 * 20", "68 * 64 * 64", "512", "3 * SS * SS", "3 * ES * ES"):
            self.assertIn(expected, source)

    def test_model_manifest_is_authenticated_against_an_app_pinned_digest(self):
        source = read(JAVA / "ModelDownload.kt")
        self.assertIn("EXPECTED_MANIFEST_SHA256", source)
        self.assertIn("verifyManifestDigest", source)
        self.assertIn("0e82644edd9ffcc6e7b1ab38776ddfab360fe0cffcea1ba49e4456230630a806", source)
        self.assertIn("MODEL_MANIFEST_URL", source)
        policy = read(JAVA / "ModelManifestPolicy.kt")
        self.assertIn('root.optInt("schema_version") == 2', policy)
        self.assertIn('requestedBackend == "qnn" || requestedBackend == "ncnn"', policy)

    def test_release_build_minifies_and_does_not_ship_native_debug_symbols(self):
        gradle = read(ROOT / "app/build.gradle.kts")
        self.assertNotIn('keepDebugSymbols += "**/*.so"', gradle)
        self.assertRegex(gradle, r"release\s*\{[^}]*isMinifyEnabled\s*=\s*true")
        rules = ROOT / "app/proguard-rules.pro"
        self.assertTrue(rules.exists())
        self.assertIn("NativePipe", read(rules))

    def test_live_architecture_docs_no_longer_claim_lan_api_is_unauthenticated(self):
        architecture = read(ROOT.parent.parent / "docs/ARCHITECTURE.md")
        self.assertIn("fresh 256-bit session token", architecture.lower())
        self.assertIn("host is allow-listed", architecture.lower())
        self.assertNotIn("there is no bearer authentication", architecture.lower())


if __name__ == "__main__":
    unittest.main()


class ProcessingConsentSourceTests(unittest.TestCase):
    def test_local_swap_and_live_entry_points_require_processing_acknowledgement(self):
        main = read(JAVA / "MainActivity.kt")
        self.assertIn("runWithProcessingConsent {", main)
        self.assertIn("onSwap = {", main)
        self.assertIn("private fun toggleLive()", main)
        self.assertIn("pendingProcessingAction", main)
        self.assertIn("processingConsentDialog", main)

    def test_api_processing_routes_are_denied_until_consent(self):
        api = read(JAVA / "ApiServer.kt")
        self.assertIn("ProcessingConsentPolicy.blocksApiProcessing(", api)
        policy = read(JAVA / "ProcessingConsent.kt")
        self.assertIn('setOf("/source", "/swap", "/swap_video")', policy)
        self.assertIn("!consentAccepted", policy)

    def test_hosted_upload_keeps_its_separate_consent_notice(self):
        strings = read(ROOT / "app/src/main/res/values/strings.xml")
        self.assertIn('name="bfs_online_consent"', strings)
        self.assertIn("third-party Hugging Face Space", strings)
