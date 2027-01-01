package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BfsHostedAuthPolicyTest {
    @Test fun tokenIsAttachedOnlyToTheHuggingFaceHubHost() {
        assertEquals("Bearer hf_test_token_123", BfsHostedAuthPolicy.authorizationHeader(
            "huggingface.co", "hf_test_token_123",
        ))
    }

    @Test fun tokenIsNeverAttachedToTheThirdPartySpaceHost() {
        assertNull(BfsHostedAuthPolicy.authorizationHeader(
            "hugging-apps-bfs-best-face-swap.hf.space", "hf_test_token_123",
        ))
    }

    @Test fun tokenIsNotAttachedToLookalikeOrUnrelatedHosts() {
        assertNull(BfsHostedAuthPolicy.authorizationHeader("huggingface.co.attacker.example", "hf_test_token_123"))
        assertNull(BfsHostedAuthPolicy.authorizationHeader("example.com", "hf_test_token_123"))
        assertNull(BfsHostedAuthPolicy.authorizationHeader("huggingface.co", null))
    }
}
