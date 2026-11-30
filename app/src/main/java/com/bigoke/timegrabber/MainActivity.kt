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
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
fun Root(vm: MainViewModel) {
    val ctx = LocalContext.current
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

    val titles = listOf("YT Time Grabber", "Queue", "History", "Settings")
    Scaffold(
        topBar = { TopAppBar(title = { Text(titles[vm.tab], fontWeight = FontWeight.SemiBold) }) },
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(vm.tab == 0, { vm.tab = 0 }, { Icon(Icons.Default.Home, null) }, label = { Text("Grab") })
                NavigationBarItem(vm.tab == 1, { vm.tab = 1 }, {
                    BadgedBox(badge = { if (active > 0) Badge { Text("$active") } }) { Icon(Icons.Default.List, null) }
                }, label = { Text("Queue") })
                NavigationBarItem(vm.tab == 2, { vm.tab = 2 }, { Icon(Icons.Default.DateRange, null) }, label = { Text("History") })
                NavigationBarItem(vm.tab == 3, { vm.tab = 3 }, { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
            }
        },
    ) { pad ->
        val m = Modifier.padding(pad)
        when (vm.tab) {
            0 -> GrabScreen(vm, m)
            1 -> QueueScreen(jobs, m)
            2 -> HistoryScreen(vm, jobs, m)
            else -> SettingsScreen(vm, m)
        }
    }
}
