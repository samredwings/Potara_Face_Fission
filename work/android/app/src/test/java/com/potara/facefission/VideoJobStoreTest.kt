package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class VideoJobStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private fun sample(): VideoJobRecord = VideoJobRecord(
        id = "550e8400-e29b-41d4-a716-446655440000",
        inputPath = "/private/jobs/input.mp4",
        inputName = "generated clip 🎞.mp4",
        outputPath = "/private/output/final.mp4",
        trimStartUs = 1_250_000L,
        trimEndUs = 91_250_000L,
        segmentDurationUs = 30_000_000L,
        options = SwapOptions(
            swapper = "hyperswap_1b",
            weight = 0.65f,
            maskBlur = 0.2f,
            maskPadding = listOf(1, 2, 3, 4),
            detectorScore = 0.55f,
            landmarkerScore = 0.6f,
            pixelBoost = 2,
            largestOnly = false,
            referenceDistance = 0.28f,
            batchAutoSave = true,
            outputMaxShortEdge = 720,
            trackPeriod = 4,
            faceEnhance = false,
            enhanceBlend = 0.75f,
            lipSync = true,
            lipSyncWeight = 0.4f,
            faceEdit = false,
            swapEnabled = true,
            faceAnimate = false,
            editor = List(14) { it / 20f },
            outputFps = 24,
        ),
        sourcePaths = listOf("/private/jobs/source-0.img", "/private/jobs/source-1.img"),
        activeSourceIndex = 1,
        faceAssignMode = true,
        assignments = listOf(
            VideoJobFaceAssignment(0, -1, List(512) { it / 512f }),
            VideoJobFaceAssignment(1, 1, List(512) { (511 - it) / 512f }),
        ),
        lipIdentities = listOf(List(512) { it / 512f }),
        voicePath = "/private/jobs/voice.m4a",
        voiceName = "voice.m4a",
        voiceTrimStartUs = 2_000_000L,
        voiceTrimEndUs = 42_000_000L,
        state = VideoJobState.PAUSED,
        segments = listOf(
            VideoJobSegment(
                index = 0,
                inputStartUs = 1_250_000L,
                inputEndUs = 31_250_000L,
                path = "/private/jobs/segment-00000.mp4",
                byteCount = 1024L,
                videoSamples = 750,
                audioSamples = 1400,
                sha256 = "a".repeat(64),
            ),
        ),
        framesDone = 750,
        framesTotal = 2250,
        elapsedMs = 98_500L,
        lastError = null,
        createdAtMs = 1_765_000_000_000L,
        updatedAtMs = 1_765_000_098_500L,
    )

    @Test fun newJobsUseFiveSecondPauseCheckpoints() {
        assertEquals(5_000_000L, VideoJobStore.DEFAULT_SEGMENT_US)
    }

    @Test fun roundTripsOptionsAssignmentsSegmentsAndUnicodeNames() {
        val store = VideoJobStore(File(folder.root, "job.json"))
        val expected = sample()

        store.save(expected)

        assertEquals(expected, store.load())
        assertEquals(31_250_000L, store.load()?.committedUntilUs)
        assertEquals(1f / 3f, store.load()?.progress ?: 0f, 0.001f)
    }

    @Test fun publishedGalleryUriSurvivesJobManifestRoundTrip() {
        val store = VideoJobStore(File(folder.root, "job.json"))
        val delivered = sample().copy(
            state = VideoJobState.COMPLETED,
            outputUri = "content://media/external/video/media/42",
        )
        store.save(delivered)
        assertEquals(delivered, store.load())
    }

    @Test fun oldJobManifestWithoutOutputUriRemainsReadable() {
        val store = VideoJobStore(File(folder.root, "job.json"))
        store.save(sample())
        val manifest = File(folder.root, "job.json")
        val json = org.json.JSONObject(manifest.readText()).remove("outputUri")
        manifest.writeText(json.toString())
        assertNull(store.load()?.outputUri)
    }

    @Test fun unknownNewerStateFallsBackToRecoverable() {
        val store = VideoJobStore(File(folder.root, "job.json"))
        store.save(sample())
        val manifest = File(folder.root, "job.json")
        val json = org.json.JSONObject(manifest.readText()).put("state", "FUTURE_STATE")
        manifest.writeText(json.toString())

        assertEquals(VideoJobState.RECOVERABLE, store.load()?.state)
    }

    @Test fun clearRemovesTheAtomicManifest() {
        val store = VideoJobStore(File(folder.root, "job.json"))
        store.save(sample())
        assertNotNull(store.load())

        store.clear()

        assertNull(store.load())
    }

    @Test fun onlyCompletedFailedAndCancelledAreTerminal() {
        assertEquals(
            setOf(VideoJobState.COMPLETED, VideoJobState.DELIVERY_FAILED,
                VideoJobState.FAILED, VideoJobState.CANCELLED),
            VideoJobState.values().filter { it.isTerminal }.toSet(),
        )
        assertEquals(false, VideoJobState.RECOVERABLE.isTerminal)
        assertEquals(true, VideoJobState.PAUSED.keepsRunControls)
    }

    @Test fun jobIdsCannotEscapeThePrivateJobDirectory() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            VideoJobStore.directory(
                org.robolectric.RuntimeEnvironment.getApplication(),
                "../outside",
            )
        }
    }
}
