package com.potara.facefission

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiAddressRateLimiterTest {
    @Test fun eachAddressGetsAnIndependentBurstAndRefillBudget() {
        var now = 1_000L
        val limiter = ApiAddressRateLimiter(
            capacity = 2,
            refillTokensPerSecond = 1.0,
            clockMs = { now },
        )

        assertTrue(limiter.allow("192.0.2.10"))
        assertTrue(limiter.allow("192.0.2.10"))
        assertFalse(limiter.allow("192.0.2.10"))
        assertTrue(limiter.allow("192.0.2.11"))

        now += 1_000L
        assertTrue(limiter.allow("192.0.2.10"))
        assertFalse(limiter.allow("192.0.2.10"))
    }

    @Test fun idleAddressEntriesAreReapedAndTheMapStaysBounded() {
        var now = 10_000L
        val limiter = ApiAddressRateLimiter(
            capacity = 1,
            refillTokensPerSecond = 1.0,
            maxTrackedAddresses = 1,
            idleExpiryMs = 5_000L,
            clockMs = { now },
        )

        assertTrue(limiter.allow("192.0.2.10"))
        assertFalse(limiter.allow("192.0.2.11"))
        now += 5_000L
        assertTrue(limiter.allow("192.0.2.11"))
    }
}
