from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/potara/facefission"


class SwapSelectedSourceChangeTests(unittest.TestCase):
    def test_changing_source_reassigns_the_highlighted_person(self):
        activity = (JAVA / "MainActivity.kt").read_text(encoding="utf-8")
        handler = activity.split("private fun selectSwapSource(", 1)[1].split(
            "private fun selectSwapKeepOriginal(", 1
        )[0]
        self.assertIn("swapAssignMode && swapSelectedPerson >= 0", handler)
        self.assertIn(
            "assignSwapPerson(swapSelectedPerson, index, keepOriginal = false)",
            handler,
        )
        self.assertIn("!savedAssignmentsCurrent", handler)

    def test_assignment_mode_has_an_accessible_compact_skip_control(self):
        screen = (JAVA / "ui/SwapScreen.kt").read_text(encoding="utf-8")
        strings = (ROOT / "app/src/main/res/values/strings.xml").read_text(
            encoding="utf-8"
        )
        self.assertIn("Icons.Default.Close", screen)
        self.assertIn("R.string.swap_assign_skip", screen)
        self.assertIn(
            '<string name="swap_assign_skip">Skip face recognition</string>',
            strings,
        )


if __name__ == "__main__":
    unittest.main()
