package com.bigoke.timegrabber

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

enum class Fmt(val label: String, val audio: Boolean, val height: Int? = null) {
    BEST("Best MP4", false),
    P1080("1080p", false, 1080),
    P720("720p", false, 720),
    P480("480p", false, 480),
    MP3("MP3", true),
    M4A("M4A", true),
}

data class Clip(val start: Double, val end: Double)

data class VideoMeta(val title: String, val durationSec: Double?)

data class SavedFile(val name: String, val uri: Uri, val mime: String)

/** Thin wrapper around youtubedl-android (yt-dlp + ffmpeg bundled in the APK). */
object Engine {
    private val initLock = Mutex()
    @Volatile private var ready = false

    suspend fun init(ctx: Context) = withContext(Dispatchers.IO) {
        initLock.withLock {
            if (!ready) {
                YoutubeDL.getInstance().init(ctx.applicationContext)
                FFmpeg.getInstance().init(ctx.applicationContext)
                ready = true
            }
        }
    }

    fun version(ctx: Context): String? = try {
        YoutubeDL.getInstance().version(ctx.applicationContext)
    } catch (e: Exception) { null }

    suspend fun update(ctx: Context): String = withContext(Dispatchers.IO) {
        init(ctx)
        val status = YoutubeDL.getInstance().updateYoutubeDL(ctx.applicationContext, YoutubeDL.UpdateChannel._STABLE)
        "$status"
    }

    suspend fun fetchInfo(ctx: Context, url: String): VideoMeta = withContext(Dispatchers.IO) {
        init(ctx)
        val req = YoutubeDLRequest(url)
        req.addOption("--no-playlist")
        val info = YoutubeDL.getInstance().getInfo(req)
        val duration = info.duration.toString().toDoubleOrNull()?.takeIf { it > 0 }
        VideoMeta(info.title ?: "Untitled", duration)
    }

    fun cancel(processId: String) {
        try { YoutubeDL.getInstance().destroyProcessById(processId) } catch (_: Exception) {}
    }

    /**
     * Downloads [url] (optionally only [clip]) into a private temp folder,
     * then copies the result into Downloads/YT Time Grabber.
     */
    suspend fun download(
        ctx: Context,
        url: String,
        fmt: Fmt,
        clip: Clip?,
        precise: Boolean,
        playlist: Boolean,
        processId: String,
        onProgress: (Float, String) -> Unit,
    ): List<SavedFile> = withContext(Dispatchers.IO) {
        init(ctx)
        val work = File(ctx.cacheDir, "dl/$processId").apply { deleteRecursively(); mkdirs() }

        val req = YoutubeDLRequest(url)
        when {
            fmt == Fmt.MP3 -> {
                req.addOption("-f", "ba/b")
                req.addOption("-x")
                req.addOption("--audio-format", "mp3")
                req.addOption("--audio-quality", "0")
            }
            fmt == Fmt.M4A -> {
                req.addOption("-f", "ba[ext=m4a]/ba/b")
                req.addOption("-x")
                req.addOption("--audio-format", "m4a")
            }
            fmt.height != null -> {
                val h = fmt.height
                req.addOption("-f", "bv*[height<=$h][ext=mp4]+ba[ext=m4a]/bv*[height<=$h]+ba/b[height<=$h]/b")
                req.addOption("--merge-output-format", "mp4")
            }
            else -> {
                req.addOption("-f", "bv*[ext=mp4]+ba[ext=m4a]/bv*+ba/b")
                req.addOption("--merge-output-format", "mp4")
            }
        }

        var suffix = ""
        if (clip != null) {
            req.addOption("--download-sections", TimeUtil.section(clip.start, clip.end))
            if (precise) req.addOption("--force-keyframes-at-cuts")
            suffix = " [${TimeUtil.tag(clip.start)}-${TimeUtil.tag(clip.end)}]"
        }

        req.addOption(if (playlist) "--yes-playlist" else "--no-playlist")
        req.addOption("--no-mtime")
        req.addOption("--windows-filenames")
        val namePart = if (playlist) "%(playlist_index)03d - %(title).80B" else "%(title).90B"
        req.addOption("-o", "${work.absolutePath}/$namePart$suffix.%(ext)s")

        YoutubeDL.getInstance().execute(req, processId) { progress, _, line ->
            onProgress(progress, line)
        }

        val outputs = work.walkTopDown()
            .filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") && !it.name.contains(".temp.") }
            .toList()
        if (outputs.isEmpty()) throw IllegalStateException("yt-dlp finished but produced no file")

        val saved = outputs.map { saveToDownloads(ctx, it) }
        work.deleteRecursively()
        saved
    }

    private fun mimeFor(name: String): String = when (name.substringAfterLast('.').lowercase()) {
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "opus" -> "audio/opus"
        else -> "application/octet-stream"
    }

    private fun saveToDownloads(ctx: Context, file: File): SavedFile {
        val resolver = ctx.contentResolver
        val mime = mimeFor(file.name)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/YT Time Grabber")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create ${file.name} in Downloads")
        resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return SavedFile(file.name, uri, mime)
    }
}
