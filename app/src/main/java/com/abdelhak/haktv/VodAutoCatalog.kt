package com.abdelhak.haktv

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

object VodAutoCatalog {
    private const val PREF_NAME = "haktv_vod_hourly_v1086"
    private const val KEY_LAST_SYNC = "last_sync_ms"
    private const val KEY_CACHE_LINES = "cache_items_v1"
    const val REFRESH_INTERVAL_MS = 60L * 60L * 1000L // 1 hour

    data class VodSource(val label: String, val url: String, val defaultGenre: String)

    // Verified legal/public free VOD & movie channel playlists (direct CDN preferred + public fallbacks)
    val PUBLIC_VOD_SOURCES = listOf(
        VodSource("iptv-org · أفلام", "https://iptv-org.github.io/iptv/categories/movies.m3u", "أفلام"),
        VodSource("iptv-org · مسلسلات", "https://iptv-org.github.io/iptv/categories/series.m3u", "مسلسلات"),
        VodSource("iptv-org · كلاسيكيات", "https://iptv-org.github.io/iptv/categories/classic.m3u", "كلاسيك"),
        VodSource("iptv-org · وثائقي", "https://iptv-org.github.io/iptv/categories/documentary.m3u", "وثائقي"),
        VodSource("iptv-org · عائلي", "https://iptv-org.github.io/iptv/categories/family.m3u", "عائلي"),
        VodSource("iptv-org · كوميديا", "https://iptv-org.github.io/iptv/categories/comedy.m3u", "كوميديا"),
        VodSource("iptv-org · أطفال", "https://iptv-org.github.io/iptv/categories/kids.m3u", "أطفال"),
        VodSource("Free-TV HD", "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8", "أفلام"),
        VodSource("Nexonic · Movies", "https://nexonic-technologies.github.io/nexonic-iptv/playlists/vod/movies.m3u", "أفلام"),
        VodSource("Nexonic · Series", "https://nexonic-technologies.github.io/nexonic-iptv/playlists/vod/series.m3u", "مسلسلات"),
        VodSource("IPTV Nexus · Movies", "https://iptv-nexus-xtream.bulutworks.workers.dev/m3u?category=movies", "أفلام")
    )

    private val SERIES_REGEX = Regex("(s\\d{1,2}\\s*e\\d{1,2}|season\\s*\\d+|episode\\s*\\d+|ep\\s*\\d+|الحلقة|الموسم)", RegexOption.IGNORE_CASE)
    private val YEAR_REGEX = Regex("\\b(19[5-9]\\d|20[0-2]\\d)\\b")
    private val CLEAN_TAGS_REGEX = Regex("(\\[[^]]*]|\\((?:1080p|720p|480p|360p|hd|fhd|uhd|4k|geo-blocked|not 24/7)[^)]*\\))", RegexOption.IGNORE_CASE)

    fun getLastSyncMs(ctx: Context): Long =
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getLong(KEY_LAST_SYNC, 0L)

    fun setLastSyncMs(ctx: Context, ms: Long) {
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putLong(KEY_LAST_SYNC, ms).apply()
    }

    fun minutesUntilNextSync(ctx: Context): Int {
        val last = getLastSyncMs(ctx)
        if (last <= 0L) return 0
        val elapsed = (System.currentTimeMillis() - last).coerceAtLeast(0L)
        val remain = (REFRESH_INTERVAL_MS - elapsed).coerceAtLeast(0L)
        return (remain / 60_000L).toInt()
    }

    fun needsHourlyRefresh(ctx: Context): Boolean {
        val last = getLastSyncMs(ctx)
        return last <= 0L || (System.currentTimeMillis() - last) >= REFRESH_INTERVAL_MS
    }

    private fun cleanTitle(raw: String): String {
        return raw
            .replace(CLEAN_TAGS_REGEX, "")
            .replace(Regex("^[\\s)\\]-]+"), "")
            .replace('_', ' ')
            .replace(Regex("\\s{2,}"), " ")
            .trim()
            .ifBlank { raw.trim() }
    }

    private fun detectGenre(name: String, group: String, fallback: String): String {
        val hay = "$name $group".lowercase()
        return when {
            SERIES_REGEX.containsMatchIn(hay) || hay.contains("series") || hay.contains("مسلسل") -> "مسلسلات"
            hay.contains("doc") || hay.contains("وثائق") || hay.contains("nature") || hay.contains("science") -> "وثائقي"
            hay.contains("kid") || hay.contains("أطفال") || hay.contains("cartoon") || hay.contains("anim") -> "أطفال"
            hay.contains("comedy") || hay.contains("كوميد") -> "كوميديا"
            hay.contains("classic") || hay.contains("كلاسيك") -> "كلاسيك"
            hay.contains("family") || hay.contains("عائلي") -> "عائلي"
            else -> fallback
        }
    }

    private fun fetchSource(src: VodSource, maxItems: Int = 45): List<MovieItem> {
        return try {
            val conn = (URL(src.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 11000
                setRequestProperty("User-Agent", "AbdelhakTV/10.8.8")
            }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return emptyList()
            }
            val items = mutableListOf<MovieItem>()
            var lastName = ""
            var lastLogo = ""
            var lastGroup = src.defaultGenre
            conn.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (rawLine in lines) {
                    if (items.size >= maxItems) break
                    val line = rawLine.trim()
                    if (line.startsWith("#EXTINF")) {
                        lastName = line.substringAfterLast(',').trim()
                        lastGroup = Regex("group-title=\"([^\"]*)\"").find(line)?.groupValues?.getOrNull(1).orEmpty().ifBlank { src.defaultGenre }
                        lastLogo = Regex("tvg-logo=\"([^\"]*)\"").find(line)?.groupValues?.getOrNull(1).orEmpty()
                    } else if (line.startsWith("http://") || line.startsWith("https://")) {
                        val pretty = cleanTitle(lastName)
                        val genre = detectGenre(lastName, lastGroup, src.defaultGenre)
                        val year = YEAR_REGEX.find(lastName)?.value ?: ""
                        val item = MovieItem(
                            id = "vod_${(pretty + line).hashCode()}",
                            title = pretty,
                            genre = genre,
                            year = year,
                            description = "",
                            posterUrl = lastLogo,
                            streamUrl = line,
                            source = "vod_auto",
                            downloads = 0
                        )
                        if (pretty.length >= 2 && SafeFilter.isMovieSafe(item)) {
                            items.add(item)
                        }
                    }
                }
            }
            conn.disconnect()
            items
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun loadCached(ctx: Context): List<MovieItem> {
        val raw = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_CACHE_LINES, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size < 6) return@mapNotNull null
            MovieItem(
                id = p[0],
                title = p[1],
                genre = p[2],
                year = p[3],
                posterUrl = p[4],
                streamUrl = p[5],
                description = p.getOrElse(6) { "" },
                source = "vod_auto",
                downloads = 0
            )
        }.filter { SafeFilter.isMovieSafe(it) }.toList()
    }

    private fun saveCache(ctx: Context, list: List<MovieItem>) {
        val encoded = list.take(260).joinToString("\n") { m ->
            listOf(m.id, m.title, m.genre, m.year, m.posterUrl, m.streamUrl, m.description)
                .joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
        }
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(KEY_CACHE_LINES, encoded).apply()
    }

    suspend fun refreshAllHourly(ctx: Context): List<MovieItem> = withContext(Dispatchers.IO) {
        val merged = PUBLIC_VOD_SOURCES.map { src -> async { fetchSource(src) } }
            .awaitAll()
            .flatten()
            .filter { SafeFilter.isMovieSafe(it) }
            .distinctBy { it.streamUrl.trim().lowercase() }
            .sortedWith(
                compareByDescending<MovieItem> { it.posterUrl.isNotBlank() }
                    .thenByDescending { it.year.toIntOrNull() ?: 0 }
                    .thenBy { it.title }
            )
        if (merged.isNotEmpty()) {
            saveCache(ctx, merged)
            setLastSyncMs(ctx, System.currentTimeMillis())
            merged
        } else {
            loadCached(ctx)
        }
    }
}
