from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main/java/com/potara/facefission/MainActivity.kt"


class NativeImageSmokeTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.code = MAIN.read_text(encoding="utf-8")

    def test_selftest_can_select_image_mode_without_entering_video_pipeline(self):
        self.assertIn('flag("image") == true', self.code)
        self.assertIn('val voiceName = intent?.getStringExtra("voice")', self.code)
        self.assertIn("runWithProcessingConsent {", self.code)
        self.assertIn("selfTest(voiceName, portrait, imageOnly)", self.code)
        image_branch = self.code.split("if (imageOnly) {", 1)[1].split("val out = File(getExternalFilesDir(null), \"selftest.mp4\")", 1)[0]
        self.assertIn("NativePipe.processFrame", image_branch)
        self.assertNotIn("VideoSwapper(", image_branch)

    def test_image_selftest_saves_png_and_reports_face_count_and_native_timings(self):
        self.assertIn('File(getExternalFilesDir(null), "selftest.png")', self.code)
        self.assertIn("Bitmap.CompressFormat.PNG", self.code)
        image_branch = self.code.split("if (imageOnly) {", 1)[1].split("val out = File(getExternalFilesDir(null), \"selftest.mp4\")", 1)[0]
        self.assertIn("NativePipe.stageMillis()", image_branch)
        self.assertIn("faces == 0", image_branch)
        self.assertIn("IMAGE SELFTEST OK", image_branch)


    def test_image_selftest_checks_output_identity_against_source_and_target(self):
        image_branch = self.code.split("if (imageOnly) {", 1)[1].split("val out = File(getExternalFilesDir(null), \"selftest.mp4\")", 1)[0]
        self.assertIn("targetOriginalBgr = targetBgr.copyOf()", image_branch)
        self.assertIn("NativePipe.assignFaceAt", image_branch)
        self.assertIn("sourceIdentityCosine", image_branch)
        self.assertIn("targetIdentityCosine", image_branch)
        self.assertIn("sourceIdentityCosine < targetIdentityCosine + 0.05f", image_branch)
        self.assertIn("sourceIdentityCosine < targetIdentityCosine + 0.05f", image_branch)
        self.assertIn("BitmapFactory.decodeFile(out.absolutePath)", image_branch)
        self.assertIn("roundTrip.width != targetW || roundTrip.height != targetH", image_branch)
        self.assertIn("NativePipe.clearFaceSourceAssignments()", image_branch)
        self.assertIn("val swapStageTimings = NativePipe.stageMillis()", image_branch)
        self.assertLess(image_branch.index("val swapStageTimings = NativePipe.stageMillis()"), image_branch.index("val sourceIdentity = identityEmbedding"))


if __name__ == "__main__":
    unittest.main()
