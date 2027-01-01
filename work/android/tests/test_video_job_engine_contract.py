from pathlib import Path
import re
import unittest


ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/potara/facefission"
CPP = ROOT / "app/src/main/cpp"
MANIFEST = ROOT / "app/src/main/AndroidManifest.xml"


class VideoJobEngineContractTests(unittest.TestCase):
    def setUp(self):
        self.store = (JAVA / "VideoJobStore.kt").read_text()
        self.service = (JAVA / "VideoJobService.kt").read_text()
        self.agent = (JAVA / "VideoJobAgent.kt").read_text()
        self.gallery = (JAVA / "GallerySaver.kt").read_text()
        self.runner = (JAVA / "VideoJobRunner.kt").read_text()
        self.assembler = (JAVA / "VideoSegmentAssembler.kt").read_text()
        self.swapper = (JAVA / "VideoSwapper.kt").read_text()
        self.audio = (JAVA / "AudioDecoder.kt").read_text()
        self.activity = (JAVA / "MainActivity.kt").read_text()
        self.screen = (JAVA / "ui/SwapScreen.kt").read_text()
        self.manifest = MANIFEST.read_text()

    def test_video_job_frame_estimate_uses_the_same_media_format_rate_as_the_swapper(self):
        self.assertIn("private fun videoInputFps(file: File)", self.runner)
        self.assertIn("MediaExtractor()", self.runner)
        self.assertIn("MediaFormat.KEY_FRAME_RATE", self.runner)
        self.assertIn("VideoFrameRate.outputFps", self.runner)
        self.assertIn("VideoFrameRate.estimatedFrames", self.runner)
        self.assertNotIn("METADATA_KEY_CAPTURE_FRAMERATE", self.runner)
        self.assertIn("VideoFrameRate.inputFps", self.swapper)
        self.assertIn("VideoFrameRate.outputFps", self.swapper)
        self.assertIn("VideoFrameRate.estimatedFrames", self.swapper)

    def test_manifest_declares_media_processing_service_and_permission(self):
        self.assertIn("android.permission.FOREGROUND_SERVICE_MEDIA_PROCESSING", self.manifest)
        self.assertIn('android:name=".VideoJobService"', self.manifest)
        self.assertIn('android:foregroundServiceType="mediaProcessing|dataSync"', self.manifest)

    def test_job_manifest_is_atomic_versioned_and_checks_job_id(self):
        self.assertIn("AtomicFile(manifest)", self.store)
        self.assertIn("atomic.startWrite()", self.store)
        self.assertIn("stream.fd.sync()", self.store)
        self.assertIn("atomic.openRead()", self.store)
        self.assertIn('put("version", VERSION)', self.store)
        self.assertIn('Regex("[0-9a-f]{8}-', self.store)
        for field in ("inputStartUs", "inputEndUs", "byteCount", "videoSamples",
                      "audioSamples", "sha256"):
            self.assertIn(f'put("{field}"', self.store)

    def test_service_is_job_id_driven_and_has_no_activity_capturing_closure(self):
        self.assertIn("getStringExtra(EXTRA_JOB_ID)", self.service)
        self.assertIn("VideoJobAgent.run(", self.service)
        self.assertIn("VideoJobRunner.run(", self.agent)
        self.assertIn("GallerySaver.saveJobOutput(", self.agent)
        self.assertIn("ACTION_RETRY_DELIVERY", self.service)
        self.assertIn("VideoJobAgent.retryDelivery(applicationContext, preparing, saveRecord)", self.service)
        self.assertIn("applicationContext", self.service)
        self.assertIn("CoroutineScope(SupervisorJob() + Dispatchers.IO)", self.service)
        self.assertNotIn("MainActivity.", self.service)
        self.assertNotIn("lifecycleScope", self.service)
        self.assertNotIn("pendingWork", self.service)

    def test_background_job_uses_shorter_checkpoints_and_logs_memory(self):
        self.assertIn("DEFAULT_SEGMENT_US = 5_000_000L", self.store)
        self.assertIn("checkpointDurationUs = minOf(record.segmentDurationUs, VideoJobStore.DEFAULT_SEGMENT_US)", self.runner)
        self.assertIn("cursor + checkpointDurationUs", self.runner)
        self.assertIn("BugReport.memorySnapshot(context)", self.runner)
        self.assertIn("NativePipe.stageMillis()", self.runner)
        self.assertIn("now - lastDiagnosticAt >= 10_000L", self.runner)
        self.assertIn("PREVIEW_WIDTH = 320", self.runner)
        self.assertIn("else 1_000L", self.runner)
        self.assertIn("BugReport.memorySnapshot(applicationContext)", self.service)

    def test_service_handles_media_processing_timeout_and_all_terminal_notifications(self):
        self.assertIn("FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING", self.service)
        self.assertIn("override fun onTimeout(startId: Int, fgsType: Int)", self.service)
        self.assertIn("publishPaused(id)", self.service)
        self.assertIn("terminal(true", self.service)
        self.assertIn("terminal(false", self.service)
        self.assertIn("CancellationException", self.service)
        for state in ("PAUSE_REQUESTED", "PAUSED", "CANCEL_REQUESTED", "CANCELLED",
                      "RECOVERABLE", "DELIVERING", "DELIVERY_FAILED", "COMPLETED", "FAILED"):
            self.assertIn("VideoJobState." + state, self.service)

    def test_native_pipeline_ownership_is_released_by_runner_finally(self):
        self.assertIn('PipeGuard.acquire("video-job"', self.runner)
        self.assertIn("NativePipe.init(", self.runner)
        finally_block = self.runner.split("} finally {", 1)[1]
        self.assertIn("NativePipe.setTrackPeriod(0)", finally_block)
        self.assertIn("NativePipe.release()", finally_block)
        self.assertIn("PipeGuard.release()", finally_block)

    def test_resume_starts_at_the_committed_boundary_with_half_open_segment_ranges(self):
        self.assertIn("var cursor = record.committedUntilUs", self.runner)
        self.assertIn("trimEndExclusive = true", self.runner)
        self.assertIn("pts >= trimEndUs", self.swapper)
        self.assertIn("pts < trimEndUs", self.swapper)
        self.assertIn("pts >= trimEndUs", self.audio)
        self.assertIn("outputPts < trimEndUs", self.audio)
        self.assertIn("VideoJobControl.isPauseRequested()", self.runner)
        self.assertIn("state = VideoJobState.PAUSED", self.runner)

    def test_segment_is_validated_synced_renamed_and_hashed_before_manifest_commit(self):
        check = self.runner.index("VideoSegmentAssembler.inspect(partial)")
        sync_partial = self.runner.index('RandomAccessFile(partial, "rw").use { it.fd.sync() }')
        rename = self.runner.index("partial.renameTo(committedFile)")
        sync_committed = self.runner.index('RandomAccessFile(committedFile, "rw").use { it.fd.sync() }')
        digest = self.runner.index("VideoSegmentAssembler.sha256(committedFile)")
        commit = self.runner.index("onRecord(record)", digest)
        self.assertLess(sync_partial, check)
        self.assertLess(check, rename)
        self.assertLess(rename, sync_committed)
        self.assertLess(sync_committed, digest)
        self.assertLess(digest, commit)
        self.assertIn("VideoSegmentAssembler.sha256(file)", self.runner)

    def test_segment_assembler_checks_sha_formats_samples_timestamps_and_cancellation(self):
        self.assertIn("sha256(file) == segment.sha256", self.assembler)
        self.assertIn("sameFormat(first.videoFormat", self.assembler)
        self.assertIn("pts > lastVideoPts", self.assembler)
        self.assertIn("pts > lastAudioPts", self.assembler)
        self.assertIn("sampleSize <= MAX_SAMPLE_BYTES", self.assembler)
        self.assertIn("isCancelled()", self.assembler)

    def test_preview_copies_original_before_native_mutation_and_publishes_only_after_encoder_accepts(self):
        copy_original = self.swapper.index("val originalForPreview = if (capturePair) bgr.copyOf()")
        native = self.swapper.index("NativePipe.processFrameAt(bgr")
        encode = self.swapper.index("val encoded = feedEncoder(")
        publish = self.swapper.index("onFramePair?.invoke(originalForPreview")
        self.assertLess(copy_original, native)
        self.assertLess(native, encode)
        self.assertLess(encode, publish)
        self.assertIn("pts - trimStartUs", self.swapper)
        self.assertIn("ptsUs = cursor + ptsUs", self.runner)
        self.assertIn("VideoJobRuntime.preview?.original", self.activity)
        self.assertIn("VideoJobRuntime.preview?.swapped", self.activity)

    def test_main_routes_single_video_to_job_service_but_preserves_batch_and_portrait_paths(self):
        swap_action = self.activity.split("onSwap = {", 1)[1].split(
            "batch = batchQueue,", 1
        )[0]

        # Processing starts only inside the explicit permission acknowledgement.
        self.assertIn("runWithProcessingConsent {", swap_action)
        # Preserve each distinct action path while keeping the original priority:
        # still-image swap, portrait/video generation, batch, then single durable job.
        self.assertIn("refreshSwapped(force = true, performSwap = true)", swap_action)
        self.assertIn("photoMakesVideo", swap_action)
        self.assertIn("runPortrait()", swap_action)
        self.assertIn("batchQueue.size > 1", swap_action)
        self.assertIn("runBatch()", swap_action)
        self.assertIn("startDurableVideoJob()", swap_action)
        self.assertLess(
            swap_action.index("refreshSwapped(force = true, performSwap = true)"),
            swap_action.index("runPortrait()"),
        )
        self.assertLess(swap_action.index("runPortrait()"), swap_action.index("runBatch()"))
        self.assertLess(swap_action.index("runBatch()"), swap_action.index("startDurableVideoJob()"))

        self.assertIn("VideoJobAgent.enqueue(this@MainActivity, record)", self.activity)
        self.assertIn("VideoJobService.pause(this, id)", self.activity)
        self.assertIn("VideoJobService.resume(this, id)", self.activity)
        self.assertIn("VideoJobService.cancel(this, id)", self.activity)

    def test_workflow_agent_owns_job_creation_render_validation_delivery_and_retry(self):
        self.assertIn("VideoJobAgent.enqueue(this@MainActivity, record)", self.activity)
        self.assertIn("fun enqueue(context: Context, record: VideoJobRecord)", self.agent)
        self.assertIn("state = VideoJobState.QUEUED", self.agent)
        self.assertIn("VideoJobRunner.run(", self.agent)
        self.assertIn("VideoSegmentAssembler.inspect(output)", self.agent)
        self.assertIn("GallerySaver.saveJobOutput(", self.agent)
        self.assertIn("outputUri = uri.toString()", self.agent)
        self.assertIn("VideoJobAgent.retryDelivery(", self.service)
        self.assertIn("fun saveJobOutput(", self.gallery)
        self.assertIn('jobId.matches(Regex("[0-9a-f]{8}-', self.gallery)
        self.assertIn("val name = \"$base-potara-$jobId.mp4\"", self.gallery)
        self.assertIn("copied == file.length()", self.gallery)
        self.assertIn("MediaStore could not publish the completed video", self.gallery)
        self.assertIn("VideoJobState.DELIVERY_FAILED", self.agent)
        self.assertIn("VideoJobService.retryDelivery", self.activity)

    def test_video_job_manifest_persists_the_published_media_uri(self):
        self.assertIn('put("outputUri", r.outputUri ?: JSONObject.NULL)', self.store)
        self.assertIn('outputUri = o.optNullableString("outputUri")', self.store)
        self.assertIn("FINALIZING, DELIVERING, DELIVERY_FAILED", self.store)
        self.assertIn('put("state", r.state.name)', self.store)
        self.assertIn("VideoJobState.DELIVERING", self.agent)
        self.assertIn("VideoJobState.DELIVERY_FAILED", self.agent)

    def test_swap_screen_exposes_durable_pause_resume_and_recovery_actions(self):
        self.assertIn("videoJobActive: Boolean", self.screen)
        self.assertIn("videoJobPaused: Boolean", self.screen)
        self.assertIn("videoJobRecoverable: Boolean", self.screen)
        self.assertIn("onPauseVideoJob: () -> Unit", self.screen)
        self.assertIn("onResumeVideoJob: () -> Unit", self.screen)
        self.assertIn("if (videoJobRecoverable) onResumeVideoJob", self.screen)
        self.assertIn("videoJobDelivering: Boolean", self.screen)
        self.assertIn("Saving to Gallery…", self.screen)
        self.assertIn("VideoJobState.DELIVERING ->", self.activity)
        self.assertIn("VideoJobState.DELIVERY_FAILED ->", self.activity)


if __name__ == "__main__":
    unittest.main()
