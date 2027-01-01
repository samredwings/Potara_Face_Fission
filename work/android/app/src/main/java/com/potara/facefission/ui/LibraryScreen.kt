package com.potara.facefission.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.potara.facefission.BatchJobStore
import com.potara.facefission.VideoJobRecord
import com.potara.facefission.VideoJobState
import com.potara.facefission.BatchStatus
import com.potara.facefission.VideoJobStore
import java.io.File
import java.text.DateFormat
import java.util.Date

private enum class LibrarySection(val title: String) {
    IMAGES("Images"), VIDEOS("Videos"), FACES("Saved Faces"), JOBS("Jobs")
}
private data class LibraryMedia(val uri: Uri, val name: String, val date: Long,
    val bytes: Long, val video: Boolean, val location: String)

@Composable
internal fun LibraryScreen(
    savedFaces: List<SavedFace>,
    onOpenMedia: (Uri, Boolean) -> Unit,
    onUseSavedFace: (Uri) -> Unit,
    onDeleteSavedFace: (Uri) -> Unit,
    onPauseJob: (String) -> Unit,
    onResumeJob: (String) -> Unit,
    onCancelJob: (String) -> Unit,
    onRetryDelivery: (String) -> Unit,
    onOpenJob: (VideoJobRecord) -> Unit,
    onRemoveJob: (String) -> Unit,
    onPauseBatch: () -> Unit,
    onResumeBatch: () -> Unit,
    onCancelBatch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selected by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    val section = LibrarySection.entries[selected]
    val media = remember(refresh, section) {
        when (section) {
            LibrarySection.IMAGES -> queryMedia(context, false)
            LibrarySection.VIDEOS -> queryMedia(context, true)
            else -> emptyList()
        }
    }
    val faces = if (section == LibrarySection.FACES) savedFaces else emptyList()
    val jobs = remember(refresh, section) {
        if (section != LibrarySection.JOBS) emptyList() else readVideoJobs(context)
    }
    val batch = remember(refresh, section) {
        if (section != LibrarySection.JOBS) null else runCatching {
            BatchJobStore(File(context.filesDir, "batch-job.json")).load()
        }.getOrNull()
    }
    Column(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Library", style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(vertical = 12.dp))
            TextButton(onClick = { refresh++ }) { Text("Refresh") }
        }
        TabRow(selectedTabIndex = selected) {
            LibrarySection.entries.forEachIndexed { index, tab ->
                Tab(selected = selected == index, onClick = { selected = index },
                    text = { Text(tab.title) })
            }
        }
        when (section) {
            LibrarySection.IMAGES, LibrarySection.VIDEOS -> {
                if (media.isEmpty()) Text(if (section == LibrarySection.IMAGES)
                    "No saved images yet." else "No saved videos yet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp))
                else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(media, key = { it.uri.toString() }) { item ->
                        Card(Modifier.fillMaxWidth()) {
                            Column {
                                ListItem(
                                    headlineContent = { Text(item.name) },
                                    supportingContent = { Text("\${formatDate(item.date)} · \${formatBytes(item.bytes)}\n\${item.location}") },
                                    trailingContent = { TextButton(onClick = { onOpenMedia(item.uri, item.video) }) { Text("Open") } }
                                )
                                HorizontalDivider()
                                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { shareUri(context, item.uri, item.video) }) { Text("Share") }
                                    TextButton(onClick = {
                                        runCatching { context.contentResolver.delete(item.uri, null, null) }
                                        refresh++
                                    }) { Text("Delete") }
                                }
                            }
                        }
                    }
                }
            }
            LibrarySection.FACES -> {
                if (faces.isEmpty()) Text("No saved faces yet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp))
                else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(faces, key = { it.uri.toString() }) { face ->
                        Card(Modifier.fillMaxWidth()) {
                            ListItem(
                                headlineContent = { Text(File(face.uri.path.orEmpty()).nameWithoutExtension) },
                                supportingContent = { Text(formatDate(face.addedMs / 1000L)) },
                                trailingContent = {
                                    Row {
                                        TextButton(onClick = { onUseSavedFace(face.uri) }) { Text("Use") }
                                        TextButton(onClick = { onDeleteSavedFace(face.uri) }) { Text("Delete") }
                                    }
                                }
                            )
                        }
                    }
                }
            }
            LibrarySection.JOBS -> {
                if (jobs.isEmpty() && batch?.items.isNullOrEmpty()) Text("No jobs yet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp))
                else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (batch != null && batch.items.isNotEmpty()) {
                        item(key = "batch-queue") {
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text("Batch queue · ${batch.targetName}",
                                        style = MaterialTheme.typography.titleMedium)
                                    Text("${batch.items.count { it.state.equals("completed", true) }} of ${batch.items.size} completed",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    batch.items.forEach { item ->
                                        HorizontalDivider()
                                        ListItem(
                                            headlineContent = { Text(item.name) },
                                            supportingContent = {
                                                Text("${item.state} · ${item.framesDone}/${item.framesTotal} frames" +
                                                    (item.detail?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""))
                                            },
                                            trailingContent = {
                                                val saved = item.savedUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
                                                val output = item.outputPath?.let { File(it).takeIf(File::isFile) }
                                                if (saved != null) TextButton(onClick = { onOpenMedia(saved, true) }) { Text("Open") }
                                                else if (output != null) TextButton(onClick = { onOpenMedia(Uri.fromFile(output), true) }) { Text("Open") }
                                            }
                                        )
                                    }
                                    if (BatchStatus.running) Row(Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End) {
                                        if (BatchStatus.paused) TextButton(onClick = { onResumeBatch(); refresh++ }) { Text("Resume batch") }
                                        else TextButton(onClick = { onPauseBatch(); refresh++ }) { Text("Pause batch") }
                                        TextButton(onClick = { onCancelBatch(); refresh++ }) { Text("Cancel batch") }
                                    }
                                }
                            }
                        }
                    }
                    items(jobs, key = { it.id }) { job ->
                        val publishedUri = job.outputUri?.let { raw ->
                            runCatching { Uri.parse(raw) }.getOrNull()
                        }
                        val outputFile = File(job.outputPath).takeIf { it.isFile && it.length() > 0L }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text(job.inputName, style = MaterialTheme.typography.titleMedium)
                                Text("\${job.state.name.lowercase().replace('_', ' ')} · \${(job.progress * 100).toInt()}%",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Updated \${formatDate(job.updatedAtMs / 1000L)}",
                                    style = MaterialTheme.typography.bodySmall)
                                job.lastError?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, color = MaterialTheme.colorScheme.error)
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    when {
                                        publishedUri != null -> TextButton(onClick = {
                                            onOpenMedia(publishedUri, true)
                                        }) { Text("Open saved video") }
                                        outputFile != null -> TextButton(onClick = {
                                            onOpenMedia(Uri.fromFile(outputFile), true)
                                        }) { Text("Open private output") }
                                        else -> TextButton(onClick = { onOpenJob(job) }) { Text("Details") }
                                    }
                                    when (job.state) {
                                        VideoJobState.RUNNING, VideoJobState.RESUMING,
                                        VideoJobState.PREPARING, VideoJobState.QUEUED -> {
                                            TextButton(onClick = { onPauseJob(job.id); refresh++ }) { Text("Pause") }
                                            TextButton(onClick = { onCancelJob(job.id); refresh++ }) { Text("Cancel") }
                                        }
                                        VideoJobState.PAUSED, VideoJobState.RECOVERABLE -> {
                                            TextButton(onClick = { onResumeJob(job.id); refresh++ }) { Text("Resume") }
                                            TextButton(onClick = { onCancelJob(job.id); refresh++ }) { Text("Discard") }
                                        }
                                        VideoJobState.PAUSE_REQUESTED, VideoJobState.CANCEL_REQUESTED,
                                        VideoJobState.FINALIZING -> TextButton(onClick = {
                                            onCancelJob(job.id); refresh++
                                        }) { Text("Cancel") }
                                        VideoJobState.DELIVERING -> Text("Saving to Movies…")
                                        VideoJobState.DELIVERY_FAILED -> {
                                            TextButton(onClick = { onRetryDelivery(job.id); refresh++ }) { Text("Retry save") }
                                            TextButton(onClick = { onRemoveJob(job.id); refresh++ }) { Text("Remove") }
                                        }
                                        VideoJobState.FAILED, VideoJobState.CANCELLED,
                                        VideoJobState.COMPLETED -> TextButton(onClick = {
                                            onRemoveJob(job.id); refresh++
                                        }) { Text("Remove") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun queryMedia(context: Context, video: Boolean): List<LibraryMedia> {
    val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val projection = mutableListOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) projection += MediaStore.MediaColumns.RELATIVE_PATH
    val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        "\${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?" else "\${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
    val arg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        if (video) "Movies/Potara Face Fission/%" else "Pictures/Potara Face Fission/%"
    } else "potara-face-fission_%"
    val result = mutableListOf<LibraryMedia>()
    runCatching {
        context.contentResolver.query(collection, projection.toTypedArray(), selection, arrayOf(arg),
            "\${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) else -1
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                result += LibraryMedia(Uri.withAppendedPath(collection, id.toString()),
                    cursor.getString(nameCol) ?: "Media", cursor.getLong(dateCol), cursor.getLong(sizeCol),
                    video, if (pathCol >= 0) cursor.getString(pathCol).orEmpty()
                    else if (video) "Movies" else "Pictures")
            }
        }
    }
    return result
}

private fun readVideoJobs(context: Context): List<VideoJobRecord> {
    val root = File(context.filesDir, "video-jobs")
    return (root.listFiles() ?: emptyArray()).mapNotNull { dir ->
        val manifest = File(dir, "job.json")
        if (!manifest.isFile) null else runCatching { VideoJobStore(manifest).load() }.getOrNull()
    }.sortedByDescending { it.updatedAtMs }
}
private fun shareUri(context: Context, uri: Uri, video: Boolean) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = if (video) "video/*" else "image/*"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "Share media")) }
}
private fun formatDate(seconds: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(seconds * 1000L))
private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> "%.1f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000L -> "%.1f MB".format(bytes / 1_000_000.0)
    else -> "\${bytes.coerceAtLeast(0L) / 1000L} KB"
}
