package com.bigoke.timegrabber

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import java.io.File

/**
 * Popular video sites. yt-dlp supports 1,000+ sites; these get quick-open buttons and an
 * optional sign-in (cookies) for content that needs an account, e.g. some Instagram posts.
 */
data class Site(
    val name: String,
    val pkg: String?,                  // Android app to open from the Grab screen
    val loginUrl: String?,             // null = no sign-in offered
    val domains: List<String>,         // cookie domains
    val sessionCookie: String?,        // cookie that proves you're signed in
)

object Sites {
    val all = listOf(
        Site("YouTube", "com.google.android.youtube", null, listOf("youtube.com"), null),
        Site("Instagram", "com.instagram.android", "https://www.instagram.com/accounts/login/", listOf("instagram.com"), "sessionid"),
        Site("X / Twitter", "com.twitter.android", "https://x.com/i/flow/login", listOf("x.com", "twitter.com"), "auth_token"),
        Site("Facebook", "com.facebook.katana", "https://m.facebook.com/login/", listOf("facebook.com"), "c_user"),
        Site("TikTok", "com.zhiliaoapp.musically", "https://www.tiktok.com/login", listOf("tiktok.com"), "sessionid"),
        Site("Reddit", "com.reddit.frontpage", "https://www.reddit.com/login/", listOf("reddit.com"), "reddit_session"),
        Site("Vimeo", "com.vimeo.android.videoapp", null, listOf("vimeo.com"), null),
    )

    val loginSites get() = all.filter { it.loginUrl != null }

    /** Friendly name for a link's site, e.g. "Instagram". */
    fun nameFor(url: String): String? {
        val host = runCatching { Uri.parse(url).host }.getOrNull()?.lowercase() ?: return null
        all.firstOrNull { s -> s.domains.any { host == it || host.endsWith(".$it") } }?.let { return it.name }
        if (host.endsWith("youtu.be")) return "YouTube"
        return host.removePrefix("www.").removePrefix("m.")
    }

    private fun cookieString(domain: String): String? {
        val cm = CookieManager.getInstance()
        return listOf("https://www.$domain", "https://$domain", "https://m.$domain")
            .mapNotNull { runCatching { cm.getCookie(it) }.getOrNull() }
            .firstOrNull { it.isNotBlank() }
    }

    fun isSignedIn(site: Site): Boolean {
        val name = site.sessionCookie ?: return false
        return site.domains.any { d -> cookieString(d)?.split(';')?.any { it.trim().startsWith("$name=") } == true }
    }

    fun signOut(site: Site) {
        val cm = CookieManager.getInstance()
        site.domains.forEach { d ->
            cookieString(d)?.split(';')?.map { it.trim().substringBefore('=') }?.filter { it.isNotBlank() }?.forEach { n ->
                listOf(".$d", "www.$d", d).forEach { host ->
                    cm.setCookie("https://$host", "$n=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Domain=$host; Path=/")
                }
            }
        }
        cm.flush()
    }

    /**
     * Writes the cookies from in-app sign-ins as a Netscape cookies.txt for yt-dlp.
     * Returns null when the user isn't signed in anywhere relevant. Cookies never leave the phone.
     */
    fun cookieFile(ctx: Context, url: String): File? {
        val host = runCatching { Uri.parse(url).host }.getOrNull()?.lowercase()?.removePrefix("www.")?.removePrefix("m.")
        val domains = (all.flatMap { it.domains } + listOfNotNull(host)).distinct()
        val lines = StringBuilder("# Netscape HTTP Cookie File\n")
        var count = 0
        val expiry = System.currentTimeMillis() / 1000 + 365L * 24 * 3600
        for (d in domains) {
            val raw = runCatching { cookieString(d) }.getOrNull() ?: continue
            raw.split(';').forEach { part ->
                val kv = part.trim()
                val eq = kv.indexOf('=')
                if (eq <= 0) return@forEach
                val name = kv.substring(0, eq)
                val value = kv.substring(eq + 1)
                lines.append(".$d\tTRUE\t/\tTRUE\t$expiry\t$name\t$value\n")
                count++
            }
        }
        if (count == 0) return null
        return File(ctx.filesDir, "cookies.txt").apply { writeText(lines.toString()) }
    }

    /** Adds a plain-language hint to common yt-dlp errors. */
    fun explain(msg: String): String {
        val m = msg.lowercase()
        return when {
            "login" in m || "log in" in m || "sign in" in m || "cookies" in m || "private" in m || "rate-limit" in m ->
                "$msg\nTip: sign in to this site under Settings → Site accounts, then try again."
            "unsupported url" in m -> "This site isn't supported, or the link doesn't point to a video."
            "no video formats" in m || "there is no video" in m -> "No video found at this link (it may be a photo-only post)."
            else -> msg
        }
    }
}
