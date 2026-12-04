"""Regression checks for the no-classifier processing contract."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/facefusion/mobile"


class ClassifierCompatibilityTests(unittest.TestCase):
    def test_main_activity_does_not_call_classifier_compatibility_api(self):
        source = (JAVA / "MainActivity.kt").read_text(encoding="utf-8")
        self.assertNotIn("ContentGate.", source)
        self.assertNotIn("contentGateIsQuantised()", source)

    def test_api_server_does_not_call_classifier_compatibility_api(self):
        source = (JAVA / "ApiServer.kt").read_text(encoding="utf-8")
        self.assertNotIn("ContentGate.", source)

    def test_preview_engine_has_no_classifier_callback(self):
        source = (JAVA / "PreviewEngine.kt").read_text(encoding="utf-8")
        self.assertNotIn("gate: (suspend", source)
        self.assertNotIn("gate?.invoke()", source)

    def test_obsolete_classifier_model_strings_are_removed_from_every_locale(self):
        resources = ROOT / "app/src/main/res"
        for strings in resources.glob("values*/strings.xml"):
            text = strings.read_text(encoding="utf-8")
            for obsolete in ("model_content_checker", "model_content_checker_quantised", "status_content_check"):
                self.assertNotIn(f'name="{obsolete}"', text, strings.name)

    def test_legacy_compatibility_shim_remains_inert(self):
        source = (JAVA / "ContentGate.kt").read_text(encoding="utf-8")
        self.assertIn("object ContentGate", source)
        self.assertIn("fun inspectStill(bitmap: Bitmap): Result = Result(Verdict.ALLOW, 0f)", source)
        self.assertIn("Result(Verdict.ALLOW, 0f, sampled = 0, flagged = 0)", source)
        self.assertIn("fun isAllowed(score: Float, threshold: Float = THRESHOLD): Boolean = true", source)
        self.assertNotIn("getPixels(", source)


if __name__ == "__main__":
    unittest.main()
