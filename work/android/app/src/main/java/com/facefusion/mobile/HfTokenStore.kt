package com.facefusion.mobile

import android.content.Context
import android.annotation.SuppressLint
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores a user's Hugging Face access token encrypted with a non-exportable Android Keystore key. */
internal object HfTokenStore {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "potara.huggingface.token.v1"
    private const val PREFS = "hf_credentials"
    private const val ENCRYPTED_TOKEN = "token_aes_gcm"
    private const val AAD = "PotaraFaceFission/HuggingFaceToken/v1"

    // Test seam only. Shipping builds leave this null and always use AndroidKeyStore.
    internal var keyProviderForTests: (() -> SecretKey)? = null

    internal fun isValidToken(token: String): Boolean =
        token.startsWith("hf_") && token.length >= 12 && token.none(Char::isWhitespace)

    @SuppressLint("ApplySharedPref") // commit() lets the UI report a real persistence failure.
    @Synchronized
    fun save(context: Context, token: String) {
        val normalized = token.trim()
        require(isValidToken(normalized)) { "Enter a valid Hugging Face access token beginning with hf_." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD(AAD.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(normalized.toByteArray(Charsets.UTF_8))
        val packed = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + "." +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(ENCRYPTED_TOKEN, packed).commit()) {
            "Could not persist the encrypted Hugging Face token."
        }
    }

    @Synchronized
    fun load(context: Context): String? {
        val packed = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(ENCRYPTED_TOKEN, null) ?: return null
        return try {
            val pieces = packed.split('.', limit = 2)
            require(pieces.size == 2)
            val iv = Base64.decode(pieces[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(pieces[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            cipher.updateAAD(AAD.toByteArray(Charsets.UTF_8))
            cipher.doFinal(ciphertext).toString(Charsets.UTF_8).takeIf(::isValidToken)
        } catch (_: Exception) {
            // A token encrypted by a lost/invalidated Keystore key is unusable. Fail closed.
            clear(context)
            null
        }
    }

    fun hasToken(context: Context): Boolean = load(context) != null

    @SuppressLint("ApplySharedPref")
    @Synchronized
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(ENCRYPTED_TOKEN).commit()
        runCatching {
            KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(KEY_ALIAS)
        }
    }

    private fun secretKey(): SecretKey {
        keyProviderForTests?.let { return it() }
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }
}
