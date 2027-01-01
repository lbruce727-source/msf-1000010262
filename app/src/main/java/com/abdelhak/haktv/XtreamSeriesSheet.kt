package com.abdelhak.haktv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class XtreamEpisode(
    val id: String,
    val title: String,
    val season: Int,
    val episodeNum: Int,
    val streamUrl: String,
    val duration: String = ""
)

object XtreamSeriesFetcher {
    suspend fun fetchEpisodes(
        serverUrl: String,
        username: String,
        password: String,
        seriesIdRaw: String
    ): Map<Int, List<XtreamEpisode>> = withContext(Dispatchers.IO) {
        val base = serverUrl.trim().trimEnd('/')
        val u = username.trim()
        val p = password.trim()
        val sid = seriesIdRaw.removePrefix("xs_").trim()
        if (base.isBlank() || u.isBlank() || p.isBlank() || sid.isBlank()) return@withContext emptyMap()
        return@withContext runCatching {
            val uEnc = URLEncoder.encode(u, "UTF-8")
            val pEnc = URLEncoder.encode(p, "UTF-8")
            val url = "$base/player_api.php?username=$uEnc&password=$pEnc&action=get_series_info&series_id=$sid"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 9000
                readTimeout = 13000
                setRequestProperty("User-Agent", "AbdelhakTV-Series/10.8.9")
            }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return@runCatching emptyMap()
            }
            val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()
            val episodesObj = JSONObject(raw).optJSONObject("episodes") ?: return@runCatching emptyMap()
            val map = sortedMapOf<Int, List<XtreamEpisode>>()
            val keys = episodesObj.keys()
            while (keys.hasNext()) {
                val seasonKey = keys.next()
                val sNum = seasonKey.toIntOrNull() ?: continue
                val arr = episodesObj.optJSONArray(seasonKey) ?: continue
                val list = mutableListOf<XtreamEpisode>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val eid = o.optString("id").trim()
                    if (eid.isBlank()) continue
                    val ext = o.optString("container_extension", "mp4").ifBlank { "mp4" }
                    val epTitle = o.optString("title", "الحلقة ${i + 1}").trim()
                    val epNum = o.optInt("episode_num", i + 1)
                    val info = o.optJSONObject("info")
                    val dur = info?.optString("duration").orEmpty()
                    list.add(
                        XtreamEpisode(
                            id = eid,
                            title = epTitle,
                            season = sNum,
                            episodeNum = epNum,
                            streamUrl = "$base/series/$u/$p/$eid.$ext",
                            duration = dur
                        )
                    )
                }
                if (list.isNotEmpty()) map[sNum] = list.sortedBy { it.episodeNum }
            }
            map
        }.getOrDefault(emptyMap())
    }
}

@Composable
fun XtreamSeriesDialog(
    series: MovieItem,
    onPlayEpisode: (title: String, url: String) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var seasonsMap by remember { mutableStateOf<Map<Int, List<XtreamEpisode>>>(emptyMap()) }
    var activeSeason by remember { mutableStateOf(1) }

    LaunchedEffect(series.id) {
        loading = true
        val matchedAcc = XtreamAccountsManager.findAccountForSeriesId(ctx, series.id)
        val rawSid = XtreamAccountsManager.extractRawSeriesId(series.id)
        val res = XtreamSeriesFetcher.fetchEpisodes(
            serverUrl = matchedAcc?.serverUrl ?: HakTvStore.getXtreamServer(ctx),
            username = matchedAcc?.username ?: HakTvStore.getXtreamUser(ctx),
            password = matchedAcc?.password ?: HakTvStore.getXtreamPass(ctx),
            seriesIdRaw = rawSid
        )
        seasonsMap = res
        activeSeason = res.keys.firstOrNull() ?: 1
        loading = false
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.84f)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF070910))
                .border(1.dp, Color(0xFF38BDF8).copy(0.5f), RoundedCornerShape(22.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(series.title, color = Color(0xFFF5B942), fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("المواسم والحلقات · Xtream", color = Color(0xFF9C98A8), fontSize = 10.sp)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "إغلاق", tint = Color(0xFF9C98A8)) }
            }

            if (loading) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(color = Color(0xFF38BDF8))
                        Text("جارٍ جلب المواسم والحلقات...", color = Color(0xFF9C98A8), fontSize = 12.sp)
                    }
                }
            } else if (seasonsMap.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("تعذّر جلب حلقات هذا المسلسل من السيرفر حالياً.", color = Color(0xFF9C98A8), fontSize = 12.sp)
                }
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(seasonsMap.keys.toList()) { s ->
                        val sel = activeSeason == s
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (sel) Color(0xFF38BDF8) else Color(0xFF141923))
                                .clickable { activeSeason = s }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("الموسم $s (${seasonsMap[s]?.size ?: 0})", color = if (sel) Color(0xFF070910) else Color(0xFFF8F7FA), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                val eps = seasonsMap[activeSeason].orEmpty()
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(eps, key = { it.id }) { ep ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF111624))
                                .border(0.7.dp, Color.White.copy(0.1f), RoundedCornerShape(12.dp))
                                .clickable { onPlayEpisode("${series.title} - S${ep.season}E${ep.episodeNum}", ep.streamUrl) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("الحلقة ${ep.episodeNum}: ${ep.title}", color = Color(0xFFF8F7FA), fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (ep.duration.isNotBlank()) {
                                    Text("المدة: ${ep.duration}", color = Color(0xFF9C98A8), fontSize = 10.sp)
                                }
                            }
                            Icon(Icons.Rounded.PlayArrow, "تشغيل", tint = Color(0xFF10D98D), modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
        }
    }
}
