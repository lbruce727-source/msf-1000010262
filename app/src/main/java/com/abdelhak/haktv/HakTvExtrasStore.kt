package com.abdelhak.haktv

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONArray
import org.json.JSONObject

data class WatchProgressItem(
    val id: String,
    val title: String,
    val streamUrl: String,
    val posterUrl: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedMs: Long
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

data class LivePollData(
    val question: String,
    val options: List<String>,
    val votes: List<Int>,
    val myChoice: Int = -1
)

object HakTvExtrasStore {
    private const val PREF = "haktv_extras_v1089"
    private const val KEY_CONTINUE = "continue_watching_json"
    private const val KEY_FOLDERS = "fav_folders_json"
    private const val KEY_WATCH_COUNTS = "watch_counts_json"
    private const val KEY_KIDS_MODE = "kids_mode_on"
    private const val KEY_KIDS_PIN = "kids_mode_pin"
    private const val KEY_DATA_SAVER = "auto_data_saver_on"
    private const val KEY_WORKING_ONLY = "show_working_only"
    private const val KEY_HIDDEN_CHANNELS = "remote_hidden_ids"
    private const val KEY_URL_OVERRIDES = "remote_url_overrides"
    private const val KEY_POLL = "live_poll_json"

    val DEFAULT_FOLDERS = listOf("مباريات", "الجزائر", "أطفال", "قرآن")

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    // ─── Continue Watching ────────────────────────────────────────────────
    fun getContinueWatching(ctx: Context): List<WatchProgressItem> {
        val raw = sp(ctx).getString(KEY_CONTINUE, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val pos = o.optLong("pos", 0L)
                    val dur = o.optLong("dur", 0L)
                    if (pos < 5_000L) continue
                    if (dur > 0L && pos > (dur * 0.96).toLong()) continue
                    add(
                        WatchProgressItem(
                            id = o.optString("id"),
                            title = o.optString("title"),
                            streamUrl = o.optString("url"),
                            posterUrl = o.optString("poster"),
                            positionMs = pos,
                            durationMs = dur,
                            updatedMs = o.optLong("ts", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.updatedMs }.take(20)
        }.getOrDefault(emptyList())
    }

    fun saveWatchProgress(
        ctx: Context,
        id: String,
        title: String,
        streamUrl: String,
        posterUrl: String,
        positionMs: Long,
        durationMs: Long
    ) {
        if (streamUrl.isBlank() || positionMs < 5_000L) return
        val existing = getContinueWatching(ctx).filterNot { it.id == id || it.streamUrl == streamUrl }.toMutableList()
        if (durationMs <= 0L || positionMs < (durationMs * 0.96).toLong()) {
            existing.add(
                0,
                WatchProgressItem(
                    id = id,
                    title = title,
                    streamUrl = streamUrl,
                    posterUrl = posterUrl,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    updatedMs = System.currentTimeMillis()
                )
            )
        }
        val arr = JSONArray()
        existing.take(20).forEach { it ->
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("title", it.title)
                    .put("url", it.streamUrl)
                    .put("poster", it.posterUrl)
                    .put("pos", it.positionMs)
                    .put("dur", it.durationMs)
                    .put("ts", it.updatedMs)
            )
        }
        sp(ctx).edit().putString(KEY_CONTINUE, arr.toString()).apply()
    }

    // ─── Custom Favorite Folders ──────────────────────────────────────────
    fun getFoldersMap(ctx: Context): Map<String, Set<String>> {
        val raw = sp(ctx).getString(KEY_FOLDERS, "").orEmpty()
        val result = linkedMapOf<String, Set<String>>()
        DEFAULT_FOLDERS.forEach { result[it] = emptySet() }
        if (raw.isNotBlank()) {
            runCatching {
                val obj = JSONObject(raw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val arr = obj.optJSONArray(k) ?: continue
                    val set = mutableSetOf<String>()
                    for (i in 0 until arr.length()) {
                        val v = arr.optString(i)
                        if (v.isNotBlank()) set.add(v)
                    }
                    result[k] = set
                }
            }
        }
        return result
    }

    fun toggleChannelInFolder(ctx: Context, folder: String, channelId: String): Boolean {
        val map = getFoldersMap(ctx).toMutableMap()
        val cur = map[folder]?.toMutableSet() ?: mutableSetOf()
        val added = if (channelId in cur) { cur.remove(channelId); false } else { cur.add(channelId); true }
        map[folder] = cur
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, JSONArray(v.toList())) }
        sp(ctx).edit().putString(KEY_FOLDERS, obj.toString()).apply()
        return added
    }

    // ─── Watch Counts (for auto-sorting favorites) ────────────────────────
    fun getWatchCounts(ctx: Context): Map<String, Int> {
        val raw = sp(ctx).getString(KEY_WATCH_COUNTS, "").orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val it = obj.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    put(k, obj.optInt(k, 0))
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun bumpWatchCount(ctx: Context, channelId: String) {
        if (channelId.isBlank()) return
        val map = getWatchCounts(ctx).toMutableMap()
        map[channelId] = (map[channelId] ?: 0) + 1
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        sp(ctx).edit().putString(KEY_WATCH_COUNTS, obj.toString()).apply()
    }

    // ─── Kids Mode (user-chosen PIN) ──────────────────────────────────────
    fun isKidsMode(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_KIDS_MODE, false)
    fun setKidsMode(ctx: Context, enabled: Boolean) { sp(ctx).edit().putBoolean(KEY_KIDS_MODE, enabled).apply() }
    fun getKidsPin(ctx: Context): String = sp(ctx).getString(KEY_KIDS_PIN, "1234") ?: "1234"
    fun setKidsPin(ctx: Context, pin: String) {
        val clean = pin.filter { it.isDigit() }.take(6)
        if (clean.length >= 4) sp(ctx).edit().putString(KEY_KIDS_PIN, clean).apply()
    }

    // ─── Auto Data Saver (4G/3G detection) ────────────────────────────────
    fun isAutoDataSaverEnabled(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_DATA_SAVER, true)
    fun setAutoDataSaverEnabled(ctx: Context, enabled: Boolean) { sp(ctx).edit().putBoolean(KEY_DATA_SAVER, enabled).apply() }

    fun isOnMobileData(ctx: Context): Boolean {
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(net) ?: return@runCatching false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }.getOrDefault(false)
    }

    // ─── Working Only filter ──────────────────────────────────────────────
    fun isWorkingOnly(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_WORKING_ONLY, false)
    fun setWorkingOnly(ctx: Context, enabled: Boolean) { sp(ctx).edit().putBoolean(KEY_WORKING_ONLY, enabled).apply() }

    // ─── Remote Channel Hide / URL Override (Owner control) ───────────────
    fun getHiddenChannelIds(ctx: Context): Set<String> =
        sp(ctx).getStringSet(KEY_HIDDEN_CHANNELS, emptySet())?.toSet() ?: emptySet()

    fun toggleHiddenChannel(ctx: Context, channelId: String): Boolean {
        val cur = getHiddenChannelIds(ctx).toMutableSet()
        val nowHidden = if (channelId in cur) { cur.remove(channelId); false } else { cur.add(channelId); true }
        sp(ctx).edit().putStringSet(KEY_HIDDEN_CHANNELS, cur).apply()
        return nowHidden
    }

    fun getUrlOverrides(ctx: Context): Map<String, String> {
        val raw = sp(ctx).getString(KEY_URL_OVERRIDES, "").orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val it = obj.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    put(k, obj.optString(k))
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun setUrlOverride(ctx: Context, channelId: String, newUrl: String) {
        val map = getUrlOverrides(ctx).toMutableMap()
        if (newUrl.isBlank()) map.remove(channelId) else map[channelId] = newUrl.trim()
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        sp(ctx).edit().putString(KEY_URL_OVERRIDES, obj.toString()).apply()
    }

    fun applyOverrides(ctx: Context, channels: List<TvChannel>): List<TvChannel> {
        val hidden = getHiddenChannelIds(ctx)
        val overrides = getUrlOverrides(ctx)
        if (hidden.isEmpty() && overrides.isEmpty()) return channels
        return channels.mapNotNull { ch ->
            if (ch.id in hidden) null
            else {
                val ov = overrides[ch.id]
                if (!ov.isNullOrBlank()) ch.copy(url = ov) else ch
            }
        }
    }

    // ─── Live Poll ────────────────────────────────────────────────────────
    fun getLivePoll(ctx: Context): LivePollData {
        val raw = sp(ctx).getString(KEY_POLL, "").orEmpty()
        if (raw.isBlank()) {
            return LivePollData(
                question = "ما الميزة الأهم التي تفضل تطويرها في التحديث القادم؟",
                options = listOf("مباريات اليوم وتنبيهاتها", "الأفلام والمسلسلات PRO", "قنوات القرآن والصوت بالخلفية"),
                votes = listOf(0, 0, 0),
                myChoice = -1
            )
        }
        return runCatching {
            val o = JSONObject(raw)
            val opts = mutableListOf<String>()
            val votes = mutableListOf<Int>()
            val oa = o.optJSONArray("opts") ?: JSONArray()
            val va = o.optJSONArray("votes") ?: JSONArray()
            for (i in 0 until oa.length()) {
                opts.add(oa.optString(i))
                votes.add(va.optInt(i, 0))
            }
            LivePollData(o.optString("q"), opts, votes, o.optInt("me", -1))
        }.getOrElse {
            LivePollData("استفتاء اليوم", listOf("نعم", "لا"), listOf(0, 0), -1)
        }
    }

    fun saveLivePoll(ctx: Context, poll: LivePollData) {
        val o = JSONObject()
            .put("q", poll.question)
            .put("opts", JSONArray(poll.options))
            .put("votes", JSONArray(poll.votes))
            .put("me", poll.myChoice)
        sp(ctx).edit().putString(KEY_POLL, o.toString()).apply()
    }

    fun voteInPoll(ctx: Context, index: Int): LivePollData {
        val cur = getLivePoll(ctx)
        if (index !in cur.options.indices) return cur
        val newVotes = cur.votes.toMutableList()
        if (cur.myChoice in newVotes.indices && newVotes[cur.myChoice] > 0) {
            newVotes[cur.myChoice] = newVotes[cur.myChoice] - 1
        }
        newVotes[index] = (newVotes.getOrElse(index) { 0 }) + 1
        val updated = cur.copy(votes = newVotes, myChoice = index)
        saveLivePoll(ctx, updated)
        return updated
    }

    // ─── Backup Export / Import (Favorites + Folders + Settings) ───────────
    fun exportBackupJson(ctx: Context, favorites: Set<String>): String {
        val foldersObj = JSONObject()
        getFoldersMap(ctx).forEach { (k, v) -> foldersObj.put(k, JSONArray(v.toList())) }
        return JSONObject()
            .put("app", "ABDELHAK_TV")
            .put("v", "10.8.9")
            .put("favorites", JSONArray(favorites.toList()))
            .put("folders", foldersObj)
            .put("dataSaver", isAutoDataSaverEnabled(ctx))
            .put("workingOnly", isWorkingOnly(ctx))
            .toString()
    }

    fun importBackupJson(ctx: Context, jsonStr: String): Set<String>? {
        return runCatching {
            val o = JSONObject(jsonStr.trim())
            if (o.optString("app") != "ABDELHAK_TV") return@runCatching null
            val favs = mutableSetOf<String>()
            val fa = o.optJSONArray("favorites") ?: JSONArray()
            for (i in 0 until fa.length()) {
                val id = fa.optString(i)
                if (id.isNotBlank()) favs.add(id)
            }
            val folders = o.optJSONObject("folders")
            if (folders != null) {
                sp(ctx).edit().putString(KEY_FOLDERS, folders.toString()).apply()
            }
            if (o.has("dataSaver")) setAutoDataSaverEnabled(ctx, o.optBoolean("dataSaver", true))
            if (o.has("workingOnly")) setWorkingOnly(ctx, o.optBoolean("workingOnly", false))
            favs
        }.getOrNull()
    }
}
