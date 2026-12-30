package com.facefusion.mobile

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

internal enum class VideoJobState {
    QUEUED, PREPARING, RUNNING, PAUSE_REQUESTED, PAUSED, RESUMING,
    FINALIZING, DELIVERING, DELIVERY_FAILED, CANCEL_REQUESTED,
    COMPLETED, FAILED, CANCELLED, RECOVERABLE;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == DELIVERY_FAILED ||
            this == FAILED || this == CANCELLED

    val keepsRunControls: Boolean
        get() = this == QUEUED || this == PREPARING || this == RUNNING ||
            this == PAUSE_REQUESTED || this == PAUSED || this == RESUMING ||
            this == FINALIZING || this == DELIVERING ||
            this == CANCEL_REQUESTED || this == RECOVERABLE
}

internal data class VideoJobFaceAssignment(
    val personIndex: Int,
    /** Source slot, or -1 when this person keeps the original face. */
    val sourceSlot: Int,
    val identity: List<Float>,
)

internal data class VideoJobSegment(
    val index: Int,
    val inputStartUs: Long,
    val inputEndUs: Long,
    val path: String,
    val byteCount: Long,
    val videoSamples: Int,
    val audioSamples: Int,
    val sha256: String,
)

internal data class VideoJobRecord(
    val id: String,
    val inputPath: String,
    val inputName: String,
    val outputPath: String,
    val trimStartUs: Long,
    val trimEndUs: Long,
    val segmentDurationUs: Long,
    val options: SwapOptions,
    val sourcePaths: List<String>,
    val activeSourceIndex: Int,
    val faceAssignMode: Boolean,
    val assignments: List<VideoJobFaceAssignment>,
    val lipIdentities: List<List<Float>>,
    val voicePath: String?,
    val voiceName: String?,
    val voiceTrimStartUs: Long,
    val voiceTrimEndUs: Long,
    val state: VideoJobState = VideoJobState.QUEUED,
    val segments: List<VideoJobSegment> = emptyList(),
    val framesDone: Int = 0,
    val framesTotal: Int = 0,
    val elapsedMs: Long = 0L,
    val lastError: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    /** Published MediaStore URI; null while the MP4 is private or delivery is pending. */
    val outputUri: String? = null,
) {
    val committedUntilUs: Long
        get() = segments.maxOfOrNull { it.inputEndUs } ?: trimStartUs
    val progress: Float
        get() = if (framesTotal > 0) (framesDone.toFloat() / framesTotal).coerceIn(0f, 1f) else 0f
}

/**
 * Versioned atomic manifest for one Video Swap job.
 *
 * The static lock serializes different VideoJobStore instances that point at the same file.
 * AtomicFile protects the manifest from torn writes; a segment is listed only after its MP4
 * has been stopped, inspected, synced, renamed and hashed.
 */
internal class VideoJobStore(private val manifest: File) {
    private val atomic = AtomicFile(manifest)
    private val directory: File get() = manifest.parentFile ?: error("job directory missing")

    fun save(record: VideoJobRecord) = synchronized(IO_LOCK) {
        require(record.id.isNotBlank()) { "job ID is empty" }
        require(record.segmentDurationUs in MIN_SEGMENT_US..MAX_SEGMENT_US) {
            "invalid segment duration"
        }
        directory.mkdirs()
        val bytes = encode(record).toString().toByteArray(Charsets.UTF_8)
        var stream: FileOutputStream? = null
        try {
            stream = atomic.startWrite()
            stream.write(bytes)
            stream.fd.sync()
            atomic.finishWrite(stream)
        } catch (failure: Throwable) {
            stream?.let { atomic.failWrite(it) }
            throw failure
        }
    }

    fun load(): VideoJobRecord? = synchronized(IO_LOCK) {
        runCatching {
            atomic.openRead().use { input ->
                decode(JSONObject(input.readBytes().toString(Charsets.UTF_8)))
            }
        }.getOrNull()
    }

    fun clear() = synchronized(IO_LOCK) { atomic.delete() }

    private fun encode(r: VideoJobRecord) = JSONObject().apply {
        put("version", VERSION)
        put("id", r.id)
        put("inputPath", r.inputPath)
        put("inputName", r.inputName)
        put("outputPath", r.outputPath)
        put("outputUri", r.outputUri ?: JSONObject.NULL)
        put("trimStartUs", r.trimStartUs)
        put("trimEndUs", r.trimEndUs)
        put("segmentDurationUs", r.segmentDurationUs)
        put("options", encodeOptions(r.options))
        put("sourcePaths", JSONArray(r.sourcePaths))
        put("activeSourceIndex", r.activeSourceIndex)
        put("faceAssignMode", r.faceAssignMode)
        put("assignments", JSONArray().apply {
            r.assignments.forEach { item ->
                put(JSONObject().apply {
                    put("personIndex", item.personIndex)
                    put("sourceSlot", item.sourceSlot)
                    put("identity", JSONArray(item.identity))
                })
            }
        })
        put("lipIdentities", JSONArray().apply {
            r.lipIdentities.forEach { put(JSONArray(it)) }
        })
        put("voicePath", r.voicePath ?: JSONObject.NULL)
        put("voiceName", r.voiceName ?: JSONObject.NULL)
        put("voiceTrimStartUs", r.voiceTrimStartUs)
        put("voiceTrimEndUs", r.voiceTrimEndUs)
        put("state", r.state.name)
        put("segments", JSONArray().apply {
            r.segments.forEach { item ->
                put(JSONObject().apply {
                    put("index", item.index)
                    put("inputStartUs", item.inputStartUs)
                    put("inputEndUs", item.inputEndUs)
                    put("path", item.path)
                    put("byteCount", item.byteCount)
                    put("videoSamples", item.videoSamples)
                    put("audioSamples", item.audioSamples)
                    put("sha256", item.sha256)
                })
            }
        })
        put("framesDone", r.framesDone)
        put("framesTotal", r.framesTotal)
        put("elapsedMs", r.elapsedMs)
        put("lastError", r.lastError ?: JSONObject.NULL)
        put("createdAtMs", r.createdAtMs)
        put("updatedAtMs", r.updatedAtMs)
    }

    private fun decode(o: JSONObject): VideoJobRecord {
        require(o.getInt("version") == VERSION) { "unsupported Video Swap job manifest version" }
        val d = SwapOptions()
        val options = decodeOptions(o.getJSONObject("options"), d)
        val assignments = o.optJSONArray("assignments").objectList().map { a ->
            VideoJobFaceAssignment(
                personIndex = a.getInt("personIndex"),
                sourceSlot = a.getInt("sourceSlot"),
                identity = a.getJSONArray("identity").floatList(),
            )
        }
        val segments = o.optJSONArray("segments").objectList().map { s ->
            VideoJobSegment(
                index = s.getInt("index"),
                inputStartUs = s.getLong("inputStartUs"),
                inputEndUs = s.getLong("inputEndUs"),
                path = s.getString("path"),
                byteCount = s.getLong("byteCount"),
                videoSamples = s.getInt("videoSamples"),
                audioSamples = s.getInt("audioSamples"),
                sha256 = s.getString("sha256"),
            )
        }
        val state = runCatching { VideoJobState.valueOf(o.getString("state")) }
            .getOrDefault(VideoJobState.RECOVERABLE)
        val editor = o.optJSONObject("options")?.optJSONArray("editor")
            ?.floatList()?.takeIf { it.size == SwapOptions.EDITOR_SLIDERS.size } ?: d.editor
        return VideoJobRecord(
            id = o.getString("id"),
            inputPath = o.getString("inputPath"),
            inputName = o.optString("inputName", "video"),
            outputPath = o.getString("outputPath"),
            outputUri = o.optNullableString("outputUri"),
            trimStartUs = o.getLong("trimStartUs"),
            trimEndUs = o.getLong("trimEndUs"),
            segmentDurationUs = o.getLong("segmentDurationUs").coerceIn(MIN_SEGMENT_US, MAX_SEGMENT_US),
            options = options.copy(editor = editor),
            sourcePaths = o.optJSONArray("sourcePaths").stringList(),
            activeSourceIndex = o.optInt("activeSourceIndex", 0),
            faceAssignMode = o.optBoolean("faceAssignMode", false),
            assignments = assignments,
            lipIdentities = o.optJSONArray("lipIdentities").floatArrays(),
            voicePath = o.optNullableString("voicePath"),
            voiceName = o.optNullableString("voiceName"),
            voiceTrimStartUs = o.optLong("voiceTrimStartUs", 0L),
            voiceTrimEndUs = o.optLong("voiceTrimEndUs", Long.MAX_VALUE),
            state = state,
            segments = segments,
            framesDone = o.optInt("framesDone", 0).coerceAtLeast(0),
            framesTotal = o.optInt("framesTotal", 0).coerceAtLeast(0),
            elapsedMs = o.optLong("elapsedMs", 0L).coerceAtLeast(0L),
            lastError = o.optNullableString("lastError"),
            createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
            updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis()),
        )
    }

    private fun encodeOptions(o: SwapOptions) = JSONObject().apply {
        put("swapper", o.swapper)
        put("weight", o.weight.toDouble())
        put("maskBlur", o.maskBlur.toDouble())
        put("maskPadding", JSONArray(o.maskPadding))
        put("detectorScore", o.detectorScore.toDouble())
        put("landmarkerScore", o.landmarkerScore.toDouble())
        put("pixelBoost", o.pixelBoost)
        put("largestOnly", o.largestOnly)
        put("referenceDistance", o.referenceDistance.toDouble())
        put("batchAutoSave", o.batchAutoSave)
        put("outputMaxShortEdge", o.outputMaxShortEdge)
        put("trackPeriod", o.trackPeriod)
        put("faceEnhance", o.faceEnhance)
        put("enhanceBlend", o.enhanceBlend.toDouble())
        put("lipSync", o.lipSync)
        put("lipSyncWeight", o.lipSyncWeight.toDouble())
        put("faceEdit", o.faceEdit)
        put("swapEnabled", o.swapEnabled)
        put("faceAnimate", o.faceAnimate)
        put("editor", JSONArray(o.editor))
        put("outputFps", o.outputFps)
    }

    private fun decodeOptions(o: JSONObject, d: SwapOptions): SwapOptions {
        val padding = o.optJSONArray("maskPadding").intList().takeIf { it.size == 4 } ?: d.maskPadding
        return SwapOptions(
            swapper = o.optString("swapper", d.swapper),
            weight = o.optDouble("weight", d.weight.toDouble()).toFloat(),
            maskBlur = o.optDouble("maskBlur", d.maskBlur.toDouble()).toFloat(),
            maskPadding = padding,
            detectorScore = o.optDouble("detectorScore", d.detectorScore.toDouble()).toFloat(),
            landmarkerScore = o.optDouble("landmarkerScore", d.landmarkerScore.toDouble()).toFloat(),
            pixelBoost = o.optInt("pixelBoost", d.pixelBoost),
            largestOnly = o.optBoolean("largestOnly", d.largestOnly),
            referenceDistance = o.optDouble("referenceDistance", d.referenceDistance.toDouble()).toFloat(),
            batchAutoSave = o.optBoolean("batchAutoSave", d.batchAutoSave),
            outputMaxShortEdge = o.optInt("outputMaxShortEdge", d.outputMaxShortEdge),
            trackPeriod = o.optInt("trackPeriod", d.trackPeriod),
            faceEnhance = o.optBoolean("faceEnhance", d.faceEnhance),
            enhanceBlend = o.optDouble("enhanceBlend", d.enhanceBlend.toDouble()).toFloat(),
            lipSync = o.optBoolean("lipSync", d.lipSync),
            lipSyncWeight = o.optDouble("lipSyncWeight", d.lipSyncWeight.toDouble()).toFloat(),
            faceEdit = o.optBoolean("faceEdit", d.faceEdit),
            swapEnabled = o.optBoolean("swapEnabled", d.swapEnabled),
            faceAnimate = o.optBoolean("faceAnimate", d.faceAnimate),
            editor = o.optJSONArray("editor").floatList()
                .takeIf { it.size == SwapOptions.EDITOR_SLIDERS.size } ?: d.editor,
            outputFps = o.optInt("outputFps", d.outputFps),
        )
    }

    private fun JSONObject.optNullableString(name: String): String? =
        if (!has(name) || isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

    private fun JSONArray?.stringList(): List<String> =
        if (this == null) emptyList() else List(length()) { getString(it) }

    private fun JSONArray?.intList(): List<Int> =
        if (this == null) emptyList() else List(length()) { getInt(it) }

    private fun JSONArray?.floatList(): List<Float> =
        if (this == null) emptyList() else List(length()) { getDouble(it).toFloat() }

    private fun JSONArray?.floatArrays(): List<List<Float>> =
        if (this == null) emptyList() else List(length()) { getJSONArray(it).floatList() }

    private fun JSONArray?.objectList(): List<JSONObject> =
        if (this == null) emptyList() else List(length()) { getJSONObject(it) }

    companion object {
        const val VERSION = 1
        const val MIN_SEGMENT_US = 5_000_000L
        const val MAX_SEGMENT_US = 60_000_000L
        const val DEFAULT_SEGMENT_US = 5_000_000L
        private val IO_LOCK = Any()

        private fun checkedId(id: String): String {
            require(id.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))) {
                "invalid Video Swap job ID"
            }
            return id
        }

        fun forJob(context: Context, id: String): VideoJobStore =
            VideoJobStore(File(File(context.filesDir, "video-jobs/" + checkedId(id)), "job.json"))

        fun directory(context: Context, id: String): File =
            File(context.filesDir, "video-jobs/" + checkedId(id)).apply { mkdirs() }

        fun directoryForPath(inputPath: String): File =
            File(inputPath).parentFile ?: error("job input has no parent directory")
    }
}
