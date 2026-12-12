import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[3]
FFPIPE = ROOT / "work/android/app/src/main/cpp/ffpipe.cpp"


class PersonAssignmentDiagnosticsTests(unittest.TestCase):
    def test_partial_analysis_error_is_not_relabelled_as_detector_miss(self):
        source = FFPIPE.read_text(encoding="utf-8")
        start = source.index("bool Pipeline::setFaceSourceAt(")
        end = source.index("bool Pipeline::restoreFaceAssignment(", start)
        body = source[start:end]

        # analyse() reports FAN/ArcFace failures through err_. If it returns a partial
        # list without the selected person, keep that reason for JNI/bug reports.
        self.assertIn('if (err_.empty()) err_ = "no face at selected point";', body)
        self.assertLess(body.index("auto faces = analyse("), body.index("if (!chosen)"))
        self.assertIn("return false;", body[body.index("if (!chosen)"): ])


if __name__ == "__main__":
    unittest.main()
