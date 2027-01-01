"""Regression checks for the saved-assignment gate on every Swap action."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SCREEN = ROOT / "app/src/main/java/com/potara/facefission/ui/SwapScreen.kt"


class SwapAssignmentRunGuardTests(unittest.TestCase):
    def setUp(self):
        self.source = SCREEN.read_text(encoding="utf-8")

    def enabled_expression(self, marker, *, nested_button=False):
        section = self.source.split(marker, 1)[1]
        if nested_button:
            section = section.split("Button(", 1)[1]
        expression = section.split("enabled =", 1)[1].split("modifier =", 1)[0]
        return expression

    def test_primary_swap_button_requires_saved_assignments(self):
        expression = self.enabled_expression(
            "if (!imageTarget || photoMakesVideo || (imageTarget && opts.swapsFace)) Button("
        )
        self.assertIn("(!assignMode || assignmentsSaved)", expression)

    def test_bottom_floating_swap_button_requires_saved_assignments(self):
        expression = self.enabled_expression(
            "if ((!imageTarget || photoMakesVideo) && !actionOnScreen) Surface(",
            nested_button=True,
        )
        self.assertIn("(!assignMode || assignmentsSaved)", expression)


if __name__ == "__main__":
    unittest.main()
