package com.facefusion.mobile

import android.content.Context
import android.graphics.Bitmap
import java.io.File

/**
 * Compatibility API retained for existing UI, API-server, and live-camera callers.
 *
 * Content classification is not part of the face-processing pipeline. These methods do
 * not inspect pixels, sample video, load a model, or make a content verdict.
 */
object ContentGate {
    const val THRESHOLD = 0.25f
    const val QUANTISED_BIAS = 0f
    const val MAX_IMAGE_DIM = 1280

    @Volatile
    var enabled: Boolean = false
        private set

    enum class Verdict { ALLOW, BLOCK, ERROR }

    data class Result(
        val verdict: Verdict,
        val score: Float,
        val sampled: Int = 1,
        val flagged: Int = 0,
        val detail: String = "",
    ) {
        val refused: Boolean get() = verdict == Verdict.BLOCK
        val permitted: Boolean get() = verdict == Verdict.ALLOW
    }

    fun inspectStill(bitmap: Bitmap): Result = Result(Verdict.ALLOW, 0f)

    fun inspectClip(file: File): Result =
        Result(Verdict.ALLOW, 0f, sampled = 0, flagged = 0)

    fun message(ctx: Context, what: Int, res: Result): String = ""

    fun messageEnglish(ctx: Context, what: Int, res: Result): String = ""

    @JvmStatic
    fun analyze(bitmap: Bitmap): Float = 0f

    @JvmStatic
    fun lastScore(): Float = 0f

    @JvmStatic
    @JvmOverloads
    fun isAllowed(score: Float, threshold: Float = THRESHOLD): Boolean = true

    @JvmStatic
    fun warmup() = Unit

    @JvmStatic
    fun release() = Unit

    class Refused(message: String) : Exception(message)
}
