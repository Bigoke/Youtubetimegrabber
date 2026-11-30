package com.bigoke.timegrabber

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID

/** One clip row in the UI: raw text so the user can type freely. */
class ClipRow(start: String = "", end: String = "") {
    var start by mutableStateOf(start)
    var end by mutableStateOf(end)
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()

    var url by mutableStateOf("")
    var meta by mutableStateOf<VideoMeta?>(null)
    var loadingInfo by mutableStateOf(false)

    var format by mutableStateOf(Fmt.BEST)
    var clipMode by mutableStateOf(false)
    var precise by mutableStateOf(true)
    var playlist by mutableStateOf(false)
    val clips = mutableStateListOf(ClipRow())

    var busy by mutableStateOf(false)
    var progress by mutableStateOf(-1f)
    var status by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
    val saved = mutableStateListOf<SavedFile>()

    var engineVersion by mutableStateOf<String?>(null)
    var updating by mutableStateOf(false)

    private var job: Job? = null
    private var processId: String? = null
    private var infoJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                Engine.init(ctx)
                engineVersion = Engine.version(ctx)
            } catch (e: Exception) {
                error = "Engine failed to start: ${e.message}"
            }
        }
    }

    val hasPlaylist get() = Regex("[?&]list=").containsMatchIn(url)

    fun onShared(text: String) {
        val found = Regex("https?://\\S+").find(text)?.value ?: return
        url = found.trimEnd('.', ',', ')')
        loadInfo()
    }

    fun loadInfo() {
        val u = url.trim()
        if (u.isEmpty()) return
        infoJob?.cancel()
        meta = null
        error = null
        loadingInfo = true
        infoJob = viewModelScope.launch {
            try {
                meta = Engine.fetchInfo(ctx, u)
            } catch (e: Exception) {
                error = "Couldn't read video info: ${e.message?.lines()?.lastOrNull { it.isNotBlank() } ?: e}"
            } finally {
                loadingInfo = false
            }
        }
    }

    fun addClip() { clips.add(ClipRow()) }
    fun removeClip(row: ClipRow) { if (clips.size > 1) clips.remove(row) }

    /** Validates clip rows; returns list or an error message. */
    private fun parsedClips(): Pair<List<Clip>?, String?> {
        if (!clipMode) return listOf<Clip>() to null
        val duration = meta?.durationSec
        val out = mutableListOf<Clip>()
        for ((i, row) in clips.withIndex()) {
            val n = i + 1
            val s = TimeUtil.parse(row.start) ?: return null to "Clip $n: invalid start time (use e.g. 1:25)"
            val e = TimeUtil.parse(row.end) ?: return null to "Clip $n: invalid end time (use e.g. 2:10)"
            if (e <= s) return null to "Clip $n: end must be after start"
            if (duration != null && s >= duration) return null to "Clip $n: start is past the end of the video (${TimeUtil.format(duration)})"
            out += Clip(s, if (duration != null) minOf(e, duration) else e)
        }
        return out to null
    }

    fun start() {
        val u = url.trim()
        if (u.isEmpty()) { error = "Paste or share a YouTube link first"; return }
        val (clipList, err) = parsedClips()
        if (err != null) { error = err; return }
        error = null
        saved.clear()
        busy = true
        job = viewModelScope.launch {
            try {
                val jobs: List<Clip?> = if (clipList.isNullOrEmpty()) listOf(null) else clipList
                for ((i, clip) in jobs.withIndex()) {
                    val label = if (clip == null) "Downloading" else
                        "Clip ${i + 1}/${jobs.size} (${TimeUtil.format(clip.start)}–${TimeUtil.format(clip.end)})"
                    status = "$label…"
                    progress = -1f
                    val pid = UUID.randomUUID().toString()
                    processId = pid
                    val files = Engine.download(
                        ctx, u, format, clip, precise, playlist && hasPlaylist, pid,
                    ) { p, line ->
                        progress = if (p > 0f) p / 100f else -1f
                        if (line.isNotBlank()) status = "$label\n${line.trim().take(160)}"
                    }
                    saved.addAll(files)
                }
                status = "Done — saved to Downloads/YT Time Grabber"
                progress = 1f
            } catch (e: Exception) {
                if (job?.isCancelled == true || e is kotlinx.coroutines.CancellationException) {
                    status = "Cancelled"
                } else {
                    val msg = e.message?.lines()?.lastOrNull { it.contains("ERROR") }
                        ?: e.message?.lines()?.lastOrNull { it.isNotBlank() } ?: e.toString()
                    error = msg
                    status = ""
                }
                progress = -1f
            } finally {
                busy = false
                processId = null
            }
        }
    }

    fun cancel() {
        processId?.let { Engine.cancel(it) }
        job?.cancel()
    }

    fun updateEngine() {
        if (updating) return
        updating = true
        viewModelScope.launch {
            try {
                val r = Engine.update(ctx)
                engineVersion = Engine.version(ctx)
                status = "yt-dlp: ${r.lowercase().replace('_', ' ')} (${engineVersion ?: "?"})"
            } catch (e: Exception) {
                error = "Update failed: ${e.message}"
            } finally {
                updating = false
            }
        }
    }
}
