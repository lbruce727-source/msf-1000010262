package com.abdelhak.haktv

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class XtreamAccount(
    val id: String = UUID.randomUUID().toString().take(8),
    val label: String = "حساب Xtream",
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val enabled: Boolean = true,
    val status: String = "",
    val createdAtSec: Long = 0L,
    val expDateSec: Long = 0L,
    val isTrial: Boolean? = null,
    val activeCons: Int = 0,
    val maxCons: Int = 0,
    val formats: String = "",
    val timezone: String = "",
    val lastCheckedMs: Long = 0L
) {
    fun formatDate(sec: Long): String {
        if (sec <= 0L) return "غير محدد"
        return runCatching {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("Africa/Algiers")
            sdf.format(Date(sec * 1000L))
        }.getOrDefault("غير محدد")
    }

    fun daysRemaining(): Int? {
        if (expDateSec <= 0L) return null
        val diffMs = (expDateSec * 1000L) - System.currentTimeMillis()
        return (diffMs / 86_400_000L).toInt()
    }

    fun typeLabel(): String = when (isTrial) {
        true -> "تجريبي / مجاني"
        false -> "مدفوع / رسمي"
        null -> "غير معروف"
    }

    fun statusBadge(): Pair<String, Boolean> {
        val st = status.trim().lowercase()
        val days = daysRemaining()
        return when {
            st == "expired" || (days != null && days < 0) -> "منتهي 🔴" to false
            st == "banned" || st == "disabled" -> "موقوف ⛔" to false
            st == "active" && isTrial == true -> "نشط (تجريبي) 🟡" to true
            st == "active" -> "نشط 🟢" to true
            st.isBlank() -> "لم يُفحص بعد" to true
            else -> status to true
        }
    }
}

object XtreamAccountsManager {
    private const val PREF = "haktv_xtream_multi_v1090"
    private const val KEY_ACCOUNTS = "accounts_json"
    private const val KEY_VOD_CACHE = "vod_library_cache_v1"

    fun loadLibraryCache(ctx: Context): List<MovieItem> {
        val raw = sp(ctx).getString(KEY_VOD_CACHE, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val m = MovieItem(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        genre = o.optString("genre"),
                        year = o.optString("year"),
                        description = o.optString("desc"),
                        posterUrl = o.optString("poster"),
                        streamUrl = o.optString("url"),
                        source = "xtream",
                        downloads = o.optInt("dl", 100000),
                        rating = o.optString("rating"),
                        isSeries = o.optBoolean("ser", false)
                    )
                    if (m.id.isNotBlank() && m.title.isNotBlank() && SafeFilter.isMovieSafe(m)) add(m)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveLibraryCache(ctx: Context, items: List<MovieItem>) {
        runCatching {
            val arr = JSONArray()
            items.take(550).forEach { m ->
                arr.put(
                    JSONObject()
                        .put("id", m.id)
                        .put("title", m.title)
                        .put("genre", m.genre)
                        .put("year", m.year)
                        .put("desc", m.description)
                        .put("poster", m.posterUrl)
                        .put("url", m.streamUrl)
                        .put("dl", m.downloads)
                        .put("rating", m.rating)
                        .put("ser", m.isSeries)
                )
            }
            sp(ctx).edit().putString(KEY_VOD_CACHE, arr.toString()).apply()
        }
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun loadAccounts(ctx: Context): List<XtreamAccount> {
        val raw = sp(ctx).getString(KEY_ACCOUNTS, "").orEmpty()
        val list = mutableListOf<XtreamAccount>()
        if (raw.isNotBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val isTrialVal = if (o.isNull("isTrial")) null else o.optBoolean("isTrial")
                    list.add(
                        XtreamAccount(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString().take(8) },
                            label = o.optString("label", "حساب Xtream"),
                            serverUrl = o.optString("serverUrl"),
                            username = o.optString("username"),
                            password = o.optString("password"),
                            enabled = o.optBoolean("enabled", true),
                            status = o.optString("status"),
                            createdAtSec = o.optLong("createdAtSec", 0L),
                            expDateSec = o.optLong("expDateSec", 0L),
                            isTrial = isTrialVal,
                            activeCons = o.optInt("activeCons", 0),
                            maxCons = o.optInt("maxCons", 0),
                            formats = o.optString("formats"),
                            timezone = o.optString("timezone"),
                            lastCheckedMs = o.optLong("lastCheckedMs", 0L)
                        )
                    )
                }
            }
        }
        // Auto-migrate legacy single Xtream account so user never loses existing server
        if (list.isEmpty()) {
            val legServer = HakTvStore.getXtreamServer(ctx)
            val legUser = HakTvStore.getXtreamUser(ctx)
            val legPass = HakTvStore.getXtreamPass(ctx)
            if (legServer.isNotBlank() && legUser.isNotBlank() && legPass.isNotBlank()) {
                val migrated = XtreamAccount(
                    id = "legacy1",
                    label = "حسابي الرئيسي",
                    serverUrl = legServer,
                    username = legUser,
                    password = legPass,
                    enabled = true
                )
                list.add(migrated)
                saveAccounts(ctx, list)
            }
        }
        return list
    }

    fun saveAccounts(ctx: Context, accounts: List<XtreamAccount>) {
        val arr = JSONArray()
        accounts.forEach { a ->
            val o = JSONObject()
                .put("id", a.id)
                .put("label", a.label)
                .put("serverUrl", a.serverUrl)
                .put("username", a.username)
                .put("password", a.password)
                .put("enabled", a.enabled)
                .put("status", a.status)
                .put("createdAtSec", a.createdAtSec)
                .put("expDateSec", a.expDateSec)
                .put("activeCons", a.activeCons)
                .put("maxCons", a.maxCons)
                .put("formats", a.formats)
                .put("timezone", a.timezone)
                .put("lastCheckedMs", a.lastCheckedMs)
            if (a.isTrial == null) o.put("isTrial", JSONObject.NULL) else o.put("isTrial", a.isTrial)
            arr.put(o)
        }
        sp(ctx).edit().putString(KEY_ACCOUNTS, arr.toString()).apply()
        // Keep legacy getters pointing to first enabled account for backwards compatibility
        val first = accounts.firstOrNull { it.enabled } ?: accounts.firstOrNull()
        if (first != null) {
            HakTvStore.setXtreamConfig(ctx, first.serverUrl, first.username, first.password)
        }
    }

    fun findAccountForSeriesId(ctx: Context, seriesId: String): XtreamAccount? {
        val accounts = loadAccounts(ctx)
        val parts = seriesId.split("_")
        if (parts.size >= 3 && parts[0] == "xs") {
            val accId = parts[1]
            accounts.firstOrNull { it.id == accId }?.let { return it }
        }
        return accounts.firstOrNull { it.enabled } ?: accounts.firstOrNull()
    }

    fun extractRawSeriesId(seriesId: String): String {
        val parts = seriesId.split("_")
        return when {
            parts.size >= 3 && parts[0] == "xs" -> parts.last()
            seriesId.startsWith("xs_") -> seriesId.removePrefix("xs_")
            else -> seriesId
        }
    }

    private fun httpGet(url: String, timeoutMs: Int = 6500): String {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs + 1500
                setRequestProperty("User-Agent", "AbdelhakTV-MultiXtream/10.9.0")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else ""
        } catch (_: Exception) {
            ""
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    /**
     * Reads smart account details (status, start date, expiry date, trial/paid, active/max connections, formats).
     */
    suspend fun fetchAccountInfo(account: XtreamAccount): XtreamAccount = withContext(Dispatchers.IO) {
        val base = account.serverUrl.trim().trimEnd('/')
        val u = account.username.trim()
        val p = account.password.trim()
        if (!base.startsWith("http") || u.isBlank() || p.isBlank()) return@withContext account
        val uEnc = URLEncoder.encode(u, "UTF-8")
        val pEnc = URLEncoder.encode(p, "UTF-8")
        val raw = httpGet("$base/player_api.php?username=$uEnc&password=$pEnc", timeoutMs = 8000)
        if (!raw.startsWith("{")) return@withContext account.copy(status = "تعذّر الاتصال", lastCheckedMs = System.currentTimeMillis())

        return@withContext runCatching {
            val root = JSONObject(raw)
            val ui = root.optJSONObject("user_info")
            val si = root.optJSONObject("server_info")
            if (ui == null) return@runCatching account.copy(status = "بيانات غير صالحة", lastCheckedMs = System.currentTimeMillis())

            val status = ui.optString("status", "")
            val created = ui.optString("created_at", "0").toLongOrNull() ?: ui.optLong("created_at", 0L)
            val expRaw = ui.optString("exp_date", "")
            val exp = if (expRaw.isBlank() || expRaw.equals("null", true)) 0L else (expRaw.toLongOrNull() ?: 0L)
            val trialStr = ui.optString("is_trial", "").trim()
            val isTrial: Boolean? = when (trialStr) {
                "1", "true" -> true
                "0", "false" -> false
                else -> null
            }
            val activeCons = ui.optString("active_cons", "0").toIntOrNull() ?: ui.optInt("active_cons", 0)
            val maxCons = ui.optString("max_connections", "0").toIntOrNull() ?: ui.optInt("max_connections", 0)
            val fmtArr = ui.optJSONArray("allowed_output_formats")
            val fmts = if (fmtArr != null) {
                buildList { for (i in 0 until fmtArr.length()) add(fmtArr.optString(i)) }.joinToString(", ")
            } else ""
            val tz = si?.optString("timezone", "").orEmpty()

            account.copy(
                status = status,
                createdAtSec = created,
                expDateSec = exp,
                isTrial = isTrial,
                activeCons = activeCons,
                maxCons = maxCons,
                formats = fmts,
                timezone = tz,
                lastCheckedMs = System.currentTimeMillis()
            )
        }.getOrDefault(account.copy(status = "خطأ في القراءة", lastCheckedMs = System.currentTimeMillis()))
    }

    suspend fun fetchLibraryForAccount(account: XtreamAccount): List<MovieItem> = withContext(Dispatchers.IO) {
        if (!account.enabled) return@withContext emptyList()
        val base = account.serverUrl.trim().trimEnd('/')
        val u = account.username.trim()
        val p = account.password.trim()
        if (!base.startsWith("http") || u.isBlank() || p.isBlank()) return@withContext emptyList()

        val uEnc = URLEncoder.encode(u, "UTF-8")
        val pEnc = URLEncoder.encode(p, "UTF-8")
        val result = mutableListOf<MovieItem>()
        val yearRx = Regex("\\b(19[5-9]\\d|20[0-2]\\d)\\b")

        // Fetch Movies & Series IN PARALLEL for 2x faster sync!
        val moviesDef = async { httpGet("$base/player_api.php?username=$uEnc&password=$pEnc&action=get_vod_streams", timeoutMs = 7000) }
        val seriesDef = async { httpGet("$base/player_api.php?username=$uEnc&password=$pEnc&action=get_series", timeoutMs = 7000) }
        val moviesRaw = moviesDef.await()
        if (moviesRaw.startsWith("[")) {
            runCatching {
                val arr = JSONArray(moviesRaw)
                val max = minOf(arr.length(), 350)
                for (i in 0 until max) {
                    val o = arr.getJSONObject(i)
                    val sid = o.optInt("stream_id", 0)
                    val ext = o.optString("container_extension", "mp4").ifBlank { "mp4" }
                    val name = o.optString("name", "").trim()
                    if (sid <= 0 || name.isBlank()) continue
                    if (SafeFilter.isBlocked(name, o.optString("category_name", ""), "")) continue
                    val y = o.optString("releaseDate", "").take(4).ifBlank { yearRx.find(name)?.value.orEmpty() }
                    val r = o.optString("rating", "").trim().let { if (it == "0" || it == "0.0") "" else it }
                    val item = MovieItem(
                        id = "xm_${account.id}_$sid",
                        title = name,
                        genre = "أفلام (قائمتي)",
                        year = y,
                        description = o.optString("plot", "").ifBlank { "السيرفر: ${account.label}" },
                        posterUrl = o.optString("stream_icon", "").trim(),
                        streamUrl = "$base/movie/$u/$p/$sid.$ext",
                        source = "xtream",
                        downloads = 100000,
                        rating = r,
                        isSeries = false
                    )
                    if (SafeFilter.isMovieSafe(item)) result.add(item)
                }
            }
        }

        // 2) Series
        val seriesRaw = seriesDef.await()
        if (seriesRaw.startsWith("[")) {
            runCatching {
                val arr = JSONArray(seriesRaw)
                val max = minOf(arr.length(), 200)
                for (i in 0 until max) {
                    val o = arr.getJSONObject(i)
                    val sid = o.optInt("series_id", 0)
                    val name = o.optString("name", "").trim()
                    if (sid <= 0 || name.isBlank()) continue
                    if (SafeFilter.isBlocked(name, "", "")) continue
                    val r = o.optString("rating", "").trim().let { if (it == "0" || it == "0.0") "" else it }
                    val item = MovieItem(
                        id = "xs_${account.id}_$sid",
                        title = name,
                        genre = "مسلسلات (قائمتي)",
                        year = o.optString("releaseDate", "").take(4),
                        description = o.optString("plot", "").ifBlank { "السيرفر: ${account.label}" },
                        posterUrl = o.optString("cover", "").trim(),
                        streamUrl = "",
                        source = "xtream",
                        downloads = 90000,
                        rating = r,
                        isSeries = true
                    )
                    if (SafeFilter.isMovieSafe(item)) result.add(item)
                }
            }
        }
        result
    }

    suspend fun fetchAllEnabledLibraries(ctx: Context): List<MovieItem> = withContext(Dispatchers.IO) {
        val enabled = loadAccounts(ctx).filter { it.enabled }
        if (enabled.isEmpty()) return@withContext emptyList()
        val fetched = enabled.map { acc -> async { fetchLibraryForAccount(acc) } }
            .awaitAll()
            .flatten()
            .distinctBy { if (it.streamUrl.isNotBlank()) it.streamUrl.lowercase() else it.id }
        if (fetched.isNotEmpty()) saveLibraryCache(ctx, fetched)
        fetched
    }

    suspend fun fetchLiveChannelsForAccount(account: XtreamAccount, maxChannels: Int = 1200): List<TvChannel> =
        withContext(Dispatchers.IO) {
            if (!account.enabled) return@withContext emptyList()
            val base = account.serverUrl.trim().trimEnd('/')
            val u = account.username.trim()
            val p = account.password.trim()
            if (!base.startsWith("http") || u.isBlank() || p.isBlank()) return@withContext emptyList()

            val uEnc = URLEncoder.encode(u, "UTF-8")
            val pEnc = URLEncoder.encode(p, "UTF-8")

            // 1) Fetch live categories for clean group naming
            val catMap = mutableMapOf<String, String>()
            val catsRaw = httpGet("$base/player_api.php?username=$uEnc&password=$pEnc&action=get_live_categories", timeoutMs = 8000)
            if (catsRaw.startsWith("[")) {
                runCatching {
                    val arr = JSONArray(catsRaw)
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val cid = o.optString("category_id")
                        val cname = o.optString("category_name").trim()
                        if (cid.isNotBlank() && cname.isNotBlank()) catMap[cid] = cname
                    }
                }
            }

            // 2) Fetch live streams
            val raw = httpGet("$base/player_api.php?username=$uEnc&password=$pEnc&action=get_live_streams", timeoutMs = 14000)
            if (!raw.startsWith("[")) return@withContext emptyList()
            val out = mutableListOf<TvChannel>()
            runCatching {
                val arr = JSONArray(raw)
                val max = minOf(arr.length(), maxChannels)
                for (i in 0 until max) {
                    val o = arr.getJSONObject(i)
                    val sid = o.optInt("stream_id", 0)
                    val name = o.optString("name", "").trim()
                    if (sid <= 0 || name.isBlank()) continue
                    val cid = o.optString("category_id")
                    val grp = catMap[cid].orEmpty().ifBlank { "📡 ${account.label}" }
                    if (SafeFilter.isBlocked(name, grp, "")) continue
                    val hlsUrl = "$base/live/$u/$p/$sid.m3u8"
                    val tsBackup = "$base/live/$u/$p/$sid.ts"
                    out.add(
                        TvChannel(
                            id = "xlive_${account.id}_$sid",
                            name = name,
                            url = hlsUrl,
                            group = grp,
                            country = "📡 ${account.label}",
                            logoUrl = o.optString("stream_icon", "").trim(),
                            sourceId = "xtream_${account.id}",
                            isOnline = true,
                            backupUrls = listOf(tsBackup)
                        )
                    )
                }
            }
            out
        }

    suspend fun fetchAllEnabledLiveChannels(ctx: Context): List<TvChannel> = withContext(Dispatchers.IO) {
        val enabled = loadAccounts(ctx).filter { it.enabled }
        if (enabled.isEmpty()) return@withContext emptyList()
        enabled.map { acc -> async { fetchLiveChannelsForAccount(acc) } }
            .awaitAll()
            .flatten()
            .distinctBy { it.url.lowercase() }
    }
}
