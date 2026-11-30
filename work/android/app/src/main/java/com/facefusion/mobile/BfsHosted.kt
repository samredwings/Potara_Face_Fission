package com.facefusion.mobile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Optional hosted BFS route. Existing on-device Hyperswap remains the default. */
internal object BfsHosted {
    private const val BASE = "https://hugging-apps-bfs-best-face-swap.hf.space"
    private const val BASE_HOST = "hugging-apps-bfs-best-face-swap.hf.space"
    private const val MAX_RESPONSE_BYTES = 1024L * 1024L
    private const val MAX_EVENT_STREAM_BYTES = 2L * 1024L * 1024L
    private const val MAX_IMAGE_BYTES = 40L * 1024L * 1024L

    suspend fun swap(
        contentResolver: android.content.ContentResolver,
        referenceUri: Uri,
        target: Bitmap,
        workDir: File,
        onStatus: (String) -> Unit,
        isCancelled: () -> Boolean,
    ): Bitmap = withContext(Dispatchers.IO) {
        fun checkActive() {
            if (isCancelled()) throw IllegalStateException("cancelled")
        }
        val reference = File(workDir, "bfs-reference-${UUID.randomUUID()}.jpg")
        val targetFile = File(workDir, "bfs-target-${UUID.randomUUID()}.jpg")
        try {
            val source = contentResolver.openInputStream(referenceUri)
                ?: error("cannot read the selected source photo")
            source.use { input ->
                FileOutputStream(reference).use { copyBounded(input, it, MAX_IMAGE_BYTES, isCancelled) }
            }
            FileOutputStream(targetFile).use { output ->
                check(target.compress(Bitmap.CompressFormat.JPEG, 94, output)) {
                    "cannot encode the target photo"
                }
            }
            require(reference.length() in 1..MAX_IMAGE_BYTES &&
                    targetFile.length() in 1..MAX_IMAGE_BYTES) {
                "BFS accepts photos up to 40 MB each"
            }
            checkActive()
            onStatus("Uploading photos to Hugging Face…")
            val paths = upload(reference, targetFile, isCancelled)
            checkActive()
            onStatus("Running BFS on Hugging Face GPU…")
            val resultUrl = runJob(paths[0], paths[1], isCancelled)
            checkActive()
            onStatus("Downloading BFS result…")
            val resultConnection = URL(resultUrl).openConnection() as HttpURLConnection
            val result = try {
                resultConnection.instanceFollowRedirects = false
                resultConnection.connectTimeout = 30_000
                resultConnection.readTimeout = 90_000
                require(resultConnection.responseCode in 200..299) {
                    "BFS result download failed: HTTP ${resultConnection.responseCode}"
                }
                resultConnection.inputStream.use { decodeBounded(it, isCancelled) }
            } finally {
                resultConnection.disconnect()
            }
            result ?: error("BFS returned an unreadable image")
        } finally {
            reference.delete()
            targetFile.delete()
        }
    }

    private fun upload(reference: File, target: File, isCancelled: () -> Boolean): List<String> {
        val boundary = "----PotaraBfs${UUID.randomUUID()}"
        val connection = open("/gradio_api/upload", "POST").apply {
            doOutput = true
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "application/json")
        }
        try {
            connection.outputStream.buffered().use { output ->
                for (file in listOf(reference, target)) {
                    checkNotCancelled(isCancelled)
                    output.write("--$boundary\r\n".toByteArray())
                    output.write("Content-Disposition: form-data; name=\"files\"; filename=\"${file.name}\"\r\n".toByteArray())
                    output.write("Content-Type: image/jpeg\r\n\r\n".toByteArray())
                    file.inputStream().use { input ->
                        copyBounded(input, output, MAX_IMAGE_BYTES, isCancelled)
                    }
                    output.write("\r\n".toByteArray())
                }
                output.write("--$boundary--\r\n".toByteArray())
            }
            val body = connection.readResponse(isCancelled)
            val list = JSONArray(body)
            require(list.length() == 2) { "Hugging Face did not accept both photos" }
            return listOf(list.getString(0), list.getString(1))
        } finally {
            connection.disconnect()
        }
    }

    private fun runJob(
        referencePath: String,
        targetPath: String,
        isCancelled: () -> Boolean,
    ): String {
        val prompt = "head_swap: start with <image1> as the base image, keeping its lighting, environment, and background. remove the head from <image1> completely and replace it with the head from <image2>, strictly preserving the hair, eye color, nose structure from <image2>. copy the direction of the eye, head rotation, micro expressions from <image1>, high quality, sharp details, 4k"
        val data = JSONArray().apply {
            put(fileData(referencePath, "reference.jpg"))
            put(fileData(targetPath, "target.jpg"))
            put("Turbo · Viggle 6-step")
            put(1536)
            put(6)
            put(1.0)
            put(0)
            put(true)
            put(prompt)
        }
        val body = JSONObject().put("data", data).toString().toByteArray(Charsets.UTF_8)
        val submit = open("/gradio_api/call/face_swap", "POST").apply {
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }
        val eventId = try {
            submit.outputStream.use { it.write(body) }
            JSONObject(submit.readResponse(isCancelled)).getString("event_id").also { eventId ->
                require(eventId.matches(Regex("[A-Za-z0-9_-]{1,128}"))) {
                    "Hugging Face returned an invalid event identifier"
                }
            }
        } finally {
            submit.disconnect()
        }
        val events = open("/gradio_api/call/face_swap/$eventId", "GET").apply {
            setRequestProperty("Accept", "text/event-stream")
            readTimeout = 300_000
        }
        try {
            var event = ""
            val boundedEvents = BoundedInputStream(
                events.inputStream, MAX_EVENT_STREAM_BYTES, isCancelled
            )
            BufferedReader(boundedEvents.reader(Charsets.UTF_8)).useLines { lines ->
                for (line in lines) {
                    checkNotCancelled(isCancelled)
                    if (line.startsWith("event:")) event = line.substringAfter(':').trim()
                    if (line.startsWith("data:")) {
                        val payload = line.substringAfter(':').trim()
                        when (event) {
                            "error" -> error("BFS service failed: $payload")
                            "complete" -> {
                                require(payload != "null") { "BFS returned no result" }
                                val images = JSONArray(payload).getJSONArray(0)
                                val result = images.getJSONObject(1)
                                val url = resolveResultUrl(result.getString("url"))
                                return url
                            }
                        }
                    }
                }
            }
        } finally {
            events.disconnect()
        }
        error("BFS job ended without a result")
    }

    private fun fileData(path: String, name: String) = JSONObject()
        .put("path", path)
        .put("url", JSONObject.NULL)
        .put("orig_name", name)
        .put("size", JSONObject.NULL)
        .put("mime_type", "image/jpeg")
        .put("is_stream", false)
        .put("meta", JSONObject().put("_type", "gradio.FileData"))

    private fun open(path: String, method: String): HttpURLConnection =
        (URL(BASE + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            connectTimeout = 30_000
            readTimeout = 90_000
            setRequestProperty("User-Agent", "Potara-Face-Fission/optional-BFS")
        }

    private fun HttpURLConnection.readResponse(isCancelled: () -> Boolean): String {
        val response = if (responseCode in 200..299) inputStream else errorStream
        val text = response?.use { input ->
            readBounded(input, MAX_RESPONSE_BYTES, isCancelled, allowEmpty = true).toString(Charsets.UTF_8)
        }.orEmpty()
        check(responseCode in 200..299) {
            "Hugging Face HTTP $responseCode" +
                if (text.isBlank()) "" else ": ${text.take(300)}"
        }
        return text
    }

    private fun decodeBounded(input: InputStream, isCancelled: () -> Boolean): Bitmap? {
        val bytes = readBounded(input, MAX_IMAGE_BYTES, isCancelled)
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private fun resolveResultUrl(value: String): String {
        val resolved = if (value.contains("://")) URL(value)
                       else URL(BASE + "/" + value.trimStart('/'))
        require(resolved.protocol == "https" &&
                resolved.host.equals(BASE_HOST, ignoreCase = true) &&
                (resolved.port == -1 || resolved.port == 443)) {
            "BFS returned an untrusted result URL"
        }
        return resolved.toString()
    }

    private fun copyBounded(
        input: InputStream,
        output: java.io.OutputStream,
        maxBytes: Long,
        isCancelled: () -> Boolean,
        requireNonEmpty: Boolean = true,
    ) {
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            checkNotCancelled(isCancelled)
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= maxBytes) { "BFS image exceeds the 40 MB limit" }
            output.write(buffer, 0, count)
        }
        if (requireNonEmpty) require(total > 0) { "BFS received an empty image" }
    }

    private fun readBounded(
        input: InputStream,
        maxBytes: Long,
        isCancelled: () -> Boolean,
        allowEmpty: Boolean = false,
    ): ByteArray {
        val output = ByteArrayOutputStream()
        copyBounded(input, output, maxBytes, isCancelled, requireNonEmpty = !allowEmpty)
        return output.toByteArray()
    }

    /** Enforces the event-stream limit before BufferedReader can allocate a huge line. */
    private class BoundedInputStream(
        private val source: InputStream,
        private val maxBytes: Long,
        private val isCancelled: () -> Boolean,
    ) : InputStream() {
        private var total = 0L

        override fun read(): Int {
            checkNotCancelled(isCancelled)
            val value = source.read()
            if (value >= 0) account(1)
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            checkNotCancelled(isCancelled)
            val count = source.read(buffer, offset, length)
            if (count > 0) account(count)
            return count
        }

        private fun account(count: Int) {
            total += count
            require(total <= maxBytes) { "BFS event stream exceeded the 2 MiB limit" }
        }

        override fun close() = source.close()
    }

    private fun checkNotCancelled(isCancelled: () -> Boolean) {
        if (isCancelled()) throw IllegalStateException("cancelled")
    }
}
