package com.abdelhak.haktv

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class SharedPlaylistConfig(
    val enabled: Boolean = false,
    val label: String = "باقة مميزة",
    val m3uUrl: String = "",
    val expiresAtMs: Long = 0L, // 0L = always on until turned off manually
    val updatedAtMs: Long = 0L
) {
    fun isCurrentlyActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!enabled || m3uUrl.isBlank()) return false
        return expiresAtMs == 0L || nowMs < expiresAtMs
    }

    fun remainingLabel(nowMs: Long = System.currentTimeMillis()): String {
        if (!enabled || m3uUrl.isBlank()) return "موقوف ⛔"
        if (expiresAtMs == 0L) return "مفعّل (دائم) 🟢"
        val diff = expiresAtMs - nowMs
        if (diff <= 0L) return "انتهى المؤقّت ⏳"
        val totalMin = diff / 60_000L
        val h = totalMin / 60L
        val m = totalMin % 60L
        return if (h > 0L) "مفعّل · متبقي ${h}س ${m}د 🟢" else "مفعّل · متبقي ${m}د 🟢"
    }
}

object SharedPlaylistManager {
    private const val PREF = "haktv_owner_shared_v1093"
    private const val KEY_ENABLED = "shared_enabled"
    private const val KEY_LABEL = "shared_label"
    private const val KEY_URL = "shared_m3u_url"
    private const val KEY_EXPIRES = "shared_expires_ms"
    private const val KEY_UPDATED = "shared_updated_ms"

    const val SOURCE_ID = "owner_shared"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun loadConfig(ctx: Context): SharedPlaylistConfig {
        val p = sp(ctx)
        return SharedPlaylistConfig(
            enabled = p.getBoolean(KEY_ENABLED, false),
            label = p.getString(KEY_LABEL, "باقة مميزة").orEmpty().ifBlank { "باقة مميزة" },
            m3uUrl = p.getString(KEY_URL, "").orEmpty(),
            expiresAtMs = p.getLong(KEY_EXPIRES, 0L),
            updatedAtMs = p.getLong(KEY_UPDATED, 0L)
        )
    }

    fun saveConfig(ctx: Context, cfg: SharedPlaylistConfig) {
        sp(ctx).edit()
            .putBoolean(KEY_ENABLED, cfg.enabled)
            .putString(KEY_LABEL, cfg.label.trim().ifBlank { "باقة مميزة" })
            .putString(KEY_URL, cfg.m3uUrl.trim())
            .putLong(KEY_EXPIRES, cfg.expiresAtMs)
            .putLong(KEY_UPDATED, System.currentTimeMillis())
            .apply()
    }

    /**
     * Fetches the owner-managed shared playlist without exposing its URL or credentials in viewer UI.
     */
    suspend fun fetchSharedChannelsIfActive(ctx: Context): List<TvChannel> = withContext(Dispatchers.IO) {
        val cfg = loadConfig(ctx)
        if (!cfg.isCurrentlyActive()) return@withContext emptyList()
        val cleanUrl = cfg.m3uUrl.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) return@withContext emptyList()

        return@withContext runCatching {
            val conn = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 9000
                readTimeout = 14000
                setRequestProperty("User-Agent", "AbdelhakTV-Shared/10.9.3")
            }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return@runCatching emptyList()
            }
            val out = mutableListOf<TvChannel>()
            var lastName = ""
            var lastLogo = ""
            var lastGroup = cfg.label
            conn.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (raw in lines) {
                    if (out.size >= 800) break
                    val line = raw.trim()
                    if (line.startsWith("#EXTINF")) {
                        lastName = line.substringAfterLast(',').trim()
                        lastGroup = Regex("group-title=\"([^\"]*)\"").find(line)?.groupValues?.getOrNull(1).orEmpty().ifBlank { cfg.label }
                        lastLogo = Regex("tvg-logo=\"([^\"]*)\"").find(line)?.groupValues?.getOrNull(1).orEmpty()
                    } else if (line.startsWith("http://") || line.startsWith("https://")) {
                        if (lastName.isNotBlank() && !SafeFilter.isBlocked(lastName, lastGroup, line)) {
                            out.add(
                                TvChannel(
                                    id = "sh_${(lastName + line).hashCode()}",
                                    name = lastName,
                                    url = line,
                                    group = lastGroup,
                                    country = "⭐ ${cfg.label}",
                                    logoUrl = lastLogo,
                                    sourceId = SOURCE_ID,
                                    isOnline = true
                                )
                            )
                        }
                        lastName = ""
                    }
                }
            }
            conn.disconnect()
            out
        }.getOrDefault(emptyList())
    }
}
