package com.potara.facefission

import java.lang.reflect.Modifier
import org.junit.Assert.assertTrue
import org.junit.Test

class NativePipeLoadingTest {
    @Test fun ensureLoadedUsesTheClassMonitorForItsCheckAndLoadSequence() {
        val method = NativePipe::class.java.getDeclaredMethod("ensureLoaded")
        assertTrue(
            "ensureLoaded must be synchronized to prevent concurrent duplicate loads",
            Modifier.isSynchronized(method.modifiers),
        )
    }
}
