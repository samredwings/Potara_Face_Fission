package com.potara.facefission

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BitmapsTest {
    @Test fun argb8888BitmapIsReusedWithoutAnAllocation() {
        val original = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)

        val result = original.asArgb8888()

        assertSame(original, result)
    }

    @Test fun nonArgbBitmapIsConvertedForNativePixelAccess() {
        val original = Bitmap.createBitmap(4, 4, Bitmap.Config.RGB_565)

        val result = original.asArgb8888()

        assertNotSame(original, result)
        assertEquals(Bitmap.Config.ARGB_8888, result.config)
        assertEquals(original.width, result.width)
        assertEquals(original.height, result.height)
    }
}
