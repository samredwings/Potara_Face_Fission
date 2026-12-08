"""Regression checks for complete native pipeline graph ownership."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "app/src/main/cpp/ffpipe.cpp"


class PipelineLifecycleTests(unittest.TestCase):
    def test_destructor_releases_every_owned_graph_handle(self):
        source = CPP.read_text(encoding="utf-8")
        match = re.search(r"Pipeline::~Pipeline\(\)\s*\{(?P<body>.*?)\n\}\n", source, re.S)
        self.assertIsNotNone(match, "Pipeline destructor must be explicit and auditable")
        body = match.group("body")
        for handle in ("det", "fan", "fan685", "arc", "swap", "lip", "enh",
                       "lpFeat", "lpMotion", "lpGen"):
            self.assertRegex(body, rf"p_->n\.{handle}\b",
                             f"Pipeline destructor omits {handle} graph handle")


if __name__ == "__main__":
    unittest.main()
