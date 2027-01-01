package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceAssignmentDraftPolicyTest {
    private val original = FaceAssignmentDraft(
        selectedPerson = -1,
        activeSource = 0,
        assignments = mapOf(0 to 1),
        keepOriginalBrush = false,
    )

    @Test fun selectingAPersonDoesNotAssignOrChangeTheActiveSource() {
        val selected = FaceAssignmentDraftPolicy.selectPerson(original, person = 2, personCount = 3)
        assertNotNull(selected)
        assertEquals(2, selected!!.selectedPerson)
        assertEquals(0, selected.activeSource)
        assertEquals(original.assignments, selected.assignments)
        assertFalse(selected.keepOriginalBrush)
    }

    @Test fun selectingASourceDoesNotAssignItToTheHighlightedPerson() {
        val selected = FaceAssignmentDraftPolicy.selectSource(original, source = 2, sourceCount = 3)
        assertNotNull(selected)
        assertEquals(-1, selected!!.selectedPerson)
        assertEquals(2, selected.activeSource)
        assertEquals(original.assignments, selected.assignments)
        assertFalse(selected.keepOriginalBrush)
    }

    @Test fun selectingASourceWhileAPersonIsHighlightedDoesNotChangeAnyAssignment() {
        val before = original.copy(
            selectedPerson = 1,
            assignments = mapOf(0 to 1),
        )

        val selected = FaceAssignmentDraftPolicy.selectSource(before, source = 2, sourceCount = 3)

        assertNotNull(selected)
        assertEquals(1, selected!!.selectedPerson)
        assertEquals(2, selected.activeSource)
        assertEquals(mapOf(0 to 1), selected.assignments)
    }

    @Test fun explicitAssignChangesOnlyTheRequestedPerson() {
        val selected = original.copy(selectedPerson = 2)
        val assigned = FaceAssignmentDraftPolicy.assignPerson(
            selected, person = 2, source = 0, keepOriginal = false,
            personCount = 3, sourceCount = 2,
        )
        assertNotNull(assigned)
        assertEquals(mapOf(0 to 1, 2 to 0), assigned!!.assignments)
        assertEquals(2, assigned.selectedPerson)
        assertFalse(assigned.keepOriginalBrush)
    }

    @Test fun keepOriginalIsAnExplicitPerPersonAssignment() {
        val assigned = FaceAssignmentDraftPolicy.assignPerson(
            original.copy(selectedPerson = 1), person = 1, source = 99,
            keepOriginal = true, personCount = 3, sourceCount = 2,
        )
        assertNotNull(assigned)
        assertEquals(FaceAssignmentPolicy.KEEP_ORIGINAL, assigned!!.assignments[1])
        assertTrue(assigned.keepOriginalBrush)
    }

    @Test fun invalidPersonOrSourceCannotMutateTheDraft() {
        assertNull(FaceAssignmentDraftPolicy.selectPerson(original, 3, 3))
        assertNull(FaceAssignmentDraftPolicy.selectSource(original, 2, 2))
        assertNull(FaceAssignmentDraftPolicy.assignPerson(
            original, 3, 0, false, personCount = 3, sourceCount = 2,
        ))
        assertNull(FaceAssignmentDraftPolicy.assignPerson(
            original, 1, 2, false, personCount = 3, sourceCount = 2,
        ))
    }
}
