package com.abdelhak.haktv

import android.content.Context
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class StreamHeaders(
    val userAgent: String = "",
    val referer: String = ""
)

/**
 * Lightweight sidecar registry that preserves #EXTVLCOPT headers (User-Agent, Referer)
 * from M3U playlists without breaking existing TvChannel JSON serialization.
 */
object StreamHeaderRegistry {
    private const val PREF = "haktv_stream_headers_v1131"
    private const val KEY_MAP = "headers_json"
    private const val MAX_ENTRIES = 1200

    private val map = ConcurrentHashMap<String, StreamHeaders>()

    @Volatile
    private var loaded = false

    fun put(url: String, userAgent: String, referer: String) {
        val cleanUrl = url.trim()
        val ua = userAgent.trim()
        val ref = referer.trim()
        if (cleanUrl.isBlank() || (ua.isBlank() && ref.isBlank())) return
        map[cleanUrl] = StreamHeaders(userAgent = ua, referer = ref)
    }

    fun get(url: String): StreamHeaders? = map[url.trim()]

    fun loadFromPrefs(ctx: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_MAP, "") ?: ""
            if (raw.isBlank()) return
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optJSONObject(k) ?: continue
                val ua = v.optString("ua", "")
                val ref = v.optString("ref", "")
                if (ua.isNotBlank() || ref.isNotBlank()) {
                    map[k] = StreamHeaders(ua, ref)
                }
            }
        }
    }

    fun saveToPrefs(ctx: Context) {
        runCatching {
            val obj = JSONObject()
            var count = 0
            for ((k, v) in map.entries) {
                if (count >= MAX_ENTRIES) break
                val item = JSONObject()
                if (v.userAgent.isNotBlank()) item.put("ua", v.userAgent)
                if (v.referer.isNotBlank()) item.put("ref", v.referer)
                obj.put(k, item)
                count++
            }
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_MAP, obj.toString())
                .apply()
        }
    }
}
