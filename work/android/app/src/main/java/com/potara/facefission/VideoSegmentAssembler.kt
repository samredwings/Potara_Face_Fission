package com.potara.facefission

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

internal data class VideoSegmentInspection(
    val videoFormat: MediaFormat,
    val audioFormat: MediaFormat?,
    val videoSamples: Int,
    val audioSamples: Int,
    val firstVideoPtsUs: Long,
    val lastVideoPtsUs: Long,
)

internal object VideoSegmentAssembler {
    private const val MAX_SAMPLE_BYTES = 64 * 1024 * 1024
    private const val INITIAL_SAMPLE_BUFFER_BYTES = 1024 * 1024

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun inspect(file: File): VideoSegmentInspection {
        require(file.isFile && file.length() > 0L) { "segment is missing or empty" }
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            var videoTrack = -1
            var audioTrack = -1
            var videoFormat: MediaFormat? = null
            var audioFormat: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && videoTrack < 0) {
                    videoTrack = index
                    videoFormat = format
                } else if (mime.startsWith("audio/") && audioTrack < 0) {
                    audioTrack = index
                    audioFormat = format
                }
            }
            require(videoTrack >= 0 && videoFormat != null) { "segment has no video track" }
            val stableVideoFormat = requireNotNull(videoFormat)
            val video = countSamples(extractor, videoTrack)
            require(video.first > 0) { "segment has no encoded video samples" }
            val audioCount = if (audioTrack >= 0) countSamples(extractor, audioTrack).first else 0
            return VideoSegmentInspection(
                videoFormat = stableVideoFormat,
                audioFormat = audioFormat,
                videoSamples = video.first,
                audioSamples = audioCount,
                firstVideoPtsUs = video.second,
                lastVideoPtsUs = video.third,
            )
        } finally {
            extractor.release()
        }
    }

    private fun countSamples(extractor: MediaExtractor, track: Int): Triple<Int, Long, Long> {
        for (index in 0 until extractor.trackCount) runCatching { extractor.unselectTrack(index) }
        extractor.selectTrack(track)
        var buffer = ByteBuffer.allocate(INITIAL_SAMPLE_BUFFER_BYTES)
        var count = 0
        var firstPts = -1L
        var lastPts = -1L
        while (true) {
            val sampleSize = extractor.sampleSize
            if (sampleSize < 0L) break
            require(sampleSize <= MAX_SAMPLE_BYTES.toLong()) {
                "media segment sample exceeds the 64 MiB validation limit"
            }
            if (sampleSize > buffer.capacity()) buffer = ByteBuffer.allocate(sampleSize.toInt())
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            val pts = extractor.sampleTime
            require(pts >= 0L) { "media segment contains a sample without a timestamp" }
            require(lastPts < 0L || pts >= lastPts) { "media segment timestamps are not monotonic" }
            if (firstPts < 0L) firstPts = pts
            lastPts = pts
            count++
            extractor.advance()
        }
        return Triple(count, firstPts, lastPts)
    }

    fun remux(
        segments: List<VideoJobSegment>,
        trimStartUs: Long,
        output: File,
        isCancelled: () -> Boolean = { false },
    ) {
        require(segments.isNotEmpty()) { "there are no committed segments to assemble" }
        val inspections = segments.map { segment ->
            val file = File(segment.path)
            require(file.isFile && file.length() == segment.byteCount) {
                "committed segment " + segment.index + " is missing or has changed"
            }
            require(sha256(file) == segment.sha256) {
                "committed segment " + segment.index + " failed its SHA-256 check"
            }
            inspect(file)
        }
        val first = inspections.first()
        inspections.drop(1).forEachIndexed { offset, item ->
            val index = segments[offset + 1].index
            require(sameFormat(first.videoFormat, item.videoFormat)) {
                "video encoder format changed at segment " + index
            }
            require((first.audioFormat == null) == (item.audioFormat == null)) {
                "audio track availability changed between segments"
            }
            if (first.audioFormat != null && item.audioFormat != null) {
                require(sameFormat(first.audioFormat, item.audioFormat)) {
                    "audio encoder format changed at segment " + index
                }
            }
        }

        output.parentFile?.mkdirs()
        output.delete()
        val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            val videoOut = muxer.addTrack(first.videoFormat)
            val audioOut = first.audioFormat?.let { muxer.addTrack(it) } ?: -1
            muxer.start()
            started = true
            var lastVideoPts = -1L
            var lastAudioPts = -1L
            segments.forEachIndexed { offset, segment ->
                if (isCancelled()) throw InterruptedException("segment assembly cancelled")
                val inspection = inspections[offset]
                val timestampOffset = (segment.inputStartUs - trimStartUs).coerceAtLeast(0L)
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(segment.path)
                    val videoTrack = findTrack(extractor, "video/")
                    val audioTrack = findTrack(extractor, "audio/")
                    require(videoTrack >= 0) { "segment " + segment.index + " has no video track" }
                    require((audioTrack >= 0) == (audioOut >= 0)) {
                        "segment " + segment.index + " has inconsistent audio tracks"
                    }
                    extractor.selectTrack(videoTrack)
                    if (audioTrack >= 0) extractor.selectTrack(audioTrack)
                    var buffer = ByteBuffer.allocate(INITIAL_SAMPLE_BUFFER_BYTES)
                    val info = MediaCodec.BufferInfo()
                    while (true) {
                        if (isCancelled()) throw InterruptedException("segment assembly cancelled")
                        val track = extractor.sampleTrackIndex
                        if (track < 0) break
                        val sampleSize = extractor.sampleSize
                        if (sampleSize < 0L) break
                        require(sampleSize <= MAX_SAMPLE_BYTES.toLong()) {
                            "media segment sample exceeds the 64 MiB assembly limit"
                        }
                        if (sampleSize > buffer.capacity()) buffer = ByteBuffer.allocate(sampleSize.toInt())
                        buffer.clear()
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) break
                        val pts = extractor.sampleTime + timestampOffset
                        val isVideo = track == videoTrack
                        if (isVideo) {
                            require(pts > lastVideoPts) { "assembled video timestamps would overlap" }
                            lastVideoPts = pts
                        } else {
                            require(pts > lastAudioPts) { "assembled audio timestamps would overlap" }
                            lastAudioPts = pts
                        }
                        info.set(
                            0, size, pts,
                            if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                                MediaCodec.BUFFER_FLAG_KEY_FRAME else 0,
                        )
                        buffer.position(0)
                        buffer.limit(size)
                        muxer.writeSampleData(if (isVideo) videoOut else audioOut, buffer, info)
                        extractor.advance()
                    }
                } finally {
                    extractor.release()
                }
                require(inspection.videoSamples > 0) { "empty video segment " + segment.index }
            }
            muxer.stop()
            started = false
        } finally {
            if (started) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
        require(!isCancelled()) { "segment assembly cancelled" }
        require(output.isFile && output.length() > 0L) { "assembled video output is empty" }
        inspect(output)
        require(!isCancelled()) { "segment assembly cancelled" }
    }

    private fun findTrack(extractor: MediaExtractor, prefix: String): Int {
        for (index in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(prefix)) return index
        }
        return -1
    }

    private fun sameFormat(a: MediaFormat, b: MediaFormat): Boolean {
        val keys = listOf(
            MediaFormat.KEY_MIME, MediaFormat.KEY_WIDTH, MediaFormat.KEY_HEIGHT,
            MediaFormat.KEY_FRAME_RATE, MediaFormat.KEY_PROFILE, MediaFormat.KEY_LEVEL,
            MediaFormat.KEY_SAMPLE_RATE, MediaFormat.KEY_CHANNEL_COUNT, MediaFormat.KEY_AAC_PROFILE,
        )
        for (key in keys) {
            val hasA = a.containsKey(key)
            val hasB = b.containsKey(key)
            if (hasA != hasB) return false
            if (!hasA) continue
            val valueA = runCatching { a.getInteger(key) }.getOrNull()
            val valueB = runCatching { b.getInteger(key) }.getOrNull()
            if (valueA != null || valueB != null) {
                if (valueA != valueB) return false
            } else if (a.getString(key) != b.getString(key)) return false
        }
        for (index in 0..3) {
            val key = "csd-" + index
            val bytesA = a.getByteBuffer(key)?.let(::copyBytes)
            val bytesB = b.getByteBuffer(key)?.let(::copyBytes)
            if (!bytesA.contentEqualsNullable(bytesB)) return false
        }
        return true
    }

    private fun copyBytes(buffer: ByteBuffer): ByteArray {
        val source = buffer.duplicate()
        return ByteArray(source.remaining()).also(source::get)
    }

    private fun ByteArray?.contentEqualsNullable(other: ByteArray?): Boolean =
        if (this == null) other == null else other != null && contentEquals(other)
}
