package com.potara.facefission

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Deterministic workflow agent for a single video job.
 *
 * It owns the complete render -> validate (the runner's MP4 inspection) -> publish -> persist
 * sequence. It deliberately uses local, persisted state rather than an LLM/network agent:
 * video jobs must remain resumable and deliverable offline after process recreation.
 */
internal object VideoJobAgent {

    /** Persist the queued job and hand it to the foreground worker. This is the
     *  workflow's creation boundary; every subsequent transition is owned by [run]. */
    fun enqueue(context: Context, record: VideoJobRecord): VideoJobRecord {
        val queued = record.copy(
            state = VideoJobState.QUEUED,
            outputUri = null,
            lastError = null,
            updatedAtMs = System.currentTimeMillis(),
        )
        val store = VideoJobStore.forJob(context, queued.id)
        store.save(queued)
        BugReport.appendRunLog(
            context,
            "video job agent: job=${queued.id}; stage=QUEUED; input=${queued.inputName}",
        )
        try {
            VideoJobService.start(context, queued.id)
        } catch (failure: Throwable) {
            val failed = queued.copy(
                state = VideoJobState.FAILED,
                lastError = "Could not start video job service: " +
                    (failure.message ?: failure.javaClass.simpleName),
                updatedAtMs = System.currentTimeMillis(),
            )
            store.save(failed)
            throw failure
        }
        return queued
    }

    suspend fun run(
        context: Context,
        initial: VideoJobRecord,
        onRecord: (VideoJobRecord) -> Unit,
        onPreview: (VideoJobPreview) -> Unit,
    ): VideoJobRecord {
        initial.outputUri?.takeIf { it.isNotBlank() }?.let {
            return initial.copy(
                state = VideoJobState.COMPLETED,
                lastError = null,
                updatedAtMs = System.currentTimeMillis(),
            ).also(onRecord)
        }

        val output = File(initial.outputPath)
        val isDeliveryRetry = initial.state in setOf(
            VideoJobState.DELIVERING, VideoJobState.DELIVERY_FAILED,
        ) && output.isFile && output.length() > 0L

        val rendered = if (isDeliveryRetry) {
            initial
        } else {
            val renderInput = if (initial.state == VideoJobState.DELIVERING ||
                initial.state == VideoJobState.DELIVERY_FAILED ||
                initial.state == VideoJobState.COMPLETED) {
                initial.copy(state = VideoJobState.RECOVERABLE, lastError = null)
            } else initial
            VideoJobRunner.run(context, renderInput, onRecord, onPreview)
        }

        if (rendered.state != VideoJobState.COMPLETED &&
            rendered.state != VideoJobState.DELIVERY_FAILED &&
            rendered.state != VideoJobState.DELIVERING) return rendered

        if (!File(rendered.outputPath).isFile || File(rendered.outputPath).length() <= 0L) {
            if (rendered.state == VideoJobState.DELIVERY_FAILED ||
                rendered.state == VideoJobState.DELIVERING) {
                return rendered.copy(
                    state = VideoJobState.DELIVERY_FAILED,
                    lastError = "The rendered MP4 is missing. Resume the job to rebuild it before gallery delivery.",
                    updatedAtMs = System.currentTimeMillis(),
                ).also(onRecord)
            }
            return rendered
        }
        return deliver(context, rendered, onRecord)
    }

    /** Retry only the delivery stage; a verified render is never repeated for this action. */
    suspend fun retryDelivery(
        context: Context,
        initial: VideoJobRecord,
        onRecord: (VideoJobRecord) -> Unit,
    ): VideoJobRecord {
        require(initial.state == VideoJobState.DELIVERY_FAILED ||
            initial.state == VideoJobState.DELIVERING) { "job is not waiting for gallery delivery" }
        if (!initial.outputUri.isNullOrBlank()) return initial.copy(
            state = VideoJobState.COMPLETED, lastError = null,
            updatedAtMs = System.currentTimeMillis(),
        ).also(onRecord)
        if (!File(initial.outputPath).isFile || File(initial.outputPath).length() <= 0L) {
            return initial.copy(
                state = VideoJobState.RECOVERABLE,
                lastError = "The completed MP4 is no longer available. Resume to rebuild it from saved segments.",
                updatedAtMs = System.currentTimeMillis(),
            ).also(onRecord)
        }
        return deliver(context, initial, onRecord)
    }

    private suspend fun deliver(
        context: Context,
        rendered: VideoJobRecord,
        onRecord: (VideoJobRecord) -> Unit,
    ): VideoJobRecord {
        val delivering = rendered.copy(
            state = VideoJobState.DELIVERING,
            lastError = null,
            updatedAtMs = System.currentTimeMillis(),
        )
        onRecord(delivering)
        BugReport.appendRunLog(context, "video job agent: job=${delivering.id}; stage=DELIVERING; bytes=" +
            File(delivering.outputPath).length())
        val published = withContext(Dispatchers.IO) {
            runCatching {
                val output = File(delivering.outputPath)
                val inspection = VideoSegmentAssembler.inspect(output)
                require(inspection.videoSamples > 0) { "final MP4 contains no video samples" }
                GallerySaver.saveJobOutput(
                    context = context,
                    file = output,
                    jobId = delivering.id,
                    inputName = delivering.inputName,
                ).getOrThrow()
            }
        }
        val completed = published.fold(
            onSuccess = { uri ->
                delivering.copy(
                    state = VideoJobState.COMPLETED,
                    outputUri = uri.toString(),
                    lastError = null,
                    updatedAtMs = System.currentTimeMillis(),
                )
            },
            onFailure = { failure ->
                delivering.copy(
                    state = VideoJobState.DELIVERY_FAILED,
                    lastError = "Video was rendered and kept privately, but gallery delivery failed: " +
                        (failure.message ?: failure.javaClass.simpleName) +
                        ". Use Retry Save in Library > Jobs.",
                    updatedAtMs = System.currentTimeMillis(),
                )
            },
        )
        BugReport.appendRunLog(
            context,
            "video job agent: job=${completed.id}; stage=${completed.state}; " +
                (completed.outputUri?.let { "outputUri=$it" } ?: "error=${completed.lastError}"),
        )
        onRecord(completed)
        return completed
    }
}
