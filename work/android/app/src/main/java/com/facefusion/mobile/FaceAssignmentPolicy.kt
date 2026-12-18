package com.facefusion.mobile

/**
 * Immutable, revision-bound assignment map accepted by the user before a swap starts.
 *
 * Source slots are stable only while the source list revision is unchanged. Target
 * person indices are stable only for the target snapshot that produced the thumbnails.
 */
internal data class SavedFaceAssignments(
    val targetRevision: Int,
    val sourceRevision: Int,
    val assignments: Map<Int, Int>,
)

internal object FaceAssignmentPolicy {
    const val KEEP_ORIGINAL = -1

    fun save(
        personCount: Int,
        assignments: Map<Int, Int>,
        sourceCount: Int,
        targetRevision: Int,
        sourceRevision: Int,
    ): SavedFaceAssignments? {
        if (personCount <= 0 || sourceCount <= 0) return null
        if (assignments.keys != (0 until personCount).toSet()) return null
        if (assignments.values.any { it != KEEP_ORIGINAL && it !in 0 until sourceCount }) {
            return null
        }
        return SavedFaceAssignments(
            targetRevision = targetRevision,
            sourceRevision = sourceRevision,
            assignments = assignments.toMap(),
        )
    }

    fun isCurrent(
        saved: SavedFaceAssignments,
        targetRevision: Int,
        sourceRevision: Int,
        personCount: Int,
        sourceCount: Int,
    ): Boolean =
        saved.targetRevision == targetRevision &&
            saved.sourceRevision == sourceRevision &&
            save(
                personCount = personCount,
                assignments = saved.assignments,
                sourceCount = sourceCount,
                targetRevision = targetRevision,
                sourceRevision = sourceRevision,
            ) != null
}
