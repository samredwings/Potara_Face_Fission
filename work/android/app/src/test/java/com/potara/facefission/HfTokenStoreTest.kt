package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
class HfTokenStoreTest {
    @Test fun acceptsOnlyNonblankHfTokensWithoutWhitespace() {
        assertTrue(HfTokenStore.isValidToken("hf_0123456789abcdef"))
        assertFalse(HfTokenStore.isValidToken(""))
        assertFalse(HfTokenStore.isValidToken("0123456789abcdef"))
        assertFalse(HfTokenStore.isValidToken("hf_short"))
        assertFalse(HfTokenStore.isValidToken("hf_0123456789 abcdef"))
    }

    @Test fun encryptedTokenCanBeRoundTrippedWithoutAProductionKeyProviderHook() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val token = "hf_0123456789abcdef0123456789"

        val packed = HfTokenCrypto.encrypt(token, key)

        assertFalse(packed.contains(token))
        assertEquals(token, HfTokenCrypto.decrypt(packed, key))
    }

    @Test fun tamperedCiphertextIsRejected() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val packed = HfTokenCrypto.encrypt("hf_0123456789abcdef0123456789", key)
        val pieces = packed.split('.', limit = 2)
        val bytes = android.util.Base64.decode(pieces[1], android.util.Base64.NO_WRAP)
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        val tampered = pieces[0] + "." + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)

        assertNull(runCatching { HfTokenCrypto.decrypt(tampered, key) }.getOrNull())
    }
}
