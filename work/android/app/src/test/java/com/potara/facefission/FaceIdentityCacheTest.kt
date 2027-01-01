package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceIdentityCacheTest {
    private fun row(x: Float, identity: Float): FloatArray =
        FloatArray(FaceIdentityCache.ROW_SIZE).also { values ->
            values[0] = x; values[1] = 0f; values[2] = x + 100f; values[3] = 100f
            values[4] = 0.99f
            values[5] = identity
        }

    @Test fun mapsByGeometryInsteadOfNativeDetectorOrder() {
        val detector = floatArrayOf(
            0f, 0f, 100f, 100f, .9f,
            200f, 0f, 300f, 100f, .9f,
        )
        val right = row(200f, 0f).also { it[6] = 1f }
        val left = row(0f, 1f)
        val mapped = FaceIdentityCache.mapToPeople(detector, right + left)
        assertEquals(2, mapped.size)
        assertEquals(1f, mapped[0]!![0], 1e-5f)
        assertEquals(1f, mapped[1]!![1], 1e-5f)
    }

    @Test fun rejectsMalformedRowsAndUnmatchedFaces() {
        assertTrue(FaceIdentityCache.mapToPeople(floatArrayOf(1f), FloatArray(0)).isEmpty())
        val detector = floatArrayOf(0f, 0f, 100f, 100f, .9f)
        assertTrue(FaceIdentityCache.mapToPeople(detector, row(200f, 1f)).isEmpty())
    }

    @Test fun rejectsNonFiniteIdentityAndDoesNotReuseOneNativeFaceTwice() {
        val detector = floatArrayOf(
            0f, 0f, 100f, 100f, .9f,
            0f, 0f, 100f, 100f, .9f,
        )
        val invalid = row(0f, 1f).also { it[8] = Float.NaN }
        val valid = row(0f, 0f).also { it[6] = 1f }
        val mapped = FaceIdentityCache.mapToPeople(detector, invalid + valid)
        assertEquals(1, mapped.size)
        assertEquals(1f, mapped[0]!![1], 1e-5f)
    }
}
