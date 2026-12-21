package com.bigoke.timegrabber

import androidx.annotation.OptIn
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FirstPage
import androidx.compose.material.icons.rounded.LastPage
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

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
    // Original-language track first (some sites also list dubbed / AI-dubbed audio)
    val audio = meta.formats.filter { it.direct && it.hasAudio && !it.hasVideo && it.acodec.startsWith("mp4a") }
        .sortedWith(compareByDescending<Fm> { it.audioRank }.thenByDescending { it.tbr })
        .firstOrNull()
    if (video != null && audio != null) return MergingMediaSource(src(video), src(audio))
    val muxed = meta.formats.filter { it.direct && it.hasVideo && it.hasAudio && it.height <= 1080 }.maxByOrNull { it.height }
        ?: meta.formats.filter { it.direct && it.hasVideo && it.hasAudio }.minByOrNull { it.height }
    if (muxed != null) return src(muxed)
    // Many sites (X, Twitch, news sites…) only stream HLS
    val hls = meta.formats.filter { it.url != null && it.protocol.startsWith("m3u8") && it.hasVideo && it.height <= 720 }
        .maxByOrNull { it.height }
        ?: meta.formats.filter { it.url != null && it.protocol.startsWith("m3u8") && it.hasVideo }.minByOrNull { it.height }
    return hls?.let { f ->
        val ds = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setDefaultRequestProperties(f.headers)
        f.headers["User-Agent"]?.let { ds.setUserAgent(it) }
        HlsMediaSource.Factory(ds).createMediaSource(MediaItem.fromUri(f.url!!))
    }
}

/**
 * Shared preview state: the player, its live position, and an optional "stop at" time
 * so ▶ Clip plays only the selected part.
 */
class PreviewState(val player: ExoPlayer) {
    var posSec by mutableDoubleStateOf(0.0)
    var playing by mutableStateOf(false)
    var stopAt by mutableStateOf<Double?>(null)

    fun seek(sec: Double) {
        player.seekTo((sec * 1000).toLong().coerceAtLeast(0))
        posSec = sec
    }

    fun playRange(start: Double, end: Double) {
        stopAt = end
        seek(start)
        player.play()
    }

    fun togglePlay() {
        stopAt = null
        if (player.isPlaying) player.pause() else player.play()
    }
}

/** Creates the player for [meta]; returns null if the site gave no playable stream. */
@OptIn(UnstableApi::class)
@Composable
fun rememberPreview(meta: VideoMeta): PreviewState? {
    val ctx = LocalContext.current
    val source = remember(meta.url) { previewSource(meta) } ?: return null
    val state = remember(meta.url) {
        PreviewState(ExoPlayer.Builder(ctx).build().apply { setMediaSource(source); prepare() })
    }
    DisposableEffect(state) { onDispose { state.player.release() } }
    // Live clock: drives the time readout and clip-end auto-pause
    LaunchedEffect(state) {
        while (true) {
            val p = state.player
            state.posSec = p.currentPosition / 1000.0
            state.playing = p.isPlaying
            state.stopAt?.let { end ->
                if (p.isPlaying && state.posSec >= end) { p.pause(); state.stopAt = null }
            }
            delay(100)
        }
    }
    return state
}

/** Video + big live time readout + Set start / Set end for the active clip part. */
@OptIn(UnstableApi::class)
@Composable
fun PreviewPanel(vm: MainViewModel, pv: PreviewState, durationSec: Double?) {
    val fx = rememberFx()
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    player = pv.player
                    useController = true
                    setControllerShowTimeoutMs(0)    // keep the time bar visible
                    setControllerHideOnTouch(false)
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                }
            },
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium),
        )

        // Live time readout
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(cs.surfaceContainerHighest)
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                TimeUtil.formatTenths(pv.posSec),
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = cs.primary,
            )
            durationSec?.let {
                Text(" / ${TimeUtil.format(it)}", style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, color = cs.onSurfaceVariant)
            }
            Spacer(Modifier.weight(1f))
            FilledIconButton(onClick = { fx.click(); pv.togglePlay() }, modifier = Modifier.size(44.dp)) {
                Crossfade(pv.playing, label = "pp") { playing ->
                    Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play")
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(-5.0 to "−5s", -1.0 to "−1s", -0.1 to "−.1", 0.1 to "+.1", 1.0 to "+1s", 5.0 to "+5s").forEach { (d, l) ->
                PButton(
                    onClick = { pv.seek((pv.posSec + d).coerceIn(0.0, durationSec ?: Double.MAX_VALUE)) },
                    kind = BtnKind.OUTLINED,
                    haptic = Haptic.TICK,
                    contentPadding = PaddingValues(horizontal = 2.dp),
                    modifier = Modifier.weight(1f),
                ) { Text(l, maxLines = 1, style = MaterialTheme.typography.labelMedium) }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PButton(onClick = { vm.setStart(pv.posSec) }, modifier = Modifier.weight(1f), icon = Icons.Rounded.FirstPage, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("Set start", maxLines = 1)
            }
            PButton(onClick = { vm.setEnd(pv.posSec) }, modifier = Modifier.weight(1f), icon = Icons.Rounded.LastPage, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("Set end", maxLines = 1)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Sets part ${vm.activeClip + 1} below · tap a part to target it",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            PButton(
                onClick = { pv.player.pause(); vm.grabFrame(pv.posSec) },
                kind = BtnKind.TEXT,
                enabled = !vm.grabbingFrame,
                icon = Icons.Rounded.PhotoCamera,
                haptic = Haptic.CLICK,
            ) { Text(if (vm.grabbingFrame) "Saving…" else "Still") }
        }
    }
}
