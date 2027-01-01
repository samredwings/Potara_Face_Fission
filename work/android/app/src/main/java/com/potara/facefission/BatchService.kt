package com.potara.facefission

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Process-wide batch state observed by the screen and the foreground notification. */
object BatchStatus {
    private val control = BatchRunControl()
    var running by mutableStateOf(false); private set
    var paused by mutableStateOf(false); private set
    @Volatile var index = 0; private set
    @Volatile var total = 0; private set
    @Volatile var name = ""; private set
    @Volatile var framesDone = 0; private set
    @Volatile var framesTotal = 0; private set
    @Volatile var cancelled = false; private set

    fun begin(count: Int) {
        control.reset()
        running = true
        paused = false
        cancelled = false
        index = 0
        total = count
        name = ""
        framesDone = 0
        framesTotal = 0
    }

    fun item(i: Int, itemName: String) {
        index = i
        name = itemName
        framesDone = 0
        framesTotal = 0
    }

    fun frame(done: Int, count: Int) {
        framesDone = done
        framesTotal = count
    }

    fun pause() {
        if (!running || cancelled) return
        control.pause()
        paused = control.isPaused
    }

    fun resume() {
        control.resume()
        paused = false
    }

    fun cancel() {
        if (!running) return
        cancelled = true
        control.cancel()
        paused = false
    }

    fun awaitFrame(): Boolean = control.awaitFrame()

    fun end() {
        running = false
        paused = false
        index = 0
        total = 0
        name = ""
        framesDone = 0
        framesTotal = 0
        cancelled = false
        control.reset()
    }
}

/**
 * Owns the batch coroutine independently of MainActivity's lifecycle.
 *
 * The work closure is a compatibility bridge to the existing Activity processing callbacks;
 * its coroutine belongs to this Service scope, so Activity destruction/rotation no longer
 * cancels the native video loop. The durable manifest remains the process-death boundary:
 * finalized clips survive, and an interrupted current clip returns to Waiting on relaunch.
 */
class BatchService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var workerJob: Job? = null
    private var notificationJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                BatchStatus.cancel()
                updateNotification()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                BatchStatus.pause()
                updateNotification()
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                BatchStatus.resume()
                updateNotification()
                return START_NOT_STICKY
            }
        }

        val work = synchronized(pendingLock) {
            pendingWork.also { pendingWork = null }
        } ?: run {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        createChannel()
        startForeground(NOTIF_ID, build())
        notificationJob?.cancel()
        notificationJob = serviceScope.launch {
            while (BatchStatus.running) {
                delay(500)
                if (BatchStatus.running) updateNotification()
            }
        }

        if (workerJob?.isActive != true) {
            workerJob = serviceScope.launch {
                try {
                    work()
                } catch (failure: Throwable) {
                    Log.e(TAG, "batch worker failed", failure)
                } finally {
                    // Clear the cancel/pause gate only after the processing closure has
                    // returned and released PipeGuard. onTimeout may destroy the Service
                    // while a blocking codec call is still unwinding.
                    BatchStatus.end()
                    notificationJob?.cancel()
                    withContext(Dispatchers.Main.immediate) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf(startId)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        BatchStatus.cancel()
        workerJob?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        notificationJob?.cancel()
        serviceScope.cancel()
        // isActive becomes false as soon as cancel() is requested, even while a
        // blocking codec call is still unwinding. Keep the cancel flag until completion.
        if (workerJob?.isCompleted != false) BatchStatus.end()
        synchronized(pendingLock) { serviceActive = false }
        super.onDestroy()
    }

    private fun build(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancel = actionIntent(ACTION_CANCEL, 1)
        val pauseOrResume = actionIntent(
            if (BatchStatus.paused) ACTION_RESUME else ACTION_PAUSE, 2)
        val pauseLabel = getString(
            if (BatchStatus.paused) R.string.notif_resume else R.string.notif_pause)
        val b = Notification.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.notif_batch_title))
            .setContentText(
                if (BatchStatus.paused) getString(R.string.status_batch_paused)
                else if (BatchStatus.total > 0)
                    getString(R.string.notif_batch_text, BatchStatus.index,
                              BatchStatus.total, BatchStatus.name)
                else getString(R.string.notif_batch_title))
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setAutoCancel(false)
        if (BatchStatus.total > 0)
            b.setProgress(BatchStatus.total, BatchStatus.index, false)
        b.addAction(Notification.Action.Builder(
            null as android.graphics.drawable.Icon?, pauseLabel, pauseOrResume).build())
        b.addAction(Notification.Action.Builder(
            null as android.graphics.drawable.Icon?,
            getString(R.string.notif_cancel), cancel).build())
        return b.build()
    }

    private fun actionIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this, requestCode,
            Intent(this, BatchService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun updateNotification() {
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, build())
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val ch = NotificationChannel(CHANNEL, getString(R.string.notif_batch_channel),
                                     NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    companion object {
        private const val TAG = "ffbatch"
        private const val CHANNEL = "batch_run"
        private const val NOTIF_ID = 1002
        private const val ACTION_CANCEL = "com.potara.facefission.CANCEL_BATCH"
        private const val ACTION_PAUSE = "com.potara.facefission.PAUSE_BATCH"
        private const val ACTION_RESUME = "com.potara.facefission.RESUME_BATCH"
        private val pendingLock = Any()
        @Volatile private var pendingWork: (suspend () -> Unit)? = null
        @Volatile private var serviceActive = false
        val isActive: Boolean get() = serviceActive

        /** Start a foreground service and transfer ownership of [work] to its scope. */
        fun start(context: Context, work: suspend () -> Unit): Boolean {
            val accepted = synchronized(pendingLock) {
                if (serviceActive) false
                else {
                    serviceActive = true
                    pendingWork = work
                    true
                }
            }
            if (!accepted) return false
            return runCatching {
                context.startForegroundService(Intent(context, BatchService::class.java))
                true
            }.getOrElse {
                synchronized(pendingLock) {
                    pendingWork = null
                    serviceActive = false
                }
                Log.e(TAG, "could not start batch foreground service", it)
                BatchStatus.end()
                false
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, BatchService::class.java)) }
        }
    }
}
