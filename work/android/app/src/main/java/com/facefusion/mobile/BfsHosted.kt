package com.facefusion.mobile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Optional hosted BFS route. Existing on-device Hyperswap remains the default. */
internal object BfsHosted {
    private const val BASE = "https://hugging-apps-bfs-best-face-swap.hf.space"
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
            source.use { input -> FileOutputStream(reference).use { input.copyTo(it) } }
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
            val paths = upload(reference, targetFile)
            checkActive()
            onStatus("Running BFS on Hugging Face GPU…")
            val resultUrl = runJob(paths[0], paths[1], isCancelled)
            checkActive()
            onStatus("Downloading BFS result…")
            val result = URL(resultUrl).openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 90_000
            }.getInputStream().use { decodeBounded(it) }
            result ?: error("BFS returned an unreadable image")
        } finally {
            reference.delete()
            targetFile.delete()
        }
    }

    private fun upload(reference: File, target: File): List<String> {
        val boundary = "----PotaraBfs${UUID.randomUUID()}"
        val connection = open("/gradio_api/upload", "POST").apply {
            doOutput = true
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "application/json")
        }
        connection.outputStream.buffered().use { output ->
            for (file in listOf(reference, target)) {
                output.write("--$boundary\r\n".toByteArray())
                output.write("Content-Disposition: form-data; name=\"files\"; filename=\"${file.name}\"\r\n".toByteArray())
                output.write("Content-Type: image/jpeg\r\n\r\n".toByteArray())
                file.inputStream().use { it.copyTo(output) }
                output.write("\r\n".toByteArray())
            }
            output.write("--$boundary--\r\n".toByteArray())
        }
        val body = connection.readResponse()
        val list = JSONArray(body)
        require(list.length() == 2) { "Hugging Face did not accept both photos" }
        return listOf(list.getString(0), list.getString(1))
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
        submit.outputStream.use { it.write(body) }
        val eventId = JSONObject(submit.readResponse()).getString("event_id")
        val events = open("/gradio_api/call/face_swap/$eventId", "GET").apply {
            setRequestProperty("Accept", "text/event-stream")
            readTimeout = 300_000
        }
        var event = ""
        BufferedReader(events.inputStream.reader(Charsets.UTF_8)).useLines { lines ->
            for (line in lines) {
                if (isCancelled()) throw IllegalStateException("cancelled")
                if (line.startsWith("event:")) event = line.substringAfter(':').trim()
                if (line.startsWith("data:")) {
                    val payload = line.substringAfter(':').trim()
                    when (event) {
                        "error" -> error("BFS service failed: $payload")
                        "complete" -> {
                            require(payload != "null") { "BFS returned no result" }
                            val images = JSONArray(payload).getJSONArray(0)
                            val result = images.getJSONObject(1)
                            val url = result.getString("url")
                            return if (url.startsWith("http")) url else BASE + url
                        }
                    }
                }
            }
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
            connectTimeout = 30_000
            readTimeout = 90_000
            setRequestProperty("User-Agent", "Potara-Face-Fission/optional-BFS")
        }

    private fun HttpURLConnection.readResponse(): String {
        val response = if (responseCode in 200..299) inputStream else errorStream
        val text = response?.bufferedReader()?.use { it.readText() }.orEmpty()
        check(responseCode in 200..299) {
            "Hugging Face HTTP $responseCode" +
                if (text.isBlank()) "" else ": ${text.take(300)}"
        }
        return text
    }

    private fun decodeBounded(input: InputStream): Bitmap? {
        val bytes = input.readBytes()
        require(bytes.size.toLong() <= MAX_IMAGE_BYTES) { "BFS result is too large" }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }
}
