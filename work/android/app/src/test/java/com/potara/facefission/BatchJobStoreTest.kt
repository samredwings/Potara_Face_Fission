package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BatchJobStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun roundTripsEveryQueueFieldAndUnicodeNames() {
        val store = BatchJobStore(temporaryFolder.newFile("batch-job.json"))
        val expected = BatchJobSnapshot(
            targetUri = "content://provider/tree/video%20one",
            targetName = "First target 🎬",
            items = listOf(
                BatchJobItemRecord(
                    uri = "content://provider/tree/video%20one",
                    name = "First target 🎬",
                    state = "Done",
                    outputPath = "/app/files/swapped_001.mp4",
                    savedUri = "content://media/external/video/1",
                    framesDone = 240,
                    framesTotal = 900,
                ),
                BatchJobItemRecord(
                    uri = "content://provider/tree/video%20two",
                    name = "Second \"take\"",
                    state = "Running",
                    detail = "processing",
                ),
            ),
            updatedAtMs = 1_765_000_000_000L,
            voicePath = "/app/files/voices/voice.audio",
            voiceName = "voice-note.m4a",
            voiceDurationMs = 12_500L,
            voiceTrimStartMs = 1_250f,
            voiceTrimEndMs = 10_750f,
            selectedSourceUri = "file:///app/files/sources/source-face.img",
            lipBoxes = listOf(listOf(0.1f, 0.2f, 0.7f, 0.9f)),
            lipIdentities = listOf(List(512) { it / 512f }),
            swapAssignMode = true,
            swapAssignments = listOf(
                BatchSwapAssignmentRecord(
                    personIndex = 2,
                    sourceSlot = -1,
                    identity = List(512) { (511 - it) / 512f },
                ),
                BatchSwapAssignmentRecord(
                    personIndex = 3,
                    sourceSlot = 1,
                    identity = List(512) { it / 512f },
                    sourceUri = "file:///app/files/sources/second-face.img",
                ),
            ),
        )

        store.save(expected)

        assertEquals(expected, store.load())
    }

    @Test fun replacingManifestLeavesOnlyTheLatestCommittedSnapshot() {
        val store = BatchJobStore(temporaryFolder.newFile("batch-job.json"))
        val first = BatchJobSnapshot("file:///one.mp4", "one", emptyList())
        val second = BatchJobSnapshot(
            "file:///two.mp4", "two",
            listOf(BatchJobItemRecord("file:///two.mp4", "two", "Waiting")),
        )

        store.save(first)
        store.save(second)

        assertEquals(second, store.load())
        store.clear()
        assertNull(store.load())
    }
}
