package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoFrameRateTest {
    @Test fun usesTheSameIntegerRateReadFromMediaFormat() {
        assertEquals(24, VideoFrameRate.inputFps(24))
        assertEquals(30, VideoFrameRate.inputFps(null))
    }

    @Test fun honorsRequestedRateOnlyWhenTheInputFormatSupportsIt() {
        assertEquals(24, VideoFrameRate.outputFps(24, 24))
        assertEquals(23, VideoFrameRate.outputFps(24, 23))
        assertEquals(30, VideoFrameRate.outputFps(0, 30))
    }

    @Test fun estimatesFramesWithTheSameTruncationRuleAsVideoSwapper() {
        // The reported clip segment is 9.131417 seconds. At the codec's 24fps rate,
        // the existing VideoSwapper estimate is 219, not the runner's stale 211.
        assertEquals(219, VideoFrameRate.estimatedFrames(9_131_417L, 24))
        assertEquals(210, VideoFrameRate.estimatedFrames(9_131_417L, 23))
    }

    @Test fun keepsShortNonEmptySegmentsAtLeastOneFrame() {
        assertEquals(1, VideoFrameRate.estimatedFrames(1L, 24))
    }
}
