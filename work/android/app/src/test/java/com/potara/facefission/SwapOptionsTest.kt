package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SwapOptionsTest {
    @Test fun largeNcnnCpuVideosDefaultTo1080pButNpuAndSmallClipsKeepSourceResolution() {
        assertEquals(0, SwapOptions().outputMaxShortEdge)
        assertEquals(1080, defaultVideoOutputMaxShortEdge(2156, ncnnBackend = true))
        assertEquals(0, defaultVideoOutputMaxShortEdge(2156, ncnnBackend = false))
        assertEquals(0, defaultVideoOutputMaxShortEdge(1080, ncnnBackend = true))
        assertEquals(0, defaultVideoOutputMaxShortEdge(720, ncnnBackend = true))
    }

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
    @Test fun fastVideoPresetCapsExpensiveSettingsWithoutUpscalingOrRaisingFps() {
        val fast = SwapOptions(pixelBoost = 4, faceEnhance = true)
            .fastVideoPreset(inputFps = 30, sourceShortEdge = 1080)
        assertEquals(1, fast.pixelBoost)
        assertEquals(4, fast.trackPeriod)
        assertEquals(720, fast.outputMaxShortEdge)
        assertEquals(15, fast.outputFps)
        assertEquals(false, fast.faceEnhance)
        assertEquals(0.5f, fast.weight)
    }

    @Test fun fastVideoPresetPreservesMoreAggressiveUserLimitsAndSmallSources() {
        val fast = SwapOptions(pixelBoost = 3, outputMaxShortEdge = 480,
                               outputFps = 10, faceEnhance = false)
            .fastVideoPreset(inputFps = 30, sourceShortEdge = 720)
        assertEquals(480, fast.outputMaxShortEdge)
        assertEquals(10, fast.outputFps)
        assertEquals(1, fast.pixelBoost)
        assertEquals(4, fast.trackPeriod)

        val small = SwapOptions().fastVideoPreset(inputFps = 12, sourceShortEdge = 600)
        assertEquals(0, small.outputMaxShortEdge)
        assertEquals(0, small.outputFps)
    }

}
