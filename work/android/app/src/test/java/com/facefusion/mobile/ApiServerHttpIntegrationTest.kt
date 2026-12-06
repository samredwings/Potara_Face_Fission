package com.facefusion.mobile

import android.content.Context
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import java.net.Socket

@RunWith(RobolectricTestRunner::class)
class ApiServerHttpIntegrationTest {
    private fun request(raw: String): String {
        val socket = Socket("127.0.0.1", ApiServer.PORT)
        socket.soTimeout = 5_000
        socket.use {
            it.getOutputStream().write(raw.toByteArray(Charsets.US_ASCII))
            it.getOutputStream().flush()
            it.shutdownOutput()
            return it.getInputStream().readBytes().toString(Charsets.UTF_8)
        }
    }

    @Test fun healthEndpointRespondsOnLoopback() {
        val context = RuntimeEnvironment.getApplication() as Context
        val server = ApiServer(context, allowLan = false) {}
        server.start()
        try {
            val response = request("GET / HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
            assertTrue("response=" + response, response.startsWith("HTTP/1.1 200 OK\r\n"))
            assertTrue(response.contains("Potara Face Fission"))
        } finally {
            server.stop()
        }
    }

    @Test fun ambiguousTransferEncodingIsRejectedAtSocketBoundary() {
        val server = ApiServer(RuntimeEnvironment.getApplication(), allowLan = false) {}
        server.start()
        try {
            val response = request(
                "POST /source HTTP/1.1\r\nHost: 127.0.0.1\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n"
            )
            assertTrue(response.startsWith("HTTP/1.1 400 Bad Request\r\n"))
            assertTrue(response.contains("Transfer-Encoding is unsupported"))
        } finally {
            server.stop()
        }
    }

    @Test fun duplicateContentLengthIsRejectedAtSocketBoundary() {
        val server = ApiServer(RuntimeEnvironment.getApplication(), allowLan = false) {}
        server.start()
        try {
            val response = request(
                "POST /source HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 0\r\ncontent-length: 0\r\n\r\n"
            )
            assertTrue(response.startsWith("HTTP/1.1 400 Bad Request\r\n"))
            assertTrue(response.contains("duplicate Content-Length is ambiguous"))
        } finally {
            server.stop()
        }
    }
}
