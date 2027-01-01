package com.potara.facefission

/** Keeps displayed job progress and the encoder's frame count on one FPS policy. */
internal object VideoFrameRate {
    private const val DEFAULT_INPUT_FPS = 30

    fun inputFps(mediaFormatFrameRate: Int?): Int =
        mediaFormatFrameRate?.takeIf { it > 0 } ?: DEFAULT_INPUT_FPS

    fun outputFps(requestedOutputFps: Int, inputFps: Int): Int =
        if (requestedOutputFps in 1..inputFps) requestedOutputFps else inputFps

    /** Mirrors VideoSwapper's historical frame-total truncation exactly. */
    fun estimatedFrames(spanUs: Long, fps: Int): Int {
        require(spanUs >= 0L) { "video span cannot be negative" }
        require(fps > 0) { "video frame rate must be positive" }
        return ((spanUs / 1_000_000.0) * fps).toInt().coerceAtLeast(1)
    }
}
