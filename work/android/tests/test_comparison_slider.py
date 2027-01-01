"""Regression checks for the unified before/after preview surface."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
COMPONENTS = ROOT / "app/src/main/java/com/potara/facefission/ui/Components.kt"
SCREEN = ROOT / "app/src/main/java/com/potara/facefission/ui/SwapScreen.kt"


class ComparisonSliderTests(unittest.TestCase):
    def test_slider_draws_aligned_images_and_clips_the_result_to_the_split(self):
        source = COMPONENTS.read_text(encoding="utf-8")
        self.assertIn("fun BeforeAfterSliderBox(", source)
        self.assertIn("drawWithContent", source)
        self.assertIn("clipRect(right = splitX)", source)
        self.assertIn("original?.asImageBitmap()", source)
        self.assertIn("swapped?.asImageBitmap()", source)

    def test_slider_handle_is_draggable_and_images_share_zoom(self):
        source = COMPONENTS.read_text(encoding="utf-8")
        self.assertIn("detectHorizontalDragGestures", source)
        self.assertIn("zoom.transform(", source)
        self.assertGreaterEqual(source.count("zoom.scale"), 2)

    def test_swap_screen_uses_one_comparison_surface_and_keeps_actions(self):
        source = SCREEN.read_text(encoding="utf-8")
        self.assertIn("BeforeAfterSliderBox(", source)
        self.assertNotIn("panes(Modifier.weight(1f))", source)
        self.assertNotIn("panes(Modifier)", source)
        self.assertIn("DownloadOverlay(onDownload, modelsMissingNote)", source)
        self.assertIn("onSavePreviewFrame", source)
        self.assertIn("CircularProgressIndicator(", source)
        self.assertIn("onPickLipFace", source)
        self.assertIn("onPickLipMiss", source)
