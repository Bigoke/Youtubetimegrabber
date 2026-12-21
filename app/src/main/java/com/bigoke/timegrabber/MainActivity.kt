package com.bigoke.timegrabber

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        // A download was interrupted (app killed) → resume the queue
        if (Repo.hasPending()) runCatching { DownloadService.start(this) }
        setContent { AppTheme { Root(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            vm.tab = 0
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { vm.onShared(it) }
        } else if (intent?.hasExtra("tab") == true) {
            vm.tab = intent.getIntExtra("tab", 0)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Root(vm: MainViewModel) {
    val ctx = LocalContext.current
    val fx = rememberFx()
    val jobs by Repo.jobs.collectAsState()
    val active = jobs.count { it.status == Status.RUNNING || it.status == Status.QUEUED || it.status == Status.WAITING_WIFI }
    val snack = remember { SnackbarHostState() }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(vm.toast) {
        vm.toast?.let { snack.showSnackbar(it); vm.toast = null }
    }
    // Buzz when a download finishes
    val doneCount = jobs.count { it.status == Status.DONE }
    var lastDone by remember { mutableIntStateOf(doneCount) }
    LaunchedEffect(doneCount) { if (doneCount > lastDone) fx.confirm(); lastDone = doneCount }

    val titles = listOf("Grab", "Queue", "History", "Settings")
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(Color(0xFF111111)),
                            contentAlignment = Alignment.Center,
                        ) { Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(52.dp)) }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Vid Time Grabber", style = MaterialTheme.typography.titleLarge)
                            AnimatedContent(titles[vm.tab], transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut()) }, label = "sub") {
                                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { SnackbarHost(snack) { Snackbar(it, shape = RoundedCornerShape(14.dp)) } },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                val items = listOf(
                    Icons.Rounded.ContentCut to "Grab",
                    Icons.Rounded.CloudDownload to "Queue",
                    Icons.Rounded.History to "History",
                    Icons.Rounded.Settings to "Settings",
                )
                items.forEachIndexed { i, (icon, label) ->
                    val sel = vm.tab == i
                    val sc by animateFloatAsState(if (sel) 1.15f else 1f, spring(dampingRatio = 0.45f, stiffness = 500f), label = "nav")
                    NavigationBarItem(
                        selected = sel,
                        onClick = { if (!sel) { fx.tick(); vm.tab = i } },
                        icon = {
                            if (i == 1 && active > 0) BadgedBox(badge = { Badge { Text("$active") } }) { Icon(icon, null, Modifier.scale(sc)) }
                            else Icon(icon, null, Modifier.scale(sc))
                        },
                        label = { Text(label) },
                    )
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        val m = Modifier.padding(pad)
        AnimatedContent(
            targetState = vm.tab,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(280)) { dir * it / 6 } + fadeIn(tween(280))) togetherWith
                    (slideOutHorizontally(tween(200)) { -dir * it / 6 } + fadeOut(tween(160)))
            },
            label = "tabs",
        ) { tab ->
            when (tab) {
                0 -> GrabScreen(vm, m)
                1 -> QueueScreen(jobs, m)
                2 -> HistoryScreen(vm, jobs, m)
                else -> SettingsScreen(vm, m)
            }
        }
    }
}
