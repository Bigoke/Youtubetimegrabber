package com.bigoke.timegrabber

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView

@OptIn(UnstableApi::class)
private fun previewSource(meta: VideoMeta): MediaSource? {
    fun src(f: Fm): MediaSource {
        val ds = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(f.headers)
        f.headers["User-Agent"]?.let { ds.setUserAgent(it) }
        return ProgressiveMediaSource.Factory(ds).createMediaSource(MediaItem.fromUri(f.url!!))
    }
    val video = meta.formats.filter { it.direct && it.hasVideo && !it.hasAudio && it.vcodec.startsWith("avc1") && it.height in 1..480 }
        .maxByOrNull { it.height }
    val audio = meta.formats.filter { it.direct && it.hasAudio && !it.hasVideo && it.acodec.startsWith("mp4a") }
        .maxByOrNull { it.tbr }
    if (video != null && audio != null) return MergingMediaSource(src(video), src(audio))
    val muxed = meta.formats.filter { it.direct && it.hasVideo && it.hasAudio }.maxByOrNull { it.height }
    return muxed?.let { src(it) }
}

/** In-app preview: watch, then tap Set start / Set end at the exact moment. */
@OptIn(UnstableApi::class)
@Composable
fun PreviewPanel(vm: MainViewModel, meta: VideoMeta) {
    val ctx = LocalContext.current
    val source = remember(meta.url) { previewSource(meta) }
    if (source == null) {
        Text("Preview isn't available for this video.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val player = remember(meta.url) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaSource(source)
            prepare()
            TimeUtil.parse(vm.clips.getOrNull(vm.activeClip)?.start ?: "")?.let { seekTo((it * 1000).toLong()) }
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    fun pos() = player.currentPosition / 1000.0

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AndroidView(
            factory = { PlayerView(it).apply { this.player = player; useController = true; setShowNextButton(false); setShowPreviousButton(false) } },
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        )
        Text(
            "Setting times for clip ${vm.activeClip + 1}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.setStart(pos()) }, modifier = Modifier.weight(1f)) { Text("Set start") }
            Button(onClick = { vm.setEnd(pos()) }, modifier = Modifier.weight(1f)) { Text("Set end") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { player.seekTo((player.currentPosition - 1000).coerceAtLeast(0)) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("−1s") }
            OutlinedButton(onClick = { player.seekTo(player.currentPosition + 1000) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("+1s") }
            OutlinedButton(onClick = {
                TimeUtil.parse(vm.clips.getOrNull(vm.activeClip)?.start ?: "")?.let { player.seekTo((it * 1000).toLong()); player.play() }
            }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("▶ Clip") }
            OutlinedButton(
                enabled = !vm.grabbingFrame,
                onClick = { player.pause(); vm.grabFrame(pos()) },
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) { Text(if (vm.grabbingFrame) "Saving…" else "Still") }
        }
    }
}
