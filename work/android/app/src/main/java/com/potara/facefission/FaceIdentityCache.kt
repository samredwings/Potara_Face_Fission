package com.potara.facefission

/**
 * Maps one full native analysis (box + normalized 512-float identity per face) onto the
 * detector-only people row. The native detector and full analysis may order faces
 * differently, so never use array position as a person's identity.
 */
internal object FaceIdentityCache {
    const val ROW_SIZE = 517
    private const val BOX_SIZE = 5
    private const val EMBEDDING_SIZE = 512

    fun mapToPeople(detectedBoxes: FloatArray, analysedRows: FloatArray): Map<Int, FloatArray> {
        if (detectedBoxes.size % BOX_SIZE != 0 || analysedRows.size % ROW_SIZE != 0)
            return emptyMap()
        val detectedCount = detectedBoxes.size / BOX_SIZE
        val analysedCount = analysedRows.size / ROW_SIZE
        if (detectedCount == 0 || analysedCount == 0) return emptyMap()

        val used = BooleanArray(analysedCount)
        val result = LinkedHashMap<Int, FloatArray>()
        for (person in 0 until detectedCount) {
            val d = person * BOX_SIZE
            var best = -1
            var bestIou = 0.0f
            for (candidate in 0 until analysedCount) {
                if (used[candidate]) continue
                val a = candidate * ROW_SIZE
                val embeddingStart = a + BOX_SIZE
                var normSquared = 0.0
                var valid = true
                for (i in 0 until EMBEDDING_SIZE) {
                    val value = analysedRows[embeddingStart + i]
                    if (!value.isFinite()) { valid = false; break }
                    normSquared += value.toDouble() * value.toDouble()
                }
                if (!valid || !normSquared.isFinite() || normSquared < 1e-16) continue
                val iou = iou(detectedBoxes, d, analysedRows, a)
                if (iou > bestIou) { bestIou = iou; best = candidate }
            }
            if (best < 0 || bestIou < 0.35f) continue
            val start = best * ROW_SIZE + BOX_SIZE
            val embedding = analysedRows.copyOfRange(start, start + EMBEDDING_SIZE)
            if (embedding.any { !it.isFinite() }) continue
            val norm = kotlin.math.sqrt(embedding.sumOf { it.toDouble() * it.toDouble() })
            if (!norm.isFinite() || norm < 1e-8) continue
            for (i in embedding.indices) embedding[i] = (embedding[i] / norm).toFloat()
            used[best] = true
            result[person] = embedding
        }
        return result
    }

    private fun iou(d: FloatArray, di: Int, a: FloatArray, ai: Int): Float {
        val left = maxOf(d[di], a[ai])
        val top = maxOf(d[di + 1], a[ai + 1])
        val right = minOf(d[di + 2], a[ai + 2])
        val bottom = minOf(d[di + 3], a[ai + 3])
        val intersection = maxOf(0f, right - left) * maxOf(0f, bottom - top)
        val da = maxOf(0f, d[di + 2] - d[di]) * maxOf(0f, d[di + 3] - d[di + 1])
        val aa = maxOf(0f, a[ai + 2] - a[ai]) * maxOf(0f, a[ai + 3] - a[ai + 1])
        val union = da + aa - intersection
        return if (union > 0f) intersection / union else 0f
    }
}
