package com.facefusion.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SwapOptionsTest {
    @Test fun defaultsStayWithinDocumentedRanges() {
        val options = SwapOptions()
        assertTrue(options.weight in 0f..1f)
        assertTrue(options.maskBlur in 0f..1f)
        assertTrue(options.detectorScore in 0f..1f)
        assertTrue(options.landmarkerScore in 0f..1f)
        assertTrue(options.pixelBoost in 1..4)
        assertEquals(listOf(0, 0, 0, 0), options.maskPadding)
    }

    @Test fun editorParserClampsValuesAndIgnoresUnknownOrNonFiniteFields() {
        val parsed = SwapOptions.parseEditor("mouth_smile=2,head_yaw=-3,eye_gaze_horizontal=NaN,not_a_slider=1")
        assertEquals(SwapOptions.EDITOR_SLIDERS.size, parsed.size)
        assertEquals(1f, parsed[SwapOptions.EDITOR_SLIDERS.indexOf("mouth_smile")])
        assertEquals(-1f, parsed[SwapOptions.EDITOR_SLIDERS.indexOf("head_yaw")])
        assertEquals(0f, parsed[SwapOptions.EDITOR_SLIDERS.indexOf("eye_gaze_horizontal")])
        assertTrue(parsed.all { it in -1f..1f })
    }
}
