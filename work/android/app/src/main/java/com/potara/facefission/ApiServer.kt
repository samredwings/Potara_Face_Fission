package com.potara.facefission

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.Base64
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.Semaphore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** A decoded API image would exceed the configured memory-safe pixel budget. */
internal class ApiImageTooLarge(message: String) : Exception(message)

/** Header-only image bounds checked before ImageDecoder allocates a pixel buffer. */
internal object ApiImageDecodePolicy {
    const val MAX_DECODE_EDGE = 4096
    const val MAX_DECODE_PIXELS = 16_000_000L

    fun sampleSize(width: Int, height: Int): Int {
        require(width > 0 && height > 0) { "empty image" }
        val w = width.toLong()
        val h = height.toLong()
        if (w * h > MAX_DECODE_PIXELS) {
            throw ApiImageTooLarge("image too large: ${w}x${h}")
        }
        val edge = maxOf(w, h)
        return if (edge > MAX_DECODE_EDGE) {
            ((edge + MAX_DECODE_EDGE - 1) / MAX_DECODE_EDGE).toInt()
        } else {
            1
        }
    }
}

internal class ApiInsufficientStorage(message: String) : Exception(message)

internal class ApiRequestRejected(
    val statusCode: Int,
    message: String,
) : Exception(message)

/** LAN authentication and authority checks, isolated for deterministic regression tests. */
internal object ApiLanSecurityPolicy {
    private val random = SecureRandom()

    fun newSessionToken(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun tokenMatches(expected: String, supplied: String?): Boolean {
        if (supplied == null || supplied.length != expected.length) return false
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.US_ASCII),
            supplied.toByteArray(Charsets.US_ASCII),
        )
    }

    fun hostAllowed(hostHeader: String?, allowedHosts: Set<String>, port: Int): Boolean {
        val uri = authorityUri(hostHeader) ?: return false
        val host = uri.host?.removeSurrounding("[", "]")?.lowercase(Locale.ROOT) ?: return false
        val effectivePort = if (uri.port < 0) port else uri.port
        return effectivePort == port &&
            uri.rawUserInfo == null &&
            uri.rawPath.isNullOrEmpty() &&
            uri.rawQuery == null &&
            uri.rawFragment == null &&
            host in allowedHosts
    }

    fun sameOrigin(origin: String?, hostHeader: String, port: Int): Boolean {
        if (origin.isNullOrBlank()) return false
        val hostUri = authorityUri(hostHeader) ?: return false
        val originUri = runCatching { URI(origin) }.getOrNull() ?: return false
        val requestHost = hostUri.host?.removeSurrounding("[", "]")?.lowercase(Locale.ROOT)
            ?: return false
        val originHost = originUri.host?.removeSurrounding("[", "]")?.lowercase(Locale.ROOT)
            ?: return false
        val requestPort = if (hostUri.port < 0) port else hostUri.port
        return originUri.scheme.equals("http", ignoreCase = true) &&
            originUri.port == port &&
            originUri.rawUserInfo == null &&
            originUri.rawPath.isNullOrEmpty() &&
            originUri.rawQuery == null &&
            originUri.rawFragment == null &&
            requestPort == port &&
            requestHost == originHost
    }

    private fun authorityUri(authority: String?): URI? {
        if (authority.isNullOrBlank()) return null
        return runCatching { URI("http://$authority") }.getOrNull()
    }
}

/** One immutable source-face generation; never publish its buffer and dimensions separately. */
internal data class ApiWarmSource(
    val bgr: ByteArray,
    val width: Int,
    val height: Int,
)

/** Bounded per-address token bucket for accepted API connections. */
internal class ApiAddressRateLimiter(
    private val capacity: Int = 20,
    private val refillTokensPerSecond: Double = 2.0,
    private val maxTrackedAddresses: Int = 256,
    private val idleExpiryMs: Long = 60_000L,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private data class Bucket(
        var tokens: Double,
        var updatedAtMs: Long,
        var lastSeenAtMs: Long,
    )

    private val buckets = LinkedHashMap<String, Bucket>()

    init {
        require(capacity > 0)
        require(refillTokensPerSecond > 0.0 && refillTokensPerSecond.isFinite())
        require(maxTrackedAddresses > 0)
        require(idleExpiryMs > 0L)
    }

    @Synchronized
    fun allow(address: String): Boolean {
        val key = address.ifBlank { "unknown" }
        val now = clockMs()
        var bucket = buckets[key]
        if (bucket == null) {
            val iterator = buckets.entries.iterator()
            while (iterator.hasNext()) {
                if (now - iterator.next().value.lastSeenAtMs >= idleExpiryMs) iterator.remove()
            }
            // Never let a stream of new source addresses grow this map without bound.
            if (buckets.size >= maxTrackedAddresses) return false
            bucket = Bucket(capacity.toDouble(), now, now)
            buckets[key] = bucket
        }

        val elapsedMs = (now - bucket.updatedAtMs).coerceAtLeast(0L)
        bucket.tokens = minOf(
            capacity.toDouble(),
            bucket.tokens + elapsedMs.toDouble() * refillTokensPerSecond / 1_000.0,
        )
        bucket.updatedAtMs = now
        bucket.lastSeenAtMs = now
        if (bucket.tokens < 1.0) return false
        bucket.tokens -= 1.0
        return true
    }
}

internal object ApiVideoStoragePolicy {
    private const val MIB = 1024L * 1024L

    fun insufficientMessage(availableBytes: Long, requiredBytes: Long): String? {
        val available = availableBytes.coerceAtLeast(0L)
        val required = requiredBytes.coerceAtLeast(0L)
        if (available > required) return null
        return "insufficient free storage: need more than " + (required / MIB) +
            " MiB, have " + (available / MIB) + " MiB available"
    }
}

/**
 * The swap, over HTTP, so a PC can drive the phone's NPU.
 *
 * Local Dream solves this by making the inference itself a standalone native server and
 * reducing its app to a launcher. That shape does not fit here, and copying it would be a
 * mistake: on this project the pipeline is native but three things around it are not.
 * Video decoding and encoding use MediaCodec and MediaExtractor, which are Android APIs
 * with no native equivalent in this tree; and the models live in the app's own external
 * files dir. Keeping the server inside the app lets it share the same pipeline lifecycle,
 * model paths, and exclusive-use guard as the screen.
 *
 * ## The API
 *
 * Bodies are raw bytes, not multipart: the client is `curl --data-binary @file`, and a
 * multipart parser is a hundred lines that can only add ways to be wrong.
 *
 * ```
 * GET  /                           -> the web UI, a single self-contained page
 * GET  /health                      -> minimal liveness JSON without a token; detail with token
 * POST /source   <image bytes>      -> JSON: validates and sets the face to swap FROM
 * POST /swap     <image bytes>      -> image/png, the swapped still
 * POST /swap_video <mp4 bytes>      -> video/mp4, the whole clip (blocks; can take minutes)
 * ```
 *
 * Options come from whatever the app's Advanced panel is set to, overridable per request
 * with a query string: `/swap?weight=0.8&boost=2&enhancer=1&largest=1&blur=0.3`.
 *
 * Every response is `Connection: close` with a Content-Length. Keep-alive buys nothing when
 * a single request occupies the NPU for the whole time it is open.
 *
 * ## Processing constraints
 *
 * - The source endpoint decodes the image and requires a usable source face before it
 *   stores the embedding. Still and video targets use the same native processing pipeline
 *   as the app's screen workflows.
 * - One job at a time, through [PipeGuard]. A request that arrives while the screen is
 *   swapping gets 503 rather than sharing a global the C++ side assumes is exclusive.
 */
class ApiServer(
    private val ctx: Context,
    /**
     * 0.0.0.0 rather than loopback. Off by default. LAN mode creates a fresh 256-bit
     * session token on each start; protected routes require it. Host and POST Origin are
     * validated before the request body is accepted. Loopback mode remains
     * available for local clients and `adb forward`.
     */
    private val allowLan: Boolean,
    private val processingConsentGranted: () -> Boolean = { ProcessingConsent.isAccepted(ctx) },
    private val log: (String) -> Unit,
) {

    /** Ephemeral credential for this server instance; never written to disk or logs. */
    val sessionToken: String? = if (allowLan) ApiLanSecurityPolicy.newSessionToken() else null

    // Injectable so disk-full handling can be exercised deterministically in Robolectric.
    internal var availableSpaceBytes: (File) -> Long = { it.usableSpace }

    private var socket: ServerSocket? = null
    private val running = AtomicBoolean(false)
    private val activeConnections = ConcurrentHashMap.newKeySet<Socket>()
    internal var addressRateLimiter = ApiAddressRateLimiter()
    // Only one video upload/swap may hold an HTTP worker for an extended period.
    private val videoRequestPermit = Semaphore(1)

    /** Test seam for proving stop never releases another owner's native pipeline. */
    internal var stopPipeAcquireTimeoutMs: Long = STOP_PIPE_ACQUIRE_TIMEOUT_MS
    // Two threads, not one: a client that opens a connection and stalls would otherwise
    // hold the door shut for everyone. The NPU work behind them is serialised by PipeGuard
    // regardless, so this is about liveness, not parallelism.
    private val workers = ThreadPoolExecutor(
        2, 2, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(MAX_QUEUED_CONNECTIONS),
        ThreadPoolExecutor.AbortPolicy(),
    )

    // ---- the warm pipeline, across requests
    //
    // Reloading the models per request costs seconds; a PC feeding frames would spend all
    // of its time there. So the source and the loaded options are kept, and reloaded only
    // when they are actually stale -- see PipeGuard.sequence for how "someone else used the
    // pipeline in between" is detected without asking every other caller to announce itself.
    @Volatile private var warmSource: ApiWarmSource? = null
    private var loadedOpts: SwapOptions? = null
    // Accessed only while PipeGuard is held. Identity ties the native source to one snapshot.
    private var appliedSource: ApiWarmSource? = null
    private var lastSeq = -2

    @Synchronized
    fun start(): Int {
        check(!workers.isShutdown) {
            "ApiServer cannot be restarted after stop(); construct a new instance"
        }
        check(!running.get()) { "ApiServer is already running" }
        cleanupStaleVideoFiles()
        val addr = if (allowLan) InetAddress.getByName("0.0.0.0")
                   else InetAddress.getByName("127.0.0.1")
        val s = ServerSocket()
        try {
            s.reuseAddress = true
            s.bind(InetSocketAddress(addr, PORT), 8)
        } catch (t: Throwable) {
            runCatching { s.close() }
            throw t
        }
        socket = s
        running.set(true)
        Thread({ acceptLoop(s) }, "ffapi-accept").apply { isDaemon = true }.start()
        log("API listening on " + (if (allowLan) lanUrl(ctx) else "http://127.0.0.1:$PORT"))
        return s.localPort
    }

    /** Non-blocking front half used by Android's foreground-service timeout callback. */
    @Synchronized
    fun requestStop() {
        running.set(false)
        runCatching { socket?.close() }
        socket = null
        activeConnections.toList().forEach { connection -> runCatching { connection.close() } }
        activeConnections.clear()
        workers.shutdownNow()
    }

    @Synchronized
    fun stop() {
        requestStop()
        val workersStopped = try {
            workers.awaitTermination(WORKER_SHUTDOWN_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (!workersStopped) {
            log("API workers did not terminate within " + WORKER_SHUTDOWN_TIMEOUT_MS + " ms")
        }

        // A native call may ignore interruption. Wait only for a bounded time and NEVER
        // release its globals unless the process-wide pipeline permit is actually available.
        val acquired = workersStopped && !Thread.currentThread().isInterrupted &&
            PipeGuard.acquire("api-stop", stopPipeAcquireTimeoutMs)
        if (acquired) {
            try {
                if (loadedOpts != null) NativePipe.release()
            } finally {
                loadedOpts = null
                appliedSource = null
                PipeGuard.release()
            }
        } else if (loadedOpts != null) {
            log("API native state retained; pipeline is still owned by " +
                (PipeGuard.holder ?: "another caller"))
        }
        log("API stopped")
    }

    private fun acceptLoop(s: ServerSocket) {
        while (running.get()) {
            val conn = try { s.accept() } catch (e: Exception) {
                if (running.get()) log("accept failed: " + e.message)
                return
            }
            val remoteAddress = conn.inetAddress?.hostAddress?.substringBefore('%') ?: "unknown"
            if (!addressRateLimiter.allow(remoteAddress)) {
                runCatching {
                    respond(conn.getOutputStream(), 429, "application/json",
                        json("error" to "too many requests from this address"))
                }
                runCatching { conn.close() }
                continue
            }
            activeConnections.add(conn)
            try {
                workers.execute {
                    try {
                        handle(conn)
                    } finally {
                        activeConnections.remove(conn)
                    }
                }
            } catch (e: RejectedExecutionException) {
                activeConnections.remove(conn)
                runCatching { conn.close() }
                if (running.get()) log("request worker rejected connection: " + e.message)
            }
        }
    }

    // ------------------------------------------------------------------ HTTP

    private class Request(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val headers: Map<String, String>,
        val body: ByteArray,
        /**
         * Set instead of [body] for uploads that are too big to hold.
         *
         * A clip arrived as: the request body in a ByteArray, a copy written to a temp
         * file, and then the finished mp4 read back into a third array to be sent. Three
         * full copies of the same video in a heap that also has ~275 MB of context
         * binaries in it -- the process was killed mid-job, which from the client looks
         * exactly like the server hanging up.
         */
        val bodyFile: File? = null,
        val authenticated: Boolean,
        /** The request owns the single video-upload admission permit until route cleanup. */
        val videoPermitHeld: Boolean = false,
    )

    private fun handle(conn: Socket) {
        conn.soTimeout = READ_TIMEOUT_MS
        conn.use { c ->
            val out = c.getOutputStream()
            val req = try { readRequest(BufferedInputStream(c.getInputStream()), c) } catch (e: ApiInsufficientStorage) {
                respond(out, 507, "application/json", json("error" to e.message))
                return
            } catch (e: ApiRequestRejected) {
                respond(out, e.statusCode, "application/json", json("error" to e.message))
                return
            } catch (e: Exception) {
                respond(out, 400, "text/plain", ("bad request: " + e.message).toByteArray())
                return
            }
            if (req == null) { respond(out, 400, "text/plain", "bad request".toByteArray()); return }

            try {
                try {
                    route(req, out)
                } catch (e: ApiInsufficientStorage) {
                    respond(out, 507, "application/json", json("error" to e.message))
                } catch (t: Throwable) {
                    log("500 " + req.path + ": " + describe(t))
                    respond(out, 500, "application/json", json("error" to describe(t)))
                }
            } finally {
                req.bodyFile?.let { file ->
                    if (file.exists() && !file.delete())
                        log("could not delete API input temp: " + file.name)
                }
                if (req.videoPermitHeld) videoRequestPermit.release()
            }
        }
    }

    private fun videoTempDir(requiredFreeBytes: Long): File {
        val dir = File(ctx.filesDir, "tmp")
        if ((!dir.exists() && !dir.mkdirs()) || !dir.isDirectory || !dir.canWrite()) {
            throw ApiInsufficientStorage("video temp directory is not writable: " + dir.absolutePath)
        }
        val message = ApiVideoStoragePolicy.insufficientMessage(availableSpaceBytes(dir), requiredFreeBytes)
        if (message != null) throw ApiInsufficientStorage(message)
        return dir
    }

    /** Remove abandoned video bodies/results from both old and current temp locations. */
    private fun cleanupStaleVideoFiles() {
        val staleBefore = System.currentTimeMillis() - STALE_VIDEO_TEMP_AGE_MS
        listOf(ctx.cacheDir, File(ctx.filesDir, "tmp")).forEach { dir ->
            val stale = dir.listFiles { file ->
                file.isFile &&
                    (file.name.startsWith("api_in") || file.name.startsWith("api_out")) &&
                    file.name.endsWith(".mp4") &&
                    file.lastModified() < staleBefore
            } ?: return@forEach
            stale.forEach { file ->
                if (!file.delete()) log("could not delete stale API video temp: " + file.name)
            }
        }
    }

    /** Request line, headers, then exactly Content-Length bytes. No chunked encoding. */
    private fun readRequest(input: BufferedInputStream, connection: Socket): Request? {
        val head = ByteArrayOutputStream()
        var state = 0
        val headerDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(HEADER_TIMEOUT_MS)
        while (state < 4) {
            val remainingNanos = headerDeadline - System.nanoTime()
            if (remainingNanos <= 0L) throw ApiRequestRejected(408, "request headers timed out")
            connection.soTimeout = minOf(
                READ_TIMEOUT_MS,
                TimeUnit.NANOSECONDS.toMillis(remainingNanos).coerceAtLeast(1L).toInt(),
            )
            val b = try { input.read() } catch (_: SocketTimeoutException) {
                throw ApiRequestRejected(408, "request headers timed out")
            }
            if (b < 0) return null
            head.write(b)
            state = when {
                b == '\r'.code && (state == 0 || state == 2) -> state + 1
                b == '\n'.code && (state == 1 || state == 3) -> state + 1
                else -> 0
            }
            if (head.size() > 64 * 1024) return null
        }
        connection.soTimeout = READ_TIMEOUT_MS
        val lines = head.toString("UTF-8").split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val target = parseApiRequestTarget(lines[0])
        val headers = parseApiHeaders(lines.drop(1))
        val method = target.method
        val path = target.path

        // Validate authority and credentials before accepting a body or creating a temp file.
        val authenticated = authorizeRequest(method, path, headers)
        val query = parseApiQuery(target.rawQuery)
        // Validate editor syntax before a body is read or a video temp is created.
        query["edit"]?.let { SwapOptions.parseEditorStrict(it) }
        val len = headers["content-length"]?.toLongOrNull() ?: 0L
        val isVideoUpload = method == "POST" && path == "/swap_video"
        if (isVideoUpload && !videoRequestPermit.tryAcquire()) {
            throw ApiRequestRejected(503, "another video upload or swap is already active")
        }
        var videoPermitTransferred = false
        try {
            // A video is staged to disk and never held whole. Admission happens before
            // reading the first body byte so a second slow uploader cannot occupy a worker.
            if (isVideoUpload) {
                if (len > MAX_UPLOAD)
                    throw IllegalArgumentException("upload over ${MAX_UPLOAD / 1048576} MB")
                val f = File.createTempFile("api_in_", ".mp4", videoTempDir(MAX_UPLOAD * 2))
                try {
                    var left = len
                    val buf = ByteArray(64 * 1024)
                    f.outputStream().use { o ->
                        while (left > 0) {
                            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                            if (n < 0) throw IllegalStateException(
                                "client closed with $left of $len bytes to go")
                            o.write(buf, 0, n)
                            left -= n
                        }
                    }
                    videoPermitTransferred = true
                    return Request(
                        method, path, query, headers, ByteArray(0), f, authenticated,
                        videoPermitHeld = true,
                    )
                } catch (t: Throwable) {
                    f.delete()
                    throw t
                }
            }

            if (len > MAX_BODY) throw IllegalArgumentException("body over ${MAX_BODY / 1048576} MB")
            val body = ByteArray(len.toInt())
            var read = 0
            while (read < body.size) {
                val n = input.read(body, read, body.size - read)
                if (n < 0) throw IllegalStateException("client closed after $read of $len bytes")
                read += n
            }
            return Request(method, path, query, headers, body, authenticated = authenticated)
        } finally {
            if (isVideoUpload && !videoPermitTransferred) videoRequestPermit.release()
        }
    }

    private fun authorizeRequest(
        method: String,
        path: String,
        headers: Map<String, String>,
    ): Boolean {
        val host = headers["host"]
            ?: throw ApiRequestRejected(403, "Host header is required")
        if (!ApiLanSecurityPolicy.hostAllowed(host, allowedHostNames(), PORT)) {
            throw ApiRequestRejected(403, "Host header is not a local address")
        }

        val presented = headers["x-auth-token"]
        val expected = sessionToken
        val authenticated = !allowLan ||
            (expected != null && ApiLanSecurityPolicy.tokenMatches(expected, presented))
        if (allowLan && presented != null && !authenticated) {
            throw ApiRequestRejected(401, "invalid API session token")
        }

        // The landing page is intentionally public, and F-21 keeps health useful as a
        // minimal liveness probe without disclosing device or model information.
        val publicLandingPage = method == "GET" && path == "/"
        val publicHealth = method == "GET" && path == "/health"
        if (!authenticated && !publicLandingPage && !publicHealth) {
            throw ApiRequestRejected(401, "API session token required")
        }

        if (allowLan && method == "POST" &&
            !ApiLanSecurityPolicy.sameOrigin(headers["origin"], host, PORT)
        ) {
            throw ApiRequestRejected(403, "POST Origin must match the Host header")
        }
        return authenticated
    }

    private fun allowedHostNames(): Set<String> {
        val hosts = mutableSetOf("localhost", "127.0.0.1", "::1")
        if (!allowLan) return hosts
        val localAddresses = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp }
                .flatMap { it.inetAddresses.toList() }
                .mapNotNull { it.hostAddress?.substringBefore('%')?.lowercase(Locale.ROOT) }
                .toSet()
        }.getOrDefault(emptySet())
        hosts.addAll(localAddresses)
        return hosts
    }

    private fun respond(out: OutputStream, code: Int, type: String, body: ByteArray) {
        val reason = apiHttpReasonPhrase(code)
        val head = StringBuilder("HTTP/1.1 $code $reason\r\n")
            .append("Content-Type: ").append(type).append("\r\n")
            .append("Content-Length: ").append(body.size).append("\r\n")
            .append("Connection: close\r\n\r\n")
        runCatching {
            out.write(head.toString().toByteArray())
            out.write(body)
            out.flush()
        }
    }

    /** The same headers, but the body comes off disk rather than out of the heap. */
    private fun respondFile(out: OutputStream, type: String, file: File) {
        val head = StringBuilder("HTTP/1.1 200 OK\r\n")
            .append("Content-Type: ").append(type).append("\r\n")
            .append("Content-Length: ").append(file.length()).append("\r\n")
            .append("Connection: close\r\n\r\n")
        runCatching {
            out.write(head.toString().toByteArray())
            file.inputStream().use { it.copyTo(out, 64 * 1024) }
            out.flush()
        }
    }

    private fun json(vararg pairs: Pair<String, Any?>): ByteArray =
        pairs.joinToString(",", "{", "}") { (k, v) ->
            val value = when (v) {
                null -> "null"
                is Number, is Boolean -> v.toString()
                is List<*> -> v.joinToString(",", "[", "]") { "\"" + escapeApiJsonString(it.toString()) + "\"" }
                else -> "\"" + escapeApiJsonString(v.toString()) + "\""
            }
            "\"" + escapeApiJsonString(k) + "\":" + value
        }.toByteArray()

    /**
     * An exception a person can act on.
     *
     * Several of the ones this path can throw have no message at all -- MediaCodec's
     * CodecException is the one that bit -- so the class name goes in front, and the cause
     * behind, because "configure failed" is only useful once you know what refused.
     */
    private fun describe(t: Throwable): String {
        val parts = generateSequence(t) { it.cause }.take(3).map { e ->
            val m = e.message?.trim().orEmpty()
            if (m.isEmpty()) e.javaClass.simpleName else e.javaClass.simpleName + ": " + m
        }
        log(t.stackTraceToString().lineSequence().take(12).joinToString(" | "))
        return parts.joinToString(" <- ")
    }


    // ------------------------------------------------------------------ routes

    private fun route(req: Request, out: OutputStream) {
        if (ProcessingConsentPolicy.blocksApiProcessing(
                method = req.method,
                path = req.path,
                consentAccepted = processingConsentGranted(),
            )) {
            respond(
                out,
                403,
                "application/json",
                json("error" to "processing consent required", "code" to "CONSENT_REQUIRED"),
            )
            return
        }
        when {
            req.method == "GET" && req.path == "/" -> page(out)
            req.method == "GET" && req.path == "/health" -> health(req, out)
            req.method == "POST" && req.path == "/source" -> source(req, out)
            req.method == "POST" && req.path == "/swap" -> swap(req, out)
            req.method == "POST" && req.path == "/swap_video" -> swapVideo(req, out)
            else -> respond(out, 404, "application/json", json("error" to "no route ${req.method} ${req.path}"))
        }
    }

    /**
     * The web UI.
     *
     * Served by the phone, so it assumes nothing is reachable: no CDN, no framework, one
     * file with its CSS and JS inline. A page that needed the internet would fail exactly
     * where this is most useful -- a phone and a laptop alone on a hotspot.
     */
    private fun page(out: OutputStream) {
        val html = runCatching { ctx.assets.open("webui.html").use { it.readBytes() } }
            .getOrElse {
                return respond(out, 500, "text/plain",
                               "webui.html missing from assets".toByteArray())
            }
        respond(out, 200, "text/html; charset=utf-8", html)
    }

    private fun health(req: Request, out: OutputStream) {
        if (!req.authenticated) {
            respond(out, 200, "application/json", json("ok" to true))
            return
        }
        val tier = ModelPaths.tier(ctx)
        val opts = SwapOptions.load(ctx)
        val missing = ModelPaths.missing(ctx, tier, opts.swapper)
        val currentSource = warmSource
        respond(out, 200, "application/json", json(
            "ok" to true,
            "version" to appVersion(ctx),
            "tier" to tier,
            "models_missing" to missing,
            "ready" to missing.isEmpty(),
            "source_set" to (currentSource != null),
            "busy" to (PipeGuard.holder != null),
            "holder" to PipeGuard.holder,
            "enhancer" to ModelPaths.present(ModelPaths.dir(ctx), tier, "gpen"),
            "face_editor" to ModelPaths.present(ModelPaths.dir(ctx), tier, ModelPaths.LIVEPORTRAIT),
        ))
    }

    /**
     * The face to swap FROM. Decode first, then let the native pipeline detect, align, and
     * embed it; a source with no usable face is rejected before it is stored.
     */
    private fun source(req: Request, out: OutputStream) {
        val bmp = decode(req.body, out) ?: return
        withPipeline(
            out,
            SwapOptions.load(ctx).apiOverrides(req.query),
            sourceSnapshot = null,
            applySource = false,
        ) { _ ->
            val soft = bmp.asArgb8888()
            val px = IntArray(soft.width * soft.height)
            soft.getPixels(px, 0, soft.width, 0, 0, soft.width, soft.height)
            val bgr = NativePipe.argbToBgr(px, soft.width, soft.height)
            appliedSource = null
            if (!NativePipe.setSource(bgr, soft.width, soft.height)) {
                respond(out, 400, "application/json",
                        json("error" to "no face found in the source image"))
                return@withPipeline
            }
            val snapshot = ApiWarmSource(bgr, soft.width, soft.height)
            warmSource = snapshot
            appliedSource = snapshot
            respond(out, 200, "application/json",
                    json("ok" to true, "width" to soft.width, "height" to soft.height))
        }
    }

    /** One still, swapped through the same native frame path used by the preview pane. */
    private fun swap(req: Request, out: OutputStream) {
        val sourceSnapshot = warmSource
        if (sourceSnapshot == null)
            return respond(out, 409, "application/json", json("error" to "POST /source first"))
        val bmp = decode(req.body, out) ?: return
        withPipeline(
            out,
            SwapOptions.load(ctx).apiOverrides(req.query),
            sourceSnapshot = sourceSnapshot,
        ) { _ ->
            val soft = bmp.asArgb8888()
            val w = soft.width; val h = soft.height
            val px = IntArray(w * h)
            soft.getPixels(px, 0, w, 0, 0, w, h)
            val bgr = NativePipe.argbToBgr(px, w, h)
            val faces = NativePipe.processFrame(bgr, w, h)
            if (faces < 0) {
                respond(out, 500, "application/json", json("error" to NativePipe.lastError()))
                return@withPipeline
            }
            if (faces == 0) {
                // processFrame leaves the buffer untouched when it finds nothing, so
                // returning it would be an unswapped image with a 200 on it.
                respond(out, 422, "application/json", json("error" to "no face detected"))
                return@withPipeline
            }
            val argb = NativePipe.bgrToArgb(bgr, w, h, w, h)
            val outBmp = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888)
            val png = ByteArrayOutputStream()
            outBmp.compress(Bitmap.CompressFormat.PNG, 100, png)
            respond(out, 200, "image/png", png.toByteArray())
        }
    }

    /**
     * A whole clip.
     *
     * Blocking, with no progress: an SSE channel would be nicer to watch but the client is
     * a script, and a script that has to parse events to learn it can stop waiting is worse
     * than one that waits. Minutes-long requests are the normal case, so clients need their
     * own timeouts raised -- documented in work/api/README.md.
     */
    private fun swapVideo(req: Request, out: OutputStream) {
        val sourceSnapshot = warmSource
        if (sourceSnapshot == null)
            return respond(out, 409, "application/json", json("error" to "POST /source first"))
        // Network requests already have a unique file from readRequest. Keep the fallback
        // isolated too, for internal callers that construct an in-memory Request.
        val inFile = req.bodyFile ?: File.createTempFile(
            "api_in_", ".mp4", videoTempDir(MAX_UPLOAD * 2),
        ).apply {
            try {
                writeBytes(req.body)
            } catch (t: Throwable) {
                delete()
                throw t
            }
        }
        val outFile = try {
            File.createTempFile("api_out_", ".mp4", videoTempDir(MAX_UPLOAD))
        } catch (t: Throwable) {
            if (req.bodyFile == null) inFile.delete()
            throw t
        }
        try {
            withPipeline(
                out,
                SwapOptions.load(ctx).apiOverrides(req.query),
                sourceSnapshot = sourceSnapshot,
            ) { opts ->
                val t0 = System.currentTimeMillis()
                var frames = 0
                var detectedFaces = 0
                val r = VideoSwapper(
                    outputFps = opts.outputFps,
                    onProgress = { done, _ -> frames = done },
                    onFacesDetected = { detectedFaces += it },
                    onLog = { log(it) },
                    lipSync = opts.lipSync,
                ).swap(inFile.absolutePath, outFile.absolutePath)
                r.fold({
                    val secs = (System.currentTimeMillis() - t0) / 1000.0
                    log("api video: %d frames, %d faces detected in %.1f s".format(
                        frames, detectedFaces, secs,
                    ))
                    if (detectedFaces == 0) {
                        respond(out, 422, "application/json",
                            json("error" to "no face detected in the video"))
                    } else {
                        respondFile(out, "video/mp4", outFile)
                    }
                }, {
                    // MediaCodec.CodecException can carry an empty message, so the class
                    // name and cause are the useful half of the returned diagnostic.
                    respond(out, 500, "application/json", json("error" to describe(it)))
                })
            }
        } finally {
            if (req.bodyFile == null) inFile.delete()
            if (outFile.exists() && !outFile.delete())
                log("could not delete API output temp: " + outFile.name)
        }
    }

    // ------------------------------------------------------------------ pipeline

    /**
     * Run [block] owning the pipeline, loaded for [opts] with the current source applied.
     *
     * Refuses rather than waits when the screen has it: a phone in someone's hand is doing
     * something a person is watching, and a queued request that lands minutes later is
     * indistinguishable from a hang.
     */
    private inline fun withPipeline(
        out: OutputStream,
        opts: SwapOptions,
        sourceSnapshot: ApiWarmSource?,
        applySource: Boolean = true,
        block: (SwapOptions) -> Unit,
    ) {
        if (!PipeGuard.acquire("api", ACQUIRE_WAIT_MS)) {
            respond(out, 503, "application/json", json("error" to PipeGuard.busyMessage()))
            return
        }
        try {
            // Someone else held the pipeline since the last request, so what is loaded is
            // theirs: their options, their source face.
            if (!PipeGuard.uninterrupted(lastSeq)) { loadedOpts = null; appliedSource = null }
            lastSeq = PipeGuard.sequence

            val tier = ModelPaths.tier(ctx)
            val missing = ModelPaths.missing(ctx, tier, opts.swapper)
            if (missing.isNotEmpty()) {
                respond(out, 503, "application/json",
                        json("error" to "models not on the device", "missing" to missing))
                return
            }
            if (loadedOpts != opts) {
                val lib = ctx.applicationInfo.nativeLibraryDir
                val ok = NativePipe.init(lib, lib, ModelPaths.dir(ctx).absolutePath, opts)
                // The same record the UI keeps. This path can be the FIRST init on a
                // device driven entirely over the network, and a rejection learned here is
                // no less true for having been learned without a screen attached.
                ModelPaths.rejectTier(ctx, NativePipe.rejectedTier(), NativePipe.rejectedReason())
                if (!ok) {
                    respond(out, 500, "application/json",
                            json("error" to ("init: " + NativePipe.lastError())))
                    return
                }
                loadedOpts = opts
                appliedSource = null
            }
            if (applySource) {
                val snapshot = sourceSnapshot
                if (snapshot == null) {
                    respond(out, 409, "application/json", json("error" to "POST /source first"))
                    return
                }
                if (appliedSource !== snapshot) {
                    // Re-embed the exact source snapshot captured by this request. A newer
                    // /source request may have completed while this request waited for
                    // PipeGuard; never combine one generation's buffer with another's size.
                    appliedSource = null
                    if (!NativePipe.setSource(snapshot.bgr, snapshot.width, snapshot.height)) {
                        respond(out, 500, "application/json",
                                json("error" to "source no longer usable: " + NativePipe.lastError()))
                        return
                    }
                    appliedSource = snapshot
                }
            }
            block(opts)
        } finally {
            PipeGuard.release()
        }
    }

    /**
     * Decode through [ImageDecoder], never BitmapFactory.
     *
     * BitmapFactory ignores EXIF orientation, and a sideways face is not a cosmetic
     * problem: yoloface is not rotation invariant, so it is simply not detected and the
     * request fails with "no face found". That bug was paid for once already on the source
     * picker; it is not being reintroduced on a second entry point.
     */
    private fun decode(bytes: ByteArray, out: OutputStream): Bitmap? {
        // ImageDecoder can wrap exceptions from its header callback in DecodeException.
        // Retain the typed policy error separately so the HTTP layer never misreports an
        // over-budget image as an ordinary corrupt-image 400.
        var tooLarge: ApiImageTooLarge? = null
        return try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, info, _ ->
                val sampleSize = try {
                    ApiImageDecodePolicy.sampleSize(info.size.width, info.size.height)
                } catch (error: ApiImageTooLarge) {
                    tooLarge = error
                    throw error
                }
                if (sampleSize > 1) d.setTargetSampleSize(sampleSize)
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                d.isMutableRequired = true
            }
        } catch (error: Throwable) {
            val sizeError = tooLarge ?: (error as? ApiImageTooLarge)
            if (sizeError != null) {
                respond(out, 413, "application/json", json("error" to sizeError.message))
            } else {
                respond(out, 400, "application/json", json("error" to "cannot decode image"))
            }
            null
        }
    }

    companion object {
        const val PORT = 8760

        /**
         * The ceiling for a body held in MEMORY -- an image. Generous for a frame.
         */
        const val MAX_BODY = 64 * 1024 * 1024

        /**
         * The ceiling for /swap_video, which streams to filesDir/tmp rather than the heap.
         * Still a ceiling: past this it is a mistake, and
         * a clip that long is better fed frame by frame anyway.
         */
        const val MAX_UPLOAD = 256L * 1024 * 1024

        /** Long enough for a big upload over USB, short enough to reap a dead client. */
        const val READ_TIMEOUT_MS = 120_000
        const val HEADER_TIMEOUT_MS = 10_000L
        const val MAX_QUEUED_CONNECTIONS = 8

        /** A brief wait, so a request arriving during a preview refresh does not bounce. */
        const val ACQUIRE_WAIT_MS = 15_000L
        /** Bound service teardown even if an in-flight native job ignores interruption. */
        const val WORKER_SHUTDOWN_TIMEOUT_MS = 2_000L
        const val STOP_PIPE_ACQUIRE_TIMEOUT_MS = 2_000L

        /** Do not sweep a matching temp that may still belong to another server instance. */
        private const val STALE_VIDEO_TEMP_AGE_MS = 24L * 60 * 60 * 1000

        private fun appVersion(ctx: Context): String = runCatching {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
        }.getOrDefault("?")

        /** The address to hand a PC, when the phone is reachable on the LAN. */
        fun lanUrl(ctx: Context): String {
            val ip = NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { !it.isLoopbackAddress && it.hostAddress?.contains('.') == true }
                ?.hostAddress
            return "http://" + (ip ?: "127.0.0.1") + ":" + PORT
        }
    }
}

internal data class ApiRequestTarget(
    val method: String,
    val path: String,
    val rawQuery: String,
)

/** Parse only the origin-form HTTP/1.1 requests this local API actually supports. */
internal fun parseApiRequestTarget(requestLine: String): ApiRequestTarget {
    val parts = requestLine.split(" ", limit = 3)
    require(parts.size == 3 && parts.all { it.isNotEmpty() }) {
        "malformed HTTP request line"
    }
    val method = parts[0]
    require(method == "GET" || method == "POST") { "unsupported HTTP method" }
    require(parts[2] == "HTTP/1.1") { "unsupported HTTP version" }

    val target = parts[1]
    require(target.startsWith("/") && !target.startsWith("//")) {
        "request target must use origin form"
    }
    require('#' !in target && target.none { it.code <= 0x20 || it.code == 0x7f }) {
        "invalid character in request target"
    }

    val queryStart = target.indexOf('?')
    val path = if (queryStart < 0) target else target.substring(0, queryStart)
    require(path.isNotEmpty() && '%' !in path && ".." !in path && "//" !in path && '\\' !in path) {
        "unsafe request path"
    }
    val rawQuery = if (queryStart < 0) "" else target.substring(queryStart + 1)
    return ApiRequestTarget(method, path, rawQuery)
}

/** Percent-decode every query component once, rejecting malformed and ambiguous input. */
internal fun parseApiQuery(rawQuery: String): Map<String, String> {
    if (rawQuery.isEmpty()) return emptyMap()
    val query = linkedMapOf<String, String>()
    for (component in rawQuery.split('&')) {
        require(component.isNotEmpty()) { "empty query component" }
        val separator = component.indexOf('=')
        require(separator > 0) { "malformed query component" }
        val key = java.net.URLDecoder.decode(component.substring(0, separator), "UTF-8")
        val value = java.net.URLDecoder.decode(component.substring(separator + 1), "UTF-8")
        require(key.isNotEmpty()) { "empty query key" }
        require(!query.containsKey(key)) { "duplicate query parameter: $key" }
        query[key] = value
    }
    return query
}

/** Return the standard reason phrase for emitted API statuses. */
internal fun apiHttpReasonPhrase(code: Int): String = when (code) {
    200 -> "OK"
    400 -> "Bad Request"
    401 -> "Unauthorized"
    403 -> "Forbidden"
    404 -> "Not Found"
    405 -> "Method Not Allowed"
    409 -> "Conflict"
    408 -> "Request Timeout"
    413 -> "Payload Too Large"
    429 -> "Too Many Requests"
    422 -> "Unprocessable Content"
    500 -> "Internal Server Error"
    503 -> "Service Unavailable"
    507 -> "Insufficient Storage"
    else -> "Status $code"
}

/** Escape JSON string contents without discarding any control characters. */
internal fun escapeApiJsonString(value: String): String = buildString(value.length) {
    for (character in value) {
        when (character) {
            '\\' -> { append('\\'); append('\\') }
            '"' -> { append('\\'); append('"') }
            '\b' -> { append('\\'); append('b') }
            '\t' -> { append('\\'); append('t') }
            '\n' -> { append('\\'); append('n') }
            '\u000c' -> { append('\\'); append('f') }
            '\r' -> { append('\\'); append('r') }
            else -> {
                if (character.code < 0x20 || character.code == 0x7f) {
                    append('\\')
                    append('u')
                    append(character.code.toString(16).padStart(4, '0'))
                } else {
                    append(character)
                }
            }
        }
    }
}

/** Strict header parser for this deliberately small, Content-Length-only HTTP server. */
internal fun parseApiHeaders(headerLines: List<String>): Map<String, String> {
    val headers = linkedMapOf<String, String>()
    val token = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")
    for (line in headerLines) {
        require(line.isNotEmpty()) { "empty header line" }
        require(!line.startsWith(' ') && !line.startsWith('\t')) {
            "obsolete folded headers are unsupported"
        }
        val colon = line.indexOf(':')
        require(colon > 0) { "malformed header line" }
        val name = line.substring(0, colon)
        require(token.matches(name)) { "invalid header name" }
        val key = name.lowercase()
        val value = line.substring(colon + 1).trim()
        require(value.none { it.code < 0x20 && it != '\t' || it.code == 0x7f }) {
            "control character in header value"
        }
        require(key != "transfer-encoding") {
            "Transfer-Encoding is unsupported; send a Content-Length body"
        }
        require(!(key == "content-length" && headers.containsKey(key))) {
            "duplicate Content-Length is ambiguous"
        }
        if (key == "content-length") {
            val length = value.toLongOrNull()
            require(length != null && length >= 0L) { "invalid Content-Length" }
        }
        headers[key] = value
    }
    return headers
}

/** Per-request overrides, so a client can change a knob without touching the app. */
internal fun SwapOptions.apiOverrides(q: Map<String, String>): SwapOptions {
    if (q.isEmpty()) return this
    fun f(k: String) = q[k]?.toFloatOrNull()
    fun i(k: String) = q[k]?.toIntOrNull()
    fun b(k: String) = q[k]?.let { it == "1" || it.equals("true", true) }
    val editorOverride = q["edit"]?.let { SwapOptions.parseEditorStrict(it) }
    return copy(
        weight = f("weight")?.coerceIn(0f, 1f) ?: weight,
        maskBlur = f("blur")?.coerceIn(0f, 1f) ?: maskBlur,
        detectorScore = f("detector")?.coerceIn(0f, 1f) ?: detectorScore,
        pixelBoost = i("boost")?.coerceIn(1, 4) ?: pixelBoost,
        largestOnly = b("largest") ?: largestOnly,
        faceEnhance = b("enhancer") ?: faceEnhance,
        lipSync = b("lip_sync") ?: lipSync,
        // Query components are decoded once at the HTTP boundary. A valid editor spec
        // is parsed strictly before the request body is read; invalid specs never enable it.
        faceEdit = b("face_edit") ?: (editorOverride != null || faceEdit),
        editor = editorOverride ?: editor,
        enhanceBlend = f("enhance_blend")?.coerceIn(0f, 1f) ?: enhanceBlend,
        outputFps = i("fps")?.coerceIn(0, 240) ?: outputFps,
        swapper = q["swapper"]?.takeIf { it == "hyperswap" || it == "hyperswap_1b" || it == "hyperswap_1c" } ?: swapper,
    )
}
