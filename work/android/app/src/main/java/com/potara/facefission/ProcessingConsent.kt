package com.potara.facefission

import android.content.Context

/**
 * Acknowledgement for processing media containing identifiable people's likenesses.
 * This does not grant model redistribution rights or replace the separate hosted-upload
 * notice. Bump the preference key when the wording or scope materially changes.
 */
internal object ProcessingConsent {
    private const val PREFS = "potara_processing_consent"
    private const val KEY = "on_device_face_processing_v1"

    fun isAccepted(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun record(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY, true)
            .commit()
}

internal object ProcessingConsentPolicy {
    private val protectedRoutes = setOf("/source", "/swap", "/swap_video")

    fun blocksApiProcessing(
        method: String,
        path: String,
        consentAccepted: Boolean,
    ): Boolean = method == "POST" && path in protectedRoutes && !consentAccepted
}
