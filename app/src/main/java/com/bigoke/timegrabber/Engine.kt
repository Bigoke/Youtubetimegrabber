package com.bigoke.timegrabber

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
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
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** Wrapper around yt-dlp + ffmpeg bundled via youtubedl-android. */
object Engine {
    private val initLock = Mutex()
    /** Held while yt-dlp runs a download or updates itself, so they never overlap. */
    val runLock = Mutex()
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
        runLock.withLock {
            val status = YoutubeDL.getInstance().updateYoutubeDL(ctx.applicationContext, YoutubeDL.UpdateChannel._STABLE)
            "$status"
        }
    }

    fun cancel(processId: String) {
        try { YoutubeDL.getInstance().destroyProcessById(processId) } catch (_: Exception) {}
    }

    // ---------------- info ----------------

    suspend fun fetchInfo(ctx: Context, url: String): VideoMeta = withContext(Dispatchers.IO) {
        init(ctx)
        val req = YoutubeDLRequest(url)
        req.addCommands(listOf("-J", "--no-playlist", "--no-warnings") + cookieArgs(ctx, url))
        val resp = YoutubeDL.getInstance().execute(req)
        val text = resp.out.trim()
        val start = text.indexOf('{')
        require(start >= 0) { "No info returned" }
        Json.parseMeta(url, JSONObject(text.substring(start)))
    }

    /** Uses the cookies from in-app sign-ins (Settings → Site accounts), if any. */
    private fun cookieArgs(ctx: Context, url: String): List<String> =
        runCatching { Sites.cookieFile(ctx, url) }.getOrNull()?.let { listOf("--cookies", it.absolutePath) } ?: emptyList()

    // ---------------- size estimate ----------------

    private fun fmtSize(f: Fm, dur: Double): Long =
        if (f.size > 0) f.size else if (f.tbr > 0) (f.tbr * 1000 / 8 * dur).toLong() else 0

    /** Picks the video format yt-dlp will most likely choose with our sort rules. */
    fun pickVideo(meta: VideoMeta, vq: VQ): Fm? {
        val vids = meta.formats.filter { it.hasVideo && it.height > 0 }
        if (vids.isEmpty()) return null
        val h = vq.height
        val capped = if (h != null) vids.filter { it.height <= h }.ifEmpty { vids } else vids
        val top = capped.maxOf { it.height }
        val atTop = if (h != null && h <= 1080) {
            capped.filter { it.vcodec.startsWith("avc1") }.ifEmpty { capped }.let { l -> l.filter { it.height == l.maxOf { x -> x.height } } }
        } else capped.filter { it.height == top }
        return atTop.maxByOrNull { it.tbr }
    }

    private fun pickAudio(meta: VideoMeta): Fm? {
        val auds = meta.formats.filter { it.hasAudio && !it.hasVideo }
        val best = auds.maxOfOrNull { it.audioRank } ?: return null
        val orig = auds.filter { it.audioRank == best }
        return orig.filter { it.ext == "m4a" }.maxByOrNull { it.tbr } ?: orig.maxByOrNull { it.tbr }
    }

    fun estimateBytes(meta: VideoMeta, mode: Mode, vq: VQ, af: AF, seconds: Double?): Long? {
        val dur = meta.durationSec ?: return null
        val secs = seconds ?: dur
        val scale = secs / dur
        val bytes = when (mode) {
            Mode.VIDEO -> {
                val v = pickVideo(meta, vq) ?: return null
                val a = if (v.hasAudio) null else pickAudio(meta)
                fmtSize(v, dur) + (a?.let { fmtSize(it, dur) } ?: 0)
            }
            Mode.AUDIO -> if (af.kbps != null) (af.kbps * 1000 / 8 * dur).toLong()
            else pickAudio(meta)?.let { fmtSize(it, dur) } ?: return null
            Mode.GIF -> return null
        }
        if (bytes <= 0) return null
        return (bytes * scale).toLong()
    }

    fun human(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> String.format(Locale.US, "%.1f GB", bytes / 1e9)
        bytes >= 1_000_000 -> String.format(Locale.US, "%.0f MB", bytes / 1e6)
        else -> String.format(Locale.US, "%.0f KB", bytes / 1e3)
    }

    // ---------------- download ----------------

    private fun buildArgs(o: DlOptions, clip: Clip?, out: String): List<String> {
        val a = mutableListOf<String>()
        when (o.mode) {
            Mode.VIDEO -> {
                val h = o.vq.height
                // H.264 up to 1080p plays everywhere. Above that most sites only have VP9/AV1;
                // we prefer VP9 (wide support) and push AV1 to last.
                val sort = when {
                    h != null && h <= 1080 -> "lang,vcodec:h264,res:$h,acodec:m4a"
                    h != null -> "lang,res:$h,vcodec:vp9,acodec:m4a"
                    else -> "lang,res,vcodec:vp9,acodec:m4a"
                }
                a += listOf("-f", "bv*+ba/b", "-S", sort, "--merge-output-format", "mp4")
            }
            Mode.AUDIO -> {
                a += listOf("-f", "ba/b", "-S", "lang,acodec:m4a", "-x", "--audio-format", o.af.ext)
                if (o.af.kbps != null) a += listOf("--audio-quality", "${o.af.kbps}K")
                if (o.embedMeta) {
                    a += listOf("--embed-metadata", "--parse-metadata", "%(artist,uploader)s:%(meta_artist)s")
                    if (o.af.ext == "mp3") a += listOf("--embed-thumbnail", "--convert-thumbnails", "jpg")
                }
                if (o.fade && o.af.ext == "mp3") {
                    val len = clip?.length
                    val f = if (len != null) minOf(1.5, len / 4) else 1.5
                    val filter = if (len != null)
                        String.format(Locale.US, "afade=t=in:d=%.2f,afade=t=out:st=%.2f:d=%.2f", f, len - f, f)
                    else String.format(Locale.US, "afade=t=in:d=%.2f", f)
                    a += listOf("--postprocessor-args", "ExtractAudio:-af $filter")
                }
            }
            Mode.GIF -> {
                a += listOf(
                    "-f", "bv*/b", "-S", "vcodec:h264,res:480",
                    "--recode-video", "gif",
                    "--postprocessor-args",
                    "VideoConvertor:-vf fps=12,scale=480:-2:flags=lanczos,split[a][b];[a]palettegen[p];[b][p]paletteuse -loop 0 -an",
                )
            }
        }
        if (clip != null) {
            a += listOf("--download-sections", TimeUtil.section(clip.start, clip.end))
            if (o.precise) a += "--force-keyframes-at-cuts"
        }
        a += if (o.playlist) "--yes-playlist" else "--no-playlist"
        a += listOf("--no-mtime", "--windows-filenames", "--retries", "5", "--fragment-retries", "5", "-o", out)
        return a
    }

    class Result(val files: List<SavedFile>, val warning: String?)

    /** Runs yt-dlp into [dir] (wiped first) and returns the finished files, unsaved. */
    suspend fun downloadToDir(
        ctx: Context,
        url: String,
        o: DlOptions,
        clip: Clip?,
        processId: String,
        dir: File,
        onProgress: (Float, String) -> Unit,
    ): List<File> = withContext(Dispatchers.IO) {
        init(ctx)
        dir.deleteRecursively(); dir.mkdirs()
        val suffix = if (clip != null) " [${TimeUtil.tag(clip.start)}-${TimeUtil.tag(clip.end)}]" else ""
        val name = if (o.playlist) "%(playlist_index)03d - %(title).80B [%(id)s]" else "%(title).90B"
        val req = YoutubeDLRequest(url)
        req.addCommands(buildArgs(o, clip, "${dir.absolutePath}/$name$suffix.%(ext)s") + cookieArgs(ctx, url))
        runLock.withLock {
            YoutubeDL.getInstance().execute(req, processId) { progress, _, line -> onProgress(progress, line) }
        }
        val outputs = dir.walkTopDown().filter {
            it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") &&
                !it.name.contains(".temp.") && !it.name.endsWith(".jpg") && !it.name.endsWith(".webp")
        }.sortedBy { it.name }.toList()
        if (outputs.isEmpty()) throw IllegalStateException("yt-dlp finished but produced no file")
        outputs
    }

    /** Copies finished files into the user's media folders. */
    fun saveAll(ctx: Context, files: List<File>, mode: Mode): Result {
        var warning: String? = null
        if (mode == Mode.VIDEO && files.any { !hasVideoTrack(it) }) {
            warning = "Warning: a file has no picture track — try a lower quality or update the engine"
        }
        return Result(files.map { save(ctx, it, mode) }, warning)
    }

    suspend fun download(
        ctx: Context,
        url: String,
        o: DlOptions,
        clip: Clip?,
        processId: String,
        onProgress: (Float, String) -> Unit,
    ): Result = withContext(Dispatchers.IO) {
        val work = File(ctx.cacheDir, "dl/$processId")
        try {
            saveAll(ctx, downloadToDir(ctx, url, o, clip, processId, work, onProgress), o.mode)
        } finally {
            work.deleteRecursively()
        }
    }

    private fun hasVideoTrack(f: File): Boolean = try {
        MediaMetadataRetriever().run {
            setDataSource(f.absolutePath)
            val r = extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            release(); r
        }
    } catch (e: Exception) { true }

    // ---------------- saving ----------------

    private fun mimeFor(name: String): String = when (name.substringAfterLast('.').lowercase()) {
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "opus" -> "audio/opus"
        "gif" -> "image/gif"
        "jpg", "jpeg" -> "image/jpeg"
        else -> "application/octet-stream"
    }

    fun save(ctx: Context, file: File, mode: Mode): SavedFile {
        val mime = mimeFor(file.name)
        return insert(ctx, file.name, mime, mode) { out -> file.inputStream().use { it.copyTo(out) } }
    }

    private fun insert(ctx: Context, name: String, mime: String, mode: Mode, write: (java.io.OutputStream) -> Unit): SavedFile {
        val resolver = ctx.contentResolver
        val isImage = mime.startsWith("image/")
        val (collection: Uri, dir: String) = if (Prefs.saveTo == SaveTo.DOWNLOADS) {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS
        } else when {
            isImage -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES
            mode == Mode.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MUSIC
            else -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/Vid Time Grabber")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw IllegalStateException("Could not create $name")
        resolver.openOutputStream(uri)!!.use(write)
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return SavedFile(name, uri.toString(), mime)
    }

    // ---------------- still frame ----------------

    /** Saves a full-resolution JPG of the frame at [seconds], straight from the site's stream. */
    suspend fun grabFrame(ctx: Context, meta: VideoMeta, seconds: Double): SavedFile = withContext(Dispatchers.IO) {
        val candidates = meta.formats.filter { it.hasVideo && it.direct && it.height > 0 }
            .sortedWith(compareByDescending<Fm> { it.height }.thenByDescending { it.vcodec.startsWith("avc1") })
        var bmp: Bitmap? = null
        for (f in candidates.take(4)) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(f.url, f.headers)
                bmp = r.getFrameAtTime((seconds * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)
            } catch (_: Exception) {
            } finally {
                runCatching { r.release() }
            }
            if (bmp != null) break
        }
        val image = bmp ?: throw IllegalStateException("Couldn't read a frame at that point")
        val safe = meta.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80)
        val name = "$safe [${TimeUtil.tag(seconds)}].jpg"
        insert(ctx, name, "image/jpeg", Mode.VIDEO) { out -> image.compress(Bitmap.CompressFormat.JPEG, 95, out) }
    }
}
