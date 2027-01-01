package com.potara.facefission

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class EncoderFeedTest {
    @Test fun oddFrameDropsOnlyIncompleteRightAndBottomEdges() {
        val source = ByteArray(3 * 3 * 3) { it.toByte() }
        val cropped = cropBgrToEven(source, 3, 3)
        val expected = ByteArray(2 * 2 * 3)
        for (y in 0 until 2) System.arraycopy(source, y * 9, expected, y * 6, 6)
        assertArrayEquals(expected, cropped)
    }

    @Test fun alreadyEvenFrameIsNotCopied() {
        val source = ByteArray(4 * 2 * 3)
        assertSame(source, cropBgrToEven(source, 4, 2))
    }

    @Test fun codecAlignmentOneIsRaisedToEvenForI420() {
        assertEquals(2, yuv420Alignment(1))
        assertEquals(16, yuv420Alignment(16))
        assertEquals(6, yuv420Alignment(3))
        assertEquals(8, alignDownTo420(9, 1)) // 9 floors to the nearest even dimension.
        assertEquals(12, alignDownTo420(14, 3))
    }

    @Test fun invalidBufferAndTooSmallOddFrameAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { cropBgrToEven(ByteArray(1), 3, 3) }
        assertThrows(IllegalArgumentException::class.java) { cropBgrToEven(ByteArray(3), 1, 1) }
    }

    @Test fun inputImageIsClosedBeforeItsCodecBufferIsQueued() {
        val events = mutableListOf<String>()
        val image = InputImageProbe(events)

        val written = withClosedInputImage(image) {
            events += "write"
            true
        }
        if (written) events += "queue"

        assertEquals(listOf("write", "close", "queue"), events)
    }

    @Test fun inputImageIsClosedWhenPlaneWritingThrows() {
        val events = mutableListOf<String>()
        val image = InputImageProbe(events)

        val error = assertThrows(IllegalStateException::class.java) {
            withClosedInputImage(image) {
                error("plane write failed")
            }
        }

        assertEquals("plane write failed", error.message)
        assertEquals(listOf("close"), events)
    }

    @Test fun absentInputImageSkipsImageWritingAndAllowsBufferFallback() {
        var writes = 0
        val written = withClosedInputImage<InputImageProbe>(null) {
            writes++
            true
        }

        assertFalse(written)
        assertEquals(0, writes)
    }

    private class InputImageProbe(
        private val events: MutableList<String>,
    ) : AutoCloseable {
        override fun close() {
            events += "close"
        }
    }
}
