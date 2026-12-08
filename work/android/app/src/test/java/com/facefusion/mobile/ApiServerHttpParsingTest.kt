package com.facefusion.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiServerHttpParsingTest {
    @Test fun acceptsOrdinaryContentLengthAndCaseInsensitiveNames() {
        assertEquals(
            mapOf("host" to "127.0.0.1:8760", "content-length" to "12", "content-type" to "image/jpeg"),
            parseApiHeaders(listOf("Host: 127.0.0.1:8760", "Content-Length: 12", "content-type: image/jpeg")),
        )
    }

    @Test fun rejectsTransferEncodingBecauseChunkedBodiesAreUnsupported() {
        assertThrows(IllegalArgumentException::class.java) {
            parseApiHeaders(listOf("Transfer-Encoding: chunked"))
        }
    }

    @Test fun rejectsDuplicateContentLengthToAvoidRequestSmugglingAmbiguity() {
        assertThrows(IllegalArgumentException::class.java) {
            parseApiHeaders(listOf("Content-Length: 3", "content-length: 3"))
        }
    }

    @Test fun rejectsMalformedAndNegativeContentLength() {
        assertThrows(IllegalArgumentException::class.java) {
            parseApiHeaders(listOf("Content-Length: -1"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseApiHeaders(listOf("Content-Length: twelve"))
        }
    }

    @Test fun apiImageDecodePolicyRejectsImagesAboveThePixelBudgetBeforeDecode() {
        assertThrows(ApiImageTooLarge::class.java) {
            ApiImageDecodePolicy.sampleSize(12_000, 12_000)
        }
        assertThrows(ApiImageTooLarge::class.java) {
            ApiImageDecodePolicy.sampleSize(Int.MAX_VALUE, Int.MAX_VALUE)
        }
        assertEquals(16_000_000L, ApiImageDecodePolicy.MAX_DECODE_PIXELS)
    }

    @Test fun apiImageDecodePolicySamplesLongEdgesWithoutExceedingThePixelBudget() {
        assertEquals(3, ApiImageDecodePolicy.sampleSize(12_000, 1_000))
        assertEquals(1, ApiImageDecodePolicy.sampleSize(4_000, 4_000))
        assertEquals(4_096, ApiImageDecodePolicy.MAX_DECODE_EDGE)
    }

    @Test fun apiImageDecodePolicyRejectsEmptyOrNegativeDimensions() {
        assertThrows(IllegalArgumentException::class.java) {
            ApiImageDecodePolicy.sampleSize(0, 10)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ApiImageDecodePolicy.sampleSize(10, -1)
        }
    }

    @Test fun videoStoragePolicyRequiresMoreThanTwoMaximumUploadsOfFreeSpace() {
        val required = ApiServer.MAX_UPLOAD * 2
        assertEquals(null, ApiVideoStoragePolicy.insufficientMessage(required + 1, required))
        val message = ApiVideoStoragePolicy.insufficientMessage(required, required)
        assertTrue(message?.contains("512 MiB") == true)
        assertTrue(message?.contains("have 512 MiB available") == true)
        assertTrue(ApiVideoStoragePolicy.insufficientMessage(0, required)?.contains("have 0 MiB") == true)
    }

    @Test fun lanSessionTokenIsRandomUrlSafeAndRequiresAnExactConstantTimeMatch() {
        val first = ApiLanSecurityPolicy.newSessionToken()
        val second = ApiLanSecurityPolicy.newSessionToken()
        assertEquals(43, first.length)
        assertTrue(first.matches(Regex("[A-Za-z0-9_-]{43}")))
        assertNotEquals(first, second)
        assertTrue(ApiLanSecurityPolicy.tokenMatches(first, first))
        assertFalse(ApiLanSecurityPolicy.tokenMatches(first, second))
        assertFalse(ApiLanSecurityPolicy.tokenMatches(first, first.dropLast(1)))
        assertFalse(ApiLanSecurityPolicy.tokenMatches(first, null))
    }

    @Test fun hostAllowListRejectsRemoteAuthoritiesAndBadPorts() {
        val allowed = setOf("127.0.0.1", "localhost", "192.168.1.20")
        assertTrue(ApiLanSecurityPolicy.hostAllowed("127.0.0.1:8760", allowed, 8760))
        assertTrue(ApiLanSecurityPolicy.hostAllowed("192.168.1.20", allowed, 8760))
        assertFalse(ApiLanSecurityPolicy.hostAllowed("attacker.example:8760", allowed, 8760))
        assertFalse(ApiLanSecurityPolicy.hostAllowed("192.168.1.20:80", allowed, 8760))
        assertFalse(ApiLanSecurityPolicy.hostAllowed("user@192.168.1.20:8760", allowed, 8760))
        assertFalse(ApiLanSecurityPolicy.hostAllowed(null, allowed, 8760))
    }

    @Test fun postOriginMustBeHttpSameHostAndSamePort() {
        assertTrue(ApiLanSecurityPolicy.sameOrigin(
            "http://192.168.1.20:8760", "192.168.1.20:8760", 8760,
        ))
        assertFalse(ApiLanSecurityPolicy.sameOrigin(null, "192.168.1.20:8760", 8760))
        assertFalse(ApiLanSecurityPolicy.sameOrigin(
            "http://attacker.example:8760", "192.168.1.20:8760", 8760,
        ))
        assertFalse(ApiLanSecurityPolicy.sameOrigin(
            "https://192.168.1.20:8760", "192.168.1.20:8760", 8760,
        ))
        assertFalse(ApiLanSecurityPolicy.sameOrigin(
            "http://192.168.1.20:80", "192.168.1.20:8760", 8760,
        ))
        assertFalse(ApiLanSecurityPolicy.sameOrigin(
            "http://192.168.1.20:8760/path", "192.168.1.20:8760", 8760,
        ))
    }

    @Test fun rejectsMalformedHeaderLinesAndObsoleteFolding() {
        assertThrows(IllegalArgumentException::class.java) {
            parseApiHeaders(listOf("Host localhost"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseApiHeaders(listOf(" Content-Length: 4"))
        }
    }
}
