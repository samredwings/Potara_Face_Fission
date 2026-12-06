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
    private const val SPACE_ID = "hugging-apps/bfs-best-face-swap"
    // Queried from the official Hub Space metadata on 2026-12-04. Fail closed on any
    // deployment change until its code, model terms and Gradio schema have been reviewed.
    private const val EXPECTED_SPACE_REVISION = "eae055aaafa6f4f0c0bea9b1e02975c3f2882092"
    private const val MAX_RESPONSE_BYTES = 1024L * 1024L
    private const val MAX_EVENT_STREAM_BYTES = 2L * 1024L * 1024L
    private const val MAX_IMAGE_BYTES = 40L * 1024L * 1024L
    private val EXPECTED_INPUT_TYPES = listOf(
        "image", "image", "radio", "dropdown", "slider", "slider", "slider", "checkbox", "textbox"
    )
    private val EXPECTED_INPUT_LABELS = listOf(
        "Reference Face", "Target Image (Body/Scene)", "Base model", "Resolution",
        "Inference Steps", "BFS LoRA strength", "Seed", "Randomize seed", "Prompt"
    )
    private val EXPECTED_OUTPUT_TYPES = listOf("imageslider", "number")

    suspend fun swap(
        contentResolver: android.content.ContentResolver,
        referenceUri: Uri,
        target: Bitmap,
        workDir: File,
        hfToken: String? = null,
        onStatus: (String) -> Unit,
        isCancelled: () -> Boolean,
    ): Bitmap = withContext(Dispatchers.IO) {
        fun checkActive() {
            if (isCancelled()) throw IllegalStateException("cancelled")
        }
        val reference = File(workDir, "bfs-reference-${UUID.randomUUID()}.jpg")
        val targetFile = File(workDir, "bfs-target-${UUID.randomUUID()}.jpg")
        try {
            checkActive()
            onStatus("Checking hosted BFS service compatibility…")
            val token = hfToken?.trim()?.takeIf { it.isNotEmpty() }
            verifyApiContract(token, isCancelled)
            checkActive()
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
            onStatus("Uploading photos to Hugging Face… 0%")
            var lastUploadPercent = -1
            val paths = upload(reference, targetFile, token, isCancelled) { sent, total ->
                val percent = if (total <= 0L) 100 else (sent * 100 / total).toInt()
                if (percent != lastUploadPercent) {
                    lastUploadPercent = percent
                    onStatus("Uploading photos to Hugging Face… $percent% (${sent / 1_048_576} / ${total / 1_048_576} MB)")
                }
            }
            checkActive()
            onStatus("Running BFS on Hugging Face GPU…")
            val resultUrl = runJob(paths[0], paths[1], token, isCancelled)
            checkActive()
            onStatus("Downloading BFS result…")
            val resultConnection = URL(resultUrl).openConnection() as HttpURLConnection
            val result = try {
                resultConnection.instanceFollowRedirects = false
                resultConnection.connectTimeout = 30_000
                resultConnection.readTimeout = 90_000
                token?.let { resultConnection.setRequestProperty("Authorization", "Bearer $it") }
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

    /**
     * The public Space can be updated independently of this APK. First enforce the pinned
     * Hub commit, then confirm its identity, Gradio API prefix, ordered inputs, output shapes
     * and submitted values before creating temporary copies or transmitting either photo.
     */
    private fun verifyApiContract(token: String?, isCancelled: () -> Boolean) {
        checkNotCancelled(isCancelled)
        val hub = openHubRevision(token)
        val hubBody = try {
            hub.readResponse(isCancelled)
        } finally {
            hub.disconnect()
        }
        checkNotCancelled(isCancelled)
        val hubMetadata = try {
            JSONObject(hubBody)
        } catch (_: Exception) {
            incompatibleContract("The Hub Space metadata was not valid JSON.")
        }
        val actualRevision = hubMetadata.optString("sha")
        if (actualRevision != EXPECTED_SPACE_REVISION) {
            incompatibleContract(
                "The hosted Space revision changed (expected $EXPECTED_SPACE_REVISION, got $actualRevision). " +
                    "Review the new source and model terms before updating the app pin."
            )
        }

        val connection = open("/config", "GET", token)
        val body = try {
            connection.readResponse(isCancelled)
        } finally {
            connection.disconnect()
        }
        checkNotCancelled(isCancelled)
        val config = try {
            JSONObject(body)
        } catch (_: Exception) {
            incompatibleContract("The Space configuration was not valid JSON.")
        }
        if (config.optString("space_id") != SPACE_ID) {
            incompatibleContract("The configured Space identity did not match the expected service.")
        }
        if (config.optString("api_prefix") != "/gradio_api") {
            incompatibleContract("The Gradio API prefix has changed.")
        }

        val components = config.optJSONArray("components")
            ?: incompatibleContract("The Space did not publish its component schema.")
        val componentsById = HashMap<Int, JSONObject>()
        for (index in 0 until components.length()) {
            val component = components.optJSONObject(index) ?: continue
            val id = component.optInt("id", -1)
            if (id >= 0) componentsById[id] = component
        }

        val dependencies = config.optJSONArray("dependencies")
            ?: incompatibleContract("The Space did not publish its API dependencies.")
        val swapDependencies = (0 until dependencies.length())
            .mapNotNull { dependencies.optJSONObject(it) }
            .filter { it.optString("api_name") == "face_swap" }
        if (swapDependencies.size != 1) {
            incompatibleContract("The face_swap API was missing or ambiguous.")
        }
        val dependency = swapDependencies.single()
        val inputs = dependency.optJSONArray("inputs")
            ?: incompatibleContract("The face_swap input list is missing.")
        val outputs = dependency.optJSONArray("outputs")
            ?: incompatibleContract("The face_swap output list is missing.")
        if (inputs.length() != EXPECTED_INPUT_TYPES.size ||
            outputs.length() != EXPECTED_OUTPUT_TYPES.size) {
            incompatibleContract("The face_swap input or output count has changed.")
        }

        val inputComponents = ArrayList<JSONObject>(inputs.length())
        for (index in EXPECTED_INPUT_TYPES.indices) {
            val id = inputs.optInt(index, -1)
            val component = componentsById[id]
                ?: incompatibleContract("The face_swap input schema is incomplete.")
            val props = component.optJSONObject("props")
                ?: incompatibleContract("The face_swap input properties are missing.")
            if (component.optString("type") != EXPECTED_INPUT_TYPES[index] ||
                props.optString("label") != EXPECTED_INPUT_LABELS[index]) {
                incompatibleContract("The ordered face_swap input schema has changed at position ${index + 1}.")
            }
            inputComponents += component
        }

        for (index in EXPECTED_OUTPUT_TYPES.indices) {
            val id = outputs.optInt(index, -1)
            val component = componentsById[id]
                ?: incompatibleContract("The face_swap output schema is incomplete.")
            if (component.optString("type") != EXPECTED_OUTPUT_TYPES[index]) {
                incompatibleContract("The face_swap output schema has changed at position ${index + 1}.")
            }
        }

        val baseModelProps = inputComponents[2].optJSONObject("props")
            ?: incompatibleContract("The base-model options are missing.")
        val resolutionProps = inputComponents[3].optJSONObject("props")
            ?: incompatibleContract("The resolution options are missing.")
        if (!hasChoice(baseModelProps, "Turbo · Viggle 6-step") ||
            !hasChoice(resolutionProps, "1536")) {
            incompatibleContract("The selected base model or resolution is no longer available.")
        }
    }

    private fun hasChoice(props: JSONObject, expected: String): Boolean {
        val choices = props.optJSONArray("choices") ?: return false
        return (0 until choices.length()).any { index ->
            val choice = choices.optJSONArray(index) ?: return@any false
            choice.length() >= 2 &&
                (choice.opt(0)?.toString() == expected || choice.opt(1)?.toString() == expected)
        }
    }

    private fun incompatibleContract(detail: String): Nothing =
        throw IllegalStateException(
            "Hosted BFS service is not compatible with this app. No photos were uploaded. $detail"
        )

    private fun upload(
        reference: File,
        target: File,
        token: String?,
        isCancelled: () -> Boolean,
        onUploadProgress: (Long, Long) -> Unit = { _, _ -> },
    ): List<String> {
        val boundary = "----PotaraBfs${UUID.randomUUID()}"
        val totalUploadBytes = reference.length() + target.length()
        var uploadedBytes = 0L
        val connection = open("/gradio_api/upload", "POST", token).apply {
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
                        copyBounded(input, output, MAX_IMAGE_BYTES, isCancelled) { count ->
                            uploadedBytes += count
                            onUploadProgress(uploadedBytes, totalUploadBytes)
                        }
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
        token: String?,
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
        val submit = open("/gradio_api/call/face_swap", "POST", token).apply {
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
        val events = open("/gradio_api/call/face_swap/$eventId", "GET", token).apply {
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

    private fun openHubRevision(token: String?): HttpURLConnection =
        (URL("https://huggingface.co/api/spaces/$SPACE_ID").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Potara-Face-Fission/optional-BFS")
            token?.let { setRequestProperty("Authorization", "Bearer $it") }
        }

    private fun open(path: String, method: String, token: String?): HttpURLConnection =
        (URL(BASE + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            connectTimeout = 30_000
            readTimeout = 90_000
            setRequestProperty("User-Agent", "Potara-Face-Fission/optional-BFS")
            token?.let { setRequestProperty("Authorization", "Bearer $it") }
        }

    private fun HttpURLConnection.readResponse(isCancelled: () -> Boolean): String {
        val response = if (responseCode in 200..299) inputStream else errorStream
        val text = response?.use { input ->
            readBounded(input, MAX_RESPONSE_BYTES, isCancelled, allowEmpty = true).toString(Charsets.UTF_8)
        }.orEmpty()
        val authHint = when (responseCode) {
            401 -> " (authentication required: check the saved HF token)"
            403 -> " (the HF token does not have access to this Space)"
            else -> ""
        }
        check(responseCode in 200..299) {
            "Hugging Face HTTP $responseCode$authHint" +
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
        onBytesCopied: (Long) -> Unit = {},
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
            onBytesCopied(count.toLong())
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
