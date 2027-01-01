package com.potara.facefission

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

    @Test fun statusReasonsInclude422AndPreserveUnknownNumericCodes() {
        assertEquals("Unprocessable Content", apiHttpReasonPhrase(422))
        assertEquals("Payload Too Large", apiHttpReasonPhrase(413))
        assertEquals("Too Many Requests", apiHttpReasonPhrase(429))
        assertEquals("Insufficient Storage", apiHttpReasonPhrase(507))
        assertEquals("Status 599", apiHttpReasonPhrase(599))
    }

    @Test fun jsonEscaperEncodesEveryControlCharacterWithoutDroppingData() {
        val value = (0x00..0x1f).map(Int::toChar).joinToString("") + "\u007f"
        val escaped = escapeApiJsonString(value)
        assertFalse(escaped.any { it.code < 0x20 || it.code == 0x7f })
        assertTrue(escaped.contains("\\u0000"))
        assertTrue(escaped.contains("\\b"))
        assertTrue(escaped.contains("\\t"))
        assertTrue(escaped.contains("\\n"))
        assertTrue(escaped.contains("\\f"))
        assertTrue(escaped.contains("\\r"))
        assertTrue(escaped.contains("\\u001f"))
        assertTrue(escaped.contains("\\u007f"))
    }

    @Test fun requestTargetParserAllowsOnlyGetPostAndSafeOriginFormPaths() {
        assertEquals(
            ApiRequestTarget("GET", "/health", ""),
            parseApiRequestTarget("GET /health HTTP/1.1"),
        )
        assertEquals(
            ApiRequestTarget("POST", "/swap", "weight=0.5"),
            parseApiRequestTarget("POST /swap?weight=0.5 HTTP/1.1"),
        )
        listOf(
            "OPTIONS /health HTTP/1.1",
            "GET /health",
            "GET  /health HTTP/1.1",
            "GET /health HTTP/1.1 extra",
            "GET //attacker.example/health HTTP/1.1",
            "GET /%2e%2e/health HTTP/1.1",
            "GET /a/../health HTTP/1.1",
            "GET /a//health HTTP/1.1",
            "GET http://localhost/health HTTP/1.1",
        ).forEach { line ->
            assertThrows(IllegalArgumentException::class.java) { parseApiRequestTarget(line) }
        }
    }

    @Test fun queryParametersArePercentDecodedExactlyOnceAndRejectAmbiguity() {
        assertEquals(
            "mouth_smile=0.25",
            parseApiQuery("edit=mouth_smile%3D0.25")["edit"],
        )
        assertEquals(
            "mouth_smile%3D0.25",
            parseApiQuery("edit=mouth_smile%253D0.25")["edit"],
        )
        assertThrows(IllegalArgumentException::class.java) { parseApiQuery("edit=%GG") }
        assertThrows(IllegalArgumentException::class.java) { parseApiQuery("edit=x=1&edit=y=2") }
        assertThrows(IllegalArgumentException::class.java) { parseApiQuery("edit") }
    }

    @Test fun apiEditorOverrideMustParseBeforeItCanEnableTheEditor() {
        val valid = SwapOptions().apiOverrides(mapOf("edit" to "mouth_smile=0.25"))
        assertTrue(valid.faceEdit)
        assertEquals(0.25f, valid.editor[SwapOptions.EDITOR_SLIDERS.indexOf("mouth_smile")], 0.0001f)

        assertThrows(IllegalArgumentException::class.java) {
            SwapOptions().apiOverrides(mapOf("edit" to ""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            SwapOptions().apiOverrides(mapOf("edit" to "bogus"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            SwapOptions().apiOverrides(mapOf("edit" to "mouth_smile=NaN"))
        }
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
