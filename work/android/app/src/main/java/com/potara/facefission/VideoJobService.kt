package com.potara.facefission

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

internal data class VideoJobPreview(
    val original: android.graphics.Bitmap,
    val swapped: android.graphics.Bitmap,
    val ptsUs: Long,
)

internal object VideoJobRuntime {
    var job by mutableStateOf<VideoJobRecord?>(null)
        private set
    var preview by mutableStateOf<VideoJobPreview?>(null)
        private set

    @Volatile var activeJobId: String? = null
        private set

    fun publish(record: VideoJobRecord) { job = record }
    fun publishPreview(pair: VideoJobPreview) { preview = pair }
    fun clearPreview() { preview = null }
    fun attach(id: String?) { activeJobId = id }
}

internal object VideoJobControl {
    private val pause = AtomicBoolean(false)
    private val cancel = AtomicBoolean(false)
    private val timeout = AtomicBoolean(false)
    @Volatile var jobId: String? = null
        private set

    fun reset(id: String) {
        jobId = id
        pause.set(false)
        cancel.set(false)
        timeout.set(false)
    }
    fun requestPause() { pause.set(true) }
    fun requestResume() { pause.set(false) }
    fun requestCancel(timedOut: Boolean = false) {
        if (timedOut) timeout.set(true)
        cancel.set(true)
        pause.set(false)
    }
    fun isPauseRequested() = pause.get()
    fun isCancelled() = cancel.get()
    fun isTimedOut() = timeout.get()
}

/** Job-ID-only media worker. No Activity closure or Activity-owned coroutine crosses this boundary. */
class VideoJobService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var worker: Job? = null
    private var ticker: Job? = null
    @Volatile private var currentId: String? = null
    @Volatile private var latestStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        val id = intent?.getStringExtra(EXTRA_JOB_ID) ?: currentId
        if (id.isNullOrBlank()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        currentId = id
        isActive = true
        VideoJobRuntime.attach(id)
        promoteToForeground(id)

        when (intent?.action) {
            ACTION_PAUSE -> {
                VideoJobControl.requestPause()
                updateRecord(id) { it.copy(
                    state = VideoJobState.PAUSE_REQUESTED,
                    updatedAtMs = System.currentTimeMillis(),
                ) }
                if (worker?.isActive != true) {
                    updateRecord(id) { it.copy(
                        state = VideoJobState.PAUSED,
                        updatedAtMs = System.currentTimeMillis(),
                    ) }
                    publishPaused(id)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(latestStartId)
                } else {
                    notifyProgress()
                }
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                VideoJobControl.requestResume()
                updateRecord(id) { it.copy(
                    state = VideoJobState.RUNNING,
                    lastError = null,
                    updatedAtMs = System.currentTimeMillis(),
                ) }
            }
            ACTION_CANCEL -> {
                VideoJobControl.requestCancel()
                updateRecord(id) { it.copy(
                    state = VideoJobState.CANCEL_REQUESTED,
                    lastError = null,
                    updatedAtMs = System.currentTimeMillis(),
                ) }
                notifyProgress()
                if (worker?.isActive != true) {
                    updateRecord(id) { it.copy(
                        state = VideoJobState.CANCELLED,
                        updatedAtMs = System.currentTimeMillis(),
                    ) }
                    terminal(false, "Video conversion cancelled")
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(latestStartId)
                }
                return START_NOT_STICKY
            }
        }

        if (intent?.action == ACTION_RETRY_DELIVERY) {
            if (worker?.isActive != true) startWorker(id, retryDeliveryOnly = true)
            ticker?.cancel()
            ticker = scope.launch {
                while (worker?.isActive == true) { delay(750); notifyProgress() }
            }
            return START_REDELIVER_INTENT
        }
        if (worker?.isActive != true) startWorker(id)
        ticker?.cancel()
        ticker = scope.launch {
            while (worker?.isActive == true) {
                delay(750)
                notifyProgress()
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun startWorker(id: String, retryDeliveryOnly: Boolean = false) {
        if (worker?.isActive == true) return
        VideoJobControl.reset(id)
        val store = VideoJobStore.forJob(this, id)
        worker = scope.launch {
            try {
                val initial = store.load() ?: error("Video Swap job manifest is missing")
                val deliveryOnly = retryDeliveryOnly || (
                    initial.state in setOf(VideoJobState.DELIVERING, VideoJobState.DELIVERY_FAILED) &&
                    File(initial.outputPath).isFile && File(initial.outputPath).length() > 0L
                )
                val preparing = if (deliveryOnly) initial else initial.copy(
                    state = VideoJobState.PREPARING,
                    lastError = null,
                    updatedAtMs = System.currentTimeMillis(),
                )
                store.save(preparing)
                VideoJobRuntime.publish(preparing)
                val saveRecord: (VideoJobRecord) -> Unit = { record ->
                    store.save(record)
                    VideoJobRuntime.publish(record)
                    notifyProgress()
                }
                val finished = if (retryDeliveryOnly) {
                    VideoJobAgent.retryDelivery(applicationContext, preparing, saveRecord)
                } else {
                    VideoJobAgent.run(
                        context = applicationContext,
                        initial = preparing,
                        onRecord = saveRecord,
                        onPreview = VideoJobRuntime::publishPreview,
                    )
                }
                store.save(finished)
                VideoJobRuntime.publish(finished)
                when (finished.state) {
                    VideoJobState.COMPLETED -> terminal(true, "Video saved to Movies/Potara Face Fission")
                    VideoJobState.DELIVERY_FAILED -> terminal(
                        false, "Video is rendered; gallery delivery failed. Use Retry Save in Library > Jobs.")
                    VideoJobState.CANCELLED -> terminal(false, "Video conversion cancelled")
                    VideoJobState.PAUSED -> publishPaused(id)
                    VideoJobState.RECOVERABLE -> terminal(
                        false, "Conversion can be resumed from its last checkpoint")
                    else -> Unit
                }
            } catch (failure: Throwable) {
                BugReport.appendRunLog(
                    applicationContext,
                    "background worker stopped: " +
                        (failure.message?.takeIf { it.isNotBlank() } ?: failure.javaClass.simpleName) +
                        "; timedOut=${VideoJobControl.isTimedOut()}; cancelled=${VideoJobControl.isCancelled()}",
                )
                BugReport.appendRunLog(applicationContext, BugReport.memorySnapshot(applicationContext))
                val old = runCatching { store.load() }.getOrNull()
                val timedOut = VideoJobControl.isTimedOut()
                val cancelled = VideoJobControl.isCancelled()
                // A user hard-stop is terminal CANCELLED, not a recoverable service
                // interruption. Platform/coroutine interruption without a cancel request
                // still preserves committed segments for recovery.
                val interrupted = failure is CancellationException && !cancelled
                val recoverable = timedOut || interrupted
                val next = old?.copy(
                    state = when {
                        recoverable -> VideoJobState.RECOVERABLE
                        cancelled -> VideoJobState.CANCELLED
                        else -> VideoJobState.FAILED
                    },
                    lastError = when {
                        timedOut -> "Android media-processing time limit reached"
                        interrupted -> "Service work was interrupted before a segment checkpoint"
                        cancelled -> null
                        else -> failure.message ?: failure.javaClass.simpleName
                    },
                    updatedAtMs = System.currentTimeMillis(),
                )
                if (next != null) {
                    runCatching { store.save(next) }
                    VideoJobRuntime.publish(next)
                }
                when {
                    recoverable -> terminal(false, "Conversion can be resumed from its last checkpoint")
                    cancelled -> terminal(false, "Video conversion cancelled")
                    else -> terminal(false, "Video conversion failed: " +
                        (failure.message ?: failure.javaClass.simpleName).take(100))
                }
                if (failure !is CancellationException)
                    android.util.Log.e(TAG, "Video job failed", failure)
            } finally {
                ticker?.cancel()
                withContext(Dispatchers.Main.immediate) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(latestStartId)
                }
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        BugReport.appendRunLog(applicationContext, "Android media-processing foreground-service timeout")
        BugReport.appendRunLog(applicationContext, BugReport.memorySnapshot(applicationContext))
        val id = currentId
        if (id != null) {
            VideoJobControl.requestCancel(timedOut = true)
            updateRecord(id) { it.copy(
                state = VideoJobState.RECOVERABLE,
                lastError = "Android media-processing foreground-service time limit reached",
                updatedAtMs = System.currentTimeMillis(),
            ) }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        ticker?.cancel()
        val id = currentId
        if (id != null && worker?.isCompleted == false && !VideoJobControl.isCancelled()) {
            updateRecord(id) { old ->
                if (old.state == VideoJobState.QUEUED ||
                    old.state == VideoJobState.RUNNING ||
                    old.state == VideoJobState.PREPARING ||
                    old.state == VideoJobState.PAUSE_REQUESTED ||
                    old.state == VideoJobState.RESUMING ||
                    old.state == VideoJobState.FINALIZING) old.copy(
                    state = VideoJobState.RECOVERABLE,
                    lastError = "Service stopped before the next segment checkpoint",
                    updatedAtMs = System.currentTimeMillis(),
                ) else old
            }
        }
        scope.cancel()
        isActive = false
        super.onDestroy()
    }

    private fun updateRecord(id: String, transform: (VideoJobRecord) -> VideoJobRecord) {
        runCatching {
            val store = VideoJobStore.forJob(this, id)
            val old = store.load() ?: return
            val next = transform(old)
            store.save(next)
            VideoJobRuntime.publish(next)
        }.onFailure { android.util.Log.e(TAG, "Could not persist Video Swap state", it) }
    }

    private fun promoteToForeground(id: String) {
        createChannel()
        getSystemService(NotificationManager::class.java)
            .cancel(PAUSED_NOTIFICATION_ID + (id.hashCode() and 0x0FFF))
        val notification = buildNotification(id)
        if (Build.VERSION.SDK_INT >= 35) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,
            )
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notifyProgress() {
        val id = currentId ?: return
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(id))
    }

    private fun buildNotification(id: String): Notification {
        val record = runCatching { VideoJobStore.forJob(this, id).load() }.getOrNull()
        val paused = record?.state == VideoJobState.PAUSED ||
            record?.state == VideoJobState.RECOVERABLE
        val title = when (record?.state) {
            VideoJobState.DELIVERING -> "Saving finished video to Gallery"
            VideoJobState.DELIVERY_FAILED -> "Video ready — gallery save needs retry"
            VideoJobState.PAUSE_REQUESTED -> "Finishing segment before pause"
            VideoJobState.CANCEL_REQUESTED -> "Stopping after the current frame"
            VideoJobState.PAUSED, VideoJobState.RECOVERABLE -> "Video conversion paused"
            VideoJobState.FINALIZING -> "Combining video segments"
            else -> "Video conversion"
        }
        val detail = buildString {
            append(record?.inputName ?: "Preparing video")
            if (record != null && record.framesTotal > 0)
                append(" • ${record.framesDone.coerceAtMost(record.framesTotal)}/${record.framesTotal} frames")
            if (record != null) append(" • ${record.elapsedMs / 1000L}s")
        }
        val open = PendingIntent.getActivity(
            this, 100 + id.hashCode(),
            Intent(this, MainActivity::class.java).putExtra(EXTRA_JOB_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val total = record?.framesTotal ?: 0
        val done = (record?.framesDone ?: 0).coerceIn(0, total.coerceAtLeast(0))
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(detail)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(total, done, total <= 0)
            .apply {
                if (record?.state != VideoJobState.DELIVERING) {
                    addAction(
                        0,
                        if (paused) "Resume" else "Pause",
                        actionIntent(
                            if (paused) ACTION_RESUME else ACTION_PAUSE,
                            200 + id.hashCode(),
                            id,
                        ),
                    )
                    addAction(0, "Cancel", actionIntent(ACTION_CANCEL, 300 + id.hashCode(), id))
                }
            }
            .build()
    }

    private fun actionIntent(action: String, requestCode: Int, id: String): PendingIntent =
        PendingIntent.getService(
            this, requestCode,
            Intent(this, VideoJobService::class.java)
                .setAction(action).putExtra(EXTRA_JOB_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun publishPaused(id: String) {
        val open = PendingIntent.getActivity(
            this, 500 + id.hashCode(),
            Intent(this, MainActivity::class.java).putExtra(EXTRA_JOB_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Video conversion paused")
            .setContentText("The last completed segment is saved. Resume to continue.")
            .setContentIntent(open)
            .setOngoing(false)
            .setAutoCancel(false)
            .addAction(0, "Resume", actionIntent(ACTION_RESUME, 600 + id.hashCode(), id))
            .addAction(0, "Cancel", actionIntent(ACTION_CANCEL, 700 + id.hashCode(), id))
            .build()
        getSystemService(NotificationManager::class.java)
            .notify(PAUSED_NOTIFICATION_ID + (id.hashCode() and 0x0FFF), notification)
    }

    private fun terminal(success: Boolean, message: String) {
        val id = currentId ?: return
        val open = PendingIntent.getActivity(
            this, 400 + id.hashCode(),
            Intent(this, MainActivity::class.java).putExtra(EXTRA_JOB_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(
                if (success) android.R.drawable.stat_sys_download_done
                else android.R.drawable.stat_notify_error,
            )
            .setContentTitle(if (success) "Video conversion complete" else "Video conversion update")
            .setContentText(message)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOngoing(false)
            .build()
        getSystemService(NotificationManager::class.java)
            .notify(TERMINAL_NOTIFICATION_ID + (id.hashCode() and 0x0FFF), notification)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Video conversion", NotificationManager.IMPORTANCE_LOW),
                )
            }
        }
    }

    companion object {
        private const val TAG = "ffvideojob"
        private const val CHANNEL = "video_conversion"
        private const val NOTIFICATION_ID = 9401
        private const val TERMINAL_NOTIFICATION_ID = 9500
        private const val PAUSED_NOTIFICATION_ID = 15_000
        const val EXTRA_JOB_ID = "video_job_id"
        private const val ACTION_PAUSE = "com.potara.facefission.videojob.PAUSE"
        private const val ACTION_RESUME = "com.potara.facefission.videojob.RESUME"
        private const val ACTION_CANCEL = "com.potara.facefission.videojob.CANCEL"
        private const val ACTION_RETRY_DELIVERY = "com.potara.facefission.videojob.RETRY_DELIVERY"
        @Volatile private var isActive = false

        fun start(context: Context, id: String) {
            VideoJobControl.reset(id)
            ContextCompat.startForegroundService(
                context,
                Intent(context, VideoJobService::class.java).putExtra(EXTRA_JOB_ID, id),
            )
        }

        fun pause(context: Context, id: String) = dispatch(context, id, ACTION_PAUSE)
        fun resume(context: Context, id: String) = dispatch(context, id, ACTION_RESUME)
        fun cancel(context: Context, id: String) = dispatch(context, id, ACTION_CANCEL)
        fun retryDelivery(context: Context, id: String) = dispatch(context, id, ACTION_RETRY_DELIVERY)

        private fun dispatch(context: Context, id: String, action: String) {
            val intent = Intent(context, VideoJobService::class.java)
                .setAction(action).putExtra(EXTRA_JOB_ID, id)
            if (isActive) context.startService(intent)
            else ContextCompat.startForegroundService(context, intent)
        }

        internal fun recoverInterrupted(context: Context): VideoJobRecord? {
            val root = File(context.filesDir, "video-jobs")
            val manifests = root.listFiles()?.map { File(it, "job.json") }?.filter { it.isFile }
                ?: return null
            val manifest = manifests.maxByOrNull { file ->
                runCatching { VideoJobStore(file).load()?.updatedAtMs ?: 0L }.getOrDefault(0L)
            } ?: return null
            val store = VideoJobStore(manifest)
            val current = store.load() ?: return null
            val recovered = when {
                isActive -> current
                current.state == VideoJobState.CANCEL_REQUESTED -> current.copy(
                    state = VideoJobState.CANCELLED,
                    updatedAtMs = System.currentTimeMillis(),
                )
                current.state == VideoJobState.DELIVERING -> current.copy(
                    state = VideoJobState.DELIVERY_FAILED,
                    lastError = "Gallery delivery was interrupted. Use Retry Save in Library > Jobs.",
                    updatedAtMs = System.currentTimeMillis(),
                )
                current.state in setOf(
                    VideoJobState.QUEUED, VideoJobState.RUNNING, VideoJobState.PREPARING,
                    VideoJobState.PAUSE_REQUESTED, VideoJobState.RESUMING, VideoJobState.FINALIZING,
                ) -> current.copy(
                    state = VideoJobState.RECOVERABLE,
                    lastError = "Interrupted. Resume from the last completed segment.",
                    updatedAtMs = System.currentTimeMillis(),
                )
                else -> current
            }
            if (recovered != current) store.save(recovered)
            VideoJobRuntime.publish(recovered)
            VideoJobRuntime.attach(recovered.id)
            return recovered
        }
    }
}
