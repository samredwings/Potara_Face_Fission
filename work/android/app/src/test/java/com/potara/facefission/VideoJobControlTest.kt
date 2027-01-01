package com.potara.facefission

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoJobControlTest {
    @Test fun cancelIsDistinctFromPauseAndClearsPauseRequest() {
        VideoJobControl.reset("cancel-test")
        VideoJobControl.requestPause()
        VideoJobControl.requestCancel()

        assertTrue(VideoJobControl.isCancelled())
        assertFalse(VideoJobControl.isPauseRequested())
        assertFalse(VideoJobControl.isTimedOut())
    }

    @Test fun resetClearsCancelAndTimeoutForTheNextJob() {
        VideoJobControl.reset("first")
        VideoJobControl.requestCancel(timedOut = true)
        VideoJobControl.reset("second")

        assertFalse(VideoJobControl.isCancelled())
        assertFalse(VideoJobControl.isPauseRequested())
        assertFalse(VideoJobControl.isTimedOut())
    }
}
