package com.potara.facefission

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchRunControlTest {
    @Test fun pausedFrameWaitsUntilTheRunnerIsResumed() {
        val control = BatchRunControl()
        control.pause()
        val entered = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val continued = AtomicBoolean(false)

        thread(name = "batch-pause-test") {
            entered.countDown()
            continued.set(control.awaitFrame())
            finished.countDown()
        }

        assertTrue(entered.await(1, TimeUnit.SECONDS))
        assertFalse(finished.await(100, TimeUnit.MILLISECONDS))
        control.resume()
        assertTrue(finished.await(1, TimeUnit.SECONDS))
        assertTrue(continued.get())
    }

    @Test fun cancellingWhilePausedReleasesTheFrameWaitWithoutContinuing() {
        val control = BatchRunControl()
        control.pause()
        val finished = CountDownLatch(1)
        val continued = AtomicBoolean(true)

        thread(name = "batch-cancel-test") {
            continued.set(control.awaitFrame())
            finished.countDown()
        }

        control.cancel()
        assertTrue(finished.await(1, TimeUnit.SECONDS))
        assertFalse(continued.get())
    }

    @Test fun resetStartsANewRunWithoutInheritedPauseOrCancellation() {
        val control = BatchRunControl()
        control.pause()
        control.cancel()

        control.reset()

        assertTrue(control.awaitFrame())
    }
}
