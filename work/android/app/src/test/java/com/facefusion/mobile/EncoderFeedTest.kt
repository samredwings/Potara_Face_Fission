package com.facefusion.mobile

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
}
