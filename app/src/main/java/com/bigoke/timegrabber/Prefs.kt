package com.bigoke.timegrabber

import android.content.Context
import android.content.SharedPreferences

/** Settings + "remember my last choices". */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) { sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE) }

    var saveTo: SaveTo
        get() = runCatching { SaveTo.valueOf(sp.getString("saveTo", SaveTo.MEDIA.name)!!) }.getOrDefault(SaveTo.MEDIA)
        set(v) = sp.edit().putString("saveTo", v.name).apply()

    var wifiOnly: Boolean
        get() = sp.getBoolean("wifiOnly", false)
        set(v) = sp.edit().putBoolean("wifiOnly", v).apply()

    var autoUpdate: Boolean
        get() = sp.getBoolean("autoUpdate", true)
        set(v) = sp.edit().putBoolean("autoUpdate", v).apply()

    var haptics: Boolean
        get() = sp.getBoolean("haptics", true)
        set(v) = sp.edit().putBoolean("haptics", v).apply()

    var themeMode: ThemeMode
        get() = runCatching { ThemeMode.valueOf(sp.getString("themeMode", ThemeMode.SYSTEM.name)!!) }.getOrDefault(ThemeMode.SYSTEM)
        set(v) = sp.edit().putString("themeMode", v.name).apply()

    var accent: String
        get() = sp.getString("accent", "DYNAMIC")!!
        set(v) = sp.edit().putString("accent", v).apply()

    var join: Boolean
        get() = sp.getBoolean("join", false)
        set(v) = sp.edit().putBoolean("join", v).apply()

    var lastEngineCheck: Long
        get() = sp.getLong("lastEngineCheck", 0)
        set(v) = sp.edit().putLong("lastEngineCheck", v).apply()

    // last-used choices
    var mode: Mode
        get() = runCatching { Mode.valueOf(sp.getString("mode", Mode.VIDEO.name)!!) }.getOrDefault(Mode.VIDEO)
        set(v) = sp.edit().putString("mode", v.name).apply()
    var vq: VQ
        get() = runCatching { VQ.valueOf(sp.getString("vq", VQ.P1080.name)!!) }.getOrDefault(VQ.P1080)
        set(v) = sp.edit().putString("vq", v.name).apply()
    var af: AF
        get() = runCatching { AF.valueOf(sp.getString("af", AF.MP3_320.name)!!) }.getOrDefault(AF.MP3_320)
        set(v) = sp.edit().putString("af", v.name).apply()
    var precise: Boolean
        get() = sp.getBoolean("precise", true)
        set(v) = sp.edit().putBoolean("precise", v).apply()
    var embedMeta: Boolean
        get() = sp.getBoolean("embedMeta", true)
        set(v) = sp.edit().putBoolean("embedMeta", v).apply()
}
