package com.potara.facefission

/**
 * Thread-safe pause/cancel gate checked at each decoded-frame boundary.
 *
 * Pausing never interrupts a codec call or native inference already in progress. The
 * worker parks before feeding the next frame and resumes with the same decoder/encoder
 * state. Cancellation wakes a parked worker so it can drain and finalize its partial MP4.
 */
class BatchRunControl {
    private val monitor = Object()
    @Volatile private var paused = false
    @Volatile private var cancelled = false

    val isPaused: Boolean get() = paused
    val isCancelled: Boolean get() = cancelled

    fun pause() {
        synchronized(monitor) { if (!cancelled) paused = true }
    }

    fun resume() {
        synchronized(monitor) {
            paused = false
            monitor.notifyAll()
        }
    }

    fun cancel() {
        synchronized(monitor) {
            cancelled = true
            paused = false
            monitor.notifyAll()
        }
    }

    fun awaitFrame(): Boolean = synchronized(monitor) {
        while (paused && !cancelled) {
            try {
                monitor.wait()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return@synchronized false
            }
        }
        !cancelled
    }

    fun reset() {
        synchronized(monitor) {
            paused = false
            cancelled = false
            monitor.notifyAll()
        }
    }
}
