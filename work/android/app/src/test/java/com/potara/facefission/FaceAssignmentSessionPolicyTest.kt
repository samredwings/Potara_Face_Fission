package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceAssignmentSessionPolicyTest {
    private fun enabledSession() = FaceAssignmentSessionPolicy.enable(FaceAssignmentSession())

    @Test fun enablingStartsAnEditableSessionWithoutChangingTheSelectedSource() {
        val initial = FaceAssignmentSession(
            draft = FaceAssignmentDraft(-1, 2, emptyMap(), false),
        )

        val enabled = FaceAssignmentSessionPolicy.enable(initial)

        assertEquals(FaceAssignmentSessionPhase.EDITING, enabled.phase)
        assertEquals(2, enabled.draft.activeSource)
        assertTrue(enabled.draft.assignments.isEmpty())
        assertNull(enabled.saved)
    }

    @Test fun personAndSourceSelectionRemainIndependentWithinTheSession() {
        val selectedPerson = FaceAssignmentSessionPolicy.selectPerson(
            enabledSession(), person = 1, personCount = 2,
        )
        assertNotNull(selectedPerson)
        val selectedSource = FaceAssignmentSessionPolicy.selectSource(
            selectedPerson!!, source = 2, sourceCount = 3,
        )

        assertNotNull(selectedSource)
        assertEquals(1, selectedSource!!.draft.selectedPerson)
        assertEquals(2, selectedSource.draft.activeSource)
        assertTrue(selectedSource.draft.assignments.isEmpty())
    }

    @Test fun assignmentMustBeExplicitAndTheNativeAssignmentWindowIsExclusive() {
        val session = enabledSession()
        assertNull(FaceAssignmentSessionPolicy.beginAssignment(session))

        val selected = FaceAssignmentSessionPolicy.selectPerson(session, 0, 1)!!
        val assigning = FaceAssignmentSessionPolicy.beginAssignment(selected)
        assertNotNull(assigning)
        assertEquals(FaceAssignmentSessionPhase.ASSIGNING, assigning!!.phase)
        assertNull(FaceAssignmentSessionPolicy.beginAssignment(assigning))
        assertNull(FaceAssignmentSessionPolicy.selectPerson(assigning, 0, 1))

        assertEquals(
            FaceAssignmentSessionPhase.EDITING,
            FaceAssignmentSessionPolicy.finishAssignment(assigning).phase,
        )
    }

    @Test fun completedAssignmentStoresTheIdentityAndOnlyTheRequestedPerson() {
        val selected = FaceAssignmentSessionPolicy.selectPerson(enabledSession(), 1, 2)!!
        val assigning = FaceAssignmentSessionPolicy.beginAssignment(selected)!!
        val draft = FaceAssignmentDraftPolicy.assignPerson(
            assigning.draft, person = 1, source = 0, keepOriginal = false,
            personCount = 2, sourceCount = 1,
        )!!
        val identity = FloatArray(512) { it.toFloat() }

        val completed = FaceAssignmentSessionPolicy.completeAssignment(assigning, draft, identity)

        assertNotNull(completed)
        assertEquals(FaceAssignmentSessionPhase.EDITING, completed!!.phase)
        assertEquals(mapOf(1 to 0), completed.draft.assignments)
        assertEquals(identity.toList(), completed.identities[1]!!.toList())
        assertNull(completed.saved)
    }

    @Test fun savingLocksTheDraftUntilAnExplicitEditAction() {
        val draft = enabledSession().draft.copy(assignments = mapOf(0 to 0))
        val session = FaceAssignmentSessionPolicy.withIdentities(
            FaceAssignmentSessionPolicy.updateDraft(enabledSession(), draft),
            mapOf(0 to FloatArray(512)),
        )
        val saved = FaceAssignmentPolicy.save(
            personCount = 1, assignments = draft.assignments, sourceCount = 1,
            targetRevision = 4, sourceRevision = 9,
        )!!

        val locked = FaceAssignmentSessionPolicy.save(session, saved)
        assertNotNull(locked)
        assertEquals(saved, locked!!.saved)
        assertEquals(-1, locked.draft.selectedPerson)
        assertNull(FaceAssignmentSessionPolicy.selectPerson(locked, 0, 1))

        val edited = FaceAssignmentSessionPolicy.edit(locked)
        assertNotNull(edited)
        assertNull(edited!!.saved)
        assertEquals(FaceAssignmentSessionPhase.EDITING, edited.phase)
    }

    @Test fun clearingKeepsTheModeAndActiveSourceButDropsEveryPersonIdentity() {
        val state = enabledSession().copy(
            draft = FaceAssignmentDraft(1, 2, mapOf(1 to 0), false),
            identities = mapOf(1 to FloatArray(512)),
            identityCache = mapOf(1 to FloatArray(512)),
        )

        val cleared = FaceAssignmentSessionPolicy.clear(state)

        assertEquals(FaceAssignmentSessionPhase.EDITING, cleared.phase)
        assertEquals(2, cleared.draft.activeSource)
        assertEquals(-1, cleared.draft.selectedPerson)
        assertTrue(cleared.draft.assignments.isEmpty())
        assertTrue(cleared.identities.isEmpty())
        assertNull(cleared.identityCache)
    }

    @Test fun changingSourceAfterAssignmentCannotRetagThePreviouslyAssignedPerson() {
        val editing = enabledSession()
        val personOne = FaceAssignmentSessionPolicy.selectPerson(editing, 0, 2)!!
        val assigningPersonOne = FaceAssignmentSessionPolicy.beginAssignment(personOne)!!
        val personOneDraft = FaceAssignmentDraftPolicy.assignPerson(
            assigningPersonOne.draft, person = 0, source = 1, keepOriginal = false,
            personCount = 2, sourceCount = 2,
        )!!
        val afterFirstAssignment = FaceAssignmentSessionPolicy.completeAssignment(
            assigningPersonOne, personOneDraft, FloatArray(512) { 1f },
        )!!

        val afterChangingSource = FaceAssignmentSessionPolicy.selectSource(
            afterFirstAssignment, source = 0, sourceCount = 2,
        )!!

        assertEquals(mapOf(0 to 1), afterChangingSource.draft.assignments)
        assertEquals(0, afterChangingSource.draft.activeSource)

        val personTwo = FaceAssignmentSessionPolicy.selectPerson(afterChangingSource, 1, 2)!!
        val assigningPersonTwo = FaceAssignmentSessionPolicy.beginAssignment(personTwo)!!
        val personTwoDraft = FaceAssignmentDraftPolicy.assignPerson(
            assigningPersonTwo.draft, person = 1, source = 0, keepOriginal = false,
            personCount = 2, sourceCount = 2,
        )!!
        val completed = FaceAssignmentSessionPolicy.completeAssignment(
            assigningPersonTwo, personTwoDraft, FloatArray(512) { 2f },
        )!!

        assertEquals(mapOf(0 to 1, 1 to 0), completed.draft.assignments)
        assertEquals(listOf(1f, 1f), completed.identities[0]!!.take(2))
    }

    @Test fun sourceCursorChangesDoNotUnlockSavedAssignments() {
        val editing = FaceAssignmentSessionPolicy.withIdentities(
            FaceAssignmentSessionPolicy.updateDraft(
                enabledSession(), enabledSession().draft.copy(assignments = mapOf(0 to 0)),
            ),
            mapOf(0 to FloatArray(512)),
        )
        val saved = FaceAssignmentPolicy.save(
            personCount = 1, assignments = mapOf(0 to 0), sourceCount = 2,
            targetRevision = 1, sourceRevision = 1,
        )!!
        val locked = FaceAssignmentSessionPolicy.save(editing, saved)!!

        val movedCursor = FaceAssignmentSessionPolicy.selectSource(locked, 1, 2)

        assertNotNull(movedCursor)
        assertEquals(saved, movedCursor!!.saved)
        assertEquals(1, movedCursor.draft.activeSource)
        assertEquals(mapOf(0 to 0), movedCursor.draft.assignments)
    }

    @Test fun invalidOrNonFiniteIdentityCannotCompleteAnAssignment() {
        val assigning = FaceAssignmentSessionPolicy.beginAssignment(
            FaceAssignmentSessionPolicy.selectPerson(enabledSession(), 0, 1)!!,
        )!!
        val draft = FaceAssignmentDraftPolicy.assignPerson(
            assigning.draft, 0, 0, false, personCount = 1, sourceCount = 1,
        )!!

        assertNull(FaceAssignmentSessionPolicy.completeAssignment(assigning, draft, FloatArray(511)))
        val nonFinite = FloatArray(512).also { it[100] = Float.NaN }
        assertNull(FaceAssignmentSessionPolicy.completeAssignment(assigning, draft, nonFinite))
        assertEquals(FaceAssignmentSessionPhase.ASSIGNING, assigning.phase)
        assertTrue(assigning.identities.isEmpty())
    }

    @Test fun savingRequiresOneCompleteIdentityForEveryAssignedPerson() {
        val saved = FaceAssignmentPolicy.save(
            personCount = 1, assignments = mapOf(0 to 0), sourceCount = 1,
            targetRevision = 1, sourceRevision = 1,
        )!!
        val draft = FaceAssignmentDraft(-1, 0, mapOf(0 to 0), false)

        val missingIdentity = FaceAssignmentSessionPolicy.updateDraft(enabledSession(), draft)
        val malformedIdentity = FaceAssignmentSessionPolicy.withIdentities(
            missingIdentity, mapOf(0 to FloatArray(511)),
        )

        assertNull(FaceAssignmentSessionPolicy.save(missingIdentity, saved))
        assertNull(FaceAssignmentSessionPolicy.save(malformedIdentity, saved))
    }

    @Test fun savingCanCompleteWhenEveryDetectedPersonIsIntentionallySkipped() {
        val session = enabledSession()
        val saved = FaceAssignmentPolicy.save(
            personCount = 3, assignments = emptyMap(), sourceCount = 1,
            targetRevision = 4, sourceRevision = 9,
        )
        assertNotNull(saved)
        val locked = FaceAssignmentSessionPolicy.save(session, saved!!)
        assertNotNull(locked)
        assertTrue(locked!!.draft.assignments.isEmpty())
        assertTrue(locked.identities.isEmpty())
        assertNotNull(locked.saved)
    }

    @Test fun aSecondAssignmentOrClearCannotMutateAnActiveNativeAssignment() {
        val assigning = FaceAssignmentSessionPolicy.beginAssignment(
            FaceAssignmentSessionPolicy.selectPerson(enabledSession(), 0, 1)!!,
        )!!

        assertNull(FaceAssignmentSessionPolicy.beginAssignment(assigning))
        assertNull(FaceAssignmentSessionPolicy.selectPerson(assigning, 0, 1))
        assertEquals(assigning, FaceAssignmentSessionPolicy.clear(assigning))
        assertEquals(FaceAssignmentSessionPhase.ASSIGNING, assigning.phase)
    }

    @Test fun disablingClearsAssignmentStateAndCannotRemainBusyOrLocked() {
        val saved = FaceAssignmentPolicy.save(
            personCount = 1, assignments = mapOf(0 to 0), sourceCount = 1,
            targetRevision = 1, sourceRevision = 1,
        )!!
        val readyToSave = FaceAssignmentSessionPolicy.withIdentities(
            FaceAssignmentSessionPolicy.updateDraft(
                enabledSession(), enabledSession().draft.copy(assignments = mapOf(0 to 0)),
            ),
            mapOf(0 to FloatArray(512)),
        )
        val session = FaceAssignmentSessionPolicy.save(readyToSave, saved)!!

        val disabled = FaceAssignmentSessionPolicy.disable(session)

        assertEquals(FaceAssignmentSessionPhase.DISABLED, disabled.phase)
        assertEquals(0, disabled.draft.activeSource)
        assertTrue(disabled.draft.assignments.isEmpty())
        assertNull(disabled.saved)
        assertTrue(disabled.identities.isEmpty())
        assertFalse(disabled.isBusy)
    }
}
