package com.facefusion.mobile

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ContentGateTest {
    @Test fun inspectStillAndClipAlwaysAllowWithoutScoring() {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val still = ContentGate.inspectStill(bitmap)
        val clip = ContentGate.inspectClip(File("does-not-exist.mp4"))
        assertEquals(ContentGate.Verdict.ALLOW, still.verdict)
        assertEquals(0f, still.score)
        assertTrue(still.permitted)
        assertFalse(still.refused)
        assertEquals(ContentGate.Verdict.ALLOW, clip.verdict)
        assertEquals(0f, clip.score)
        assertEquals(0, clip.sampled)
        assertEquals(0, clip.flagged)
        assertEquals(0f, ContentGate.analyze(bitmap))
        assertEquals(0f, ContentGate.lastScore())
        assertTrue(ContentGate.isAllowed(-1f, -1f))
        bitmap.recycle()
    }
}
