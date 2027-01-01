package com.potara.facefission

import android.content.Context
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ProcessingConsentPolicyTest {
    @Test fun localProcessingIsNotAllowedUntilAcknowledgementIsSaved() {
        val context = RuntimeEnvironment.getApplication() as Context
        context.getSharedPreferences("potara_processing_consent", Context.MODE_PRIVATE)
            .edit().clear().commit()
        assertFalse(ProcessingConsent.isAccepted(context))
        assertTrue(ProcessingConsent.record(context))
        assertTrue(ProcessingConsent.isAccepted(context))
    }

    @Test fun processingApiRoutesAreBlockedWithoutAcknowledgement() {
        listOf("/source", "/swap", "/swap_video").forEach { path ->
            assertTrue(ProcessingConsentPolicy.blocksApiProcessing("POST", path, false))
        }
    }

    @Test fun processingApiRoutesAreAllowedAfterAcknowledgement() {
        listOf("/source", "/swap", "/swap_video").forEach { path ->
            assertFalse(ProcessingConsentPolicy.blocksApiProcessing("POST", path, true))
        }
    }

    @Test fun readOnlyAndUnknownApiRoutesAreNotClassifiedAsProcessing() {
        assertFalse(ProcessingConsentPolicy.blocksApiProcessing("GET", "/health", false))
        assertFalse(ProcessingConsentPolicy.blocksApiProcessing("GET", "/", false))
        assertFalse(ProcessingConsentPolicy.blocksApiProcessing("POST", "/unknown", false))
    }
}
