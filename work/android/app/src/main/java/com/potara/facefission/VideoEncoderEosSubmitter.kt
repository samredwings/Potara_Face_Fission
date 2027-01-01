package com.potara.facefission

/**
 * Submits the encoder input EOS without assuming an input slot is immediately available.
 *
 * A full codec can have every input slot outstanding while encoded output is waiting to be
 * drained. Callers must drain output between failed input-buffer polls; otherwise EOS is
 * silently lost and the caller can wait forever for an output EOS that was never requested.
 */
internal object VideoEncoderEosSubmitter {
    const val DEFAULT_TIMEOUT_MS = 15_000L
    private const val RETRY_DELAY_MS = 5L

    fun submit(
        dequeueInputBuffer: () -> Int,
        queueEndOfStream: (inputIndex: Int) -> Unit,
        drainOutput: () -> Unit,
        isCancelled: () -> Boolean = { false },
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        nowNs: () -> Long = System::nanoTime,
        sleepMs: (Long) -> Unit = { Thread.sleep(it) },
        onWaitingMs: (Long) -> Unit = {},
    ) {
        require(timeoutMs > 0L) { "EOS input timeout must be positive" }
        val timeoutNs = timeoutMs * 1_000_000L
        val startedNs = nowNs()

        while (true) {
            if (isCancelled()) throw VideoSwapCancelledException()
            val elapsedBeforePoll = (nowNs() - startedNs).coerceAtLeast(0L)
            if (elapsedBeforePoll >= timeoutNs) {
                error("video encoder could not queue end-of-stream input within ${timeoutMs}ms")
            }

            val inputIndex = dequeueInputBuffer()
            if (inputIndex >= 0) {
                if (isCancelled()) throw VideoSwapCancelledException()
                queueEndOfStream(inputIndex)
                return
            }

            // Free output buffers before asking for another input slot. This is required
            // for codecs that only recycle input capacity after their output is released.
            drainOutput()
            if (isCancelled()) throw VideoSwapCancelledException()

            val elapsedMs = ((nowNs() - startedNs).coerceAtLeast(0L)) / 1_000_000L
            if (elapsedMs * 1_000_000L >= timeoutNs) {
                error("video encoder could not queue end-of-stream input within ${timeoutMs}ms")
            }
            onWaitingMs(elapsedMs)
            if (RETRY_DELAY_MS > 0L) sleepMs(RETRY_DELAY_MS)
        }
    }
}
