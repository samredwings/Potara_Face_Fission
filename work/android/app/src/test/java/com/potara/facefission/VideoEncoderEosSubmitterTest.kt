package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoEncoderEosSubmitterTest {
    @Test fun retriesUntilInputIsAvailableAndDrainsOutputBetweenAttempts() {
        val order = mutableListOf<String>()
        val available = ArrayDeque(listOf(-1, -1, 7))

        VideoEncoderEosSubmitter.submit(
            dequeueInputBuffer = {
                order += "dequeue"
                available.removeFirst()
            },
            queueEndOfStream = { index -> order += "queue:$index" },
            drainOutput = { order += "drain" },
            nowNs = { 0L },
            sleepMs = {},
        )

        assertEquals(
            listOf("dequeue", "drain", "dequeue", "drain", "dequeue", "queue:7"),
            order,
        )
    }

    @Test fun cancellationWhileWaitingDoesNotQueueEndOfStream() {
        var cancelled = false
        var queued = false
        var drained = 0

        assertThrows(VideoSwapCancelledException::class.java) {
            VideoEncoderEosSubmitter.submit(
                dequeueInputBuffer = { -1 },
                queueEndOfStream = { queued = true },
                drainOutput = { drained++; cancelled = true },
                isCancelled = { cancelled },
                nowNs = { 0L },
                sleepMs = {},
            )
        }

        assertFalse(queued)
        assertEquals(1, drained)
    }

    @Test fun timeoutFailsInsteadOfWaitingForeverForAnInputBuffer() {
        var now = 0L
        var attempts = 0

        val error = assertThrows(IllegalStateException::class.java) {
            VideoEncoderEosSubmitter.submit(
                dequeueInputBuffer = { attempts++; -1 },
                queueEndOfStream = { throw AssertionError("EOS must not be queued") },
                drainOutput = {},
                timeoutMs = 25L,
                nowNs = { now },
                sleepMs = { now += it * 1_000_000L },
            )
        }

        assertTrue(error.message.orEmpty().contains("could not queue end-of-stream"))
        assertEquals(5, attempts)
    }

    @Test fun submitsEosOnlyOnceWhenTheFirstInputBufferIsAvailable() {
        var queued = 0
        var drained = 0

        VideoEncoderEosSubmitter.submit(
            dequeueInputBuffer = { 4 },
            queueEndOfStream = { assertEquals(4, it); queued++ },
            drainOutput = { drained++ },
            nowNs = { 0L },
            sleepMs = {},
        )

        assertEquals(1, queued)
        assertEquals(0, drained)
    }
}
