package com.bigoke.timegrabber

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ============================== GRAB ==============================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrabScreen(vm: MainViewModel, modifier: Modifier) {
    val fx = rememberFx()
    val meta = vm.meta
    // One player shared by the preview and the clip editors so they stay in sync
    val pv: PreviewState? = if (meta != null && vm.showPreview) rememberPreview(meta) else null

    LaunchedEffect(vm.error) { if (vm.error != null) fx.reject() }

    Column(modifier.fillMaxSize()) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Spacer(Modifier.height(2.dp))
            LinkBar(vm)

            AnimatedContent(
                targetState = when {
                    vm.loadingInfo -> 1
                    meta != null -> 2
                    else -> 0
                },
                transitionSpec = { (fadeIn(tween(260)) + scaleIn(initialScale = 0.97f)) togetherWith fadeOut(tween(160)) },
                label = "hero",
            ) { state ->
                when (state) {
                    0 -> Hero(vm)
                    1 -> LoadingCard()
                    else -> if (meta != null) VideoCard(vm, meta, pv)
                }
            }

            // ---- Clip ----
            Section(
                title = "Clip",
                icon = Icons.Rounded.ContentCut,
                subtitle = if (vm.clipMode) "${vm.clips.size} part${if (vm.clips.size > 1) "s" else ""}" else "Grab the whole video, or only a part",
                trailing = { PSwitch(vm.clipMode, { vm.clipMode = it }, enabled = vm.mode != Mode.GIF) },
            ) {
                Reveal(vm.clipMode) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val chapters = meta?.chapters.orEmpty()
                        if (chapters.isNotEmpty()) {
                            Text("Chapters", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                chapters.forEach { c ->
                                    val src = remember { MutableInteractionSource() }
                                    SuggestionChip(
                                        onClick = { fx.tick(); vm.useChapter(c); pv?.seek(c.start) },
                                        label = { Text("${TimeUtil.format(c.start)}  ${c.title}".take(42), maxLines = 1) },
                                        icon = { Icon(Icons.Rounded.Bookmark, null, Modifier.size(16.dp)) },
                                        modifier = Modifier.pressScale(src, 0.92f),
                                        interactionSource = src,
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                }
                            }
                        }
                        vm.clips.forEachIndexed { i, row -> ClipEditor(vm, i, row, pv) }
                        PButton(onClick = { vm.addClip() }, kind = BtnKind.TEXT, icon = Icons.Rounded.Add, haptic = Haptic.TICK) { Text("Add another part") }

                        Reveal(vm.clips.size > 1 && vm.mode != Mode.GIF) {
                            Column {
                                SwitchRow(
                                    "Join parts into one file", vm.join,
                                    subtitle = "Stitches all parts together, in order",
                                    icon = Icons.Rounded.CallMerge,
                                ) { vm.join = it }
                                Reveal(vm.join) {
                                    SwitchRow("Also keep the separate parts", vm.keepParts, icon = Icons.Rounded.Layers) { vm.keepParts = it }
                                }
                            }
                        }
                        SwitchRow(
                            "Precise cut", vm.precise,
                            subtitle = if (vm.precise) "Starts exactly on your time · slightly slower" else "Faster · may start a second early",
                            icon = Icons.Rounded.Timer,
                        ) { vm.precise = it }
                    }
                }
            }

            // ---- Format ----
            Section(title = "Format", icon = Icons.Rounded.Tune, subtitle = describeChoice(vm)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    vm.presets.forEach { p ->
                        val src = remember { MutableInteractionSource() }
                        AssistChip(
                            onClick = { fx.click(); p.apply(vm) },
                            label = { Text(p.name) },
                            leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp)) },
                            modifier = Modifier.pressScale(src, 0.92f),
                            interactionSource = src,
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Mode.entries.forEachIndexed { i, md ->
                        SegmentedButton(
                            selected = vm.mode == md,
                            onClick = { fx.tick(); vm.mode = md; if (md == Mode.GIF) vm.clipMode = true },
                            shape = SegmentedButtonDefaults.itemShape(i, Mode.entries.size),
                            icon = {
                                Icon(
                                    when (md) { Mode.VIDEO -> Icons.Rounded.Movie; Mode.AUDIO -> Icons.Rounded.MusicNote; Mode.GIF -> Icons.Rounded.Gif },
                                    null, Modifier.size(18.dp),
                                )
                            },
                        ) { Text(md.label, maxLines = 1) }
                    }
                }
                AnimatedContent(vm.mode, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) }, label = "mode") { md ->
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        when (md) {
                            Mode.VIDEO -> {
                                ChipFlow(VQ.entries) { q ->
                                    PChip(vm.vq == q, q.label + (vm.estimate(q = q)?.let { " · $it" } ?: ""), { vm.vq = q })
                                }
                                Hint(
                                    if ((vm.vq.height ?: 9999) <= 1080) "H.264 MP4 — plays on every phone and app."
                                    else "Above 1080p most sites only offer VP9/AV1. Plays in most apps; use VLC if your gallery won't."
                                )
                            }
                            Mode.AUDIO -> {
                                ChipFlow(AF.entries) { a ->
                                    PChip(vm.af == a, a.label + (vm.estimate(a = a)?.let { " · $it" } ?: ""), { vm.af = a })
                                }
                                SwitchRow("Title, artist & cover art", vm.embedMeta, icon = Icons.Rounded.Album) { vm.embedMeta = it }
                                if (vm.af.ext == "mp3") SwitchRow("Fade in / out", vm.fade, icon = Icons.Rounded.GraphicEq) { vm.fade = it }
                            }
                            Mode.GIF -> Hint("A 480px, 12 fps looping GIF from your clip (max 30 s). WhatsApp and most chats accept it directly.")
                        }
                    }
                }
                val count = vm.meta?.count ?: 1
                if (vm.hasPlaylist) SwitchRow(
                    if (count > 1) "Download all $count videos" else "Download whole playlist", vm.playlist,
                    subtitle = if (count > 1) "This link holds several videos" else null,
                    icon = Icons.Rounded.PlaylistPlay,
                ) { vm.playlist = it }
            }

            Reveal(vm.error != null) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                        Spacer(Modifier.width(10.dp))
                        Text(vm.error ?: "", color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        ActionBar(vm, pv)
    }
}

private fun describeChoice(vm: MainViewModel): String = when (vm.mode) {
    Mode.VIDEO -> "Video · ${vm.vq.label}"
    Mode.AUDIO -> "Audio · ${vm.af.label}"
    Mode.GIF -> "Animated GIF"
}

@Composable
private fun LinkBar(vm: MainViewModel) {
    val ctx = LocalContext.current
    val fx = rememberFx()
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Link, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            TextField(
                value = vm.url,
                onValueChange = { vm.url = it; vm.meta = null },
                placeholder = { Text("Paste a video link") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { fx.click(); vm.loadInfo() }),
            )
            Crossfade(vm.url.isEmpty(), label = "linkAction") { empty ->
                if (empty) {
                    PButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                        if (text.isNotBlank()) vm.onShared(text) else vm.toast = "Clipboard is empty"
                    }, kind = BtnKind.TONAL, icon = Icons.Rounded.ContentPaste, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Paste") }
                } else {
                    Row {
                        if (vm.meta == null && !vm.loadingInfo) PIconButton(Icons.Rounded.ArrowForward, "Load", { vm.loadInfo() }, tint = MaterialTheme.colorScheme.primary)
                        PIconButton(Icons.Rounded.Close, "Clear", { vm.clear() })
                    }
                }
            }
        }
    }
}

@Composable
private fun Hero(vm: MainViewModel) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val t = rememberInfiniteTransition(label = "hero")
    val float by t.animateFloat(-4f, 4f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "f")
    Box(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.linearGradient(listOf(cs.primaryContainer, cs.tertiaryContainer)))
            .padding(24.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.offset(y = float.dp).size(56.dp).clip(RoundedCornerShape(18.dp)).background(cs.primary),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.ContentCut, null, tint = cs.onPrimary, modifier = Modifier.size(30.dp)) }
            Text("Grab any moment.", style = MaterialTheme.typography.headlineMedium, color = cs.onPrimaryContainer)
            Text(
                "Share a video from YouTube, Instagram, X, TikTok, Facebook and 1,000+ other sites — or paste a link above. Download it whole, or cut out exactly the part you want.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onPrimaryContainer.copy(alpha = 0.8f),
            )
            Spacer(Modifier.height(4.dp))
            // Quick-open the video apps that are installed
            val fx = rememberFx()
            val installed = remember { Sites.all.filter { s -> s.pkg != null && ctx.packageManager.getLaunchIntentForPackage(s.pkg) != null } }
            if (installed.isNotEmpty()) {
                Text("Open an app, then tap Share → Vid Time Grabber", style = MaterialTheme.typography.labelMedium, color = cs.onPrimaryContainer.copy(alpha = 0.75f))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    installed.forEach { site ->
                        val src = remember { MutableInteractionSource() }
                        AssistChip(
                            onClick = { fx.click(); ctx.packageManager.getLaunchIntentForPackage(site.pkg!!)?.let { ctx.startActivity(it) } },
                            label = { Text(site.name) },
                            leadingIcon = { Icon(Icons.Rounded.OpenInNew, null, Modifier.size(16.dp)) },
                            modifier = Modifier.pressScale(src, 0.92f),
                            interactionSource = src,
                            shape = RoundedCornerShape(12.dp),
                            colors = AssistChipDefaults.assistChipColors(containerColor = cs.surface.copy(alpha = 0.6f)),
                            border = null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingCard() {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Shimmer(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            Shimmer(Modifier.fillMaxWidth(0.8f).height(18.dp))
            Shimmer(Modifier.fillMaxWidth(0.45f).height(14.dp))
        }
    }
}

@Composable
private fun VideoCard(vm: MainViewModel, m: VideoMeta, pv: PreviewState?) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.animateContentSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (vm.showPreview && pv != null) {
                PreviewPanel(vm, pv, m.durationSec)
            } else {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(Color.Black)) {
                    if (m.thumb != null) AsyncImage(m.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    m.durationSec?.let {
                        Box(
                            Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.75f)).padding(horizontal = 6.dp, vertical = 2.dp),
                        ) { Text(TimeUtil.format(it), color = Color.White, style = MaterialTheme.typography.labelMedium) }
                    }
                    if (vm.showPreview) {
                        Text(
                            "Preview isn't available for this video",
                            color = Color.White, modifier = Modifier.align(Alignment.Center),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(m.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val sub = listOfNotNull(m.uploader, m.durationSec?.let { TimeUtil.format(it) }).joinToString("  ·  ")
                    if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val site = m.site ?: Sites.nameFor(m.url)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                        if (site != null) Pill(site, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                        if (m.count > 1) Pill("${m.count} videos", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                }
                PButton(
                    onClick = { vm.showPreview = !vm.showPreview },
                    kind = BtnKind.TONAL,
                    icon = if (vm.showPreview) Icons.Rounded.VisibilityOff else Icons.Rounded.PlayArrow,
                    haptic = Haptic.TICK,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) { Text(if (vm.showPreview) "Hide" else "Preview") }
            }
        }
    }
}

@Composable
private fun ActionBar(vm: MainViewModel, pv: PreviewState?) {
    val fx = rememberFx()
    val est = vm.estimate()
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 3.dp, shadowElevation = 8.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(describeChoice(vm), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                AnimatedContent(est, label = "est") { e ->
                    Text(
                        if (e != null) "≈ $e" else if (vm.meta == null) "Load a video first" else "Size unknown",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val label = when {
                vm.mode == Mode.GIF -> "Make GIF"
                vm.clipMode && vm.join && vm.clips.size > 1 -> "Grab & join"
                vm.clipMode -> "Grab clip" + if (vm.clips.size > 1) "s" else ""
                else -> "Download"
            }
            PButton(
                onClick = { if (vm.enqueue()) { fx.confirm(); pv?.player?.pause() } },
                haptic = Haptic.HEAVY,
                icon = Icons.Rounded.Download,
                modifier = Modifier.height(52.dp),
                contentPadding = PaddingValues(horizontal = 22.dp),
            ) { AnimatedContent(label, label = "lbl") { Text(it) } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChipFlow(items: List<T>, chip: @Composable (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { chip(it) }
    }
}

@Composable
fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * One clip part. Synced both ways with the preview:
 *  - typing a valid time / dragging the slider jumps the video there
 *  - "Start = now" / "End = now" copy the video's current time in
 */
@Composable
fun ClipEditor(vm: MainViewModel, index: Int, row: ClipRow, pv: PreviewState?) {
    val fx = rememberFx()
    val duration = vm.meta?.durationSec
    val active = vm.activeClip == index
    val s = TimeUtil.parse(row.start)
    val e = TimeUtil.parse(row.end)
    val nowInside = pv != null && s != null && e != null && pv.posSec >= s && pv.posSec <= e
    val cs = MaterialTheme.colorScheme
    val borderColor by animateColorAsState(if (active) cs.primary else cs.outlineVariant, label = "b")

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = cs.surfaceContainerLowest,
        border = BorderStroke(if (active) 2.dp else 1.dp, borderColor),
        modifier = Modifier.fillMaxWidth().clickable { if (!active) fx.tick(); vm.activeClip = index },
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(if (active) cs.primary else cs.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) { Text("${index + 1}", style = MaterialTheme.typography.labelLarge, color = if (active) cs.onPrimary else cs.onSurfaceVariant) }
                Spacer(Modifier.width(10.dp))
                Text(
                    if (s != null && e != null && e > s) "Length ${TimeUtil.formatTenths(e - s)}" else "Part ${index + 1}",
                    style = MaterialTheme.typography.titleSmall,
                )
                AnimatedVisibility(nowInside, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
                    Row { Spacer(Modifier.width(8.dp)); Pill("▶ playing", cs.primaryContainer, cs.onPrimaryContainer) }
                }
                Spacer(Modifier.weight(1f))
                if (vm.clips.size > 1) PIconButton(Icons.Rounded.Close, "Remove part", { vm.removeClip(row) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = row.start,
                    onValueChange = { v ->
                        row.start = v; vm.activeClip = index
                        if (v.contains(':') || v.length >= 2) TimeUtil.parse(v)?.let { pv?.seek(it) }
                    },
                    label = { Text("From") }, placeholder = { Text("1:25") },
                    singleLine = true, modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
                OutlinedTextField(
                    value = row.end,
                    onValueChange = { v ->
                        row.end = v; vm.activeClip = index
                        if (v.contains(':') || v.length >= 2) TimeUtil.parse(v)?.let { pv?.seek(it) }
                    },
                    label = { Text("To") }, placeholder = { Text("2:10") },
                    singleLine = true, modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
            }

            if (pv != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PButton(onClick = { vm.setStart(pv.posSec, row) }, kind = BtnKind.TONAL, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("Start = ${TimeUtil.formatTenths(pv.posSec)}", maxLines = 1)
                    }
                    PButton(onClick = { vm.setEnd(pv.posSec, row) }, kind = BtnKind.TONAL, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("End = ${TimeUtil.formatTenths(pv.posSec)}", maxLines = 1)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(15, 30, 60).forEach { sec ->
                    PButton(onClick = { vm.quickLength(row, sec) }, kind = BtnKind.OUTLINED, haptic = Haptic.TICK, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("+${sec}s") }
                }
                Spacer(Modifier.weight(1f))
                if (pv != null && s != null && e != null && e > s) {
                    PButton(onClick = { vm.activeClip = index; pv.playRange(s, e) }, kind = BtnKind.TEXT, icon = Icons.Rounded.PlayArrow, haptic = Haptic.TICK) { Text("Play") }
                }
            }

            if (duration != null && duration > 1) {
                val sf = (s ?: 0.0).coerceIn(0.0, duration).toFloat()
                val ef = (e ?: duration).coerceIn(0.0, duration).toFloat()
                var lastTick by remember { mutableLongStateOf(0L) }
                RangeSlider(
                    value = minOf(sf, ef)..maxOf(sf, ef),
                    onValueChange = { r ->
                        vm.activeClip = index
                        val oldS = TimeUtil.parse(row.start) ?: 0.0
                        row.start = TimeUtil.formatTenths(r.start.toDouble())
                        row.end = TimeUtil.formatTenths(r.endInclusive.toDouble())
                        val moved = if (kotlin.math.abs(r.start - oldS) > 0.05) r.start else r.endInclusive
                        pv?.seek(moved.toDouble())
                        val now = System.currentTimeMillis()
                        if (now - lastTick > 60) { fx.tick(); lastTick = now }
                    },
                    valueRange = 0f..duration.toFloat(),
                )
                Row {
                    Text("0:00", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(TimeUtil.format(duration), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
            }
        }
    }
}

// ============================== QUEUE ==============================

@Composable
fun QueueScreen(jobs: List<DownloadJob>, modifier: Modifier) {
    val ctx = LocalContext.current
    val list = jobs.filter { it.status != Status.DONE }.reversed()
    if (list.isEmpty()) {
        Empty(modifier, Icons.Rounded.CloudDone, "All caught up", "Nothing is downloading. Share a video from any app, or paste a link on the Grab tab.")
        return
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(list, key = { it.id }) { j ->
            Surface(
                shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.animateItem(),
            ) {
                Column(Modifier.padding(14.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    JobHeader(j)
                    if (j.status == Status.RUNNING) {
                        val p by animateFloatAsState(j.progress.coerceAtLeast(0f), tween(400), label = "prog")
                        if (j.progress in 0f..1f) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                        else LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                    }
                    val statusText = when (j.status) {
                        Status.QUEUED -> "Waiting in queue"
                        Status.WAITING_WIFI -> "Waiting for Wi-Fi"
                        Status.RUNNING -> j.message
                        Status.FAILED -> j.message
                        Status.CANCELLED -> "Cancelled"
                        Status.DONE -> j.message
                    }
                    if (statusText.isNotBlank()) Text(
                        statusText, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis,
                        color = if (j.status == Status.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (j.status) {
                            Status.RUNNING, Status.QUEUED, Status.WAITING_WIFI ->
                                PButton(onClick = { DownloadService.cancel(ctx, j.id) }, kind = BtnKind.OUTLINED, icon = Icons.Rounded.Close) { Text("Cancel") }
                            Status.FAILED, Status.CANCELLED -> {
                                PButton(onClick = {
                                    Repo.update(j.id) { it.copy(status = Status.QUEUED, message = "", attempts = 0, progress = -1f) }
                                    DownloadService.start(ctx)
                                }, icon = Icons.Rounded.Refresh) { Text("Retry") }
                                PButton(onClick = { Repo.remove(j.id) }, kind = BtnKind.TEXT, icon = Icons.Rounded.Delete) { Text("Remove") }
                            }
                            else -> {}
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StatusPill(s: Status) {
    val cs = MaterialTheme.colorScheme
    when (s) {
        Status.RUNNING -> Pill("Downloading", cs.primaryContainer, cs.onPrimaryContainer)
        Status.QUEUED -> Pill("Queued", cs.secondaryContainer, cs.onSecondaryContainer)
        Status.WAITING_WIFI -> Pill("Waiting for Wi-Fi", cs.tertiaryContainer, cs.onTertiaryContainer)
        Status.FAILED -> Pill("Failed", cs.errorContainer, cs.onErrorContainer)
        Status.CANCELLED -> Pill("Cancelled", cs.surfaceContainerHighest, cs.onSurfaceVariant)
        Status.DONE -> Pill("Done", cs.primaryContainer, cs.onPrimaryContainer)
    }
}

@Composable
fun JobHeader(j: DownloadJob) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(104.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            if (j.thumb != null) AsyncImage(j.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Icon(
                when (j.opts.mode) { Mode.VIDEO -> Icons.Rounded.Movie; Mode.AUDIO -> Icons.Rounded.MusicNote; Mode.GIF -> Icons.Rounded.Gif },
                null, tint = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).size(20.dp).clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = 0.6f)).padding(2.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(j.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(describe(j.opts), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            StatusPill(j.status)
        }
    }
}

fun describe(o: DlOptions): String {
    val what = when (o.mode) {
        Mode.VIDEO -> "Video ${o.vq.label}"
        Mode.AUDIO -> o.af.label
        Mode.GIF -> "GIF"
    }
    val clips = if (o.clips.isEmpty()) "" else " · " + o.clips.joinToString(", ") { "${TimeUtil.format(it.start)}–${TimeUtil.format(it.end)}" }
    return what + clips + (if (o.join) " · joined" else "") + if (o.playlist) " · playlist" else ""
}

@Composable
fun Empty(modifier: Modifier, icon: ImageVector, title: String, text: String) {
    val t = rememberInfiniteTransition(label = "empty")
    val bob by t.animateFloat(-5f, 5f, infiniteRepeatable(tween(2000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob")
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.offset(y = bob.dp)) { IconBadge(icon, size = 72.dp) }
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

// ============================== HISTORY ==============================

@Composable
fun HistoryScreen(vm: MainViewModel, jobs: List<DownloadJob>, modifier: Modifier) {
    val ctx = LocalContext.current
    val fx = rememberFx()
    val list = jobs.filter { it.status == Status.DONE }.sortedByDescending { it.finished }
    if (list.isEmpty()) {
        Empty(modifier, Icons.Rounded.History, "No downloads yet", "Everything you grab shows up here, ready to open, share or grab again.")
        return
    }
    var confirmClear by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf<String?>(null) }
    val df = remember { SimpleDateFormat("dd/MM/yyyy  HH:mm", Locale.getDefault()) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(list, key = { it.id }) { j ->
            val open = expanded == j.id
            Surface(
                shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.animateItem().clip(MaterialTheme.shapes.large).clickable { fx.tick(); expanded = if (open) null else j.id },
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    JobHeader(j)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            df.format(Date(j.finished)) + "  ·  ${j.outputs.size} file${if (j.outputs.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        val rot by animateFloatAsState(if (open) 180f else 0f, label = "rot")
                        Icon(Icons.Rounded.ExpandMore, null, Modifier.rotate(rot), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (j.message.startsWith("Warning")) Text(j.message, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    Reveal(open) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            j.outputs.forEach { f -> FileRow(ctx, f) }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PButton(onClick = { vm.grabAgain(j) }, kind = BtnKind.TONAL, icon = Icons.Rounded.ContentCut) { Text("Grab again") }
                                PButton(onClick = { Repo.remove(j.id) }, kind = BtnKind.TEXT, icon = Icons.Rounded.Delete) { Text("Remove") }
                            }
                        }
                    }
                }
            }
        }
        item {
            PButton(onClick = { confirmClear = true }, kind = BtnKind.TEXT, icon = Icons.Rounded.DeleteSweep, modifier = Modifier.fillMaxWidth()) { Text("Clear history") }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            icon = { Icon(Icons.Rounded.DeleteSweep, null) },
            title = { Text("Clear history?") },
            text = { Text("Only the list is cleared — your downloaded files stay on the phone.") },
            confirmButton = { PButton(onClick = { Repo.clearHistory(); confirmClear = false }, kind = BtnKind.TEXT, haptic = Haptic.HEAVY) { Text("Clear") } },
            dismissButton = { PButton(onClick = { confirmClear = false }, kind = BtnKind.TEXT) { Text("Cancel") } },
        )
    }
}

@Composable
fun FileRow(ctx: Context, f: SavedFile) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            when {
                f.mime.startsWith("audio") -> Icons.Rounded.MusicNote
                f.mime.startsWith("image") -> Icons.Rounded.Image
                else -> Icons.Rounded.Movie
            }, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(10.dp))
        Text(f.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        PIconButton(Icons.Rounded.OpenInNew, "Open", {
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(f.uri), f.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { ctx.startActivity(i) }
        })
        PIconButton(Icons.Rounded.Share, "Share", {
            val i = Intent(Intent.ACTION_SEND).setType(f.mime).putExtra(Intent.EXTRA_STREAM, Uri.parse(f.uri))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { ctx.startActivity(Intent.createChooser(i, "Share")) }
        })
    }
}

// ============================== SETTINGS ==============================

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: MainViewModel, modifier: Modifier) {
    val fx = rememberFx()
    var saveTo by remember { mutableStateOf(Prefs.saveTo) }
    var wifi by remember { mutableStateOf(Prefs.wifiOnly) }
    var auto by remember { mutableStateOf(Prefs.autoUpdate) }
    val version by App.engineVersion.collectAsState()
    val status by App.engineStatus.collectAsState()
    val cs = MaterialTheme.colorScheme

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Section("Appearance", Icons.Rounded.Palette, subtitle = "${ThemeState.mode.label} · ${ThemeState.accent.label}") {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = ThemeState.mode == m,
                        onClick = { fx.tick(); ThemeState.mode = m; Prefs.themeMode = m },
                        shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                        icon = {},
                    ) { Text(m.label, maxLines = 1, style = MaterialTheme.typography.labelMedium) }
                }
            }
            Text("Accent colour", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Accent.entries.forEach { a ->
                    val sel = ThemeState.accent == a
                    val sc by animateFloatAsState(if (sel) 1.12f else 1f, spring(dampingRatio = 0.5f), label = "sw")
                    val seed = a.seed
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(66.dp)) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .scale(sc)
                                .clip(CircleShape)
                                .background(
                                    if (seed != null) Brush.linearGradient(listOf(seed, lerp(seed, Color.White, 0.35f)))
                                    else Brush.sweepGradient(listOf(Color(0xFFE5383B), Color(0xFFF2A10F), Color(0xFF2E9D5B), Color(0xFF1E88E5), Color(0xFF7C5CFF), Color(0xFFE5383B)))
                                )
                                .border(if (sel) 3.dp else 0.dp, if (sel) cs.onSurface else Color.Transparent, CircleShape)
                                .clickable { fx.click(); ThemeState.accent = a; Prefs.accent = a.name },
                            contentAlignment = Alignment.Center,
                        ) { if (sel) Icon(Icons.Rounded.Check, null, tint = Color.White) }
                        Spacer(Modifier.height(4.dp))
                        Text(a.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, color = cs.onSurfaceVariant)
                    }
                }
            }
            if (ThemeState.accent == Accent.DYNAMIC) Hint("Material You picks colours from your wallpaper.")
        }

        Section("Feedback", Icons.Rounded.Vibration) {
            SwitchRow("Vibration on touch", ThemeState.haptics, subtitle = "Subtle haptics on buttons, sliders and actions") {
                ThemeState.haptics = it; Prefs.haptics = it
                if (it) fx.confirm()
            }
        }

        Section("Downloads", Icons.Rounded.Folder) {
            Text("Save files to", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SaveTo.entries.forEachIndexed { i, s ->
                    SegmentedButton(
                        selected = saveTo == s,
                        onClick = { fx.tick(); saveTo = s; Prefs.saveTo = s },
                        shape = SegmentedButtonDefaults.itemShape(i, SaveTo.entries.size),
                    ) { Text(if (s == SaveTo.MEDIA) "Media folders" else "Downloads", maxLines = 1) }
                }
            }
            Hint(
                if (saveTo == SaveTo.MEDIA) "Videos → Movies, audio → Music, GIFs & stills → Pictures, each in a “Vid Time Grabber” folder."
                else "Everything goes to Downloads/Vid Time Grabber."
            )
            SwitchRow("Wi-Fi only", wifi, subtitle = "Queued downloads wait for Wi-Fi", icon = Icons.Rounded.Wifi) { wifi = it; Prefs.wifiOnly = it }
            val qMode = if (Prefs.mode == Mode.GIF) Mode.VIDEO else Prefs.mode
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainerHigh).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Bolt, null, tint = cs.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Quick download", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "In any app tap Share → “Quick download Vid Time Grabber”. It downloads the whole video in the background with your last choice: " +
                            (if (qMode == Mode.AUDIO) Prefs.af.label else "Video ${Prefs.vq.label}") + ".",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    )
                }
            }
        }

        SiteAccountsSection()

        Section("Download engine", Icons.Rounded.Bolt, subtitle = "yt-dlp ${version ?: "…"}") {
            if (status.isNotBlank()) Hint(status)
            SwitchRow("Update automatically", auto, subtitle = "Checks once a day", icon = Icons.Rounded.Update) { auto = it; Prefs.autoUpdate = it }
            PButton(onClick = { vm.updateEngine() }, kind = BtnKind.TONAL, icon = Icons.Rounded.Refresh) { Text("Update now") }
        }

        AboutCard()
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun AboutCard() {
    val cs = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = cs.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.size(72.dp).clip(RoundedCornerShape(22.dp)).background(Color(0xFF111111)),
                contentAlignment = Alignment.Center,
            ) {
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(110.dp))
            }
            Spacer(Modifier.height(4.dp))
            Text("Vid Time Grabber", style = MaterialTheme.typography.titleLarge)
            Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(Modifier.fillMaxWidth(0.4f), color = cs.outlineVariant)
            Spacer(Modifier.height(14.dp))
            Image(
                painterResource(R.drawable.studio_logo), "Houtenhuiz Development Studio",
                colorFilter = ColorFilter.tint(cs.onSurface), modifier = Modifier.size(44.dp),
            )
            Text("Designed & developed by", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            Text("Houtenhuiz Development Studio", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("© 2026 Houtenhuiz Development Studio. All rights reserved.", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

// ============================== SITE ACCOUNTS ==============================

@Composable
fun SiteAccountsSection() {
    val fx = rememberFx()
    var login by remember { mutableStateOf<Site?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    Section(
        "Site accounts", Icons.Rounded.AccountCircle,
        subtitle = "Sign in for private or age-restricted videos. Stays on this phone.",
    ) {
        Sites.loginSites.forEach { site ->
            val signedIn = remember(refresh, site) { Sites.isSignedIn(site) }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).padding(vertical = 2.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(site.name, style = MaterialTheme.typography.bodyLarge)
                    AnimatedContent(signedIn, label = "acct") { si ->
                        Text(
                            if (si) "Signed in" else "Not signed in",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (si) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (signedIn) {
                    PButton(onClick = { Sites.signOut(site); refresh++ }, kind = BtnKind.TEXT, haptic = Haptic.TICK) { Text("Sign out") }
                } else {
                    PButton(onClick = { login = site }, kind = BtnKind.TONAL, icon = Icons.Rounded.Login, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Sign in") }
                }
            }
        }
        Hint("Most public videos work without signing in. Your login is handled by the site itself; the app only keeps the site's cookies on this phone so downloads can use them.")
    }
    login?.let { site ->
        LoginDialog(site) {
            login = null
            refresh++
            if (Sites.isSignedIn(site)) fx.confirm()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginDialog(site: Site, onDone: () -> Unit) {
    var loading by remember { mutableStateOf(true) }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDone,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Sign in to ${site.name}", style = MaterialTheme.typography.titleMedium)
                            Text("Tap Done when you're signed in", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    navigationIcon = { PIconButton(Icons.Rounded.Close, "Close", onDone) },
                    actions = { PButton(onClick = { android.webkit.CookieManager.getInstance().flush(); onDone() }, kind = BtnKind.TEXT, haptic = Haptic.CONFIRM) { Text("Done") } },
                )
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { c ->
                        android.webkit.WebView(c).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            // Look like the phone's normal browser so sites accept the sign-in
                            settings.userAgentString = settings.userAgentString.replace("; wv", "")
                            android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : android.webkit.WebViewClient() {
                                override fun onPageFinished(view: android.webkit.WebView?, url: String?) { loading = false }
                            }
                            loadUrl(site.loginUrl!!)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
        }
    }
}
