package com.potara.facefission

/**
 * Immutable, revision-bound assignment map accepted by the user before a swap starts.
 *
 * Source slots are stable only while the source list revision is unchanged. Target
 * person indices are stable only for the target snapshot that produced the thumbnails.
 */
internal data class SavedFaceAssignments(
    val targetRevision: Int,
    val sourceRevision: Int,
    val personCount: Int,
    val sourceCount: Int,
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
        // A detected target may be intentionally left untouched. Missing keys are
        // explicit "skip this person" decisions, never a default-source assignment.
        if (assignments.keys.any { it !in 0 until personCount }) return null
        if (assignments.values.any { it != KEEP_ORIGINAL && it !in 0 until sourceCount }) {
            return null
        }
        return SavedFaceAssignments(
            targetRevision = targetRevision,
            sourceRevision = sourceRevision,
            personCount = personCount,
            sourceCount = sourceCount,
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
            saved.personCount == personCount &&
            saved.sourceCount == sourceCount &&
            save(
                personCount = personCount,
                assignments = saved.assignments,
                sourceCount = sourceCount,
                targetRevision = targetRevision,
                sourceRevision = sourceRevision,
            ) != null
}

/** Pure draft state for the three independent user actions on the assignment row. */
internal data class FaceAssignmentDraft(
    val selectedPerson: Int,
    val activeSource: Int,
    val assignments: Map<Int, Int>,
    val keepOriginalBrush: Boolean,
)

internal object FaceAssignmentDraftPolicy {
    fun selectPerson(
        draft: FaceAssignmentDraft,
        person: Int,
        personCount: Int,
    ): FaceAssignmentDraft? {
        if (person !in 0 until personCount) return null
        return draft.copy(selectedPerson = person)
    }

    fun selectSource(
        draft: FaceAssignmentDraft,
        source: Int,
        sourceCount: Int,
    ): FaceAssignmentDraft? {
        if (source !in 0 until sourceCount) return null
        return draft.copy(activeSource = source, keepOriginalBrush = false)
    }

    fun assignPerson(
        draft: FaceAssignmentDraft,
        person: Int,
        source: Int,
        keepOriginal: Boolean,
        personCount: Int,
        sourceCount: Int,
    ): FaceAssignmentDraft? {
        if (person !in 0 until personCount) return null
        if (!keepOriginal && source !in 0 until sourceCount) return null
        val slot = if (keepOriginal) FaceAssignmentPolicy.KEEP_ORIGINAL else source
        return draft.copy(
            selectedPerson = person,
            assignments = draft.assignments + (person to slot),
            keepOriginalBrush = keepOriginal,
        )
    }
}

/** The single owner of Swap's person-assignment mode, draft, lock and native identities. */
internal enum class FaceAssignmentSessionPhase {
    DISABLED,
    EDITING,
    ASSIGNING,
}

internal data class FaceAssignmentSession(
    val phase: FaceAssignmentSessionPhase = FaceAssignmentSessionPhase.DISABLED,
    val draft: FaceAssignmentDraft = FaceAssignmentDraft(
        selectedPerson = -1,
        activeSource = 0,
        assignments = emptyMap(),
        keepOriginalBrush = false,
    ),
    val saved: SavedFaceAssignments? = null,
    val identities: Map<Int, FloatArray> = emptyMap(),
    val identityCache: Map<Int, FloatArray>? = null,
) {
    val isEnabled: Boolean get() = phase != FaceAssignmentSessionPhase.DISABLED
    val isBusy: Boolean get() = phase == FaceAssignmentSessionPhase.ASSIGNING
}

/** Pure transitions for the complete per-person assignment session. */
internal object FaceAssignmentSessionPolicy {
    fun enable(session: FaceAssignmentSession): FaceAssignmentSession =
        if (session.isEnabled) session
        else session.copy(
            phase = FaceAssignmentSessionPhase.EDITING,
            draft = session.draft.copy(
                selectedPerson = -1,
                assignments = emptyMap(),
                keepOriginalBrush = false,
            ),
            saved = null,
            identities = emptyMap(),
            identityCache = null,
        )

    fun disable(session: FaceAssignmentSession): FaceAssignmentSession =
        session.copy(
            phase = FaceAssignmentSessionPhase.DISABLED,
            draft = session.draft.copy(
                selectedPerson = -1,
                assignments = emptyMap(),
                keepOriginalBrush = false,
            ),
            saved = null,
            identities = emptyMap(),
            identityCache = null,
        )

    fun clear(session: FaceAssignmentSession): FaceAssignmentSession {
        if (session.isBusy) return session
        return session.copy(
            phase = if (session.isEnabled) FaceAssignmentSessionPhase.EDITING
                else FaceAssignmentSessionPhase.DISABLED,
            draft = session.draft.copy(
                selectedPerson = -1,
                assignments = emptyMap(),
                keepOriginalBrush = false,
            ),
            saved = null,
            identities = emptyMap(),
            identityCache = null,
        )
    }

    fun selectPerson(
        session: FaceAssignmentSession,
        person: Int,
        personCount: Int,
    ): FaceAssignmentSession? {
        if (session.phase != FaceAssignmentSessionPhase.EDITING || session.saved != null) return null
        val draft = FaceAssignmentDraftPolicy.selectPerson(session.draft, person, personCount)
            ?: return null
        return session.copy(draft = draft)
    }

    /** Selecting a source changes only the brush/cursor; it never assigns a person. */
    fun selectSource(
        session: FaceAssignmentSession,
        source: Int,
        sourceCount: Int,
    ): FaceAssignmentSession? {
        if (session.isBusy) return null
        val draft = FaceAssignmentDraftPolicy.selectSource(session.draft, source, sourceCount)
            ?: return null
        return updateDraft(session, draft)
    }

    /** Update draft state while retaining a saved lock unless the assignment itself changes. */
    fun updateDraft(
        session: FaceAssignmentSession,
        draft: FaceAssignmentDraft,
    ): FaceAssignmentSession {
        val assignmentChanged = draft.selectedPerson != session.draft.selectedPerson ||
            draft.assignments != session.draft.assignments
        return session.copy(
            draft = draft,
            saved = if (assignmentChanged) null else session.saved,
        )
    }

    fun beginAssignment(session: FaceAssignmentSession): FaceAssignmentSession? {
        if (session.phase != FaceAssignmentSessionPhase.EDITING ||
            session.saved != null || session.draft.selectedPerson < 0) return null
        return session.copy(phase = FaceAssignmentSessionPhase.ASSIGNING)
    }

    fun finishAssignment(session: FaceAssignmentSession): FaceAssignmentSession =
        if (session.phase == FaceAssignmentSessionPhase.ASSIGNING)
            session.copy(phase = FaceAssignmentSessionPhase.EDITING)
        else session

    /** Commit only a valid 512-value identity returned for an active native assignment. */
    fun completeAssignment(
        session: FaceAssignmentSession,
        draft: FaceAssignmentDraft,
        identity: FloatArray,
    ): FaceAssignmentSession? {
        if (session.phase != FaceAssignmentSessionPhase.ASSIGNING ||
            identity.size != 512 || identity.any { !it.isFinite() }) return null
        val person = draft.selectedPerson
        if (person !in draft.assignments.keys) return null
        return session.copy(
            phase = FaceAssignmentSessionPhase.EDITING,
            draft = draft,
            saved = null,
            identities = session.identities + (person to identity.copyOf()),
        )
    }

    fun save(
        session: FaceAssignmentSession,
        saved: SavedFaceAssignments,
    ): FaceAssignmentSession? {
        if (session.phase != FaceAssignmentSessionPhase.EDITING || session.saved != null ||
            saved.assignments != session.draft.assignments ||
            session.identities.keys != saved.assignments.keys ||
            session.identities.values.any { it.size != 512 || it.any { value -> !value.isFinite() } }) {
            return null
        }
        return session.copy(
            saved = saved,
            draft = session.draft.copy(selectedPerson = -1, keepOriginalBrush = false),
        )
    }

    fun edit(session: FaceAssignmentSession): FaceAssignmentSession? {
        if (session.phase != FaceAssignmentSessionPhase.EDITING || session.saved == null) return null
        return session.copy(saved = null)
    }

    fun withIdentities(
        session: FaceAssignmentSession,
        identities: Map<Int, FloatArray>,
    ): FaceAssignmentSession = session.copy(
        identities = identities.mapValues { (_, value) -> value.copyOf() },
    )

    fun withIdentityCache(
        session: FaceAssignmentSession,
        cache: Map<Int, FloatArray>?,
    ): FaceAssignmentSession = session.copy(
        identityCache = cache?.mapValues { (_, value) -> value.copyOf() },
    )
}

/**
 * Validates the selected source against both the UI-owned list and native slot table.
 *
 * A still-image target must use the already selected source, not silently fall back to
 * slot zero when the native pipeline has drifted from the Kotlin source list.
 */
internal object NativeSourceSelectionPolicy {
    fun activeIndex(
        selectedIndex: Int,
        kotlinSlotCount: Int,
        nativeSlotCount: Int,
    ): Int? {
        if (kotlinSlotCount <= 0 || nativeSlotCount != kotlinSlotCount) return null
        return selectedIndex.takeIf { it in 0 until kotlinSlotCount }
    }
}
