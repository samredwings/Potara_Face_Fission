package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceAssignmentPolicyTest {
    @Test fun saveAllowsUnassignedDetectedPeopleToBeSkipped() {
        val saved = FaceAssignmentPolicy.save(3, mapOf(0 to 0, 2 to 1), 2, 4, 7)
        assertNotNull(saved)
        assertEquals(mapOf(0 to 0, 2 to 1), saved!!.assignments)
    }

    @Test fun saveAllowsEveryDetectedPersonToBeSkipped() {
        val saved = FaceAssignmentPolicy.save(3, emptyMap(), 2, 4, 7)
        assertNotNull(saved)
        assertTrue(saved!!.assignments.isEmpty())
    }

    @Test fun saveRejectsAnAssignmentForAPersonOutsideTheDetectedSnapshot() {
        assertNull(FaceAssignmentPolicy.save(3, mapOf(3 to 0), 2, 4, 7))
    }

    @Test fun keepOriginalIsAValidExplicitAssignment() {
        val saved = FaceAssignmentPolicy.save(
            personCount = 3,
            assignments = mapOf(0 to 0, 1 to FaceAssignmentPolicy.KEEP_ORIGINAL, 2 to 1),
            sourceCount = 2,
            targetRevision = 4,
            sourceRevision = 7,
        )
        assertNotNull(saved)
        assertTrue(FaceAssignmentPolicy.isCurrent(saved!!, 4, 7, 3, 2))
    }

    @Test fun saveRejectsAnAssignmentToANonexistentSource() {
        assertNull(FaceAssignmentPolicy.save(1, mapOf(0 to 3), 2, 4, 7))
    }

    @Test fun savedAssignmentsAreAnImmutableSnapshotOfTheDraft() {
        val draft = mutableMapOf(0 to 1, 1 to 0)
        val saved = FaceAssignmentPolicy.save(2, draft, 2, 4, 7)!!
        draft[0] = 0
        assertEquals(mapOf(0 to 1, 1 to 0), saved.assignments)
    }

    @Test fun revisionOrFaceCountChangeInvalidatesSavedAssignments() {
        val saved = FaceAssignmentPolicy.save(1, mapOf(0 to 0), 1, 4, 7)!!
        assertFalse(FaceAssignmentPolicy.isCurrent(saved, 5, 7, 1, 1))
        assertFalse(FaceAssignmentPolicy.isCurrent(saved, 4, 8, 1, 1))
        assertFalse(FaceAssignmentPolicy.isCurrent(saved, 4, 7, 2, 1))
        assertFalse(FaceAssignmentPolicy.isCurrent(saved, 4, 7, 1, 2))
        assertTrue(FaceAssignmentPolicy.isCurrent(saved, 4, 7, 1, 1))
    }
}
