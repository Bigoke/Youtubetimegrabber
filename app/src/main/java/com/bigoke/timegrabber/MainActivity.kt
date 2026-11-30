package com.bigoke.timegrabber

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent { AppTheme { Screen(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { vm.onShared(it) }
        }
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(ctx)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = Color(0xFFF87171))
        else -> lightColorScheme(primary = Color(0xFFDC2626))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val view = LocalView.current
    LaunchedEffect(vm.busy) { view.keepScreenOn = vm.busy }

    Scaffold(
        topBar = { TopAppBar(title = { Text("YT Time Grabber", fontWeight = FontWeight.SemiBold) }) }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---- Link ----
            OutlinedTextField(
                value = vm.url,
                onValueChange = { vm.url = it; vm.meta = null },
                label = { Text("YouTube link") },
                singleLine = true,
                enabled = !vm.busy,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                trailingIcon = {
                    if (vm.url.isNotEmpty() && !vm.busy) IconButton(onClick = { vm.url = ""; vm.meta = null }) {
                        Icon(Icons.Default.Close, "Clear")
                    }
                }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(enabled = !vm.busy, onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val text = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                    if (text.isNotBlank()) vm.onShared(text)
                }) { Text("Paste") }
                OutlinedButton(enabled = !vm.busy && vm.url.isNotBlank() && !vm.loadingInfo, onClick = { vm.loadInfo() }) {
                    Text("Load info")
                }
            }

            // ---- Video info ----
            if (vm.loadingInfo) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp)); Text("Reading video info…")
                }
            }
            vm.meta?.let { m ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(m.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        m.durationSec?.let { Text("Length ${TimeUtil.format(it)}", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }

            // ---- Format ----
            Text("Format", style = MaterialTheme.typography.titleSmall)
            Fmt.entries.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { f ->
                        FilterChip(
                            selected = vm.format == f,
                            onClick = { vm.format = f },
                            enabled = !vm.busy,
                            label = { Text(f.label) }
                        )
                    }
                }
            }

            // ---- Clip ----
            ToggleRow("Only grab part (clip)", vm.clipMode, !vm.busy) { vm.clipMode = it }
            if (vm.clipMode) {
                vm.clips.forEachIndexed { i, row ->
                    ClipEditor(i, row, vm.meta?.durationSec, enabled = !vm.busy, canRemove = vm.clips.size > 1) { vm.removeClip(row) }
                }
                TextButton(enabled = !vm.busy, onClick = { vm.addClip() }) {
                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(4.dp)); Text("Add another clip")
                }
                ToggleRow("Precise cut", vm.precise, !vm.busy) { vm.precise = it }
                Text(
                    if (vm.precise) "Starts exactly on your time. Slightly slower (re-encodes the clip edges)."
                    else "Faster, but may start a second or two early (nearest keyframe).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (vm.hasPlaylist) ToggleRow("Download whole playlist", vm.playlist, !vm.busy) { vm.playlist = it }

            // ---- Action ----
            if (!vm.busy) {
                Button(onClick = { vm.start() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text(if (vm.clipMode) "Grab clip${if (vm.clips.size > 1) "s" else ""}" else "Download")
                }
            } else {
                OutlinedButton(onClick = { vm.cancel() }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Cancel") }
            }

            if (vm.busy) {
                if (vm.progress in 0f..1f) LinearProgressIndicator(progress = { vm.progress }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (vm.status.isNotBlank()) Text(vm.status, style = MaterialTheme.typography.bodySmall)
            vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            // ---- Results ----
            vm.saved.forEach { f ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(f.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            val i = Intent(Intent.ACTION_VIEW).setDataAndType(f.uri, f.mime)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            runCatching { ctx.startActivity(i) }
                        }) { Text("Open") }
                        TextButton(onClick = {
                            val i = Intent(Intent.ACTION_SEND).setType(f.mime)
                                .putExtra(Intent.EXTRA_STREAM, f.uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            runCatching { ctx.startActivity(Intent.createChooser(i, "Share")) }
                        }) { Text("Share") }
                    }
                }
            }

            HorizontalDivider(Modifier.padding(top = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "yt-dlp ${vm.engineVersion ?: "…"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(enabled = !vm.busy && !vm.updating, onClick = { vm.updateEngine() }) {
                    Text(if (vm.updating) "Updating…" else "Update engine")
                }
            }
            Text(
                "If downloads stop working, tap Update engine — YouTube changes often.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun ToggleRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
fun ClipEditor(index: Int, row: ClipRow, duration: Double?, enabled: Boolean, canRemove: Boolean, onRemove: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Clip ${index + 1}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (canRemove) IconButton(enabled = enabled, onClick = onRemove) { Icon(Icons.Default.Close, "Remove clip") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = row.start, onValueChange = { row.start = it },
                    label = { Text("From") }, placeholder = { Text("1:25") },
                    singleLine = true, enabled = enabled, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                )
                OutlinedTextField(
                    value = row.end, onValueChange = { row.end = it },
                    label = { Text("To") }, placeholder = { Text("2:10") },
                    singleLine = true, enabled = enabled, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                )
            }
            if (duration != null && duration > 1) {
                val s = (TimeUtil.parse(row.start) ?: 0.0).coerceIn(0.0, duration).toFloat()
                val e = (TimeUtil.parse(row.end) ?: duration).coerceIn(0.0, duration).toFloat()
                RangeSlider(
                    value = minOf(s, e)..maxOf(s, e),
                    onValueChange = { r ->
                        row.start = TimeUtil.format(r.start.toDouble())
                        row.end = TimeUtil.format(r.endInclusive.toDouble())
                    },
                    valueRange = 0f..duration.toFloat(),
                    enabled = enabled
                )
                Row {
                    Text("0:00", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    Text(TimeUtil.format(duration), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
