package com.bigoke.timegrabber

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class App : Application() {
    companion object {
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val engineVersion = MutableStateFlow<String?>(null)
        val engineStatus = MutableStateFlow("")
    }

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        ThemeState.load()
        Repo.init(this)
        DownloadService.channels(this)

        appScope.launch {
            try {
                Engine.init(this@App)
                engineVersion.value = Engine.version(this@App)
                // Keep yt-dlp fresh: check at most once a day
                val day = 24 * 60 * 60 * 1000L
                if (Prefs.autoUpdate && System.currentTimeMillis() - Prefs.lastEngineCheck > day) {
                    engineStatus.value = "Checking for engine update…"
                    val r = Engine.update(this@App)
                    Prefs.lastEngineCheck = System.currentTimeMillis()
                    engineVersion.value = Engine.version(this@App)
                    engineStatus.value = if (r.contains("ALREADY", true)) "Engine is up to date" else "Engine updated"
                }
            } catch (e: Exception) {
                engineStatus.value = "Engine: ${e.message?.lines()?.firstOrNull() ?: e}"
            }
        }
    }
}
