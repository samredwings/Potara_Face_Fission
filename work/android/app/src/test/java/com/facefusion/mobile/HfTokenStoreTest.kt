package com.facefusion.mobile

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
class HfTokenStoreTest {
    private lateinit var testKey: SecretKey

    @Before fun useSoftwareKeyForRobolectric() {
        testKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        HfTokenStore.keyProviderForTests = { testKey }
    }

    @After fun restoreAndroidKeystoreProvider() {
        HfTokenStore.keyProviderForTests = null
    }

    @Test fun acceptsOnlyNonblankHfTokensWithoutWhitespace() {
        assertTrue(HfTokenStore.isValidToken("hf_0123456789abcdef"))
        assertFalse(HfTokenStore.isValidToken(""))
        assertFalse(HfTokenStore.isValidToken("0123456789abcdef"))
        assertFalse(HfTokenStore.isValidToken("hf_short"))
        assertFalse(HfTokenStore.isValidToken("hf_0123456789 abcdef"))
    }

    @Test fun encryptedTokenCanBeLoadedAndRemoved() {
        val context = RuntimeEnvironment.getApplication()
        HfTokenStore.clear(context)
        val token = "hf_0123456789abcdef0123456789"
        HfTokenStore.save(context, token)
        assertEquals(token, HfTokenStore.load(context))
        val stored = context.getSharedPreferences("hf_credentials", Context.MODE_PRIVATE)
            .getString("token_aes_gcm", "")
        assertFalse(stored!!.contains(token))
        HfTokenStore.clear(context)
        assertNull(HfTokenStore.load(context))
    }
}
