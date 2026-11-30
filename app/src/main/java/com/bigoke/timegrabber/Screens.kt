package com.bigoke.timegrabber

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.text.DateFormat
import java.util.Date

// ============================== GRAB ==============================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrabScreen(vm: MainViewModel, modifier: Modifier) {
    val ctx = LocalContext.current
    val meta = vm.meta
    // One player shared by the preview and the clip editors so they stay in sync
    val pv: PreviewState? = if (meta != null && vm.showPreview) rememberPreview(meta) else null

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .imePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ---- Link ----
        OutlinedTextField(
            value = vm.url,
            onValueChange = { vm.url = it; vm.meta = null },
            label = { Text("YouTube link") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            trailingIcon = {
                if (vm.url.isNotEmpty()) IconButton(onClick = { vm.clear() }) { Icon(Icons.Default.Close, "Clear") }
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val text = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                if (text.isNotBlank()) vm.onShared(text)
            }) { Text("Paste") }
            OutlinedButton(enabled = vm.url.isNotBlank() && !vm.loadingInfo, onClick = { vm.loadInfo() }) { Text("Load") }
        }

        if (vm.loadingInfo) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp)); Text("Reading video info…")
            }
        }

        // ---- Info ----
        meta?.let { m ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (m.thumb != null && !vm.showPreview) {
                        AsyncImage(
                            model = m.thumb, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)),
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(m.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val sub = listOfNotNull(m.uploader, m.durationSec?.let { TimeUtil.format(it) }).joinToString(" · ")
                        if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // ---- Preview ----
            ToggleRow("Preview & pick times", vm.showPreview) { vm.showPreview = it }
            if (vm.showPreview) {
                if (pv != null) PreviewPanel(vm, pv, m.durationSec)
                else Hint("Preview isn't available for this video — type the times below instead.")
            }
        }

        // ---- Clips (directly under the preview) ----
        ToggleRow("Only grab part (clip)", vm.clipMode, enabled = vm.mode != Mode.GIF) { vm.clipMode = it }
        if (vm.clipMode) {
            val chapters = meta?.chapters.orEmpty()
            if (chapters.isNotEmpty()) {
                Text("Chapters — tap to grab", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    chapters.forEach { c ->
                        SuggestionChip(
                            onClick = { vm.useChapter(c); pv?.seek(c.start) },
                            label = { Text("${TimeUtil.format(c.start)} ${c.title}".take(40)) },
                        )
                    }
                }
            }
            vm.clips.forEachIndexed { i, row -> ClipEditor(vm, i, row, pv) }
            TextButton(onClick = { vm.addClip() }) {
                Icon(Icons.Default.Add, null); Spacer(Modifier.width(4.dp)); Text("Add another clip")
            }
            ToggleRow("Precise cut", vm.precise) { vm.precise = it }
            Hint(
                if (vm.precise) "Starts exactly on your time. Slightly slower."
                else "Faster, but may start a second or two early (nearest keyframe)."
            )
        }

        HorizontalDivider()

        // ---- Presets ----
        Text("Presets", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            vm.presets.forEach { p -> AssistChip(onClick = { p.apply(vm) }, label = { Text(p.name) }) }
        }

        // ---- Mode ----
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            Mode.entries.forEachIndexed { i, md ->
                SegmentedButton(
                    selected = vm.mode == md,
                    onClick = { vm.mode = md; if (md == Mode.GIF) vm.clipMode = true },
                    shape = SegmentedButtonDefaults.itemShape(i, Mode.entries.size),
                ) { Text(md.label) }
            }
        }

        // ---- Quality ----
        when (vm.mode) {
            Mode.VIDEO -> {
                Text("Quality", style = MaterialTheme.typography.titleSmall)
                ChipGrid(VQ.entries, selected = vm.vq, label = { q -> q.label + (vm.estimate(q = q)?.let { " · $it" } ?: "") }) { vm.vq = it }
                Hint(
                    if ((vm.vq.height ?: 9999) <= 1080) "H.264 MP4 — plays on every phone and app."
                    else "Above 1080p YouTube only offers VP9/AV1. Plays in most apps; use VLC if your gallery won't."
                )
            }
            Mode.AUDIO -> {
                Text("Audio format", style = MaterialTheme.typography.titleSmall)
                ChipGrid(AF.entries, selected = vm.af, label = { a -> a.label + (vm.estimate(a = a)?.let { " · $it" } ?: "") }) { vm.af = it }
                ToggleRow("Add title, artist & cover art", vm.embedMeta) { vm.embedMeta = it }
                if (vm.af.ext == "mp3") ToggleRow("Fade in / out", vm.fade) { vm.fade = it }
            }
            Mode.GIF -> Hint("Makes a 480px, 12 fps looping GIF from your clip (max 30 s). WhatsApp & most chats accept it directly.")
        }

        if (vm.hasPlaylist) ToggleRow("Download whole playlist", vm.playlist) { vm.playlist = it }

        // ---- Action ----
        val est = vm.estimate()
        Button(onClick = { if (vm.enqueue()) pv?.player?.pause() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            val what = when {
                vm.mode == Mode.GIF -> "Make GIF"
                vm.clipMode -> "Grab clip" + if (vm.clips.size > 1) "s" else ""
                else -> "Download"
            }
            Text(what + (est?.let { "  ·  ~$it" } ?: ""))
        }
        vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun <T> ChipGrid(items: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { item ->
                    FilterChip(selected = item == selected, onClick = { onSelect(item) }, label = { Text(label(item), maxLines = 1) })
                }
            }
        }
    }
}

@Composable
fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun ToggleRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/**
 * One clip. Synced both ways with the preview:
 *  - typing a valid time / dragging the slider jumps the video there
 *  - "Start = now" / "End = now" copy the video's current time in
 */
@Composable
fun ClipEditor(vm: MainViewModel, index: Int, row: ClipRow, pv: PreviewState?) {
    val duration = vm.meta?.durationSec
    val active = vm.activeClip == index
    val s = TimeUtil.parse(row.start)
    val e = TimeUtil.parse(row.end)
    val nowInside = pv != null && s != null && e != null && pv.posSec >= s && pv.posSec <= e

    OutlinedCard(
        Modifier.fillMaxWidth().clickable { vm.activeClip = index },
        border = if (active) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else CardDefaults.outlinedCardBorder(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Clip ${index + 1}", style = MaterialTheme.typography.titleSmall)
                if (s != null && e != null && e > s) {
                    Text("  ·  length ${TimeUtil.formatTenths(e - s)}", style = MaterialTheme.typography.labelMedium)
                }
                if (nowInside) {
                    Text("  ·  ▶ playing", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.weight(1f))
                if (vm.clips.size > 1) IconButton(onClick = { vm.removeClip(row) }) { Icon(Icons.Default.Close, "Remove clip") }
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
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
            }

            if (pv != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = { vm.setStart(pv.posSec, row) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("Start = ${TimeUtil.formatTenths(pv.posSec)}", maxLines = 1, style = MaterialTheme.typography.labelLarge)
                    }
                    FilledTonalButton(onClick = { vm.setEnd(pv.posSec, row) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("End = ${TimeUtil.formatTenths(pv.posSec)}", maxLines = 1, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(15, 30, 60).forEach { sec ->
                    OutlinedButton(onClick = { vm.quickLength(row, sec) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("+${sec}s") }
                }
                Spacer(Modifier.weight(1f))
                if (pv != null && s != null && e != null && e > s) {
                    TextButton(onClick = { vm.activeClip = index; pv.playRange(s, e) }) { Text("▶ Play clip") }
                }
            }

            if (duration != null && duration > 1) {
                val sf = (s ?: 0.0).coerceIn(0.0, duration).toFloat()
                val ef = (e ?: duration).coerceIn(0.0, duration).toFloat()
                RangeSlider(
                    value = minOf(sf, ef)..maxOf(sf, ef),
                    onValueChange = { r ->
                        vm.activeClip = index
                        val oldS = TimeUtil.parse(row.start) ?: 0.0
                        row.start = TimeUtil.formatTenths(r.start.toDouble())
                        row.end = TimeUtil.formatTenths(r.endInclusive.toDouble())
                        // jump the video to whichever handle moved
                        val moved = if (kotlin.math.abs(r.start - oldS) > 0.05) r.start else r.endInclusive
                        pv?.seek(moved.toDouble())
                    },
                    valueRange = 0f..duration.toFloat(),
                )
                Row {
                    Text("0:00", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    Text(TimeUtil.format(duration), style = MaterialTheme.typography.labelSmall)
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
        Empty(modifier, "Nothing in the queue.\nShare a video from YouTube or paste a link on the Grab tab.")
        return
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.id }) { j ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    JobHeader(j)
                    when (j.status) {
                        Status.RUNNING -> {
                            if (j.progress in 0f..1f) LinearProgressIndicator(progress = { j.progress }, Modifier.fillMaxWidth())
                            else LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        else -> {}
                    }
                    val statusText = when (j.status) {
                        Status.QUEUED -> "Waiting in queue"
                        Status.WAITING_WIFI -> "Waiting for Wi-Fi"
                        Status.RUNNING -> j.message
                        Status.FAILED -> "Failed: ${j.message}"
                        Status.CANCELLED -> "Cancelled"
                        Status.DONE -> j.message
                    }
                    Text(
                        statusText, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis,
                        color = if (j.status == Status.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (j.status) {
                            Status.RUNNING, Status.QUEUED, Status.WAITING_WIFI ->
                                OutlinedButton(onClick = { DownloadService.cancel(ctx, j.id) }) { Text("Cancel") }
                            Status.FAILED, Status.CANCELLED -> {
                                Button(onClick = {
                                    Repo.update(j.id) { it.copy(status = Status.QUEUED, message = "", attempts = 0, progress = -1f) }
                                    DownloadService.start(ctx)
                                }) { Text("Retry") }
                                OutlinedButton(onClick = { Repo.remove(j.id) }) { Text("Remove") }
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
fun JobHeader(j: DownloadJob) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (j.thumb != null) {
            AsyncImage(
                model = j.thumb, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.width(88.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)),
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(j.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(describe(j.opts), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    return what + clips + if (o.playlist) " · playlist" else ""
}

@Composable
fun Empty(modifier: Modifier, text: String) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ============================== HISTORY ==============================

@Composable
fun HistoryScreen(vm: MainViewModel, jobs: List<DownloadJob>, modifier: Modifier) {
    val ctx = LocalContext.current
    val list = jobs.filter { it.status == Status.DONE }.sortedByDescending { it.finished }
    if (list.isEmpty()) {
        Empty(modifier, "Finished downloads will show up here.")
        return
    }
    var confirmClear by remember { mutableStateOf(false) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.id }) { j ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    JobHeader(j)
                    Text(
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(j.finished)) +
                            if (j.message.startsWith("Warning")) "  ·  ${j.message}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (j.message.startsWith("Warning")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    j.outputs.forEach { f -> FileRow(ctx, f) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { vm.grabAgain(j) }) { Text("Grab another clip") }
                        TextButton(onClick = { Repo.remove(j.id) }) { Text("Remove") }
                    }
                }
            }
        }
        item {
            TextButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth()) { Text("Clear history") }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear history?") },
            text = { Text("Only the list is cleared — your downloaded files stay on the phone.") },
            confirmButton = { TextButton(onClick = { Repo.clearHistory(); confirmClear = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun FileRow(ctx: Context, f: SavedFile) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(f.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = {
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(f.uri), f.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { ctx.startActivity(i) }
        }) { Text("Open") }
        TextButton(onClick = {
            val i = Intent(Intent.ACTION_SEND).setType(f.mime).putExtra(Intent.EXTRA_STREAM, Uri.parse(f.uri))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { ctx.startActivity(Intent.createChooser(i, "Share")) }
        }) { Text("Share") }
    }
}

// ============================== SETTINGS ==============================

@Composable
fun SettingsScreen(vm: MainViewModel, modifier: Modifier) {
    var saveTo by remember { mutableStateOf(Prefs.saveTo) }
    var wifi by remember { mutableStateOf(Prefs.wifiOnly) }
    var auto by remember { mutableStateOf(Prefs.autoUpdate) }
    val version by App.engineVersion.collectAsState()
    val status by App.engineStatus.collectAsState()

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Save files to", style = MaterialTheme.typography.titleSmall)
        SaveTo.entries.forEach { s ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = saveTo == s, onClick = { saveTo = s; Prefs.saveTo = s }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = saveTo == s, onClick = { saveTo = s; Prefs.saveTo = s })
                Text(s.label)
            }
        }
        Hint("Media folders: videos → Movies, audio → Music, GIFs & stills → Pictures (each in a “YT Time Grabber” folder), so they show in your gallery and music player.")

        HorizontalDivider()
        ToggleRow("Download on Wi-Fi only", wifi) { wifi = it; Prefs.wifiOnly = it }
        Hint("Queued downloads wait until you're on Wi-Fi.")

        HorizontalDivider()
        Text("Download engine (yt-dlp)", style = MaterialTheme.typography.titleSmall)
        Text("Version ${version ?: "…"}", style = MaterialTheme.typography.bodyMedium)
        if (status.isNotBlank()) Hint(status)
        ToggleRow("Update automatically (daily)", auto) { auto = it; Prefs.autoUpdate = it }
        OutlinedButton(onClick = { vm.updateEngine() }) { Text("Update now") }
        Hint("YouTube changes often. If downloads fail, update the engine first.")

        HorizontalDivider()
        Hint("YT Time Grabber ${BuildConfig.VERSION_NAME} · for personal use")
    }
}
