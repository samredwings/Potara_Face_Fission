package com.potara.facefission

import android.media.AudioFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AudioDecodeBudgetTest {
    @Test fun convertsSupportedPcmEncodingsIntoSampleCounts() {
        assertEquals(1024, AudioDecodeBudget.sampleCount(4096, AudioFormat.ENCODING_PCM_FLOAT))
        assertEquals(1024, AudioDecodeBudget.sampleCount(2048, AudioFormat.ENCODING_PCM_16BIT))
        assertEquals(1024, AudioDecodeBudget.sampleCount(1024, AudioFormat.ENCODING_PCM_8BIT))
    }

    @Test fun capsPcmMemoryBeforeAppendingDecodedChunks() {
        assertThrows(IllegalArgumentException::class.java) {
            AudioDecodeBudget.requireWithin(0, AudioDecodeBudget.MAX_PCM_BYTES / 2 + 1,
                0L, 0L)
        }
    }

    @Test fun capsLipSyncAudioDuration() {
        assertThrows(IllegalArgumentException::class.java) {
            AudioDecodeBudget.requireWithin(1, 1, AudioDecodeBudget.MAX_DURATION_US + 1,
                0L)
        }
        AudioDecodeBudget.requireWithin(100, 100, 1_000_000L, 0L)
    }
}
