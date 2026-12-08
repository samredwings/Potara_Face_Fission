"""Regression checks for complete native pipeline graph ownership."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "app/src/main/cpp/ffpipe.cpp"


class PipelineLifecycleTests(unittest.TestCase):
    def test_impl_releases_every_owned_graph_handle(self):
        source = CPP.read_text(encoding="utf-8")
        impl = re.search(r"struct Pipeline::Impl\\s*\\{(?P<body>.*?)\\n\\};\\n\\nPipeline::Pipeline", source, re.S)
        self.assertIsNotNone(impl, "Pipeline::Impl ownership boundary must remain explicit")
        destructor = re.search(r"~Impl\\(\\)\\s*\\{(?P<body>.*?)\\n  \\}", impl.group("body"), re.S)
        self.assertIsNotNone(destructor, "Impl must own graph handles through RAII")
        body = destructor.group("body")
        for handle in ("det", "fan", "fan685", "arc", "swap", "lip", "enh",
                       "lpFeat", "lpMotion", "lpGen"):
            self.assertRegex(body, rf"n\\.{handle}\\b",
                             f"Impl destructor omits {handle} graph handle")

    def test_reinitialization_releases_old_impl_and_outer_destructor_is_defaulted(self):
        source = CPP.read_text(encoding="utf-8")
        init = re.search(r"bool Pipeline::init\\(.*?(?=\\n(?:bool|void|int|const|std::).*Pipeline::|\\Z)", source, re.S)
        self.assertIsNotNone(init, "Pipeline::init implementation must remain discoverable")
        self.assertIn("p_.reset(new Impl());", init.group(0))
        self.assertRegex(source, r"Pipeline::~Pipeline\\(\\)\\s*=\\s*default;")


if __name__ == "__main__":
    unittest.main()
