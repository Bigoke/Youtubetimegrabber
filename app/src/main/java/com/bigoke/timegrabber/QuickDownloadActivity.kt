package com.bigoke.timegrabber

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import java.util.UUID

/**
 * "Quick download Vid Time Grabber" in Android's Share menu.
 * Invisible: queues the shared link with the last-used settings, starts the
 * background download and closes at once, so the app you shared from stays on screen.
 */
class QuickDownloadActivity : Activity() {
    private var handled = false

    override fun onResume() {
        super.onResume()
        if (handled) return
        handled = true

        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent?.dataString
            ?: intent?.getStringExtra(Intent.EXTRA_SUBJECT)
        val url = text?.let { Regex("https?://\\S+").find(it)?.value?.trimEnd('.', ',', ')') }

        if (url == null) {
            toast("No video link found in what was shared")
            finishQuietly(); return
        }

        // Already downloading this link? Don't queue it twice.
        val dup = Repo.jobs.value.any {
            it.url == url && (it.status == Status.QUEUED || it.status == Status.RUNNING || it.status == Status.WAITING_WIFI)
        }
        if (dup) {
            toast("Already downloading this one")
            finishQuietly(); return
        }

        // GIF needs a hand-picked clip, so quick download falls back to video
        val mode = if (Prefs.mode == Mode.GIF) Mode.VIDEO else Prefs.mode
        val opts = DlOptions(
            mode = mode, vq = Prefs.vq, af = Prefs.af,
            precise = Prefs.precise, playlist = false, embedMeta = Prefs.embedMeta,
            fade = false, clips = emptyList(),
        )
        Repo.add(
            DownloadJob(
                id = UUID.randomUUID().toString(), url = url,
                title = Sites.nameFor(url)?.let { "$it video" } ?: url,
                thumb = null, durationSec = null, opts = opts,
                needsInfo = true,
            )
        )
        runCatching { DownloadService.start(this) }
            .onFailure { toast("Couldn't start the download: ${it.message}") }

        val what = when (opts.mode) {
            Mode.VIDEO -> "video ${opts.vq.label}"
            Mode.AUDIO -> opts.af.label
            Mode.GIF -> "GIF"
        }
        toast(if (Prefs.wifiOnly) "Queued ($what) — waits for Wi-Fi" else "Downloading $what…")
        finishQuietly()
    }

    private fun toast(msg: String) = Toast.makeText(applicationContext, "Vid Time Grabber: $msg", Toast.LENGTH_SHORT).show()

    private fun finishQuietly() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
