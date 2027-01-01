package com.abdelhak.haktv

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val Gold = Color(0xFFF5B942)
private val Emerald = Color(0xFF10D98D)
private val TextAsh = Color(0xFF9C98A8)


enum class StreamSpeedStatus {
    UNKNOWN,
    FAST,     // < 1000ms
    MEDIUM,   // 1000..2800ms
    DEAD      // unreachable / 4xx / 5xx / timeout
}

data class StreamProbeResult(
    val status: StreamSpeedStatus,
    val latencyMs: Int,
    val checkedAtMs: Long
)

data class CleanReport(
    val totalChecked: Int = 0,
    val fastCount: Int = 0,
    val mediumCount: Int = 0,
    val deadCount: Int = 0,
    val removedCount: Int = 0
)

object FastStreamCleaner {
    private const val PREF = "haktv_stream_speed_cache"
    private const val KEY_MAP = "probe_map_json"
    private const val KEY_HIDE_DEAD = "hide_dead_auto"

    @Volatile
    private var memoryCache: MutableMap<String, StreamProbeResult>? = null

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun isHideDeadEnabled(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_HIDE_DEAD, false)

    fun setHideDeadEnabled(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean(KEY_HIDE_DEAD, enabled).apply()
    }

    private fun ensureCache(ctx: Context): MutableMap<String, StreamProbeResult> {
        memoryCache?.let { return it }
        val map = mutableMapOf<String, StreamProbeResult>()
        val raw = sp(ctx).getString(KEY_MAP, "") ?: ""
        if (raw.isNotBlank()) {
            runCatching {
                val obj = JSONObject(raw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optJSONObject(k) ?: continue
                    val st = runCatching {
                        StreamSpeedStatus.valueOf(v.optString("s", "UNKNOWN"))
                    }.getOrDefault(StreamSpeedStatus.UNKNOWN)
                    map[k] = StreamProbeResult(
                        status = st,
                        latencyMs = v.optInt("l", -1),
                        checkedAtMs = v.optLong("t", 0L)
                    )
                }
            }
        }
        memoryCache = map
        return map
    }

    fun getStatus(ctx: Context, url: String): StreamProbeResult? {
        val k = url.trim().lowercase()
        return ensureCache(ctx)[k]
    }

    fun badgeEmoji(res: StreamProbeResult?): String = when (res?.status) {
        StreamSpeedStatus.FAST -> "🟢"
        StreamSpeedStatus.MEDIUM -> "🟡"
        StreamSpeedStatus.DEAD -> "🔴"
        else -> ""
    }

    private fun saveCache(ctx: Context, map: Map<String, StreamProbeResult>) {
        runCatching {
            val obj = JSONObject()
            // Keep most recent 1500 entries to stay lightweight
            val entries = map.entries
                .sortedByDescending { it.value.checkedAtMs }
                .take(1500)
            for ((k, v) in entries) {
                val item = JSONObject()
                item.put("s", v.status.name)
                item.put("l", v.latencyMs)
                item.put("t", v.checkedAtMs)
                obj.put(k, item)
            }
            sp(ctx).edit().putString(KEY_MAP, obj.toString()).apply()
        }
    }

    fun probeUrl(url: String, timeoutMs: Int = 2600): StreamProbeResult {
        val clean = url.trim()
        val now = System.currentTimeMillis()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            return StreamProbeResult(StreamSpeedStatus.DEAD, -1, now)
        }
        val low = clean.lowercase()
        if (low.contains("drm") || low.contains("widevine") || low.contains("playready")) {
            return StreamProbeResult(StreamSpeedStatus.DEAD, -1, now)
        }
        val start = System.currentTimeMillis()
        return try {
            val conn = (URL(clean).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                requestMethod = "HEAD"
                setRequestProperty("User-Agent", "VLC/3.0.18 LibVLC/3.0.18")
            }
            var code = runCatching { conn.responseCode }.getOrDefault(-1)
            conn.disconnect()
            // Fallback GET for servers that reject HEAD (405 / 403 / -1)
            if (code == 405 || code == 403 || code <= 0) {
                val c2 = (URL(clean).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "VLC/3.0.18 LibVLC/3.0.18")
                    setRequestProperty("Range", "bytes=0-1023")
                }
                code = runCatching { c2.responseCode }.getOrDefault(-1)
                c2.disconnect()
            }
            val elapsed = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
            val alive = code in 200..399
            val status = when {
                !alive -> StreamSpeedStatus.DEAD
                elapsed < 1000 -> StreamSpeedStatus.FAST
                else -> StreamSpeedStatus.MEDIUM
            }
            StreamProbeResult(status, if (alive) elapsed else -1, System.currentTimeMillis())
        } catch (_: Exception) {
            StreamProbeResult(StreamSpeedStatus.DEAD, -1, System.currentTimeMillis())
        }
    }

    suspend fun scanAndClean(
        ctx: Context,
        channels: List<TvChannel>,
        maxToScan: Int = 180,
        hideDead: Boolean = false,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Pair<List<TvChannel>, CleanReport> = withContext(Dispatchers.IO) {
        val cache = ensureCache(ctx)
        // Prioritize Xtream + Algerian + Arabic + Sports first during scan
        val sortedTargets = channels.sortedByDescending { ch ->
            when {
                ch.sourceId.startsWith("xtream_") -> 200
                ch.country.contains("الجزائر") || ch.name.contains("الجزائر") -> 150
                ch.group == "رياضة" -> 120
                ch.group == "إسلامي" -> 100
                else -> 10
            }
        }.take(maxToScan)

        val total = sortedTargets.size
        val semaphore = Semaphore(12)
        var doneCount = 0
        val lock = Any()

        val results = sortedTargets.map { ch ->
            async {
                semaphore.withPermit {
                    val res = probeUrl(ch.url)
                    synchronized(lock) {
                        cache[ch.url.trim().lowercase()] = res
                        doneCount++
                        onProgress(doneCount, total)
                    }
                    ch.url.trim().lowercase() to res
                }
            }
        }.awaitAll()

        saveCache(ctx, cache)

        var fast = 0
        var medium = 0
        var dead = 0
        for ((_, r) in results) {
            when (r.status) {
                StreamSpeedStatus.FAST -> fast++
                StreamSpeedStatus.MEDIUM -> medium++
                StreamSpeedStatus.DEAD -> dead++
                else -> {}
            }
        }

        val updated = channels.map { ch ->
            val st = cache[ch.url.trim().lowercase()]
            if (st != null) ch.copy(isOnline = st.status != StreamSpeedStatus.DEAD) else ch
        }

        val filtered = if (hideDead) {
            updated.filter { ch ->
                val st = cache[ch.url.trim().lowercase()]
                st == null || st.status != StreamSpeedStatus.DEAD
            }
        } else {
            updated
        }

        val finalSorted = sortBySpeedAndPriority(ctx, filtered)
        val removed = (channels.size - finalSorted.size).coerceAtLeast(0)
        finalSorted to CleanReport(
            totalChecked = total,
            fastCount = fast,
            mediumCount = medium,
            deadCount = dead,
            removedCount = removed
        )
    }

    fun sortBySpeedAndPriority(ctx: Context, channels: List<TvChannel>): List<TvChannel> {
        val cache = ensureCache(ctx)
        return channels.sortedByDescending { ch ->
            val probe = cache[ch.url.trim().lowercase()]
            val speedScore = when (probe?.status) {
                StreamSpeedStatus.FAST -> 500 - (probe.latencyMs.coerceAtMost(999) / 10)
                StreamSpeedStatus.MEDIUM -> 250 - (probe.latencyMs.coerceAtMost(3000) / 30)
                StreamSpeedStatus.DEAD -> -500
                else -> 0
            }
            val priorityScore = when {
                ch.sourceId.startsWith("xtream_") -> 1000
                ch.country.contains("الجزائر") || ch.name.contains("الجزائر") -> 180
                ch.group == "رياضة" -> 90
                ch.group == "إسلامي" -> 70
                else -> 0
            }
            priorityScore + speedScore
        }
    }
}

@Composable
fun StreamCleanerDialog(
    channels: List<TvChannel>,
    onDismiss: () -> Unit,
    onApplyCleaned: (List<TvChannel>, CleanReport) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var hideDead by remember { mutableStateOf(FastStreamCleaner.isHideDeadEnabled(ctx)) }
    var scanning by remember { mutableStateOf(false) }
    var done by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var report by remember { mutableStateOf<CleanReport?>(null) }

    Dialog(
        onDismissRequest = { if (!scanning) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF0E1420))
                .border(1.dp, Emerald.copy(0.55f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "🧹 الفاحص والمنظّف الذكي للقنوات",
                        color = Emerald,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                    Text(
                        "يفحص سرعة القنوات ويرتّب الأسرع أولاً مع إخفاء الميت والمحجوب",
                        color = TextAsh,
                        fontSize = 10.5.sp
                    )
                }
                IconButton(enabled = !scanning, onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "إغلاق", tint = Color.White)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(0.05f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("إخفاء القنوات المتوقفة تلقائياً", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text("يزيل الروابط الميتة من العرض ليبقى التطبيق خفيفاً وسريعاً", color = TextAsh, fontSize = 10.sp)
                }
                Switch(
                    checked = hideDead,
                    enabled = !scanning,
                    onCheckedChange = {
                        hideDead = it
                        FastStreamCleaner.setHideDeadEnabled(ctx, it)
                    }
                )
            }

            if (scanning) {
                val pct = if (total > 0) done.toFloat() / total.toFloat() else 0f
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "جاري الفحص المتوازي... ($done / $total)",
                        color = Gold,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    LinearProgressIndicator(
                        progress = { pct },
                        color = Emerald,
                        trackColor = Color.White.copy(0.14f),
                        modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(99.dp))
                    )
                }
            }

            report?.let { r ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Emerald.copy(0.10f))
                        .border(0.8.dp, Emerald.copy(0.45f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("نتيجة الفحص (${r.totalChecked} قناة):", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                    Text("🟢 سريعة وممتازة: ${r.fastCount}", color = Emerald, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    Text("🟡 متوسطة: ${r.mediumCount}", color = Gold, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    Text("🔴 متوقفة أو محجوبة: ${r.deadCount}", color = Color(0xFFF87171), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    if (r.removedCount > 0) {
                        Text("🧹 تم إخفاء ${r.removedCount} قناة متوقفة من العرض", color = Color.White.copy(0.9f), fontSize = 11.sp)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    enabled = !scanning && channels.isNotEmpty(),
                    onClick = {
                        scanning = true
                        report = null
                        done = 0
                        total = channels.size.coerceAtMost(180)
                        scope.launch {
                            val (cleaned, rep) = FastStreamCleaner.scanAndClean(
                                ctx = ctx,
                                channels = channels,
                                maxToScan = 180,
                                hideDead = hideDead,
                                onProgress = { d, t ->
                                    done = d
                                    total = t
                                }
                            )
                            scanning = false
                            report = rep
                            onApplyCleaned(cleaned, rep)
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Emerald)
                ) {
                    Text(
                        if (scanning) "جاري الفحص..." else "🧹 فحص وتنظيف الآن",
                        color = Color(0xFF05130E),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp
                    )
                }

                OutlinedButton(
                    enabled = !scanning && channels.isNotEmpty(),
                    onClick = {
                        val sorted = FastStreamCleaner.sortBySpeedAndPriority(ctx, channels)
                        onApplyCleaned(sorted, CleanReport(totalChecked = 0))
                        onDismiss()
                    }
                ) {
                    Text("ترتيب الأسرع", color = Color.White, fontSize = 11.5.sp)
                }
            }
        }
    }
}
