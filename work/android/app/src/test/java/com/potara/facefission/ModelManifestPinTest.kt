package com.potara.facefission

import org.junit.Assert.assertThrows
import org.junit.Test

class ModelManifestPinTest {
    @Test fun rejectsManifestBytesThatDoNotMatchTheApkTrustRoot() {
        assertThrows(IllegalArgumentException::class.java) {
            ModelDownload.verifyManifestDigest("untrusted manifest".toByteArray())
        }
    }
}
