package com.potara.facefission

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * Copy a finished MP4 into the shared Movies collection so it appears in the gallery.
 *
 * The app writes its output to getExternalFilesDir first, which is private to the app --
 * nothing else on the phone can see it, which is why "saved" was not the same as "findable".
 * MediaStore is the only route to the shared collection that needs no storage permission on
 * API 29+, which is why this is an explicit button rather than something done automatically:
 * it publishes the file to every gallery app on the device.
 */
object GallerySaver {

    fun save(context: Context, file: File, displayName: String = file.name): Result<Uri> =
        runCatching {
            require(file.isFile && file.length() > 0L) { "finished video is missing or empty" }
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MOVIES + "/Potara Face Fission")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore refused the insert")
            try {
                val copied = resolver.openOutputStream(uri).use { stream ->
                    val output = requireNotNull(stream) { "MediaStore output stream is unavailable" }
                    file.inputStream().use { it.copyTo(output) }
                }
                require(copied == file.length()) {
                    "MediaStore copied $copied of ${file.length()} bytes"
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val publish = ContentValues().apply {
                        put(MediaStore.Video.Media.IS_PENDING, 0)
                    }
                    require(resolver.update(uri, publish, null, null) == 1) {
                        "MediaStore could not publish the completed video"
                    }
                }
                uri
            } catch (failure: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw failure
            }
        }

    /**
     * Idempotent delivery for a durable job. The job ID is encoded in the stable display name,
     * so a process death after MediaStore publication but before manifest commit does not
     * create a second gallery copy on retry.
     */
    fun saveJobOutput(
        context: Context,
        file: File,
        jobId: String,
        inputName: String,
    ): Result<Uri> = runCatching {
        require(jobId.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))) {
            "invalid job ID for gallery delivery"
        }
        require(file.isFile && file.length() > 0L) { "verified final MP4 is missing or empty" }
        val base = File(inputName).nameWithoutExtension
            .map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }
            .joinToString("")
            .trim('_')
            .take(52)
            .ifBlank { "video" }
        val name = "$base-potara-$jobId.mp4"
        val resolver = context.contentResolver
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
        else "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        val args = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            arrayOf(name, Environment.DIRECTORY_MOVIES + "/Potara Face Fission/") else arrayOf(name)
        val existing = ArrayList<Pair<Uri, Long>>()
        resolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE),
            selection, args, null,
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            while (cursor.moveToNext()) {
                existing += android.content.ContentUris.withAppendedId(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idColumn),
                ) to cursor.getLong(sizeColumn)
            }
        }
        val matching = existing.firstOrNull { it.second == file.length() && it.second > 0L }
        if (matching != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val publish = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                require(resolver.update(matching.first, publish, null, null) == 1) {
                    "could not finish publishing an interrupted MediaStore entry"
                }
            }
            existing.filterNot { it.first == matching.first }.forEach {
                runCatching { resolver.delete(it.first, null, null) }
            }
            return@runCatching matching.first
        }
        existing.forEach { runCatching { resolver.delete(it.first, null, null) } }
        save(context, file, name).getOrThrow().also { uri ->
            val publishedSize = resolver.query(
                uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else 0L
            } ?: 0L
            require(publishedSize == file.length()) {
                "published gallery file size $publishedSize does not match final MP4 ${file.length()}"
            }
        }
    }

    /**
     * Copy a still into the shared Pictures collection.
     *
     * Same IS_PENDING dance as [save] and for the same reason: without it a gallery can
     * index a zero-length file and cache it as broken, which no later write repairs.
     *
     * PNG, not JPEG. This saves either an image swap or a frame lifted out of a finished
     * video, and both have already been through one lossy encode -- re-encoding a swapped
     * face a second time is where the artefacts everyone notices come from.
     */
    fun saveImage(context: Context, bitmap: Bitmap, displayName: String): Result<Uri> =
        runCatching {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/Potara Face Fission")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore refused the insert")

            resolver.openOutputStream(uri).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out!!))
                    error("PNG encode failed")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        }
}
