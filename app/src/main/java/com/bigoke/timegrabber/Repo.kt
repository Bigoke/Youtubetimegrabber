package com.bigoke.timegrabber

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.io.File

/** Download queue + history, persisted to a JSON file. Shared by UI and DownloadService. */
object Repo {
    private lateinit var file: File
    private val _jobs = MutableStateFlow<List<DownloadJob>>(emptyList())
    val jobs: StateFlow<List<DownloadJob>> = _jobs.asStateFlow()

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "jobs.json")
        val loaded = runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { Json.jobFromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        // A download that was running when the app died goes back in the queue
        _jobs.value = loaded.map {
            if (it.status == Status.RUNNING || it.status == Status.WAITING_WIFI) it.copy(status = Status.QUEUED, progress = -1f) else it
        }
        persist()
    }

    @Synchronized private fun persist() {
        runCatching {
            val arr = JSONArray()
            _jobs.value.forEach { arr.put(Json.jobToJson(it)) }
            val tmp = File(file.parentFile, "jobs.json.tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(file)
        }
    }

    @Synchronized fun add(job: DownloadJob) {
        _jobs.value = _jobs.value + job
        persist()
    }

    fun get(id: String) = _jobs.value.firstOrNull { it.id == id }

    /** [save] = write to disk (skip for frequent progress ticks). */
    @Synchronized fun update(id: String, save: Boolean = true, f: (DownloadJob) -> DownloadJob) {
        _jobs.value = _jobs.value.map { if (it.id == id) f(it) else it }
        if (save) persist()
    }

    @Synchronized fun remove(id: String) {
        _jobs.value = _jobs.value.filterNot { it.id == id }
        persist()
    }

    @Synchronized fun clearHistory() {
        _jobs.value = _jobs.value.filterNot { it.status == Status.DONE }
        persist()
    }

    fun nextPending(): DownloadJob? =
        _jobs.value.firstOrNull { it.status == Status.QUEUED || it.status == Status.WAITING_WIFI }

    fun hasPending() = nextPending() != null
}
