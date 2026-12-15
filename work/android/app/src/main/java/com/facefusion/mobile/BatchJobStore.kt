package com.facefusion.mobile

import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** A durable description of one queued target. Bitmaps are intentionally transient. */
data class BatchJobItemRecord(
    val uri: String,
    val name: String,
    val state: String,
    val outputPath: String? = null,
    val detail: String? = null,
    val savedUri: String? = null,
    val framesDone: Int = 0,
    val framesTotal: Int = 0,
)

/** The first target URI is kept separately because it is also the visible Swap target. */
data class BatchJobSnapshot(
    val targetUri: String,
    val targetName: String,
    val items: List<BatchJobItemRecord>,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val voicePath: String? = null,
    val voiceName: String? = null,
    val voiceDurationMs: Long = 0L,
    val voiceTrimStartMs: Float = 0f,
    val voiceTrimEndMs: Float = 0f,
    val selectedSourceUri: String? = null,
    /** 4-float display boxes and 512-float identities, kept in matching order. */
    val lipBoxes: List<List<Float>> = emptyList(),
    val lipIdentities: List<List<Float>> = emptyList(),
)

/**
 * Crash-safe manifest storage. AtomicFile ensures an interrupted write leaves either the
 * prior complete job or the new complete job, never half a JSON document.
 */
class BatchJobStore(private val file: File) {
    private val atomic = AtomicFile(file)

    @Synchronized
    fun save(snapshot: BatchJobSnapshot) {
        file.parentFile?.mkdirs()
        val rows = JSONArray()
        snapshot.items.forEach { item ->
            rows.put(JSONObject()
                .put("uri", item.uri)
                .put("name", item.name)
                .put("state", item.state)
                .put("outputPath", item.outputPath ?: JSONObject.NULL)
                .put("detail", item.detail ?: JSONObject.NULL)
                .put("savedUri", item.savedUri ?: JSONObject.NULL)
                .put("framesDone", item.framesDone)
                .put("framesTotal", item.framesTotal))
        }
        val json = JSONObject()
            .put("version", VERSION)
            .put("targetUri", snapshot.targetUri)
            .put("targetName", snapshot.targetName)
            .put("updatedAtMs", snapshot.updatedAtMs)
            .put("voicePath", snapshot.voicePath ?: JSONObject.NULL)
            .put("voiceName", snapshot.voiceName ?: JSONObject.NULL)
            .put("voiceDurationMs", snapshot.voiceDurationMs)
            .put("voiceTrimStartMs", snapshot.voiceTrimStartMs.toDouble())
            .put("voiceTrimEndMs", snapshot.voiceTrimEndMs.toDouble())
            .put("selectedSourceUri", snapshot.selectedSourceUri ?: JSONObject.NULL)
            .put("lipBoxes", floatRows(snapshot.lipBoxes))
            .put("lipIdentities", floatRows(snapshot.lipIdentities))
            .put("items", rows)

        var stream: FileOutputStream? = null
        try {
            stream = atomic.startWrite()
            stream.write(json.toString().toByteArray(Charsets.UTF_8))
            stream.fd.sync()
            atomic.finishWrite(stream)
        } catch (failure: Throwable) {
            stream?.let { atomic.failWrite(it) }
            throw failure
        }
    }

    @Synchronized
    fun load(): BatchJobSnapshot? {
        if (!file.exists() && !File(file.path + ".bak").exists()) return null
        val json = atomic.openRead().bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
        require(json.optInt("version", -1) == VERSION) { "unsupported batch manifest version" }
        val rawItems = json.getJSONArray("items")
        val items = (0 until rawItems.length()).map { index ->
            val row = rawItems.getJSONObject(index)
            BatchJobItemRecord(
                uri = row.getString("uri"),
                name = row.getString("name"),
                state = row.optString("state", "Waiting"),
                outputPath = nullableString(row, "outputPath"),
                detail = nullableString(row, "detail"),
                savedUri = nullableString(row, "savedUri"),
                framesDone = row.optInt("framesDone", 0),
                framesTotal = row.optInt("framesTotal", 0),
            )
        }
        return BatchJobSnapshot(
            targetUri = json.getString("targetUri"),
            targetName = json.optString("targetName", "video"),
            items = items,
            updatedAtMs = json.optLong("updatedAtMs", 0L),
            voicePath = nullableString(json, "voicePath"),
            voiceName = nullableString(json, "voiceName"),
            voiceDurationMs = json.optLong("voiceDurationMs", 0L),
            voiceTrimStartMs = json.optDouble("voiceTrimStartMs", 0.0).toFloat(),
            voiceTrimEndMs = json.optDouble("voiceTrimEndMs", 0.0).toFloat(),
            selectedSourceUri = nullableString(json, "selectedSourceUri"),
            lipBoxes = readFloatRows(json, "lipBoxes"),
            lipIdentities = readFloatRows(json, "lipIdentities"),
        )
    }

    @Synchronized
    fun clear() {
        atomic.delete()
    }

    private fun nullableString(json: JSONObject, key: String): String? =
        if (!json.has(key) || json.isNull(key)) null else json.getString(key)

    private fun floatRows(rows: List<List<Float>>): JSONArray = JSONArray().apply {
        rows.forEach { row ->
            put(JSONArray().apply {
                row.forEach { value -> put(if (value.isFinite()) value.toDouble() else 0.0) }
            })
        }
    }

    private fun readFloatRows(json: JSONObject, key: String): List<List<Float>> {
        val rows = json.optJSONArray(key) ?: return emptyList()
        return (0 until rows.length()).mapNotNull { rowIndex ->
            val row = rows.optJSONArray(rowIndex) ?: return@mapNotNull null
            (0 until row.length()).map { column -> row.getDouble(column).toFloat() }
        }
    }

    companion object {
        private const val VERSION = 1
    }
}
