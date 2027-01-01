# Batch checkpoint contract; behavioral round-trip coverage lives in BatchJobStoreTest.kt.
from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/potara/facefission"


class BatchJobPersistenceTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.main = (JAVA / "MainActivity.kt").read_text(encoding="utf-8")
        cls.store = JAVA / "BatchJobStore.kt"

    def test_batch_manifest_store_is_atomic_and_versioned(self):
        self.assertTrue(self.store.is_file(), "batch job manifest store is missing")
        source = self.store.read_text(encoding="utf-8")
        self.assertIn("AtomicFile", source)
        self.assertIn('"version"', source)
        self.assertIn("finishWrite", source)
        self.assertIn("failWrite", source)

    def test_batch_queue_restores_before_orphan_output_sweep(self):
        restore = self.main.index("restoreBatchJob()")
        sweep = self.main.index("sweepOrphanedOutputs()")
        self.assertLess(restore, sweep)
        self.assertIn("takePersistableUriPermission", self.main)
        self.assertIn("targetInputUri", self.main)
        self.assertIn("voiceStorageFile()", self.main)
        self.assertIn("voiceTrimStartMs", self.main)
        self.assertIn("selectedSourceUri", self.main)

    def test_orphan_sweep_keeps_outputs_referenced_by_restored_jobs(self):
        start = self.main.index("private fun sweepOrphanedOutputs()")
        end = self.main.index("private fun clearTarget()", start)
        sweep = self.main[start:end]
        self.assertIn("batchQueue", sweep)
        self.assertIn("referenced", sweep)

    def test_run_batch_keeps_finalized_clips_and_skips_them_on_resume(self):
        start = self.main.index("private fun runBatch()")
        end = self.main.index("private fun batchThumb(f: File)", start)
        run = self.main[start:end]
        self.assertIn("it.state == BatchState.Done", run)
        self.assertIn("item.state == BatchState.Done", run)
        self.assertIn("persistBatchJob()", run)
        before_checkpoint = run[:run.index("val completedBeforeRun")]
        self.assertNotIn("discardOutput()", before_checkpoint)

    def test_interrupted_running_clip_returns_to_waiting_state(self):
        start = self.main.index("private fun restoreBatchJob()")
        end = self.main.index("private fun batchThumb(f: File)", start)
        restore = self.main[start:end]
        self.assertIn("BatchState.Running", restore)
        self.assertIn("BatchState.Waiting", restore)

    def test_batch_work_is_owned_by_service_and_not_activity_scope(self):
        service = (JAVA / "BatchService.kt").read_text(encoding="utf-8")
        run_start = self.main.index("private fun runBatch()")
        run_end = self.main.index("private fun batchThumb(f: File)", run_start)
        run = self.main[run_start:run_end]
        self.assertIn("CoroutineScope(SupervisorJob() + Dispatchers.IO)", service)
        self.assertIn("BatchService.start(this) {", run)
        self.assertNotIn("lifecycleScope.launch", run)
        self.assertNotIn("BatchStatus.end()", run)

    def test_frame_progress_is_persisted_and_pause_gate_is_checked_per_frame(self):
        video = (JAVA / "VideoSwapper.kt").read_text(encoding="utf-8")
        self.assertIn("framesDone = item.framesDone", self.main)
        self.assertIn("awaitFrame()", video)
        self.assertIn("BatchStatus.awaitFrame()", self.main)

    def test_activity_restore_does_not_mutate_native_pipeline_owned_by_batch_service(self):
        start = self.main.index("private fun restoreBatchJob()")
        end = self.main.index("private fun batchThumb(f: File)", start)
        restore = self.main[start:end]
        self.assertIn("preserveNativeState = BatchStatus.running", restore)
        self.assertIn("if (!preserveNativeState)", self.main)
        self.assertIn("target_restore.mp4", self.main)
        self.assertIn("batchPreviewDeferred", self.main)
        self.assertIn("preserveLipSelection = true", restore)
        self.assertIn("lipIdentities = restoredLipPairs", restore)
        self.assertIn("swapPersonAssignments = restoredAssignments.associate", restore)
        self.assertIn("restoreSwapAssignments()", self.main)


if __name__ == "__main__":
    unittest.main()
