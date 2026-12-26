package com.bigoke.timegrabber

import org.json.JSONArray
import org.json.JSONObject

enum class Mode(val label: String) { VIDEO("Video"), AUDIO("Audio only"), GIF("GIF") }

/** Video quality. Up to 1080p we force H.264 so every player shows the picture. */
enum class VQ(val label: String, val height: Int?) {
    BEST("Best", null),
    P2160("4K", 2160),
    P1440("1440p", 1440),
    P1080("1080p", 1080),
    P720("720p", 720),
    P480("480p", 480),
    P360("360p", 360),
}

enum class AF(val label: String, val ext: String, val kbps: Int?) {
    MP3_320("MP3 320k", "mp3", 320),
    MP3_192("MP3 192k", "mp3", 192),
    MP3_128("MP3 128k", "mp3", 128),
    M4A("M4A (original)", "m4a", null),
}

enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark"), AMOLED("AMOLED") }

enum class SaveTo(val label: String) {
    MEDIA("Movies / Music / Pictures"),
    DOWNLOADS("Downloads"),
}

enum class Status { QUEUED, WAITING_WIFI, RUNNING, DONE, FAILED, CANCELLED }

data class Clip(val start: Double, val end: Double) {
    val length get() = end - start
}

data class DlOptions(
    val mode: Mode,
    val vq: VQ,
    val af: AF,
    val precise: Boolean,
    val playlist: Boolean,
    val embedMeta: Boolean,
    val fade: Boolean,
    val clips: List<Clip>,
    val join: Boolean = false,
    val keepParts: Boolean = false,
)

data class SavedFile(val name: String, val uri: String, val mime: String)

data class DownloadJob(
    val id: String,
    val url: String,
    val title: String,
    val thumb: String?,
    val durationSec: Double?,
    val opts: DlOptions,
    val status: Status = Status.QUEUED,
    val progress: Float = -1f,
    val message: String = "",
    val attempts: Int = 0,
    val outputs: List<SavedFile> = emptyList(),
    val created: Long = System.currentTimeMillis(),
    val finished: Long = 0,
    val needsInfo: Boolean = false,   // quick download: title/thumbnail still to fetch
)

// ---------- video info (from yt-dlp -J) ----------

data class Fm(
    val id: String,
    val vcodec: String,
    val acodec: String,
    val height: Int,
    val ext: String,
    val size: Long,
    val tbr: Double,
    val url: String?,
    val protocol: String,
    val headers: Map<String, String>,
    val langPref: Int = -1,
    val note: String = "",
) {
    /** YouTube marks the original-language audio; dubbed / AI-dubbed tracks rank lower. */
    val audioRank get() = (if (note.contains("original", true)) 100 else 0) + langPref
    val hasVideo get() = vcodec != "none"
    val hasAudio get() = acodec != "none"
    val direct get() = url != null && (protocol == "https" || protocol == "http")
}

data class Chapter(val title: String, val start: Double, val end: Double)

data class VideoMeta(
    val url: String,
    val title: String,
    val uploader: String?,
    val durationSec: Double?,
    val thumb: String?,
    val chapters: List<Chapter>,
    val formats: List<Fm>,
    val site: String? = null,
    val count: Int = 1,          // videos in this link (posts / threads / playlists can hold several)
)

// ---------- JSON helpers ----------

private fun JSONObject.str(k: String): String? = if (!has(k) || isNull(k)) null else optString(k)

object Json {
    fun parseMeta(url: String, root: JSONObject): VideoMeta {
        // Multi-video posts (Instagram carousels, X threads, playlists) come back as a playlist:
        // show the first video and remember how many there are.
        var o = root
        var count = 1
        if (root.str("_type") == "playlist") {
            val entries = root.optJSONArray("entries")
            count = entries?.length() ?: 0
            val first = (0 until (entries?.length() ?: 0)).mapNotNull { entries!!.optJSONObject(it) }.firstOrNull()
            if (first != null) o = first
        }
        val fmts = mutableListOf<Fm>()
        o.optJSONArray("formats")?.let { arr ->
            for (i in 0 until arr.length()) {
                val f = arr.getJSONObject(i)
                val h = mutableMapOf<String, String>()
                f.optJSONObject("http_headers")?.let { hh -> hh.keys().forEach { k -> h[k] = hh.optString(k) } }
                fmts += Fm(
                    id = f.str("format_id") ?: "",
                    vcodec = f.str("vcodec") ?: "none",
                    acodec = f.str("acodec") ?: "none",
                    height = f.optInt("height", 0),
                    ext = f.str("ext") ?: "",
                    size = f.optLong("filesize", 0).takeIf { it > 0 } ?: f.optLong("filesize_approx", 0),
                    tbr = f.optDouble("tbr", 0.0).let { if (it.isNaN()) 0.0 else it },
                    url = f.str("url"),
                    protocol = f.str("protocol") ?: "",
                    headers = h,
                    langPref = if (f.has("language_preference") && !f.isNull("language_preference")) f.optInt("language_preference", -1) else -1,
                    note = f.str("format_note") ?: "",
                )
            }
        }
        val chapters = mutableListOf<Chapter>()
        o.optJSONArray("chapters")?.let { arr ->
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                chapters += Chapter(c.str("title") ?: "Chapter ${i + 1}", c.optDouble("start_time", 0.0), c.optDouble("end_time", 0.0))
            }
        }
        val dur = o.optDouble("duration", 0.0).takeIf { !it.isNaN() && it > 0 }
        return VideoMeta(
            url = url,
            title = o.str("title") ?: "Untitled",
            uploader = o.str("uploader") ?: o.str("channel"),
            durationSec = dur,
            thumb = o.str("thumbnail"),
            chapters = chapters.filter { it.end > it.start },
            formats = fmts,
            site = root.str("extractor_key")?.let { k -> if (k.equals("Youtube", true) || k.startsWith("YoutubeTab", true)) "YouTube" else k },
            count = maxOf(count, 1),
        )
    }

    fun jobToJson(j: DownloadJob) = JSONObject().apply {
        put("id", j.id); put("url", j.url); put("title", j.title); put("thumb", j.thumb ?: "")
        put("dur", j.durationSec ?: -1.0)
        put("status", j.status.name); put("message", j.message); put("attempts", j.attempts)
        put("created", j.created); put("finished", j.finished); put("needsInfo", j.needsInfo)
        val o = j.opts
        put("opts", JSONObject().apply {
            put("mode", o.mode.name); put("vq", o.vq.name); put("af", o.af.name)
            put("precise", o.precise); put("playlist", o.playlist); put("embedMeta", o.embedMeta); put("fade", o.fade)
            put("clips", JSONArray().apply { o.clips.forEach { put(JSONArray().put(it.start).put(it.end)) } })
            put("join", o.join); put("keepParts", o.keepParts)
        })
        put("outputs", JSONArray().apply {
            j.outputs.forEach { put(JSONObject().put("name", it.name).put("uri", it.uri).put("mime", it.mime)) }
        })
    }

    fun jobFromJson(o: JSONObject): DownloadJob {
        val p = o.getJSONObject("opts")
        val clips = mutableListOf<Clip>()
        p.optJSONArray("clips")?.let { arr ->
            for (i in 0 until arr.length()) arr.getJSONArray(i).let { clips += Clip(it.getDouble(0), it.getDouble(1)) }
        }
        val outs = mutableListOf<SavedFile>()
        o.optJSONArray("outputs")?.let { arr ->
            for (i in 0 until arr.length()) arr.getJSONObject(i).let { outs += SavedFile(it.getString("name"), it.getString("uri"), it.getString("mime")) }
        }
        return DownloadJob(
            id = o.getString("id"),
            url = o.getString("url"),
            title = o.optString("title"),
            thumb = o.optString("thumb").ifBlank { null },
            durationSec = o.optDouble("dur", -1.0).takeIf { it > 0 },
            opts = DlOptions(
                mode = runCatching { Mode.valueOf(p.getString("mode")) }.getOrDefault(Mode.VIDEO),
                vq = runCatching { VQ.valueOf(p.getString("vq")) }.getOrDefault(VQ.P1080),
                af = runCatching { AF.valueOf(p.getString("af")) }.getOrDefault(AF.MP3_320),
                precise = p.optBoolean("precise", true),
                playlist = p.optBoolean("playlist", false),
                embedMeta = p.optBoolean("embedMeta", true),
                fade = p.optBoolean("fade", false),
                clips = clips,
                join = p.optBoolean("join", false),
                keepParts = p.optBoolean("keepParts", false),
            ),
            status = runCatching { Status.valueOf(o.getString("status")) }.getOrDefault(Status.FAILED),
            message = o.optString("message"),
            attempts = o.optInt("attempts"),
            outputs = outs,
            created = o.optLong("created"),
            finished = o.optLong("finished"),
            needsInfo = o.optBoolean("needsInfo", false),
        )
    }
}
