package com.potara.facefission

import android.content.Context
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import java.io.File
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

    private fun apiVideoFiles(tempDir: File): List<File> =
        tempDir.listFiles { file ->
            file.isFile &&
                (file.name.startsWith("api_in") || file.name.startsWith("api_out")) &&
                file.name.endsWith(".mp4")
        }?.toList().orEmpty()

    @Test fun processingRoutesReturnForbiddenUntilTheUserAcknowledgesConsent() {
        val context = RuntimeEnvironment.getApplication() as Context
        context.getSharedPreferences("potara_processing_consent", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val server = ApiServer(context, allowLan = false) {}
        server.start()
        try {
            val response = request(
                "POST /source HTTP/1.1\r\nHost: 127.0.0.1\r\n" +
                    "Content-Length: 1\r\n\r\nX"
            )
            assertTrue(response, response.startsWith("HTTP/1.1 403 Forbidden\r\n"))
            assertTrue(response, response.contains("CONSENT_REQUIRED"))
        } finally {
            server.stop()
        }
    }

    @Test fun sequentialVideoUploadsUseDistinctFilesAndDeleteBodiesAfterRouting() {
        val context = RuntimeEnvironment.getApplication() as Context
        val server = ApiServer(context, allowLan = false, processingConsentGranted = { true }) {}
        server.availableSpaceBytes = { Long.MAX_VALUE }
        server.start()
        val tempDir = File(context.filesDir, "tmp")
        var first: Socket? = null
        var second: Socket? = null
        try {
            fun openUpload(): Socket {
                val socket = Socket("127.0.0.1", ApiServer.PORT)
                socket.soTimeout = 5_000
                socket.getOutputStream().apply {
                    write(
                        ("POST /swap_video HTTP/1.1\r\nHost: 127.0.0.1\r\n" +
                            "Content-Length: 4\r\n\r\n")
                            .toByteArray(Charsets.US_ASCII)
                    )
                    flush()
                }
                return socket
            }

            fun awaitStaged(): File? {
                val deadline = System.nanoTime() + 5_000_000_000L
                var staged = apiVideoFiles(tempDir).firstOrNull { it.name.startsWith("api_in_") }
                while (staged == null && System.nanoTime() < deadline) {
                    Thread.sleep(10)
                    staged = apiVideoFiles(tempDir).firstOrNull { it.name.startsWith("api_in_") }
                }
                return staged
            }

            fun finishRejectedUpload(socket: Socket): String {
                socket.getOutputStream().apply { write(byteArrayOf(1, 2, 3, 4)); flush() }
                socket.shutdownOutput()
                return socket.getInputStream().readBytes().toString(Charsets.UTF_8)
            }

            first = openUpload()
            val firstFile = awaitStaged() ?: error("first upload did not enter staging")
            val firstPath = firstFile.canonicalPath
            val firstResponse = finishRejectedUpload(first!!)
            assertTrue(firstResponse, firstResponse.startsWith("HTTP/1.1 409 Conflict\r\n"))

            val cleanupDeadline = System.nanoTime() + 5_000_000_000L
            var remaining = apiVideoFiles(tempDir).filter { it.name.startsWith("api_in_") }
            while (remaining.isNotEmpty() && System.nanoTime() < cleanupDeadline) {
                Thread.sleep(10)
                remaining = apiVideoFiles(tempDir).filter { it.name.startsWith("api_in_") }
            }
            assertTrue("first request temp must be deleted: $remaining", remaining.isEmpty())

            second = openUpload()
            val secondFile = awaitStaged() ?: error("second upload did not enter staging")
            assertTrue("sequential requests must not reuse a temp path", firstPath != secondFile.canonicalPath)
            val secondResponse = finishRejectedUpload(second!!)
            assertTrue(secondResponse, secondResponse.startsWith("HTTP/1.1 409 Conflict\r\n"))

            remaining = apiVideoFiles(tempDir).filter { it.name.startsWith("api_in_") }
            val secondCleanupDeadline = System.nanoTime() + 5_000_000_000L
            while (remaining.isNotEmpty() && System.nanoTime() < secondCleanupDeadline) {
                Thread.sleep(10)
                remaining = apiVideoFiles(tempDir).filter { it.name.startsWith("api_in_") }
            }
            assertTrue("second request temp must be deleted: $remaining", remaining.isEmpty())
        } finally {
            runCatching { first?.close() }
            runCatching { second?.close() }
            server.stop()
        }
    }

    @Test fun oneSlowVideoUploadCannotStarveHealthAndSecondVideoGetsBusy() {
        val context = RuntimeEnvironment.getApplication() as Context
        val server = ApiServer(context, allowLan = true, processingConsentGranted = { true }) {}
        server.availableSpaceBytes = { Long.MAX_VALUE }
        val token = server.sessionToken ?: error("LAN token missing")
        server.start()
        val tempDir = File(context.filesDir, "tmp")
        var first: Socket? = null
        var second: Socket? = null
        try {
            fun openSlowVideoUpload(): Socket = Socket("127.0.0.1", ApiServer.PORT).apply {
                soTimeout = 5_000
                getOutputStream().apply {
                    write(
                        ("POST /swap_video HTTP/1.1\r\nHost: 127.0.0.1:8760\r\n" +
                            "X-Auth-Token: $token\r\nOrigin: http://127.0.0.1:8760\r\n" +
                            "Content-Length: 4\r\n\r\n")
                            .toByteArray(Charsets.US_ASCII)
                    )
                    flush()
                }
            }

            fun awaitStaged(count: Int): List<File> {
                val deadline = System.nanoTime() + 5_000_000_000L
                var staged = apiVideoFiles(tempDir).filter { it.name.startsWith("api_in_") }
                while (staged.size < count && System.nanoTime() < deadline) {
                    Thread.sleep(10)
                    staged = apiVideoFiles(tempDir).filter { it.name.startsWith("api_in_") }
                }
                return staged
            }

            first = openSlowVideoUpload()
            assertEquals(1, awaitStaged(1).size)

            // A second upload must be rejected before it can occupy the remaining worker.
            second = openSlowVideoUpload()
            val rejected = second!!.getInputStream().readBytes().toString(Charsets.UTF_8)
            assertTrue(rejected, rejected.startsWith("HTTP/1.1 503 Service Unavailable\r\n"))

            // Health remains responsive while the first client's body is still incomplete.
            val health = request(
                "GET /health HTTP/1.1\r\nHost: 127.0.0.1:8760\r\n\r\n"
            )
            assertTrue(health, health.startsWith("HTTP/1.1 200 OK\r\n"))
            assertTrue(health, health.substringAfter("\r\n\r\n") == "{\"ok\":true}")
        } finally {
            runCatching { first?.close() }
            runCatching { second?.close() }
            val deadline = System.nanoTime() + 5_000_000_000L
            var remaining = apiVideoFiles(tempDir).filter { it.name.startsWith("api_in_") }
            while (remaining.isNotEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(10)
                remaining = apiVideoFiles(tempDir).filter { it.name.startsWith("api_in_") }
            }
            server.stop()
            assertTrue("all abandoned test upload files must be deleted: $remaining", remaining.isEmpty())
        }
    }

    @Test fun lowVideoStorageReturns507BeforeCreatingAnUploadFile() {
        val context = RuntimeEnvironment.getApplication() as Context
        val messages = mutableListOf<String>()
        val server = ApiServer(context, allowLan = false, processingConsentGranted = { true }) { messages.add(it) }
        server.availableSpaceBytes = { 0L }
        server.start()
        val tempDir = File(context.filesDir, "tmp")
        val socket = Socket("127.0.0.1", ApiServer.PORT)
        socket.soTimeout = 5_000
        try {
            socket.getOutputStream().apply {
                write(
                    "POST /swap_video HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 1\r\n\r\nX"
                        .toByteArray(Charsets.US_ASCII)
                )
                flush()
            }
            socket.shutdownOutput()
            val response = socket.getInputStream().readBytes().toString(Charsets.UTF_8)
            assertTrue("response=$response logs=$messages",
                response.startsWith("HTTP/1.1 507 Insufficient Storage\r\n"))
            assertTrue(response, response.contains("need more than 512 MiB, have 0 MiB available"))
            assertTrue(apiVideoFiles(tempDir).none { it.name.startsWith("api_in_") })
        } finally {
            socket.close()
            server.stop()
        }
    }

    @Test fun serverStartSweepsStaleApiVideoFilesOnly() {
        val context = RuntimeEnvironment.getApplication() as Context
        val tempDir = File(context.filesDir, "tmp").apply { mkdirs() }
        val oldTime = System.currentTimeMillis() - 2L * 24 * 60 * 60 * 1000
        val staleInput = File(context.cacheDir, "api_in.mp4").apply {
            writeText("stale")
            setLastModified(oldTime)
        }
        val staleOutput = File(tempDir, "api_out_old.mp4").apply {
            writeText("stale")
            setLastModified(oldTime)
        }
        val activeInput = File(tempDir, "api_in_active.mp4").apply { writeText("active") }
        val unrelated = File(tempDir, "other_video.mp4").apply { writeText("keep") }
        val server = ApiServer(context, allowLan = false, processingConsentGranted = { true }) {}
        try {
            server.start()
            assertTrue("stale input should be removed", !staleInput.exists())
            assertTrue("stale output should be removed", !staleOutput.exists())
            assertTrue("active request temp must be retained", activeInput.exists())
            assertTrue("unrelated cache video should be retained", unrelated.exists())
        } finally {
            server.stop()
            activeInput.delete()
            unrelated.delete()
        }
    }

    @Test fun interruptedVideoUploadDeletesItsPartialInputFile() {
        val context = RuntimeEnvironment.getApplication() as Context
        val server = ApiServer(context, allowLan = false, processingConsentGranted = { true }) {}
        server.start()
        val tempDir = File(context.filesDir, "tmp")
        val socket = Socket("127.0.0.1", ApiServer.PORT)
        socket.soTimeout = 5_000
        try {
            socket.getOutputStream().apply {
                write(
                    "POST /swap_video HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 8\r\n\r\n"
                        .toByteArray(Charsets.US_ASCII)
                )
                write(byteArrayOf(1, 2, 3))
                flush()
                socket.shutdownOutput()
            }
            val response = socket.getInputStream().readBytes().toString(Charsets.UTF_8)
            assertTrue(response, response.startsWith("HTTP/1.1 400 Bad Request\r\n"))
            assertTrue(
                "partial request temp must be deleted: ${apiVideoFiles(tempDir)}",
                apiVideoFiles(tempDir).none { it.name.startsWith("api_in_") },
            )
            // The admission permit must be returned even when the upload disconnects mid-body.
            val retry = request(
                "POST /swap_video HTTP/1.1\r\nHost: 127.0.0.1\r\n" +
                    "Content-Length: 4\r\n\r\n1234"
            )
            assertTrue(retry, retry.startsWith("HTTP/1.1 409 Conflict\r\n"))
        } finally {
            runCatching { socket.close() }
            server.stop()
        }
    }

    @Test fun outputTempIsDeletedWhenPipelineRejectsTheVideoJob() {
        val context = RuntimeEnvironment.getApplication() as Context
        val server = ApiServer(context, allowLan = false, processingConsentGranted = { true }) {}
        val sourceField = ApiServer::class.java.getDeclaredField("warmSource").apply {
            isAccessible = true
        }
        sourceField.set(server, ApiWarmSource(byteArrayOf(1, 2, 3), 1, 1))
        server.start()
        val tempDir = File(context.filesDir, "tmp")
        try {
            val response = request(
                "POST /swap_video HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 4\r\n\r\n1234"
            )
            assertTrue(response, !response.startsWith("HTTP/1.1 409 Conflict\r\n"))
            assertTrue(
                "input/output request temps must be deleted: ${apiVideoFiles(tempDir)}",
                apiVideoFiles(tempDir).none {
                    it.name.startsWith("api_in_") || it.name.startsWith("api_out_")
                },
            )
        } finally {
            server.stop()
        }
    }

    @Test fun addressTokenBucketReturns429AfterItsConfiguredBurst() {
        val context = RuntimeEnvironment.getApplication() as Context
        val server = ApiServer(context, allowLan = true, processingConsentGranted = { true }) {}
        server.addressRateLimiter = ApiAddressRateLimiter(
            capacity = 2,
            refillTokensPerSecond = 0.0001,
        )
        server.start()
        try {
            val first = request(
                "GET /health HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n"
            )
            val second = request(
                "GET /health HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n"
            )
            val limited = request(
                "GET /health HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n"
            )
            assertTrue(first, first.startsWith("HTTP/1.1 200 OK\r\n"))
            assertTrue(second, second.startsWith("HTTP/1.1 200 OK\r\n"))
            assertTrue(limited, limited.startsWith("HTTP/1.1 429 Too Many Requests\r\n"))
        } finally {
            server.stop()
        }
    }

    @Test fun lanModeProtectsApiRoutesAndOnlyExposesMinimalUnauthenticatedHealth() {
        val context = RuntimeEnvironment.getApplication() as Context
        val logs = java.util.concurrent.CopyOnWriteArrayList<String>()
        val server = ApiServer(context, allowLan = true, processingConsentGranted = { true }) { logs.add(it) }
        val token = server.sessionToken ?: error("LAN session token was not generated")
        assertTrue("session token should contain 256 bits of URL-safe secret", token.length == 43)
        server.start()
        try {
            val page = request(
                "GET / HTTP/1.1\r\nHost: 127.0.0.1:8760\r\n\r\n"
            )
            assertTrue(page, page.startsWith("HTTP/1.1 200 OK\r\n"))

            val publicHealth = request(
                "GET /health HTTP/1.1\r\nHost: 127.0.0.1:8760\r\n\r\n"
            )
            val publicHealthBody = publicHealth.substringAfter("\r\n\r\n")
            assertTrue(publicHealth, publicHealth.startsWith("HTTP/1.1 200 OK\r\n"))
            assertTrue(publicHealthBody, publicHealthBody == "{\"ok\":true}")
            assertFalse(publicHealthBody.contains("tier"))
            assertFalse(publicHealthBody.contains("version"))
            assertFalse(publicHealthBody.contains("holder"))

            val protected = request(
                "POST /source HTTP/1.1\r\nHost: 127.0.0.1:8760\r\n" +
                    "Origin: http://127.0.0.1:8760\r\nContent-Length: 4\r\n\r\n1234"
            )
            assertTrue(protected, protected.startsWith("HTTP/1.1 401 Unauthorized\r\n"))

            val wrongHost = request(
                "GET /health HTTP/1.1\r\nHost: attacker.example:8760\r\n\r\n"
            )
            assertTrue(wrongHost, wrongHost.startsWith("HTTP/1.1 403 Forbidden\r\n"))

            val invalidToken = request(
                "GET /health HTTP/1.1\r\nHost: 127.0.0.1:8760\r\n" +
                    "X-Auth-Token: wrong\r\n\r\n"
            )
            assertTrue(invalidToken, invalidToken.startsWith("HTTP/1.1 401 Unauthorized\r\n"))

            val detailedHealth = request(
                "GET /health HTTP/1.1\r\nHost: 127.0.0.1:8760\r\n" +
                    "X-Auth-Token: $token\r\n\r\n"
            )
            // A valid token must get past auth. Robolectric has no real device probe, so
            // ModelPaths.backend may return a 500 before detailed health can be assembled.
            assertFalse("response=$detailedHealth logs=$logs", detailedHealth.startsWith("HTTP/1.1 401 Unauthorized\r\n"))
            assertFalse("response=$detailedHealth logs=$logs", detailedHealth.startsWith("HTTP/1.1 403 Forbidden\r\n"))
        } finally {
            server.stop()
        }
    }

    @Test fun lanPostRequiresValidTokenAndSameOriginBeforeReadingItsBody() {
        val context = RuntimeEnvironment.getApplication() as Context
        val logs = java.util.concurrent.CopyOnWriteArrayList<String>()
        val server = ApiServer(context, allowLan = true, processingConsentGranted = { true }) { logs.add(it) }
        val token = server.sessionToken ?: error("LAN session token was not generated")
        server.start()
        try {
            val unauthenticatedMalformedEdit = request(
                "POST /swap?edit=bogus HTTP/1.1\r\n" +
                    "Host: 127.0.0.1:8760\r\nOrigin: http://127.0.0.1:8760\r\n" +
                    "Content-Length: 4\r\n\r\n"
            )
            assertTrue(
                unauthenticatedMalformedEdit,
                unauthenticatedMalformedEdit.startsWith("HTTP/1.1 401 Unauthorized\r\n"),
            )

            val missingOrigin = request(
                "POST /source HTTP/1.1\r\nHost: 127.0.0.1:8760\r\n" +
                    "X-Auth-Token: $token\r\nContent-Length: 4\r\n\r\n1234"
            )
            assertTrue(missingOrigin, missingOrigin.startsWith("HTTP/1.1 403 Forbidden\r\n"))

            val wrongOrigin = request(
                "POST /source HTTP/1.1\r\nHost: 127.0.0.1:8760\r\n" +
                    "Origin: http://attacker.example:8760\r\nX-Auth-Token: $token\r\n" +
                    "Content-Length: 4\r\n\r\n1234"
            )
            assertTrue(wrongOrigin, wrongOrigin.startsWith("HTTP/1.1 403 Forbidden\r\n"))

            val wrongHost = request(
                "POST /source HTTP/1.1\r\nHost: attacker.example:8760\r\n" +
                    "Origin: http://attacker.example:8760\r\nX-Auth-Token: $token\r\n" +
                    "Content-Length: 4\r\n\r\n1234"
            )
            assertTrue(wrongHost, wrongHost.startsWith("HTTP/1.1 403 Forbidden\r\n"))

            val accepted = request(
                "POST /source HTTP/1.1\r\nHost: 127.0.0.1:8760\r\n" +
                    "Origin: http://127.0.0.1:8760\r\nX-Auth-Token: $token\r\n" +
                    "Content-Length: 4\r\n\r\n1234"
            )
            // Invalid image bytes reach image decoding only after the token and Origin pass.
            assertFalse("response=$accepted logs=$logs", accepted.startsWith("HTTP/1.1 401 Unauthorized\r\n"))
            assertFalse("response=$accepted logs=$logs", accepted.startsWith("HTTP/1.1 403 Forbidden\r\n"))
        } finally {
            server.stop()
        }
    }

    @Test fun loopbackModeDoesNotRequireTokenOrPostOriginButStillChecksHost() {
        val context = RuntimeEnvironment.getApplication() as Context
        val logs = java.util.concurrent.CopyOnWriteArrayList<String>()
        val server = ApiServer(context, allowLan = false, processingConsentGranted = { true }) { logs.add(it) }
        assertTrue(server.sessionToken == null)
        server.start()
        try {
            val localPost = request(
                "POST /source HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 4\r\n\r\n1234"
            )
            assertFalse("response=$localPost logs=$logs", localPost.startsWith("HTTP/1.1 401 Unauthorized\r\n"))
            assertFalse("response=$localPost logs=$logs", localPost.startsWith("HTTP/1.1 403 Forbidden\r\n"))

            val hostileHost = request(
                "GET / HTTP/1.1\r\nHost: attacker.example:8760\r\n\r\n"
            )
            assertTrue(hostileHost, hostileHost.startsWith("HTTP/1.1 403 Forbidden\r\n"))
        } finally {
            server.stop()
        }
    }

    @Test fun unsafeRequestLinesAndPathsReturn400AtTheSocketBoundary() {
        val server = ApiServer(RuntimeEnvironment.getApplication(), allowLan = false, processingConsentGranted = { true }) {}
        server.start()
        try {
            val invalidLines = listOf(
                "OPTIONS /health HTTP/1.1",
                "GET /health",
                "GET  /health HTTP/1.1",
                "GET /health HTTP/1.1 extra",
                "GET //attacker.example/health HTTP/1.1",
                "GET /%2e%2e/health HTTP/1.1",
                "GET /a/../health HTTP/1.1",
                "GET /a//health HTTP/1.1",
                "GET http://127.0.0.1/health HTTP/1.1",
            )
            invalidLines.forEach { line ->
                val response = request("$line\r\nHost: 127.0.0.1\r\n\r\n")
                assertTrue("line=$line response=$response", response.startsWith("HTTP/1.1 400 Bad Request\r\n"))
            }
        } finally {
            server.stop()
        }
    }

    @Test fun invalidEditQueryIsRejectedBeforePipelineOrImageDecode() {
        val server = ApiServer(RuntimeEnvironment.getApplication(), allowLan = false, processingConsentGranted = { true }) {}
        server.start()
        try {
            listOf(
                "/swap?edit=bogus",
                "/swap?edit=",
                "/swap?edit=mouth_smile%253D0.25",
            ).forEach { target ->
                val response = request(
                    "POST $target HTTP/1.1\r\n" +
                        "Host: 127.0.0.1\r\nContent-Length: 0\r\n\r\n"
                )
                assertTrue("target=$target response=$response",
                    response.startsWith("HTTP/1.1 400 Bad Request\r\n"))
            }

            // A single decode makes this valid edit syntax. With no warm source, routing
            // reaches the ordinary source-required response instead of rejecting the query.
            val valid = request(
                "POST /swap?edit=mouth_smile%3D0.25 HTTP/1.1\r\n" +
                    "Host: 127.0.0.1\r\nContent-Length: 0\r\n\r\n"
            )
            assertTrue(valid, valid.startsWith("HTTP/1.1 409 Conflict\r\n"))
        } finally {
            server.stop()
        }
    }

    @Test fun stopClosesIdleClientsAndWaitsForRequestWorkers() {
        val server = ApiServer(RuntimeEnvironment.getApplication(), allowLan = false, processingConsentGranted = { true }) {}
        server.start()
        val socket = Socket("127.0.0.1", ApiServer.PORT)
        socket.soTimeout = 1_000
        try {
            val connectionsField = ApiServer::class.java.getDeclaredField("activeConnections").apply {
                isAccessible = true
            }
            val connections = connectionsField.get(server) as Set<*>
            val deadline = System.currentTimeMillis() + 1_000
            while (connections.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(10)
            }
            assertTrue("accepted client should be tracked before stop", connections.isNotEmpty())

            server.stop()

            assertEquals(-1, socket.getInputStream().read())
            val workersField = ApiServer::class.java.getDeclaredField("workers").apply {
                isAccessible = true
            }
            val workers = workersField.get(server) as java.util.concurrent.ExecutorService
            assertTrue("worker executor should be terminated before stop returns", workers.isTerminated)
        } finally {
            runCatching { socket.close() }
            server.stop()
        }
    }

    @Test fun stopUsesBoundedPipelineAcquireAndDoesNotReleaseAnotherOwnersNativeState() {
        val server = ApiServer(RuntimeEnvironment.getApplication(), allowLan = false, processingConsentGranted = { true }) {}
        server.stopPipeAcquireTimeoutMs = 20
        val loadedField = ApiServer::class.java.getDeclaredField("loadedOpts").apply {
            isAccessible = true
        }
        loadedField.set(server, SwapOptions())
        server.start()
        assertTrue(PipeGuard.acquire("api-stop-test-owner"))
        try {
            server.stop()
            assertEquals("api-stop-test-owner", PipeGuard.holder)
            assertTrue("loaded state must be retained when the permit is still owned", loadedField.get(server) != null)
        } finally {
            PipeGuard.release()
        }
    }

    @Test fun stoppedServerRejectsRestartInsteadOfSilentlyUsingADeadExecutor() {
        val server = ApiServer(RuntimeEnvironment.getApplication(), allowLan = false, processingConsentGranted = { true }) {}
        server.start()
        server.stop()

        val error = org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            server.start()
        }
        assertTrue(error.message?.contains("cannot be restarted") == true)
    }

    @Test fun healthEndpointRespondsOnLoopback() {
        val context = RuntimeEnvironment.getApplication() as Context
        val server = ApiServer(context, allowLan = false, processingConsentGranted = { true }) {}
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
        val server = ApiServer(RuntimeEnvironment.getApplication(), allowLan = false, processingConsentGranted = { true }) {}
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
        val server = ApiServer(RuntimeEnvironment.getApplication(), allowLan = false, processingConsentGranted = { true }) {}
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
