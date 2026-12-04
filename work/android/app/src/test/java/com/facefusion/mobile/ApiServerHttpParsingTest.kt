package com.facefusion.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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

    @Test fun rejectsMalformedHeaderLinesAndObsoleteFolding() {
        assertThrows(IllegalArgumentException::class.java) {
            parseApiHeaders(listOf("Host localhost"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseApiHeaders(listOf(" Content-Length: 4"))
        }
    }
}
