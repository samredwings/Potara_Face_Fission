package com.potara.facefission

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.max

internal object VideoJobRunner {
    private const val PREVIEW_WIDTH = 320

    suspend fun run(
        context: Context,
        initial: VideoJobRecord,
        onRecord: (VideoJobRecord) -> Unit,
        onPreview: (VideoJobPreview) -> Unit,
    ): VideoJobRecord {
        if (!PipeGuard.acquire("video-job", 5_000)) error(PipeGuard.busyMessage())
        try {
            val input = File(initial.inputPath)
            val jobDir = VideoJobStore.directory(context, initial.id)
            require(input.canonicalFile.parentFile == jobDir.canonicalFile &&
                input.isFile && input.length() > 0L) {
                "persistent input video is missing or outside the job folder"
            }
            val outputFile = File(initial.outputPath)
            require(outputFile.canonicalFile.parentFile == jobDir.canonicalFile) {
                "final output path is outside the job folder"
            }
            val models = ModelPaths.dir(context)
            NativePipe.ensureLoaded()
            ModelPaths.apply(context)
            BugReport.appendRunLog(
                context,
                "background worker starting; backend=" +
                    ModelPaths.forcedBackend(context).ifBlank { ModelPaths.backend(context) } +
                    "; lowMemory=" + ModelPaths.lowMemoryOn(context) +
                    "; ncnnGpu=" + ModelPaths.ncnnGpu(context) +
                    "; segmentSeconds=" + (initial.segmentDurationUs / 1_000_000L) +
                    "; previouslyCommittedSegments=" + initial.segments.size,
            )
            BugReport.appendRunLog(context, BugReport.memorySnapshot(context))
            val tier = ModelPaths.tier(context)
            val missing = ModelPaths.missing(context, tier, initial.options.swapper)
            require(missing.isEmpty()) {
                "Required models are missing for " + tier + ": " + missing.joinToString()
            }

            val initialized = NativePipe.init(
                context.applicationInfo.nativeLibraryDir,
                context.applicationInfo.nativeLibraryDir,
                models.absolutePath,
                initial.options,
            )
            val rejectedTier = NativePipe.rejectedTier()
            if (rejectedTier.isNotBlank() && rejectedTier !in ModelPaths.rejectedTiers(context)) {
                ModelPaths.rejectTier(context, rejectedTier, NativePipe.rejectedReason())
            }
            require(initialized) { "Native pipeline init failed: " + NativePipe.lastError() }
            NativePipe.setSwapEnabled(initial.options.swapsFace)
            BugReport.appendRunLog(context, "native runtime: " + NativePipe.runtimeNote())
            BugReport.appendRunLog(context, BugReport.memorySnapshot(context))

            if (initial.voicePath != null) {
                val voice = File(initial.voicePath)
                require(voice.canonicalFile.parentFile == jobDir.canonicalFile && voice.isFile) {
                    "persistent driving voice is missing or outside the job folder"
                }
            }
            registerSources(initial, jobDir)
            restoreAssignments(initial)
            restoreLipTargets(initial)

            var record = verifyCommittedSegments(initial, jobDir)
            // Read the same track metadata as VideoSwapper. MediaMetadataRetriever can
            // report a fractional capture rate (for example 23.976) which this path used
            // to truncate to 23 while MediaExtractor's KEY_FRAME_RATE was 24. That made
            // progress exceed 100% even though the encoded frame count was correct.
            val sourceFps = videoInputFps(input)
            val outputFps = VideoFrameRate.outputFps(record.options.outputFps, sourceFps)
            val endUs = if (record.trimEndUs == Long.MAX_VALUE) videoDurationUs(input)
                else record.trimEndUs
            require(endUs > record.trimStartUs) { "selected video trim range is empty" }
            val frameTotal = VideoFrameRate.estimatedFrames(endUs - record.trimStartUs, outputFps)
            BugReport.appendRunLog(
                context,
                "video frame estimate: inputFps=$sourceFps; outputFps=$outputFps; " +
                    "source=MediaFormat.KEY_FRAME_RATE; frames=$frameTotal; " +
                    "spanUs=${endUs - record.trimStartUs}",
            )
            val startedAt = System.currentTimeMillis()
            val elapsedBefore = record.elapsedMs
            // Keep pause latency bounded even for jobs persisted by older versions with
            // the former 15-second default. A pause still waits for a fully finalized and
            // committed segment; it just no longer has to wait for a long whole-clip segment.
            val checkpointDurationUs = minOf(record.segmentDurationUs, VideoJobStore.DEFAULT_SEGMENT_US)
            var committedFrames = record.segments.sumOf { it.videoSamples }
            var cursor = record.committedUntilUs
            var lastDiagnosticAt = 0L

            fun cancelledRecord(): VideoJobRecord {
                val timedOut = VideoJobControl.isTimedOut()
                return record.copy(
                    state = if (timedOut) VideoJobState.RECOVERABLE else VideoJobState.CANCELLED,
                    framesDone = committedFrames,
                    framesTotal = frameTotal,
                    elapsedMs = elapsedBefore + System.currentTimeMillis() - startedAt,
                    lastError = if (timedOut)
                        "Android media-processing time limit reached" else null,
                    updatedAtMs = System.currentTimeMillis(),
                ).also(onRecord)
            }
            record = record.copy(
                state = VideoJobState.RUNNING,
                framesTotal = frameTotal,
                framesDone = committedFrames,
                lastError = null,
                updatedAtMs = System.currentTimeMillis(),
            )
            onRecord(record)

            while (cursor < endUs) {
                if (VideoJobControl.isCancelled()) return cancelledRecord()
                // Pause is a segment boundary, not a codec pause. The current segment is
                // stopped and committed before the foreground service is allowed to stop.
                if (VideoJobControl.isPauseRequested()) {
                    return record.copy(
                        state = VideoJobState.PAUSED,
                        framesDone = committedFrames,
                        framesTotal = frameTotal,
                        elapsedMs = elapsedBefore + System.currentTimeMillis() - startedAt,
                        updatedAtMs = System.currentTimeMillis(),
                    ).also(onRecord)
                }

                val segmentEnd = minOf(endUs, cursor + checkpointDurationUs)
                val index = record.segments.size
                val segmentName = "segment-" + index.toString().padStart(5, '0')
                val partial = File(jobDir, "$segmentName.partial.mp4")
                val committedFile = File(jobDir, "$segmentName.mp4")
                partial.delete()
                val localStart = cursor - record.trimStartUs
                val segmentVoiceStart = if (record.voicePath != null)
                    record.voiceTrimStartUs + localStart else 0L
                val segmentVoiceEnd = if (record.voicePath != null)
                    minOf(record.voiceTrimEndUs, segmentVoiceStart + segmentEnd - cursor)
                else Long.MAX_VALUE

                var lastProgressAt = 0L
                val swapper = VideoSwapper(
                    outputFps = record.options.outputFps,
                    outputMaxShortEdge = record.options.outputMaxShortEdge,
                    trimStartUs = cursor,
                    trimEndUs = segmentEnd,
                    trimEndExclusive = true,
                    trackPeriod = record.options.trackPeriod,
                    lipSync = record.options.lipSync,
                    voicePath = record.voicePath,
                    voiceTrimStartUs = segmentVoiceStart,
                    voiceTrimEndUs = segmentVoiceEnd,
                    previewIntervalMs = previewInterval(context),
                    onProgress = { done, _ ->
                        val now = System.currentTimeMillis()
                        if (now - lastProgressAt >= 1_000L || done == 1) {
                            lastProgressAt = now
                            record = record.copy(
                                state = if (VideoJobControl.isPauseRequested())
                                    VideoJobState.PAUSE_REQUESTED else VideoJobState.RUNNING,
                                framesDone = committedFrames + done,
                                framesTotal = frameTotal,
                                elapsedMs = elapsedBefore + now - startedAt,
                                updatedAtMs = now,
                            )
                            onRecord(record)
                        }
                        if (now - lastDiagnosticAt >= 10_000L || done == 1) {
                            lastDiagnosticAt = now
                            BugReport.appendRunLog(
                                context,
                                "background progress: segment=$index " +
                                    "frames=${committedFrames + done}/$frameTotal " +
                                    "segmentRange=${cursor}..${segmentEnd}",
                            )
                            NativePipe.stageMillis().takeIf { it.isNotBlank() }?.let {
                                BugReport.appendRunLog(context, it)
                            }
                            BugReport.appendRunLog(context, BugReport.memorySnapshot(context))
                        }
                    },
                    onFramePair = { originalBgr, swappedBgr, width, height, ptsUs ->
                        val previewHeight = (height.toLong() * PREVIEW_WIDTH / width)
                            .toInt().coerceAtLeast(1)
                        val originalArgb = NativePipe.bgrToArgb(
                            originalBgr, width, height, PREVIEW_WIDTH, previewHeight)
                        val swappedArgb = NativePipe.bgrToArgb(
                            swappedBgr, width, height, PREVIEW_WIDTH, previewHeight)
                        onPreview(
                            VideoJobPreview(
                                original = Bitmap.createBitmap(
                                    originalArgb, PREVIEW_WIDTH, previewHeight, Bitmap.Config.ARGB_8888),
                                swapped = Bitmap.createBitmap(
                                    swappedArgb, PREVIEW_WIDTH, previewHeight, Bitmap.Config.ARGB_8888),
                                ptsUs = cursor + ptsUs,
                            ),
                        )
                    },
                    onLog = { android.util.Log.i(TAG, it) },
                    isCancelled = VideoJobControl::isCancelled,
                    awaitFrame = { !VideoJobControl.isCancelled() },
                )
                val swapResult = swapper.swap(input.absolutePath, partial.absolutePath)
                if (VideoJobCancellation.discardIfCancelled(partial, VideoJobControl::isCancelled))
                    return cancelledRecord()
                val produced = swapResult.getOrElse { failure ->
                    partial.delete()
                    throw failure
                }
                require(File(produced).isFile && partial.isFile) {
                    "segment encoder returned no output file"
                }
                RandomAccessFile(partial, "rw").use { it.fd.sync() }
                val inspection = VideoSegmentAssembler.inspect(partial)
                require(inspection.videoSamples > 0) { "segment contains no output frames" }
                // A cancel can arrive while the MP4 is being synced/inspected. Recheck
                // before the atomic rename so an uncommitted segment is never published.
                if (VideoJobCancellation.discardIfCancelled(partial, VideoJobControl::isCancelled))
                    return cancelledRecord()
                committedFile.delete()
                require(partial.renameTo(committedFile)) {
                    "could not commit the completed video segment"
                }
                RandomAccessFile(committedFile, "rw").use { it.fd.sync() }
                // The rename/fsync is also a cancellation boundary. If cancel won before
                // the manifest commit, remove the renamed artifact rather than recording it.
                if (VideoJobCancellation.discardIfCancelled(committedFile, VideoJobControl::isCancelled))
                    return cancelledRecord()
                val segment = VideoJobSegment(
                    index = index,
                    inputStartUs = cursor,
                    inputEndUs = segmentEnd,
                    path = committedFile.absolutePath,
                    byteCount = committedFile.length(),
                    videoSamples = inspection.videoSamples,
                    audioSamples = inspection.audioSamples,
                    sha256 = VideoSegmentAssembler.sha256(committedFile),
                )
                if (VideoJobCancellation.discardIfCancelled(committedFile, VideoJobControl::isCancelled))
                    return cancelledRecord()
                committedFrames += inspection.videoSamples
                cursor = segmentEnd
                record = record.copy(
                    state = VideoJobState.RUNNING,
                    segments = record.segments + segment,
                    framesDone = committedFrames,
                    framesTotal = frameTotal,
                    elapsedMs = elapsedBefore + System.currentTimeMillis() - startedAt,
                    updatedAtMs = System.currentTimeMillis(),
                )
                onRecord(record)
                BugReport.appendRunLog(
                    context,
                    "segment committed: index=$index; input=${segment.inputStartUs}..${segment.inputEndUs}; " +
                        "frames=${segment.videoSamples}; bytes=${segment.byteCount}",
                )
                BugReport.appendRunLog(context, BugReport.memorySnapshot(context))
            }

            record = record.copy(
                state = VideoJobState.FINALIZING,
                framesDone = committedFrames,
                framesTotal = frameTotal,
                updatedAtMs = System.currentTimeMillis(),
            )
            onRecord(record)
            val output = File(record.outputPath)
            val assembling = File(jobDir, "final-assembling.mp4")
            assembling.delete()
            val assembly = runCatching {
                VideoSegmentAssembler.remux(
                    record.segments,
                    record.trimStartUs,
                    assembling,
                    isCancelled = VideoJobControl::isCancelled,
                )
            }
            if (VideoJobControl.isCancelled()) {
                assembling.delete()
                val timedOut = VideoJobControl.isTimedOut()
                return record.copy(
                    state = if (timedOut) VideoJobState.RECOVERABLE else VideoJobState.CANCELLED,
                    framesDone = committedFrames,
                    framesTotal = frameTotal,
                    elapsedMs = elapsedBefore + System.currentTimeMillis() - startedAt,
                    lastError = if (timedOut)
                        "Android media-processing time limit reached" else null,
                    updatedAtMs = System.currentTimeMillis(),
                ).also(onRecord)
            }
            assembly.getOrThrow()
            RandomAccessFile(assembling, "rw").use { it.fd.sync() }
            output.parentFile?.mkdirs()
            output.delete()
            require(assembling.renameTo(output)) { "could not move the assembled output into place" }
            try {
                VideoSegmentAssembler.inspect(output)
            } catch (failure: Throwable) {
                output.delete()
                throw failure
            }
            if (VideoJobControl.isCancelled()) {
                output.delete()
                val timedOut = VideoJobControl.isTimedOut()
                return record.copy(
                    state = if (timedOut) VideoJobState.RECOVERABLE else VideoJobState.CANCELLED,
                    framesDone = committedFrames,
                    framesTotal = frameTotal,
                    elapsedMs = elapsedBefore + System.currentTimeMillis() - startedAt,
                    lastError = if (timedOut)
                        "Android media-processing time limit reached" else null,
                    updatedAtMs = System.currentTimeMillis(),
                ).also(onRecord)
            }
            val completed = record.copy(
                state = VideoJobState.COMPLETED,
                framesDone = committedFrames,
                framesTotal = committedFrames,
                outputPath = output.absolutePath,
                elapsedMs = elapsedBefore + System.currentTimeMillis() - startedAt,
                lastError = null,
                updatedAtMs = System.currentTimeMillis(),
            )
            onRecord(completed)
            // Keep source and segment data until a future Library cleanup/discard action
            // explicitly owns deletion. They are needed to support recovery/diagnostics.
            return completed
        } finally {
            runCatching { NativePipe.setTrackPeriod(0) }
            runCatching { NativePipe.release() }
            PipeGuard.release()
        }
    }

    private fun verifyCommittedSegments(initial: VideoJobRecord, jobDir: File): VideoJobRecord {
        val valid = ArrayList<VideoJobSegment>()
        var expectedStart = initial.trimStartUs
        initial.segments.sortedBy { it.index }.forEach { segment ->
            if (segment.inputStartUs != expectedStart) return@forEach
            val file = File(segment.path)
            val validFile = runCatching {
                require(file.canonicalFile.parentFile == jobDir.canonicalFile)
                require(file.isFile && file.length() == segment.byteCount)
                require(VideoSegmentAssembler.sha256(file) == segment.sha256)
                val info = VideoSegmentAssembler.inspect(file)
                require(info.videoSamples == segment.videoSamples)
                require(info.audioSamples == segment.audioSamples)
            }.isSuccess
            if (validFile) {
                valid.add(segment)
                expectedStart = segment.inputEndUs
            }
        }
        val validPaths = valid.map { File(it.path).canonicalPath }.toSet()
        jobDir.listFiles()?.filter { file ->
            file.name.endsWith(".partial.mp4") ||
                file.name == "final-assembling.mp4" ||
                (file.name.startsWith("segment-") && file.name.endsWith(".mp4") &&
                    runCatching { file.canonicalPath !in validPaths }.getOrDefault(true))
        }?.forEach { it.delete() }
        val committedFrames = valid.sumOf { it.videoSamples }
        return if (valid == initial.segments.sortedBy { it.index } &&
            initial.framesDone == committedFrames) initial
        else initial.copy(
            segments = valid,
            // Progress from an interrupted, uncommitted segment is not a checkpoint.
            framesDone = committedFrames,
            updatedAtMs = System.currentTimeMillis(),
        )
    }

    private fun registerSources(job: VideoJobRecord, directory: File) {
        if (!job.options.swapsFace) return
        require(job.sourcePaths.isNotEmpty()) { "face swap requires at least one saved source face" }
        job.sourcePaths.forEachIndexed { index, path ->
            val sourceFile = File(path)
            require(sourceFile.canonicalFile.parentFile == directory.canonicalFile && sourceFile.isFile) {
                "saved source face is missing or outside the job folder"
            }
            val bitmap = decodeSource(sourceFile) ?: error("could not decode source face " + (index + 1))
            try {
                val width = bitmap.width
                val height = bitmap.height
                val argb = IntArray(width * height)
                bitmap.getPixels(argb, 0, width, 0, 0, width, height)
                val bgr = NativePipe.argbToBgr(argb, width, height)
                val added = if (index == 0) NativePipe.setSource(bgr, width, height)
                    else NativePipe.addSource(bgr, width, height) >= 0
                require(added) { "native source registration failed: " + NativePipe.lastError() }
            } finally {
                bitmap.recycle()
            }
        }
        NativePipe.setActiveSource(job.activeSourceIndex.coerceIn(0, job.sourcePaths.lastIndex))
    }

    private fun restoreAssignments(job: VideoJobRecord) {
        if (job.faceAssignMode) NativePipe.clearReferenceFace()
        NativePipe.setFaceAssignEnabled(job.faceAssignMode)
        NativePipe.setFaceAssignUnassignedSkip(job.faceAssignMode)
        job.assignments.forEach { assignment ->
            require(assignment.personIndex >= 0 && assignment.identity.size == 512 &&
                assignment.identity.all { it.isFinite() }) {
                "saved person identity has an invalid length or value"
            }
            require(assignment.sourceSlot == -1 ||
                assignment.sourceSlot in job.sourcePaths.indices) {
                "saved person assignment references a missing source slot"
            }
            val keepOriginal = assignment.sourceSlot == -1
            require(NativePipe.restoreFaceAssignment(
                assignment.identity.toFloatArray(),
                if (keepOriginal) 0 else assignment.sourceSlot,
                keepOriginal,
            )) {
                "could not restore assignment for person " + (assignment.personIndex + 1) +
                    ": " + NativePipe.lastError()
            }
        }
    }

    private fun restoreLipTargets(job: VideoJobRecord) {
        // Clear the native/JNI mirror first so init cannot reapply a previous session's
        // lip-target selection when this job deliberately saved no explicit target.
        NativePipe.clearLipReferenceFace()
        if (job.lipIdentities.isEmpty()) return
        require(job.lipIdentities.all { identity ->
            identity.size == 512 && identity.all { it.isFinite() }
        }) { "saved lip target identity is invalid" }
        val flat = job.lipIdentities.flatMap { it }.toFloatArray()
        require(NativePipe.setLipReferences(flat, job.lipIdentities.size)) {
            "could not restore lip-sync targets: " + NativePipe.lastError()
        }
    }

    private fun decodeSource(file: File): Bitmap? {
        if (!file.isFile) return null
        if (Build.VERSION.SDK_INT >= 28) {
            return runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                    val edge = max(info.size.width, info.size.height)
                    if (edge > 2048) {
                        val ratio = 2048.0 / edge
                        decoder.setTargetSize(
                            (info.size.width * ratio).toInt().coerceAtLeast(1),
                            (info.size.height * ratio).toInt().coerceAtLeast(1),
                        )
                    }
                }
            }.getOrNull()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > 2048) sample *= 2
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        )
    }

    private fun videoDurationUs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L) * 1_000L
        } finally {
            retriever.release()
        }
    }

    private fun videoInputFps(file: File): Int {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            val videoFormat = (0 until extractor.trackCount)
                .asSequence()
                .map(extractor::getTrackFormat)
                .firstOrNull { format ->
                    format.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
                }
            val frameRate = videoFormat?.let { format ->
                if (format.containsKey(MediaFormat.KEY_FRAME_RATE))
                    format.getInteger(MediaFormat.KEY_FRAME_RATE)
                else null
            }
            VideoFrameRate.inputFps(frameRate)
        } finally {
            extractor.release()
        }
    }

    private fun previewInterval(context: Context): Long {
        val backend = ModelPaths.forcedBackend(context).ifBlank { ModelPaths.backend(context) }
        return if (backend == "qnn") 250L else 1_000L
    }

    private const val TAG = "ffvideojob"
}
