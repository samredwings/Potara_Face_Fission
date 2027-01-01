"""Regression checks for memory-bounded real-time preview decoding."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
PREVIEW = ROOT / "app/src/main/java/com/potara/facefission/PreviewEngine.kt"


class Preview720pCapTests(unittest.TestCase):
    def test_preview_long_edge_is_capped_at_720p_class_1280_pixels(self):
        source = PREVIEW.read_text(encoding="utf-8")
        self.assertIn("const val MAX_EDGE = 1280", source)
        self.assertNotIn("const val MAX_EDGE = 1920", source)

    def test_exact_frame_path_scales_during_bgr_to_argb_conversion(self):
        source = PREVIEW.read_text(encoding="utf-8")
        self.assertIn("NativePipe.bgrToArgb(bgr, w, h, dw, dh)", source)
        self.assertIn("if (long > MAX_EDGE)", source)
