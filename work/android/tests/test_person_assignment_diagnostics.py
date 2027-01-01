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
        source = (ROOT / "work/android/app/src/main/java/com/potara/facefission/MainActivity.kt").read_text(encoding="utf-8")
        start = source.index("private fun assignSwapPerson(")
        end = source.index("\n    private fun selectSwapPerson(", start)
        body = source[start:end]

        # Identity extraction and restore touch the process-global native pipeline. They
        # must not race a preview/API re-init, which can leave zero source slots registered.
        self.assertIn('PipeGuard.acquire("swap-assign", 4000)', body)
        self.assertIn("PipeGuard.uninterrupted(lastPipeSeq)", body)
        self.assertIn("previewOptionsChanged()", body)
        self.assertIn("NativePipe.sourceSlotCount()", body)
        self.assertIn("lastPipeSeq = PipeGuard.sequence", body)
        self.assertIn("PipeGuard.release()", body)
        self.assertIn("} finally {", body)
        self.assertLess(body.index("PipeGuard.acquire("), body.index("NativePipe.analyseFaceIdentities("))
        self.assertIn("NativePipe.restoreFaceAssignment(", body)
        self.assertIn("swapPersonIdentityCache", body)
        self.assertNotIn("NativePipe.assignFaceAt(", body)
        self.assertIn("sourceListRevision", body)
        self.assertIn("NativePipe.sourceSlotCount()", body)
        self.assertIn("currentUris == sourceUris", body)
        self.assertIn("sourceListRevision == sourceRevision", body)

    def test_native_source_count_is_checked_before_assigning(self):
        kotlin = (ROOT / "work/android/app/src/main/java/com/potara/facefission/NativePipe.kt").read_text(encoding="utf-8")
        preview = (ROOT / "work/android/app/src/main/java/com/potara/facefission/PreviewEngine.kt").read_text(encoding="utf-8")
        header = (ROOT / "work/android/app/src/main/cpp/ffpipe.h").read_text(encoding="utf-8")
        cpp = FFPIPE.read_text(encoding="utf-8")
        jni = (ROOT / "work/android/app/src/main/cpp/ffjni.cpp").read_text(encoding="utf-8")
        self.assertIn("external fun sourceSlotCount(): Int", kotlin)
        self.assertIn("NativePipe.sourceSlotCount() == slots.size", preview)
        self.assertIn("int sourceSlotCount() const;", header)
        self.assertIn("Pipeline::sourceSlotCount() const", cpp)
        self.assertIn("NativePipe_sourceSlotCount", jni)

    def test_source_list_mutations_advance_assignment_generation(self):
        source = (ROOT / "work/android/app/src/main/java/com/potara/facefission/MainActivity.kt").read_text(encoding="utf-8")
        self.assertIn("@Volatile private var sourceListRevision = 0", source)
        self.assertEqual(source.count("sourceListRevision++"), 4)

    def test_swap_face_detection_serializes_shared_native_pipeline_access(self):
        source = (ROOT / "work/android/app/src/main/java/com/potara/facefission/MainActivity.kt").read_text(encoding="utf-8")
        start = source.index("LaunchedEffect(originalFrame, showFaceBoxes, swapAssignMode, previewWarm,")
        end = source.index("\n                LaunchedEffect(sourceUri, targetVersion", start)
        body = source[start:end]

        # The face-list detector uses the same global g_pipe as preview and API jobs.
        # An unguarded YOLO pass can observe another job's pipeline or race its teardown.
        self.assertIn('PipeGuard.acquire("swap-face-detect", 4000)', body)
        self.assertIn("PipeGuard.uninterrupted(lastPipeSeq)", body)
        self.assertIn("PipeGuard.release()", body)
        self.assertIn("} finally {", body)
        self.assertLess(body.index("PipeGuard.acquire("), body.index("NativePipe.detectFaces("))


    def test_swap_mode_toggle_restores_skip_unassigned_semantics(self):
        source = (ROOT / "work/android/app/src/main/java/com/potara/facefission/MainActivity.kt").read_text(encoding="utf-8")
        toggle = source.split("private fun toggleSwapAssign()", 1)[1].split(
            "private fun clearSwapAssignments()", 1
        )[0]
        self.assertLess(
            toggle.index("NativePipe.setFaceAssignEnabled(swapAssignMode)"),
            toggle.index("NativePipe.setFaceAssignUnassignedSkip(swapAssignMode)"),
        )
        register = source.split("private fun registerSources(", 1)[1].split(
            "private fun resetSwapAssign()", 1
        )[0]
        self.assertIn("NativePipe.setFaceAssignUnassignedSkip(swapAssignMode)", register)

    def test_video_swap_completion_rewarms_preview_and_face_detection(self):
        source = (ROOT / "work/android/app/src/main/java/com/potara/facefission/MainActivity.kt").read_text(encoding="utf-8")
        start = source.index("LaunchedEffect(sourceUri, targetVersion, modelsMissing, opts.swapsFace")
        end = source.index("\n                AppScaffold(", start)
        body = source[start:end]

        # runSwap calls refreshSwapped while busy is still true, so that call is
        # intentionally refused. The effect must run again when busy becomes false,
        # otherwise previewWarm stays false and the face detector remains gated forever.
        self.assertIn("busy)", body.split("{", 1)[0])
        self.assertIn("&& !busy)", body)
        self.assertIn("refreshSwapped(force = true)", body)


if __name__ == "__main__":
    unittest.main()
