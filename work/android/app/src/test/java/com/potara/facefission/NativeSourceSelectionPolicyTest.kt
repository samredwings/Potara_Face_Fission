package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NativeSourceSelectionPolicyTest {
    @Test fun keepsThePreviouslySelectedNonDefaultSourceWhenNativeSlotsMatch() {
        assertEquals(2, NativeSourceSelectionPolicy.activeIndex(
            selectedIndex = 2,
            kotlinSlotCount = 3,
            nativeSlotCount = 3,
        ))
    }

    @Test fun refusesToSilentlyUseAnotherSourceWhenTheSelectionOrSlotsAreInvalid() {
        assertNull(NativeSourceSelectionPolicy.activeIndex(
            selectedIndex = 0,
            kotlinSlotCount = 2,
            nativeSlotCount = 1,
        ))
        assertNull(NativeSourceSelectionPolicy.activeIndex(
            selectedIndex = 2,
            kotlinSlotCount = 2,
            nativeSlotCount = 2,
        ))
        assertNull(NativeSourceSelectionPolicy.activeIndex(
            selectedIndex = 0,
            kotlinSlotCount = 0,
            nativeSlotCount = 0,
        ))
    }
}
