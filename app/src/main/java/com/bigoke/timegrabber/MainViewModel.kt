package com.bigoke.timegrabber

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
    val isEmpty get() = start.isBlank() && end.isBlank()
}

data class Preset(val name: String, val apply: (MainViewModel) -> Unit)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()

    var tab by mutableIntStateOf(0)

    var url by mutableStateOf("")
    var meta by mutableStateOf<VideoMeta?>(null)
    var loadingInfo by mutableStateOf(false)
    var showPreview by mutableStateOf(false)

    var mode by mutableStateOf(Prefs.mode)
    var vq by mutableStateOf(Prefs.vq)
    var af by mutableStateOf(Prefs.af)
    var precise by mutableStateOf(Prefs.precise)
    var embedMeta by mutableStateOf(Prefs.embedMeta)
    var fade by mutableStateOf(false)
    var playlist by mutableStateOf(false)
    var clipMode by mutableStateOf(false)
    var join by mutableStateOf(Prefs.join)
    var keepParts by mutableStateOf(false)
    val clips = mutableStateListOf(ClipRow())
    var activeClip by mutableIntStateOf(0)

    var error by mutableStateOf<String?>(null)
    var toast by mutableStateOf<String?>(null)
    var grabbingFrame by mutableStateOf(false)

    private var infoJob: Job? = null
    private var linkStart: Double? = null

    val presets = listOf(
        Preset("WhatsApp clip") { it.mode = Mode.VIDEO; it.vq = VQ.P720; it.clipMode = true; it.precise = true },
        Preset("Music") { it.mode = Mode.AUDIO; it.af = AF.MP3_320; it.embedMeta = true },
        Preset("Podcast") { it.mode = Mode.AUDIO; it.af = AF.MP3_128; it.embedMeta = true },
        Preset("Best quality") { it.mode = Mode.VIDEO; it.vq = VQ.BEST },
        Preset("GIF") { it.mode = Mode.GIF; it.clipMode = true; it.precise = true },
    )

    val hasPlaylist get() = Regex("[?&]list=").containsMatchIn(url) || (meta?.count ?: 1) > 1

    fun onShared(text: String) {
        val found = Regex("https?://\\S+").find(text)?.value ?: return
        url = found.trimEnd('.', ',', ')')
        loadInfo()
    }

    fun loadInfo() {
        val u = url.trim()
        if (u.isEmpty()) return
        linkStart = TimeUtil.fromLink(u)
        infoJob?.cancel()
        meta = null
        error = null
        loadingInfo = true
        showPreview = false
        infoJob = viewModelScope.launch {
            try {
                val m = Engine.fetchInfo(ctx, u)
                meta = m
                showPreview = true
                // Shared from a specific moment → start the clip there
                linkStart?.let { t ->
                    val dur = m.durationSec
                    if (dur == null || t < dur) {
                        clipMode = true
                        clips.clear()
                        val end = if (dur != null) minOf(t + 30, dur) else t + 30
                        clips.add(ClipRow(TimeUtil.format(t), TimeUtil.format(end)))
                        activeClip = 0
                        toast = "Clip starts at ${TimeUtil.format(t)} from the link"
                    }
                }
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) {
                    val raw = e.message?.lines()?.lastOrNull { it.isNotBlank() }?.removePrefix("ERROR: ") ?: e.toString()
                    error = "Couldn't read the video: " + Sites.explain(raw)
                }
            } finally {
                loadingInfo = false
            }
        }
    }

    fun clear() {
        url = ""; meta = null; error = null; showPreview = false
        clips.clear(); clips.add(ClipRow()); activeClip = 0; clipMode = mode == Mode.GIF
    }

    fun addClip() { clips.add(ClipRow()); activeClip = clips.lastIndex }
    fun removeClip(row: ClipRow) {
        if (clips.size > 1) clips.remove(row)
        activeClip = activeClip.coerceIn(0, clips.lastIndex)
    }

    private fun targetRow(): ClipRow {
        if (clips.isEmpty()) clips.add(ClipRow())
        return clips[activeClip.coerceIn(0, clips.lastIndex)]
    }

    fun setStart(sec: Double, row: ClipRow = targetRow()) {
        clipMode = true
        row.start = TimeUtil.formatTenths(sec)
        activeClip = clips.indexOf(row).coerceAtLeast(0)
        // keep the clip valid: push the end forward if it's now before the start
        val e = TimeUtil.parse(row.end)
        if (e == null || e <= sec) {
            val dur = meta?.durationSec
            row.end = TimeUtil.formatTenths(if (dur != null) minOf(sec + 10, dur) else sec + 10)
        }
    }

    fun setEnd(sec: Double, row: ClipRow = targetRow()) {
        clipMode = true
        row.end = TimeUtil.formatTenths(sec)
        activeClip = clips.indexOf(row).coerceAtLeast(0)
        val s = TimeUtil.parse(row.start)
        if (s == null || s >= sec) row.start = TimeUtil.formatTenths((sec - 10).coerceAtLeast(0.0))
    }

    fun quickLength(row: ClipRow, seconds: Int) {
        val s = TimeUtil.parse(row.start) ?: 0.0
        if (row.start.isBlank()) row.start = TimeUtil.format(0.0)
        val dur = meta?.durationSec
        val e = (s + seconds).let { if (dur != null) minOf(it, dur) else it }
        row.end = TimeUtil.format(e)
    }

    fun useChapter(c: Chapter) {
        clipMode = true
        val row = if (clips.size == 1 && clips[0].isEmpty) clips[0] else ClipRow().also { clips.add(it) }
        row.start = TimeUtil.format(c.start)
        row.end = TimeUtil.format(c.end)
        activeClip = clips.indexOf(row)
        toast = "Added chapter: ${c.title}"
    }

    /** Validates clip rows; returns list or an error message. */
    fun parsedClips(): Pair<List<Clip>?, String?> {
        if (!clipMode) return emptyList<Clip>() to null
        val duration = meta?.durationSec
        val out = mutableListOf<Clip>()
        for ((i, row) in clips.withIndex()) {
            val n = i + 1
            val s = TimeUtil.parse(row.start) ?: return null to "Clip $n: invalid start time (use e.g. 1:25)"
            val e = TimeUtil.parse(row.end) ?: return null to "Clip $n: invalid end time (use e.g. 2:10)"
            if (e <= s) return null to "Clip $n: end must be after start"
            if (duration != null && s >= duration) return null to "Clip $n: start is past the end (${TimeUtil.format(duration)})"
            out += Clip(s, if (duration != null) minOf(e, duration) else e)
        }
        return out to null
    }

    fun totalClipSeconds(): Double? {
        val (c, err) = parsedClips()
        if (err != null || c.isNullOrEmpty()) return null
        return c.sumOf { it.length }
    }

    fun estimate(q: VQ = vq, a: AF = af): String? {
        val m = meta ?: return null
        return Engine.estimateBytes(m, mode, q, a, if (clipMode) totalClipSeconds() else null)?.let { Engine.human(it) }
    }

    fun enqueue(): Boolean {
        val u = url.trim()
        if (u.isEmpty()) { error = "Paste or share a video link first"; return false }
        val (clipList, err) = parsedClips()
        if (err != null) { error = err; return false }
        if (mode == Mode.GIF) {
            if (clipList.isNullOrEmpty()) { error = "GIF needs a clip — set From and To (max 30 s)"; return false }
            if (clipList.any { it.length > 30 }) { error = "GIF clips can be at most 30 seconds"; return false }
        }
        error = null
        val m = meta
        val opts = DlOptions(
            mode = mode, vq = vq, af = af, precise = precise,
            playlist = playlist && hasPlaylist, embedMeta = embedMeta,
            fade = fade && mode == Mode.AUDIO, clips = clipList ?: emptyList(),
            join = join && mode != Mode.GIF && (clipList?.size ?: 0) > 1,
            keepParts = keepParts,
        )
        Repo.add(
            DownloadJob(
                id = UUID.randomUUID().toString(), url = u,
                title = m?.title ?: u, thumb = m?.thumb, durationSec = m?.durationSec, opts = opts,
            )
        )
        DownloadService.start(ctx)
        // remember choices for next time
        Prefs.mode = mode; Prefs.vq = vq; Prefs.af = af; Prefs.precise = precise; Prefs.embedMeta = embedMeta; Prefs.join = join
        toast = if (Prefs.wifiOnly) "Added to queue (Wi-Fi only is on)" else "Added to queue"
        return true
    }

    fun grabAgain(job: DownloadJob) {
        url = job.url
        mode = job.opts.mode; vq = job.opts.vq; af = job.opts.af
        clipMode = true
        clips.clear(); clips.add(ClipRow()); activeClip = 0
        tab = 0
        loadInfo()
    }

    fun grabFrame(seconds: Double) {
        val m = meta ?: return
        if (grabbingFrame) return
        grabbingFrame = true
        viewModelScope.launch {
            try {
                val f = Engine.grabFrame(ctx, m, seconds)
                toast = "Saved still: ${f.name}"
            } catch (e: Exception) {
                error = "Still image failed: ${e.message}"
            } finally {
                grabbingFrame = false
            }
        }
    }

    fun updateEngine() {
        App.appScope.launch {
            App.engineStatus.value = "Updating engine…"
            try {
                val r = Engine.update(ctx)
                Prefs.lastEngineCheck = System.currentTimeMillis()
                App.engineVersion.value = Engine.version(ctx)
                App.engineStatus.value = if (r.contains("ALREADY", true)) "Engine is up to date" else "Engine updated"
            } catch (e: Exception) {
                App.engineStatus.value = "Update failed: ${e.message?.lines()?.firstOrNull()}"
            }
        }
    }
}
