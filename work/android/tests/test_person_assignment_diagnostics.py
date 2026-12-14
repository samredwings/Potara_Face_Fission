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

    def test_swap_person_assignment_serializes_native_pipeline_access(self):
        source = (ROOT / "work/android/app/src/main/java/com/facefusion/mobile/MainActivity.kt").read_text(encoding="utf-8")
        start = source.index("private fun assignSwapPerson(")
        end = source.index("\n    /** Tap a face in the row", start)
        body = source[start:end]

        # assignFaceAt touches the process-global native pipeline. It must not race a
        # preview/API re-init, which can temporarily leave zero source slots registered.
        self.assertIn('PipeGuard.acquire("swap-assign", 4000)', body)
        self.assertIn("PipeGuard.uninterrupted(lastPipeSeq)", body)
        self.assertIn("previews.invalidate()", body)
        self.assertIn("lastPipeSeq = PipeGuard.sequence", body)
        self.assertIn("finally { PipeGuard.release() }", body)
        self.assertLess(body.index("PipeGuard.acquire("), body.index("NativePipe.assignFaceAt("))


if __name__ == "__main__":
    unittest.main()
