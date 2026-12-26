package com.bigoke.timegrabber

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/** Runs the queue in the foreground so downloads survive leaving the app / locking the phone. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    @Volatile private var currentJobId: String? = null
    @Volatile private var currentPid: String? = null
    @Volatile private var cancelRequested = false
    private var lastNotify = 0L

    companion object {
        const val CHANNEL = "downloads"
        const val CHANNEL_DONE = "done"
        const val NOTIF_ID = 1
        const val ACTION_CANCEL = "cancel"
        const val EXTRA_ID = "id"
        private const val MAX_ATTEMPTS = 3

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, DownloadService::class.java))
        }

        fun cancel(ctx: Context, id: String) {
            val job = Repo.get(id) ?: return
            if (job.status == Status.RUNNING) {
                ctx.startService(Intent(ctx, DownloadService::class.java).setAction(ACTION_CANCEL).putExtra(EXTRA_ID, id))
            } else {
                Repo.update(id) { it.copy(status = Status.CANCELLED, message = "Cancelled") }
            }
        }

        fun channels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads in progress", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CHANNEL_DONE, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this, NOTIF_ID, progressNotification("Starting…", "", -1f),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        if (intent?.action == ACTION_CANCEL) {
            val id = intent.getStringExtra(EXTRA_ID) ?: currentJobId
            if (id != null && id == currentJobId) {
                cancelRequested = true
                currentPid?.let { Engine.cancel(it) }
            } else if (id != null) {
                Repo.update(id) { it.copy(status = Status.CANCELLED, message = "Cancelled") }
            }
        }
        if (loop?.isActive != true) loop = scope.launch { runQueue() }
        return START_NOT_STICKY
    }

    private suspend fun runQueue() {
        while (true) {
            val job = Repo.nextPending() ?: break
            if (Prefs.wifiOnly && isMetered()) {
                if (job.status != Status.WAITING_WIFI) Repo.update(job.id) { it.copy(status = Status.WAITING_WIFI, message = "Waiting for Wi-Fi") }
                notifyProgress(job.title, "Waiting for Wi-Fi", -1f, force = true)
                delay(10_000)
                continue
            }
            runJob(job)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun runJob(jobIn: DownloadJob) {
        var job = jobIn
        currentJobId = job.id
        cancelRequested = false
        Repo.update(job.id) { it.copy(status = Status.RUNNING, message = "Starting…", progress = -1f) }

        // Quick downloads arrive with just a link: look up the real title & thumbnail first
        if (job.needsInfo) {
            notifyProgress(job.title, "Reading video info…", -1f, force = true)
            runCatching { Engine.fetchInfo(this, job.url) }.getOrNull()?.let { m ->
                Repo.update(job.id) { it.copy(title = m.title, thumb = m.thumb, durationSec = m.durationSec, needsInfo = false) }
            }
            job = Repo.get(job.id) ?: job
        }

        val clips: List<Clip?> = job.opts.clips.ifEmpty { listOf(null) }
        val joining = job.opts.join && clips.size > 1 && job.opts.mode != Mode.GIF && !job.opts.playlist
        val jobDir = File(cacheDir, "job/${job.id}").apply { deleteRecursively(); mkdirs() }
        val outputs = mutableListOf<SavedFile>()
        val raw = mutableListOf<File>()
        var warning: String? = null

        try {
            for ((i, clip) in clips.withIndex()) {
                val label = if (clip == null) "" else "Clip ${i + 1}/${clips.size} "
                var attempt = 0
                while (true) {
                    attempt++
                    val pid = UUID.randomUUID().toString()
                    currentPid = pid
                    try {
                        val onProg: (Float, String) -> Unit = { p, line ->
                            val prog = if (p > 0f) p / 100f else -1f
                            val msg = label + line.trim().take(140)
                            Repo.update(job.id, save = false) { it.copy(progress = prog, message = msg) }
                            notifyProgress(job.title, msg, prog)
                        }
                        if (joining) {
                            raw += Engine.downloadToDir(this, job.url, job.opts, clip, pid, File(jobDir, "c$i"), onProg)
                        } else {
                            val r = Engine.download(this, job.url, job.opts, clip, pid, onProg)
                            outputs += r.files
                            if (r.warning != null) warning = r.warning
                        }
                        break
                    } catch (e: Exception) {
                        if (cancelRequested || e is CancellationException) {
                            Repo.update(job.id) { it.copy(status = Status.CANCELLED, message = "Cancelled", outputs = outputs, progress = -1f) }
                            return
                        }
                        val msg = errorText(e)
                        if (attempt >= MAX_ATTEMPTS) {
                            Repo.update(job.id) {
                                it.copy(status = Status.FAILED, message = msg, attempts = attempt, outputs = outputs, progress = -1f)
                            }
                            notifyDone(job, false, msg)
                            return
                        }
                        val wait = 5_000L * attempt
                        Repo.update(job.id) { it.copy(message = "${label}Retry $attempt/${MAX_ATTEMPTS - 1} in ${wait / 1000}s — $msg", progress = -1f) }
                        delay(wait)
                        if (cancelRequested) {
                            Repo.update(job.id) { it.copy(status = Status.CANCELLED, message = "Cancelled", outputs = outputs) }
                            return
                        }
                    }
                }
            }

            if (joining) {
                val ext = when (job.opts.mode) {
                    Mode.AUDIO -> job.opts.af.ext
                    else -> "mp4"
                }
                val safe = job.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80)
                val joined = File(jobDir, "$safe [${raw.size} clips joined].$ext")
                Repo.update(job.id) { it.copy(message = "Joining ${raw.size} clips…", progress = -1f) }
                notifyProgress(job.title, "Joining ${raw.size} clips…", -1f, force = true)
                try {
                    Joiner.join(this, raw, joined, job.opts.mode == Mode.AUDIO) { p ->
                        Repo.update(job.id, save = false) { it.copy(progress = p, message = "Joining ${raw.size} clips… ${(p * 100).toInt()}%") }
                        notifyProgress(job.title, "Joining clips… ${(p * 100).toInt()}%", p)
                    }
                    val toSave = listOf(joined) + if (job.opts.keepParts) raw else emptyList()
                    val r = Engine.saveAll(this, toSave, job.opts.mode)
                    outputs += r.files
                    if (r.warning != null) warning = r.warning
                } catch (e: Exception) {
                    if (cancelRequested || e is CancellationException) {
                        Repo.update(job.id) { it.copy(status = Status.CANCELLED, message = "Cancelled", progress = -1f) }
                        return
                    }
                    // Joining failed: still give the user their clips
                    outputs += Engine.saveAll(this, raw, job.opts.mode).files
                    warning = "Warning: couldn't join (${errorText(e)}) — saved the clips separately"
                }
            }

            val where = if (Prefs.saveTo == SaveTo.DOWNLOADS) "Downloads" else when (job.opts.mode) {
                Mode.AUDIO -> "Music"; Mode.GIF -> "Pictures"; Mode.VIDEO -> "Movies"
            }
            Repo.update(job.id) {
                it.copy(
                    status = Status.DONE, outputs = outputs, progress = 1f, finished = System.currentTimeMillis(),
                    message = warning ?: "Saved to $where/Vid Time Grabber",
                )
            }
            notifyDone(job, true, warning ?: "Saved to $where/Vid Time Grabber")
        } finally {
            jobDir.deleteRecursively()
            finishJob()
        }
    }

    private fun finishJob() {
        currentJobId = null
        currentPid = null
        cancelRequested = false
    }

    private fun errorText(e: Exception): String {
        val lines = e.message?.lines()?.filter { it.isNotBlank() }.orEmpty()
        val raw = (lines.lastOrNull { it.contains("ERROR") } ?: lines.lastOrNull() ?: e.toString())
            .removePrefix("ERROR: ").take(220)
        return Sites.explain(raw)
    }

    private fun isMetered(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return true
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("tab", 1),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun progressNotification(title: String, text: String, progress: Float): Notification {
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .setProgress(100, (progress * 100).toInt().coerceIn(0, 100), progress < 0f)
        currentJobId?.let { id ->
            val cancel = PendingIntent.getService(
                this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL).putExtra(EXTRA_ID, id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.addAction(0, "Cancel", cancel)
        }
        return b.build()
    }

    private fun notifyProgress(title: String, text: String, progress: Float, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotify < 700) return
        lastNotify = now
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, progressNotification(title, text, progress))
        }
    }

    private fun notifyDone(job: DownloadJob, ok: Boolean, text: String) {
        val n = NotificationCompat.Builder(this, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (ok) "Done: ${job.title}" else "Failed: ${job.title}")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
        runCatching { getSystemService(NotificationManager::class.java).notify(job.id.hashCode(), n) }
    }

    override fun onDestroy() {
        currentPid?.let { Engine.cancel(it) }
        scope.cancel()
        super.onDestroy()
    }
}
