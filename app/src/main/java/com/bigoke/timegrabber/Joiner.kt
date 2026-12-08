package com.bigoke.timegrabber

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Joins several downloaded clips into one file. */
object Joiner {

    suspend fun join(ctx: Context, inputs: List<File>, out: File, audioOnly: Boolean, onProgress: (Float) -> Unit) {
        require(inputs.size >= 2) { "Need at least two clips to join" }
        out.delete()
        if (out.extension.equals("mp3", true)) {
            withContext(Dispatchers.IO) { concatMp3(inputs, out) }
            onProgress(1f)
        } else {
            transform(ctx, inputs, out, audioOnly, onProgress)
        }
    }

    // ---------- Video / M4A: hardware re-encode with Media3 Transformer ----------

    @OptIn(UnstableApi::class)
    private suspend fun transform(ctx: Context, inputs: List<File>, out: File, audioOnly: Boolean, onProgress: (Float) -> Unit) =
        withContext(Dispatchers.Main) {
            val items = inputs.map {
                EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(it))).setRemoveVideo(audioOnly).build()
            }
            val composition = Composition.Builder(EditedMediaItemSequence(items)).build()
            val main = Handler(Looper.getMainLooper())
            var transformer: Transformer? = null
            val poll = launch {
                val holder = ProgressHolder()
                while (true) {
                    delay(400)
                    val t = transformer ?: continue
                    if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                }
            }
            try {
                suspendCancellableCoroutine { cont ->
                    val b = Transformer.Builder(ctx).setAudioMimeType(MimeTypes.AUDIO_AAC)
                    if (!audioOnly) b.setVideoMimeType(MimeTypes.VIDEO_H264)
                    val t = b.addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (cont.isActive) cont.resume(Unit)
                        }

                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            if (cont.isActive) cont.resumeWithException(exportException)
                        }
                    }).build()
                    transformer = t
                    t.start(composition, out.absolutePath)
                    cont.invokeOnCancellation { main.post { runCatching { t.cancel() } } }
                }
            } finally {
                poll.cancel()
            }
        }

    // ---------- MP3: lossless frame concatenation ----------

    /**
     * MP3 is a plain stream of frames, so clips can be joined without re-encoding.
     * We keep the first file's ID3 tag (title/artist/cover), drop the other tags,
     * and drop every Xing/Info header frame so players compute the full length.
     */
    private fun concatMp3(inputs: List<File>, out: File) {
        out.outputStream().buffered().use { os ->
            inputs.forEachIndexed { i, f ->
                val bytes = f.readBytes()
                var start = id3v2Size(bytes)
                if (i == 0 && start > 0) os.write(bytes, 0, start)
                var end = bytes.size
                if (end - start >= 128 && bytes[end - 128] == 'T'.code.toByte() && bytes[end - 127] == 'A'.code.toByte() && bytes[end - 126] == 'G'.code.toByte()) end -= 128
                start = skipInfoFrame(bytes, start, end)
                os.write(bytes, start, end - start)
            }
        }
    }

    private fun id3v2Size(b: ByteArray): Int {
        if (b.size < 10 || b[0] != 'I'.code.toByte() || b[1] != 'D'.code.toByte() || b[2] != '3'.code.toByte()) return 0
        val size = ((b[6].toInt() and 0x7f) shl 21) or ((b[7].toInt() and 0x7f) shl 14) or
            ((b[8].toInt() and 0x7f) shl 7) or (b[9].toInt() and 0x7f)
        val footer = if ((b[5].toInt() and 0x10) != 0) 10 else 0
        return (10 + size + footer).coerceAtMost(b.size)
    }

    private val BITRATES_V1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
    private val BITRATES_V2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)
    private val RATES = arrayOf(intArrayOf(44100, 48000, 32000), intArrayOf(22050, 24000, 16000), intArrayOf(11025, 12000, 8000))

    /** If the first frame at/after [from] is a Xing/Info/VBRI header, returns the offset after it. */
    private fun skipInfoFrame(b: ByteArray, from: Int, end: Int): Int {
        var p = from
        while (p + 4 < end && !((b[p].toInt() and 0xff) == 0xff && (b[p + 1].toInt() and 0xe0) == 0xe0)) p++
        if (p + 4 >= end) return from
        val h1 = b[p + 1].toInt() and 0xff
        val h2 = b[p + 2].toInt() and 0xff
        val ver = (h1 shr 3) and 3          // 3 = MPEG1, 2 = MPEG2, 0 = MPEG2.5
        val brIdx = (h2 shr 4) and 0xf
        val srIdx = (h2 shr 2) and 3
        val pad = (h2 shr 1) and 1
        if (srIdx == 3 || ver == 1) return from
        val mpeg1 = ver == 3
        val bitrate = (if (mpeg1) BITRATES_V1 else BITRATES_V2)[brIdx] * 1000
        val rate = RATES[if (mpeg1) 0 else if (ver == 2) 1 else 2][srIdx]
        if (bitrate == 0) return from
        val len = (if (mpeg1) 144 else 72) * bitrate / rate + pad
        val scanEnd = minOf(p + len, end - 4)
        for (q in p + 4 until scanEnd) {
            val c0 = b[q].toInt().toChar(); val c1 = b[q + 1].toInt().toChar(); val c2 = b[q + 2].toInt().toChar(); val c3 = b[q + 3].toInt().toChar()
            val tag = "$c0$c1$c2$c3"
            if (tag == "Xing" || tag == "Info" || tag == "VBRI") return (p + len).coerceAtMost(end)
        }
        return from
    }
}
