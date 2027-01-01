package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PipeGuardTest {
    @Test fun releaseIsOwnedAndIdempotentWithoutCreatingExtraPermits() {
        assertFalse(PipeGuard.release())
        assertTrue(PipeGuard.acquire("pipe-guard-test"))
        assertEquals("pipe-guard-test", PipeGuard.holder)

        assertTrue(PipeGuard.release())
        assertNull(PipeGuard.holder)
        assertFalse(PipeGuard.release())

        assertTrue(PipeGuard.acquire("pipe-guard-next"))
        assertFalse(PipeGuard.acquire("pipe-guard-over-release"))
        assertEquals("pipe-guard-next", PipeGuard.holder)
        assertTrue(PipeGuard.release())
        assertNull(PipeGuard.holder)
    }

    @Test fun timedOutAcquireDoesNotReplaceTheCurrentOwner() {
        assertTrue(PipeGuard.acquire("pipe-guard-primary"))
        try {
            assertFalse(PipeGuard.acquire("pipe-guard-waiter", 10))
            assertEquals("pipe-guard-primary", PipeGuard.holder)
        } finally {
            assertTrue(PipeGuard.release())
        }
    }
}
