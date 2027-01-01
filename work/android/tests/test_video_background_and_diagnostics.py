"""Regression checks for foreground-only video export and crash-durable diagnostics."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main/java/com/potara/facefission/MainActivity.kt"
BUG = ROOT / "app/src/main/java/com/potara/facefission/BugReport.kt"
VIDEO = ROOT / "app/src/main/java/com/potara/facefission/VideoSwapper.kt"
SCREEN = ROOT / "app/src/main/java/com/potara/facefission/ui/SwapScreen.kt"


class VideoBackgroundAndDiagnosticsTests(unittest.TestCase):
    def test_activity_stop_always_requests_video_cancel(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("override fun onStop() {", 1)[1].split("\n    }", 1)[0]
        self.assertIn("videoSwapActive && !cancelRequested", body)
        self.assertIn("cancelRequested = true", body)
        self.assertIn("app left foreground", body)
        self.assertNotIn("isChangingConfigurations", body)

    def test_single_video_swap_releases_native_resources_in_finally(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun runSwap() {", 1)[1].split("\n    private fun runPortrait()", 1)[0]
        self.assertIn("videoSwapActive = true", body)
        self.assertIn("try {", body)
        finally_at = body.index("} finally {")
        cleanup = body[finally_at:]
        self.assertLess(cleanup.index("NativePipe.release()"), cleanup.index("PipeGuard.release()"))
        self.assertIn("videoSwapActive = false", cleanup)
        self.assertIn("busy = false", cleanup)

    def test_run_log_is_persisted_and_reloaded_when_in_memory_log_is_empty(self):
        bug = BUG.read_text(encoding="utf-8")
        self.assertIn("fun beginRun(context: Context", bug)
        self.assertIn("fun appendRunLog(context: Context", bug)
        self.assertIn("fun readRunLog(context: Context", bug)
        self.assertIn("val persistedLog = readRunLog(context)", bug)
        self.assertIn("val reportLog = persistedLog.ifBlank { log }", bug)
        source = MAIN.read_text(encoding="utf-8")
        self.assertIn("BugReport.appendRunLog(applicationContext, line)", source)
        self.assertIn("BugReport.beginRun(this, \"video swap started\")", source)

    def test_video_progress_persists_native_stage_timings_and_memory_samples(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("onProgress = { done, total ->", 1)[1].split("onFrame = {", 1)[0]
        self.assertIn("BugReport.appendRunLog", body)
        self.assertIn("NativePipe.stageMillis()", body)
        self.assertIn("BugReport.memorySnapshot", body)

    def test_completed_frame_progress_enters_bounded_verified_mp4_finalization(self):
        video = VIDEO.read_text(encoding="utf-8")
        self.assertIn("onFinalizing()", video)
        self.assertIn("finalizing encoded video", video)
        self.assertIn("60_000_000_000L", video)
        self.assertIn("video encoder did not finish finalizing", video)
        self.assertIn("VideoSegmentAssembler.inspect(finalOutput)", video)
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun runSwap() {", 1)[1].split("\n    private fun runPortrait()", 1)[0]
        self.assertIn("onFinalizing = {", body)
        self.assertIn("R.string.status_finalizing_video", body)

    def test_video_finalizing_status_is_translated_in_all_supported_locales(self):
        locales = {
            "values/strings.xml": "Finalizing video…",
            "values-ru/strings.xml": "Завершается создание видео…",
            "values-zh-rCN/strings.xml": "正在完成视频…",
            "values-zh-rTW/strings.xml": "正在完成影片…",
        }
        for directory, expected in locales.items():
            resource = ROOT / "app/src/main/res" / directory
            xml = resource.read_text(encoding="utf-8")
            self.assertIn(f'<string name="status_finalizing_video">{expected}</string>', xml)

    def test_fast_video_preset_is_accessible_from_output_settings(self):
        screen = SCREEN.read_text(encoding="utf-8")
        self.assertIn("opts.fastVideoPreset(inputFps, srcShort)", screen)
        self.assertIn("R.string.swap_fast_video_preset", screen)

    def test_bfs_busy_refusal_records_the_pipeline_owner(self):
        source = MAIN.read_text(encoding="utf-8")
        body = source.split("private fun runBfsHosted(options: BfsHosted.Options)", 1)[1].split("\n    private fun runSwap()", 1)[0]
        self.assertIn("PipeGuard.holder", body)
        self.assertIn("holder=", body)
