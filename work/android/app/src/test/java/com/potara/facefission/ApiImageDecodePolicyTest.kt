package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiImageDecodePolicyTest {
    @Test fun ordinaryImagesDoNotRequestAdditionalSampling() {
        assertEquals(1, ApiImageDecodePolicy.sampleSize(1920, 1080))
        assertEquals(1, ApiImageDecodePolicy.sampleSize(4000, 4000))
    }

    @Test fun longEdgeAbove4096IsSampledWhenTheSourcePixelBudgetAllowsIt() {
        assertEquals(2, ApiImageDecodePolicy.sampleSize(8192, 1000))
        assertEquals(2, ApiImageDecodePolicy.sampleSize(4097, 1000))
    }

    @Test fun sourceAtPixelBudgetIsAcceptedButOnePixelOverIsRejected() {
        assertEquals(1, ApiImageDecodePolicy.sampleSize(4000, 4000))
        val error = try {
            ApiImageDecodePolicy.sampleSize(4001, 4000)
            throw AssertionError("expected ApiImageTooLarge")
        } catch (expected: ApiImageTooLarge) {
            expected
        }
        assertEquals("image too large: 4001x4000", error.message)
    }

    @Test fun extremeDimensionsAreRejectedBeforeImageAllocation() {
        val error = try {
            ApiImageDecodePolicy.sampleSize(Int.MAX_VALUE, Int.MAX_VALUE)
            throw AssertionError("expected ApiImageTooLarge")
        } catch (expected: ApiImageTooLarge) {
            expected
        }
        assertTrue(error.message?.contains("2147483647x2147483647") == true)
    }

    @Test fun nonPositiveDimensionsAreRejected() {
        listOf(0 to 1, 1 to 0, -1 to 4, 4 to -1).forEach { (width, height) ->
            val error = runCatching {
                ApiImageDecodePolicy.sampleSize(width, height)
            }.exceptionOrNull()
            assertTrue("expected IllegalArgumentException for ${width}x${height}",
                error is IllegalArgumentException)
        }
    }
}
