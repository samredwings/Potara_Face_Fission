package com.potara.facefission

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

internal object BfsHostedAuthPolicy {
    private const val HUB_HOST = "huggingface.co"

    /** Bearer credentials are scoped to the Hub API origin, never an hf.space app. */
    fun authorizationHeader(host: String?, token: String?): String? =
        token?.takeIf { it.isNotBlank() && host.equals(HUB_HOST, ignoreCase = true) }
            ?.let { "Bearer $it" }
}

/** Optional hosted BFS route. Existing on-device Hyperswap remains the default. */
object BfsHosted {
    private const val SPACE_BASE_URL = "https://hugging-apps-bfs-best-face-swap.hf.space"
    private const val BASE_HOST = "hugging-apps-bfs-best-face-swap.hf.space"
    private const val SPACE_ID = "hugging-apps/bfs-best-face-swap"
    // Queried from the official Hub Space metadata on 2026-12-04. Fail closed on any
    // deployment change until its code, model terms and Gradio schema have been reviewed.
    private const val EXPECTED_SPACE_REVISION = "eae055aaafa6f4f0c0bea9b1e02975c3f2882092"
    private const val MAX_RESPONSE_BYTES = 1024L * 1024L
    private const val MAX_EVENT_STREAM_BYTES = 2L * 1024L * 1024L
    // PNG is lossless and larger than the JPEG payload the old client produced. Keep a
    // per-image bound, but allow high-detail 4K-edge phone photos through normalisation.
    private const val MAX_IMAGE_BYTES = 64L * 1024L * 1024L
    internal const val MAX_SEED = Int.MAX_VALUE.toLong()
    internal const val TURBO = "Turbo · Viggle 6-step"
    internal const val BASE = "Base · Qwen-Image-2.1"
    internal const val DEFAULT_TURBO_STEPS = 6
    internal const val DEFAULT_BASE_STEPS = 30
    internal const val DEFAULT_RESOLUTION = 1536
    internal const val DEFAULT_LORA_SCALE = 1.0f
    internal const val DEFAULT_RANDOMIZE_SEED = true
    // Model assets and adapters are loaded by the pinned Space itself. The Android client
    // sends the mode and controls to Gradio; it does not download a second copy of these weights.
    internal const val BASE_MODEL_ID = "Qwen/Qwen-Image-2.1"
    internal const val BFS_LORA_REPO = "Alissonerdx/BFS-Best-Face-Swap"
    internal const val BFS_LORA_FILE = "bfs_head_v1.1_qwen_2.1.safetensors"
    internal const val TURBO_LORA_REPO = "Viggle/Qwen-Image-2.1-viggle-turbo"
    internal const val TURBO_LORA_FILE = "Qwen-Image-2.1-viggle-turbo-v0.2.1-6step-lora-r256.safetensors"
    internal const val DEFAULT_PROMPT = "head_swap: treat <image1> as the immutable target photograph and <image2> only as the identity reference. " +
        "Change only the target person's head and face region. Keep the original head center, width, height, " +
        "neck attachment, rotation, gaze and expression from <image1>; transfer the identity, facial features, " +
        "hair, hairline, eye color and nose structure from <image2>. Do not resize, reshape, lengthen or regenerate " +
        "the body. Preserve the exact body proportions, shoulders, torso, arms, hands, waist, hips, legs, feet, " +
        "clothing, pose, camera perspective, crop, lighting, shadows, furniture, objects, room and background " +
        "from <image1>. Keep every person in <image1> at the same position and scale. Preserve the original " +
        "image width and height. Do not add, remove or move any object or person. Photorealistic, natural skin " +
        "texture, sharp details and seamless head-to-neck blending."

    data class Options(
        val baseModel: String = TURBO,
        val resolution: Int = DEFAULT_RESOLUTION,
        val steps: Int = DEFAULT_TURBO_STEPS,
        val loraScale: Float = DEFAULT_LORA_SCALE,
        val seed: Long = 0L,
        val randomizeSeed: Boolean = DEFAULT_RANDOMIZE_SEED,
        val prompt: String = DEFAULT_PROMPT,
    ) {
        fun validated(): Options {
            require(baseModel == TURBO || baseModel == BASE) { "Unsupported BFS mode" }
            require(resolution in setOf(1024, 1536, 2048)) { "BFS resolution must be 1024, 1536 or 2048" }
            val maxSteps = if (baseModel == TURBO) 8 else 50
            require(steps in 4..maxSteps) {
                if (baseModel == TURBO) "Turbo mode supports 4 to 8 steps" else "Base mode supports 4 to 50 steps"
            }
            require(loraScale.isFinite() && loraScale in 0f..1.5f) { "BFS LoRA strength must be 0 to 1.5" }
            require(seed in 0L..MAX_SEED) { "BFS seed is outside the supported range" }
            val cleanPrompt = prompt.trim().ifEmpty { DEFAULT_PROMPT }
            require(cleanPrompt.length <= 4096) { "BFS prompt is too long (4096 characters maximum)" }
            return copy(prompt = cleanPrompt)
        }
    }

    data class SwapResult(val bitmap: Bitmap, val seedUsed: Long)
    private data class JobResult(val resultUrl: String, val seedUsed: Long)

    internal object ResultImagePolicy {
        const val MAX_RESULT_PIXELS = 16_000_000L
        const val MAX_RESULT_EDGE = 8192

        fun sampleSize(width: Int, height: Int): Int {
            require(width > 0 && height > 0) { "BFS returned invalid image dimensions" }
            var sample = 1L
            val longest = maxOf(width, height).toLong()
            while ((width.toLong() / sample) * (height.toLong() / sample) > MAX_RESULT_PIXELS ||
                   longest / sample > MAX_RESULT_EDGE) {
                require(sample <= (1L shl 30)) { "BFS result dimensions exceed supported bounds" }
                sample = sample shl 1
            }
            return sample.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }
    }

    private val EXPECTED_INPUT_TYPES = listOf(
        "image", "image", "radio", "dropdown", "slider", "slider", "slider", "checkbox", "textbox"
    )
    private val EXPECTED_INPUT_LABELS = listOf(
        "Reference Face", "Target Image (Body/Scene)", "Base model", "Resolution",
        "Inference Steps", "BFS LoRA strength", "Seed", "Randomize seed", "Prompt"
    )
    private val EXPECTED_OUTPUT_TYPES = listOf("imageslider", "number")

    suspend fun swap(
        referenceFace: Bitmap,
        target: Bitmap,
        workDir: File,
        hfToken: String? = null,
        options: Options = Options(),
        onStatus: (String) -> Unit,
        isCancelled: () -> Boolean,
    ): SwapResult = withContext(Dispatchers.IO) {
        check(!com.potara.facefission.BuildConfig.OFFLINE_ONLY) {
            "Hosted BFS is disabled in the offline-only build"
        }
        fun checkActive() {
            if (isCancelled()) throw IllegalStateException("cancelled")
        }
        val settings = options.validated()
        val reference = File(workDir, "bfs-reference-${UUID.randomUUID()}.png")
        val targetFile = File(workDir, "bfs-target-${UUID.randomUUID()}.png")
        try {
            checkActive()
            onStatus("Checking hosted BFS service compatibility…")
            val token = hfToken?.trim()?.takeIf { it.isNotEmpty() }
            verifyApiContract(token, settings, isCancelled)
            checkActive()
            // ImageDecoder has already applied EXIF orientation and the official Space
            // consumes PIL RGB. Lossless PNG preserves the decoded pixels: recompressing a
            // selected JPEG as another JPEG (or labelling HEIC/PNG bytes as JPEG) subtly
            // changes edges and face details compared with the browser upload path.
            FileOutputStream(reference).use { output ->
                check(referenceFace.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    "cannot encode the reference face as PNG"
                }
            }
            FileOutputStream(targetFile).use { output ->
                check(target.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    "cannot encode the target image as PNG"
                }
            }
            require(reference.length() in 1..MAX_IMAGE_BYTES &&
                    targetFile.length() in 1..MAX_IMAGE_BYTES) {
                "BFS accepts lossless photos up to 64 MB each"
            }
            checkActive()
            onStatus("Uploading photos to Hugging Face… 0%")
            var lastUploadPercent = -1
            val paths = upload(reference, targetFile, isCancelled) { sent, total ->
                val percent = if (total <= 0L) 100 else (sent * 100 / total).toInt()
                if (percent != lastUploadPercent) {
                    lastUploadPercent = percent
                    onStatus("Uploading photos to Hugging Face… $percent% (${sent / 1_048_576} / ${total / 1_048_576} MB)")
                }
            }
            checkActive()
            onStatus("Running BFS on Hugging Face GPU…")
            val job = runJob(paths[0], paths[1], settings, isCancelled)
            checkActive()
            onStatus("Downloading BFS result…")
            val resultConnection = URL(job.resultUrl).openConnection() as HttpURLConnection
            val result = try {
                resultConnection.instanceFollowRedirects = false
                resultConnection.connectTimeout = 30_000
                resultConnection.readTimeout = 90_000
                BfsHostedAuthPolicy.authorizationHeader(resultConnection.url.host, token)?.let {
                    resultConnection.setRequestProperty("Authorization", it)
                }
                require(resultConnection.responseCode in 200..299) {
                    "BFS result download failed: HTTP ${resultConnection.responseCode}"
                }
                resultConnection.inputStream.use { decodeBounded(it, isCancelled) }
            } finally {
                resultConnection.disconnect()
            }
            SwapResult(result ?: error("BFS returned an unreadable image"), job.seedUsed)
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
    private fun verifyApiContract(token: String?, options: Options, isCancelled: () -> Boolean) {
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

        val connection = open("/config", "GET")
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
        if (!hasChoice(baseModelProps, TURBO) || !hasChoice(baseModelProps, BASE) ||
            !hasChoice(resolutionProps, "1024") || !hasChoice(resolutionProps, "1536") ||
            !hasChoice(resolutionProps, "2048") ||
            !hasChoice(baseModelProps, options.baseModel) ||
            !hasChoice(resolutionProps, options.resolution.toString())) {
            incompatibleContract("The official BFS modes or one of the 1K/1.5K/2K resolutions has changed.")
        }
        val stepProps = inputComponents[4].optJSONObject("props")
            ?: incompatibleContract("The inference-step settings are missing.")
        val loraProps = inputComponents[5].optJSONObject("props")
            ?: incompatibleContract("The BFS LoRA settings are missing.")
        if (stepProps.optInt("minimum", -1) != 4 || stepProps.optInt("maximum", -1) != 50 ||
            loraProps.optDouble("minimum", -1.0) != 0.0 ||
            loraProps.optDouble("maximum", -1.0) != 1.5) {
            incompatibleContract("The official inference-step or LoRA-strength ranges have changed.")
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
        isCancelled: () -> Boolean,
        onUploadProgress: (Long, Long) -> Unit = { _, _ -> },
    ): List<String> {
        val boundary = "----PotaraBfs${UUID.randomUUID()}"
        val totalUploadBytes = reference.length() + target.length()
        var uploadedBytes = 0L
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
                    output.write("Content-Type: image/png\r\n\r\n".toByteArray())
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
        options: Options,
        isCancelled: () -> Boolean,
    ): JobResult {
        val data = JSONArray().apply {
            put(fileData(referencePath, "reference.png"))
            put(fileData(targetPath, "target.png"))
            put(options.baseModel)
            put(options.resolution)
            put(options.steps)
            put(options.loraScale.toDouble())
            put(options.seed)
            put(options.randomizeSeed)
            put(options.prompt)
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
                                // The official Space returns ([target, result], seed). Keep
                                // the seed it actually used, including when randomize is on.
                                val outputs = JSONArray(payload)
                                val images = outputs.getJSONArray(0)
                                val result = images.getJSONObject(1)
                                val url = resolveResultUrl(result.getString("url"))
                                return JobResult(url, outputs.optLong(1, options.seed))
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
        .put("mime_type", "image/png")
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
            BfsHostedAuthPolicy.authorizationHeader(url.host, token)?.let {
                setRequestProperty("Authorization", it)
            }
        }

    private fun open(path: String, method: String): HttpURLConnection =
        (URL(SPACE_BASE_URL + path).openConnection() as HttpURLConnection).apply {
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
        val authHint = when (responseCode) {
            401 -> " (the public Hugging Face Space is private or requires permission; the saved token is only used for Hub metadata)"
            403 -> " (the public Hugging Face Space denied this request; the saved token is only used for Hub metadata)"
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
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val sample = ResultImagePolicy.sampleSize(bounds.outWidth, bounds.outHeight)
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        require(bitmap != null) { "BFS returned an unreadable image" }
        require(bitmap.width.toLong() * bitmap.height.toLong() <= ResultImagePolicy.MAX_RESULT_PIXELS) {
            "BFS result exceeds the decoded-pixel limit"
        }
        return bitmap
    }

    private fun resolveResultUrl(value: String): String {
        val resolved = if (value.contains("://")) URL(value)
                       else URL(SPACE_BASE_URL + "/" + value.trimStart('/'))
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
            require(total <= maxBytes) { "BFS image exceeds the 64 MB byte limit" }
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
