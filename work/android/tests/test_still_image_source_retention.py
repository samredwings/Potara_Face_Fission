from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/potara/facefission"


class StillImageSourceRetentionTests(unittest.TestCase):
    def test_native_source_selection_refuses_slot_drift_instead_of_falling_back(self):
        policy = (JAVA / "FaceAssignmentPolicy.kt").read_text(encoding="utf-8")
        source_policy = policy.split("internal object NativeSourceSelectionPolicy", 1)[1]
        self.assertIn("nativeSlotCount != kotlinSlotCount", source_policy)
        self.assertIn("selectedIndex.takeIf { it in 0 until kotlinSlotCount }", source_policy)

    def test_still_image_path_reapplies_the_selected_native_source_before_inference(self):
        activity = (JAVA / "MainActivity.kt").read_text(encoding="utf-8")
        refresh = activity.split("private fun refreshSwapped(", 1)[1].split(
            "private fun loadTarget(", 1
        )[0]
        self.assertIn("NativeSourceSelectionPolicy.activeIndex(", refresh)
        self.assertIn("NativePipe.setActiveSource(activeSource)", refresh)
        self.assertIn("still-image source slot=", refresh)
        self.assertIn("still-image swap aborted;", refresh)

    def test_still_image_preview_reuses_argb_bitmap_without_a_full_size_copy(self):
        preview = (JAVA / "PreviewEngine.kt").read_text(encoding="utf-8")
        swap = preview.split("suspend fun swap(", 1)[1].split(
            "fun release(", 1
        )[0]
        self.assertIn("frame.asArgb8888()", swap)
        self.assertNotIn("frame.copy(Bitmap.Config.ARGB_8888", swap)

    def test_still_image_report_records_effective_runtime_stage_timings_and_memory(self):
        activity = (JAVA / "MainActivity.kt").read_text(encoding="utf-8")
        refresh = activity.split("private fun refreshSwapped(", 1)[1].split(
            "private fun loadTarget(", 1
        )[0]
        self.assertIn("NativePipe.runtimeNote()", refresh)
        self.assertIn("NativePipe.resetStats()", refresh)
        self.assertIn("NativePipe.stageMillis()", refresh)
        self.assertGreaterEqual(refresh.count("BugReport.memorySnapshot(applicationContext)"), 3)


if __name__ == "__main__":
    unittest.main()
