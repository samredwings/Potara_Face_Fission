package com.potara.facefission

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoJobCancellationTest {
    @Test fun cancellationAfterInspectionDeletesTheUncommittedSegment() {
        val directory = Files.createTempDirectory("potara-cancel-").toFile()
        try {
            val partial = File(directory, "segment-00001.partial.mp4").apply {
                writeBytes(byteArrayOf(1, 2, 3))
            }

            val aborted = VideoJobCancellation.discardIfCancelled(partial) { true }

            assertTrue(aborted)
            assertFalse(partial.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun anActiveJobKeepsTheSegmentForCommit() {
        val directory = Files.createTempDirectory("potara-active-").toFile()
        try {
            val partial = File(directory, "segment-00001.partial.mp4").apply {
                writeBytes(byteArrayOf(1, 2, 3))
            }

            val aborted = VideoJobCancellation.discardIfCancelled(partial) { false }

            assertFalse(aborted)
            assertTrue(partial.isFile)
        } finally {
            directory.deleteRecursively()
        }
    }
}
