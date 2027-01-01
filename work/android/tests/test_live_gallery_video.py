from pathlib import Path
import unittest

ROOT = Path(__file__).parents[1]
MAIN = (ROOT / "app/src/main/java/com/potara/facefission/MainActivity.kt").read_text(encoding="utf-8")
LIVE = (ROOT / "app/src/main/java/com/potara/facefission/ui/LiveScreen.kt").read_text(encoding="utf-8")
STRINGS = (ROOT / "app/src/main/res/values/strings.xml").read_text(encoding="utf-8")


class LiveGalleryVideoTests(unittest.TestCase):
    def test_live_screen_exposes_gallery_video_action(self):
        self.assertIn("onPickGalleryVideo", LIVE)
        self.assertIn("onClick = onPickGalleryVideo", LIVE)
        self.assertIn('name="live_pick_video"', STRINGS)

    def test_live_gallery_video_uses_existing_video_target_picker_and_swap_pipeline(self):
        route = MAIN.split("Screen.Live -> LiveScreen(", 1)[1].split("Screen.", 1)[0]
        self.assertIn("onPickGalleryVideo", route)
        callback = MAIN.split("onPickGalleryVideo = {", 1)[1].split("},", 1)[0]
        self.assertIn('pickTarget.launch(arrayOf("video/*"))', callback)
        self.assertIn("screen = Screen.Swap", callback)


if __name__ == "__main__":
    unittest.main()
