package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Test

class SwapPersonSnapshotTest {
    @Test fun failedThumbnailCropDoesNotShiftDisplayedPersonToAnotherFaceBox() {
        val boxes = listOf(
            listOf(0f, 0f, 10f, 10f, 0.99f),
            listOf(20f, 0f, 30f, 10f, 0.98f),
            listOf(40f, 0f, 50f, 10f, 0.97f),
        )

        val people = pairFaceBoxesWithThumbnails(boxes) { box ->
            if (box[0] == 20f) null else "thumb-${box[0].toInt()}"
        }

        assertEquals(listOf(0f, 40f), people.map { it.first[0] })
        assertEquals(listOf("thumb-0", "thumb-40"), people.map { it.second })
        // The second visible item must still refer to the third detector box.
        assertEquals(40f, people[1].first[0])
    }
}
