package com.abdelhak.haktv

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val MvBg = Color(0xFF060509)
private val MvCard = Color(0xFF110E18)
private val MvElevated = Color(0xFF181422)
private val MvCrimson = Color(0xFFFF2E5B)
private val MvGold = Color(0xFFF5B942)
private val MvEmerald = Color(0xFF10D98D)
private val MvSky = Color(0xFF38BDF8)
private val MvText = Color(0xFFF8F7FA)
private val MvAsh = Color(0xFF9C98A8)

private val MODERN_YEAR_FILTERS = listOf(
    "الكل", "2026", "2025", "2024", "2023", "2022", "2020-2021", "2015-2019", "2010-2014", "2000-2009"
)

private fun matchesModernYear(yearStr: String, filter: String): Boolean {
    if (filter == "الكل") return true
    val y = yearStr.toIntOrNull() ?: return false
    return when (filter) {
        "2020-2021" -> y in 2020..2021
        "2015-2019" -> y in 2015..2019
        "2010-2014" -> y in 2010..2014
        "2000-2009" -> y in 2000..2009
        else -> yearStr == filter
    }
}

private fun sourceBadgeLabel(source: String): String = when (source) {
    "xtream" -> "Xtream"
    "tmdb" -> "TMDB"
    "vod_auto" -> "تلقائي"
    else -> "مجاني"
}

private fun sourceBadgeColor(source: String): Color = when (source) {
    "xtream" -> MvSky
    "tmdb" -> MvGold
    else -> MvEmerald
}

private fun buildCleanMetaLine(m: MovieItem): String {
    return listOfNotNull(
        m.year.ifBlank { null },
        m.genre.ifBlank { null },
        m.rating.ifBlank { null }?.let { if (it.startsWith("⭐")) it else "⭐ $it" },
        sourceBadgeLabel(m.source)
    ).joinToString(" · ")
}

@Composable
fun MoviesScreen(
    movies: List<MovieItem>,
    movieFavs: Set<String>,
    tonightMovieId: String,
    dailyAiNote: String,
    isLoading: Boolean,
    isResolving: Boolean,
    onRefreshMovies: () -> Unit,
    onToggleFav: (MovieItem) -> Unit,
    onWatchMovie: (MovieItem) -> Unit,
    onBackHome: () -> Unit,
    onXtreamAccountsChanged: () -> Unit = {}
) {
    val ctx = LocalContext.current
    val mvScope = rememberCoroutineScope()

    var search by remember { mutableStateOf("") }
    var selectedSource by remember { mutableStateOf("all") } // all, xtream, free, tmdb
    var selectedGenre by remember { mutableStateOf("الكل") }
    var selectedYear by remember { mutableStateOf("الكل") }
    var activeMovie by remember { mutableStateOf<MovieItem?>(null) }
    var showSourceConfig by remember { mutableStateOf(false) }
    var activeSeries by remember { mutableStateOf<MovieItem?>(null) }
    var continueWatching by remember { mutableStateOf(HakTvExtrasStore.getContinueWatching(ctx)) }

    // Unified library state: Xtream + M3U VOD + TMDB + Hourly Free Sources
    var xtreamMovies by remember { mutableStateOf(XtreamAccountsManager.loadLibraryCache(ctx)) }
    var tmdbMovies by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var hourlyVodItems by remember { mutableStateOf(VodAutoCatalog.loadCached(ctx)) }
    var syncBusy by remember { mutableStateOf(false) }
    var nextRefreshMin by remember { mutableStateOf(VodAutoCatalog.minutesUntilNextSync(ctx)) }
    var syncNote by remember { mutableStateOf("") }

    fun syncUnifiedSources(forceHourly: Boolean) {
        if (syncBusy) return
        syncBusy = true
        syncNote = if (xtreamMovies.isNotEmpty()) "جارٍ التحديث بالخلفية..." else "جارٍ جلب قائمتك..."
        mvScope.launch {
            val m3uVodUrl = HakTvStore.getVodM3uUrl(ctx)
            val tmdbKey = HakTvStore.getTmdbApiKey(ctx)

            // Launch Xtream + TMDB + Hourly catalog independently so UI updates INSTANTLY as each finishes!
            val xtJob = launch {
                val combinedXt = mutableListOf<MovieItem>()
                val freshXt = XtreamAccountsManager.fetchAllEnabledLibraries(ctx)
                combinedXt.addAll(freshXt)
                if (m3uVodUrl.isNotBlank()) {
                    combinedXt.addAll(
                        XtreamVodEngine.fetchM3uVod(m3uVodUrl)
                            .map { it.toMovieItem() }
                            .filter { SafeFilter.isMovieSafe(it) }
                    )
                }
                if (combinedXt.isNotEmpty()) {
                    xtreamMovies = combinedXt.distinctBy { it.id }
                    syncNote = "تم جلب قائمتي: ${xtreamMovies.size} ✅"
                }
            }
            val tmdbJob = launch {
                if (tmdbKey.isNotBlank()) {
                    tmdbMovies = XtreamVodEngine.fetchTmdbTrending(tmdbKey)
                        .map { it.toMovieItem() }
                        .filter { SafeFilter.isMovieSafe(it) }
                } else {
                    tmdbMovies = emptyList()
                }
            }
            val hourlyJob = launch {
                if (forceHourly || VodAutoCatalog.needsHourlyRefresh(ctx)) {
                    hourlyVodItems = VodAutoCatalog.refreshAllHourly(ctx)
                }
                nextRefreshMin = VodAutoCatalog.minutesUntilNextSync(ctx)
            }
            xtJob.join()
            tmdbJob.join()
            hourlyJob.join()
            HakTvStore.setLastVodSyncMs(ctx, System.currentTimeMillis())
            syncNote = "تم التحديث ✅ (قائمتي: ${xtreamMovies.size} · TMDB: ${tmdbMovies.size} · مجاني: ${hourlyVodItems.size})"
            syncBusy = false
        }
    }

    // Automatically load Xtream + TMDB + Hourly catalog the moment PRO opens
    LaunchedEffect(Unit) {
        syncUnifiedSources(forceHourly = false)
        while (true) {
            delay(60_000L)
            nextRefreshMin = VodAutoCatalog.minutesUntilNextSync(ctx)
            if (VodAutoCatalog.needsHourlyRefresh(ctx)) {
                syncUnifiedSources(forceHourly = true)
            }
        }
    }

    // Live Algeria 21:00 countdown for فيلم السهرة
    var statusPair by remember { mutableStateOf(MovieRepository.tonightMovieStatus()) }
    LaunchedEffect(Unit) {
        while (true) {
            statusPair = MovieRepository.tonightMovieStatus()
            delay(1000L)
        }
    }

    val freePool = remember(movies, hourlyVodItems) {
        (movies + hourlyVodItems)
            .filter { SafeFilter.isMovieSafe(it) }
            .distinctBy { if (it.streamUrl.isNotBlank()) it.streamUrl.trim().lowercase() else it.id }
    }

    val allSafeMovies = remember(xtreamMovies, tmdbMovies, freePool) {
        (xtreamMovies + tmdbMovies + freePool)
            .filter { SafeFilter.isMovieSafe(it) }
            .distinctBy { if (it.streamUrl.isNotBlank()) it.streamUrl.trim().lowercase() else it.id }
    }

    val sourceScopedMovies = remember(selectedSource, allSafeMovies, xtreamMovies, freePool, tmdbMovies) {
        when (selectedSource) {
            "xtream" -> xtreamMovies
            "free" -> freePool
            "tmdb" -> tmdbMovies
            else -> allSafeMovies
        }
    }

    val (isTonightLive, tonightLabel) = statusPair
    val tonightMovie = remember(allSafeMovies, tonightMovieId) {
        MovieRepository.pickTonightMovie(allSafeMovies, tonightMovieId)
    }

    val hasActiveFilter = search.isNotBlank() || selectedGenre != "الكل" || selectedYear != "الكل"

    BackHandler(enabled = showSourceConfig || activeMovie != null || hasActiveFilter || selectedSource != "all") {
        when {
            showSourceConfig -> showSourceConfig = false
            activeMovie != null -> activeMovie = null
            hasActiveFilter -> { search = ""; selectedGenre = "الكل"; selectedYear = "الكل" }
            selectedSource != "all" -> selectedSource = "all"
        }
    }

    val genreCounts = remember(sourceScopedMovies) {
        val m = HashMap<String, Int>()
        sourceScopedMovies.forEach { m[it.genre] = (m[it.genre] ?: 0) + 1 }
        m
    }
    val genreChips = remember(genreCounts) {
        listOf("الكل", "المفضلة") + MovieRepository.GENRE_ORDER.filter { (genreCounts[it] ?: 0) > 0 }
    }

    val groupedShelves = remember(sourceScopedMovies) {
        val byGenre = sourceScopedMovies.groupBy { it.genre }
        MovieRepository.GENRE_ORDER.mapNotNull { g ->
            val list = byGenre[g]
            if (list.isNullOrEmpty()) null
            else g to list.sortedWith(
                compareByDescending<MovieItem> { it.posterUrl.isNotBlank() }
                    .thenByDescending { it.year.toIntOrNull() ?: 0 }
                    .thenByDescending { it.downloads }
            )
        }
    }

    val filtered = remember(sourceScopedMovies, movieFavs, search, selectedGenre, selectedYear) {
        sourceScopedMovies.filter { m ->
            val genreOk = when (selectedGenre) {
                "الكل" -> true
                "المفضلة" -> m.id in movieFavs
                else -> m.genre == selectedGenre
            }
            val yearOk = matchesModernYear(m.year, selectedYear)
            val q = search.trim()
            val searchOk = q.isBlank() ||
                m.title.contains(q, ignoreCase = true) ||
                m.year.contains(q, ignoreCase = true) ||
                m.genre.contains(q, ignoreCase = true) ||
                m.description.contains(q, ignoreCase = true)
            genreOk && yearOk && searchOk
        }.sortedWith(
            compareByDescending<MovieItem> { it.posterUrl.isNotBlank() }
                .thenByDescending { it.year.toIntOrNull() ?: 0 }
                .thenByDescending { it.downloads }
        )
    }

    fun handleMovieClick(m: MovieItem) {
        when {
            m.source == "tmdb" -> {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(m.streamUrl))) }
            }
            m.isSeries && m.source == "xtream" && m.id.startsWith("xs_") -> {
                activeMovie = null
                activeSeries = m
            }
            m.isSeries && m.streamUrl.isBlank() -> {
                Toast.makeText(ctx, "مسلسل من قائمتك: أضف رابط الحلقات المباشر (M3U VOD) للتشغيل الفوري", Toast.LENGTH_SHORT).show()
            }
            else -> onWatchMovie(m)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Unified header bar with Settings (Xtream / M3U / TMDB) + Refresh
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MvCard)
                        .border(0.7.dp, MvGold.copy(0.4f), CircleShape)
                        .clickable {
                            if (hasActiveFilter) {
                                search = ""; selectedGenre = "الكل"; selectedYear = "الكل"
                            } else onBackHome()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.ArrowBack, "رجوع", tint = MvGold, modifier = Modifier.size(18.dp))
                }
                Column {
                    Text("🎬 أفلام ومسلسلات PRO", color = MvGold, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                    Text(
                        "🛡 ${allSafeMovies.size} آمن · قائمتي: ${xtreamMovies.size} · تحديث كل ساعة",
                        color = MvAsh,
                        fontSize = 9.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MvCard)
                        .border(0.7.dp, MvSky.copy(0.55f), CircleShape)
                        .clickable { showSourceConfig = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Settings, "إعدادات Xtream و TMDB", tint = MvSky, modifier = Modifier.size(18.dp))
                }
                if (isLoading || syncBusy) {
                    Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = MvGold, strokeWidth = 2.dp)
                    }
                } else {
                    IconButton(onClick = {
                        onRefreshMovies()
                        syncUnifiedSources(forceHourly = true)
                    }) {
                        Icon(Icons.Rounded.Refresh, "تحديث", tint = MvEmerald)
                    }
                }
            }
        }

        // Source Tabs (Unified: All / My Xtream / Free Hourly / TMDB Latest)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val sourceTabs = listOf(
                Triple("all", "✨ الكل (${allSafeMovies.size})", MvGold),
                Triple("xtream", "📡 قائمتي (${xtreamMovies.size})", MvSky),
                Triple("free", "🔄 مجاني (${freePool.size})", MvEmerald),
                Triple("tmdb", "🔥 TMDB (${tmdbMovies.size})", MvCrimson)
            )
            items(sourceTabs, key = { it.first }) { (key, label, accent) ->
                val sel = selectedSource == key
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (sel) accent.copy(0.22f) else MvCard)
                        .border(1.dp, if (sel) accent else Color.White.copy(0.14f), RoundedCornerShape(99.dp))
                        .clickable {
                            selectedSource = key
                            selectedGenre = "الكل"
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(label, color = if (sel) accent else MvAsh, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }

        // Hourly Auto-Refresh Banner
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFF151923), Color(0xFF10151F))))
                .border(0.8.dp, MvGold.copy(0.35f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "🔄 تحديث كل ساعة (${VodAutoCatalog.PUBLIC_VOD_SOURCES.size} مصدراً مجانياً + Xtream)",
                    color = MvGold,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (syncBusy) "جارٍ مزامنة قائمتك والمصادر..."
                    else if (syncNote.isNotBlank()) "$syncNote · القادم ${nextRefreshMin}د"
                    else "التحديث التلقائي القادم خلال ${nextRefreshMin} د",
                    color = MvAsh,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                enabled = !syncBusy,
                onClick = { syncUnifiedSources(forceHourly = true) },
                colors = ButtonDefaults.buttonColors(containerColor = MvGold),
                contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.height(30.dp)
            ) {
                if (syncBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(13.dp), color = MvBg, strokeWidth = 2.dp)
                } else {
                    Text("تحديث الآن", color = MvBg, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }

        if (sourceScopedMovies.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(18.dp)
                ) {
                    val emptyMsg = when (selectedSource) {
                        "xtream" -> "لم يتم إضافة سيرفر Xtream أو رابط M3U VOD بعد.\nاضغط زر الإعدادات بالأسفل لربط قائمتك وسحب كل الأفلام مباشرة إلى PRO."
                        "tmdb" -> "أضف مفتاح TMDB API المجاني من الإعدادات ⚙️ لعرض أحدث أفلام ومسلسلات 2025/2026 بالبوسترات والملخصات العربية."
                        else -> "جارٍ تجهيز مكتبة الأفلام والمسلسلات الآمنة..."
                    }
                    Text(emptyMsg, color = MvAsh, fontSize = 12.sp, textAlign = TextAlign.Center)
                    if (selectedSource == "xtream" || selectedSource == "tmdb") {
                        Button(
                            onClick = { showSourceConfig = true },
                            colors = ButtonDefaults.buttonColors(containerColor = MvSky)
                        ) {
                            Text("فتح إعدادات Xtream و TMDB ⚙️", color = MvBg, fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp)
                        }
                    } else {
                        Button(
                            enabled = !isLoading && !syncBusy,
                            onClick = {
                                onRefreshMovies()
                                syncUnifiedSources(forceHourly = true)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MvEmerald)
                        ) {
                            Text("🚀 تحميل الأفلام الآن", color = MvBg, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        } else {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("ابحث باسم الفيلم أو المسلسل أو السنة...", color = MvAsh, fontSize = 11.5.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MvGold,
                    unfocusedBorderColor = Color.White.copy(0.14f),
                    focusedTextColor = MvText,
                    unfocusedTextColor = MvText
                )
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(genreChips) { g ->
                    val sel = selectedGenre == g
                    val icon = when (g) {
                        "الكل" -> "✨"
                        "المفضلة" -> "⭐"
                        else -> MovieRepository.genreIcon(g)
                    }
                    val cnt = when (g) {
                        "الكل" -> sourceScopedMovies.size
                        "المفضلة" -> sourceScopedMovies.count { it.id in movieFavs }
                        else -> genreCounts[g] ?: 0
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(
                                if (sel) Brush.horizontalGradient(listOf(MvCrimson, MvGold))
                                else Brush.horizontalGradient(listOf(MvCard, MvCard))
                            )
                            .border(0.7.dp, if (sel) Color.Transparent else Color.White.copy(0.14f), RoundedCornerShape(99.dp))
                            .clickable { selectedGenre = g }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Text("$icon $g ($cnt)", color = if (sel) Color.White else MvAsh, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                item { Text("📅 السنة:", color = MvGold, fontSize = 10.5.sp, fontWeight = FontWeight.Bold) }
                items(MODERN_YEAR_FILTERS) { y ->
                    val sel = selectedYear == y
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(if (sel) MvEmerald else MvCard)
                            .border(0.6.dp, if (sel) MvEmerald else Color.White.copy(0.14f), RoundedCornerShape(99.dp))
                            .clickable { selectedYear = y }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(y, color = if (sel) MvBg else MvAsh, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (!hasActiveFilter) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 14.dp)
                ) {
                    if (selectedSource == "all" && continueWatching.isNotEmpty()) {
                        item(key = "continue_watching_shelf") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("▶ متابعة المشاهدة (${continueWatching.size})", color = MvGold, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(continueWatching, key = { "cw_${it.id}" }) { cw ->
                                        Column(
                                            modifier = Modifier
                                                .width(134.dp)
                                                .clip(RoundedCornerShape(13.dp))
                                                .background(MvCard)
                                                .border(0.8.dp, MvEmerald.copy(0.45f), RoundedCornerShape(13.dp))
                                                .clickable {
                                                    onWatchMovie(
                                                        MovieItem(
                                                            id = cw.id,
                                                            title = cw.title,
                                                            genre = "أفلام (قائمتي)",
                                                            posterUrl = cw.posterUrl,
                                                            streamUrl = cw.streamUrl,
                                                            source = "xtream"
                                                        )
                                                    )
                                                }
                                                .padding(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            MoviePosterImage(cw.title, cw.posterUrl, Modifier.fillMaxWidth().height(92.dp))
                                            LinearProgressIndicator(
                                                progress = cw.progressFraction,
                                                color = MvEmerald,
                                                trackColor = Color.White.copy(0.14f),
                                                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(99.dp))
                                            )
                                            Text(cw.title, color = MvText, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (selectedSource == "all" && tonightMovie != null) {
                        item(key = "tonight_hero") {
                            TonightMovieCard(
                                movie = tonightMovie,
                                isLiveNow = isTonightLive,
                                countdownLabel = tonightLabel,
                                isResolving = isResolving,
                                onWatch = { handleMovieClick(tonightMovie) },
                                onDetails = { activeMovie = tonightMovie }
                            )
                        }
                    }

                    items(groupedShelves, key = { "mv_shelf_${selectedSource}_${it.first}" }) { (genre, list) ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("${MovieRepository.genreIcon(genre)} $genre", color = MvText, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                    Box(modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(MvGold.copy(0.16f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                                        Text("${list.size}", color = MvGold, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                                Text(
                                    "عرض الكل ←",
                                    color = MvSky,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { selectedGenre = genre }.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(list.take(24), key = { "${genre}_${it.id}" }) { m ->
                                    MoviePosterShelfCard(
                                        movie = m,
                                        isFav = m.id in movieFavs,
                                        onClick = { activeMovie = m },
                                        onToggleFav = { onToggleFav(m) }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MvElevated).padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${filtered.size} نتيجة مطابقة", color = MvGold, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        "← رجوع للأقسام",
                        color = MvSky,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { search = ""; selectedGenre = "الكل"; selectedYear = "الكل" }
                    )
                }

                if (filtered.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("لا توجد أفلام أو مسلسلات مطابقة للبحث أو السنة.", color = MvAsh, fontSize = 12.5.sp)
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filtered, key = { it.id }) { m ->
                            MovieRowCard(m, m.id in movieFavs, { activeMovie = m }, { onToggleFav(m) })
                        }
                    }
                }
            }
        }
    }

    val selMovie = activeMovie
    if (selMovie != null) {
        MovieDetailDialog(
            movie = selMovie,
            isFav = selMovie.id in movieFavs,
            isResolving = isResolving,
            onToggleFav = { onToggleFav(selMovie) },
            onWatch = { handleMovieClick(selMovie) },
            onDismiss = { activeMovie = null }
        )
    }

    val selSeries = activeSeries
    if (selSeries != null) {
        XtreamSeriesDialog(
            series = selSeries,
            onPlayEpisode = { epTitle, epUrl ->
                activeSeries = null
                onWatchMovie(
                    MovieItem(
                        id = "ep_${epUrl.hashCode()}",
                        title = epTitle,
                        genre = "مسلسلات (قائمتي)",
                        posterUrl = selSeries.posterUrl,
                        streamUrl = epUrl,
                        source = "xtream",
                        isSeries = true
                    )
                )
            },
            onDismiss = { activeSeries = null }
        )
    }

    if (showSourceConfig) {
        UnifiedVodConfigDialog(
            onSaved = {
                showSourceConfig = false
                syncUnifiedSources(forceHourly = false)
                onXtreamAccountsChanged()
            },
            onDismiss = { showSourceConfig = false }
        )
    }
}

@Composable
private fun UnifiedVodConfigDialog(
    onSaved: () -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val cfgScope = rememberCoroutineScope()
    var accounts by remember { mutableStateOf(XtreamAccountsManager.loadAccounts(ctx)) }
    var checkingId by remember { mutableStateOf<String?>(null) }

    var newLabel by remember { mutableStateOf("") }
    var newServer by remember { mutableStateOf("") }
    var newUser by remember { mutableStateOf("") }
    var newPass by remember { mutableStateOf("") }
    var addingBusy by remember { mutableStateOf(false) }

    var m3uVodUrl by remember { mutableStateOf(HakTvStore.getVodM3uUrl(ctx)) }
    var tmdbKey by remember { mutableStateOf(HakTvStore.getTmdbApiKey(ctx)) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f)
                .clip(RoundedCornerShape(22.dp))
                .background(MvBg)
                .border(1.dp, MvSky.copy(0.5f), RoundedCornerShape(22.dp))
                .padding(14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("⚙️ حسابات Xtream المتعددة و TMDB", color = MvSky, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                    Text("إدارة عدة سيرفرات مع قراءة ذكية لتاريخ الانتهاء والنوع", color = MvAsh, fontSize = 9.5.sp)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "إغلاق", tint = MvAsh) }
            }

            if (accounts.isNotEmpty()) {
                Text("الحسابات المحفوظة (${accounts.size}):", color = MvGold, fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp)
                accounts.forEach { acc ->
                    val (stLabel, stOk) = acc.statusBadge()
                    val days = acc.daysRemaining()
                    val expColor = when {
                        days != null && days < 0 -> MvCrimson
                        days != null && days <= 7 -> MvGold
                        stOk -> MvEmerald
                        else -> MvCrimson
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MvCard)
                            .border(0.9.dp, if (acc.enabled) expColor.copy(0.5f) else Color.White.copy(0.12f), RoundedCornerShape(14.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(acc.label, color = MvText, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(acc.serverUrl, color = MvAsh, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (acc.enabled) "مفعّل" else "موقوف",
                                    color = if (acc.enabled) MvEmerald else MvAsh,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (acc.enabled) MvEmerald.copy(0.18f) else MvElevated)
                                        .clickable {
                                            accounts = accounts.map { if (it.id == acc.id) it.copy(enabled = !it.enabled) else it }
                                            XtreamAccountsManager.saveAccounts(ctx, accounts)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                                Text(
                                    if (checkingId == acc.id) "…" else "🔄",
                                    fontSize = 13.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MvElevated)
                                        .clickable {
                                            if (checkingId != null) return@clickable
                                            checkingId = acc.id
                                            cfgScope.launch {
                                                val info = XtreamAccountsManager.fetchAccountInfo(acc)
                                                accounts = accounts.map { if (it.id == acc.id) info else it }
                                                XtreamAccountsManager.saveAccounts(ctx, accounts)
                                                checkingId = null
                                            }
                                        }
                                        .padding(horizontal = 7.dp, vertical = 4.dp)
                                )
                                Text(
                                    "🗑",
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MvCrimson.copy(0.2f))
                                        .clickable {
                                            accounts = accounts.filterNot { it.id == acc.id }
                                            XtreamAccountsManager.saveAccounts(ctx, accounts)
                                        }
                                        .padding(horizontal = 7.dp, vertical = 4.dp)
                                )
                            }
                        }

                        // Smart Account Info Badges
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                            Box(modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(expColor.copy(0.16f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                Text(stLabel, color = expColor, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                            }
                            if (acc.isTrial != null) {
                                val tCol = if (acc.isTrial) MvGold else MvSky
                                Box(modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(tCol.copy(0.16f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                    Text(acc.typeLabel(), color = tCol, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (acc.maxCons > 0) {
                                Box(modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(MvElevated).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                    Text("الأجهزة: ${acc.activeCons}/${acc.maxCons}", color = MvText, fontSize = 9.5.sp)
                                }
                            }
                        }
                        if (acc.lastCheckedMs > 0L) {
                            val startTxt = acc.formatDate(acc.createdAtSec)
                            val expTxt = if (acc.expDateSec > 0L) {
                                val rem = days?.let { if (it >= 0) " (متبقي $it يوم)" else " (منتهي)" }.orEmpty()
                                "${acc.formatDate(acc.expDateSec)}$rem"
                            } else "دائم / غير محدد"
                            Text("البداية: $startTxt · الانتهاء: $expTxt", color = MvAsh, fontSize = 9.5.sp)
                            if (acc.formats.isNotBlank()) {
                                Text("الصيغ: ${acc.formats}" + if (acc.timezone.isNotBlank()) " · ${acc.timezone}" else "", color = MvAsh, fontSize = 9.sp)
                            }
                        }
                    }
                }
            }

            // Add New Xtream Account Form
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MvElevated)
                    .border(0.7.dp, MvSky.copy(0.35f), RoundedCornerShape(14.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("➕ إضافة حساب Xtream جديد", color = MvSky, fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp)
                OutlinedTextField(
                    value = newLabel,
                    onValueChange = { newLabel = it },
                    label = { Text("اسم السيرفر (مثال: سيرفر الأفلام)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MvSky, unfocusedBorderColor = Color.White.copy(0.15f), focusedTextColor = MvText, unfocusedTextColor = MvText)
                )
                OutlinedTextField(
                    value = newServer,
                    onValueChange = { newServer = it },
                    label = { Text("رابط سيرفر Xtream (http://...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MvSky, unfocusedBorderColor = Color.White.copy(0.15f), focusedTextColor = MvText, unfocusedTextColor = MvText)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = newUser,
                        onValueChange = { newUser = it },
                        label = { Text("المستخدم") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MvSky, unfocusedBorderColor = Color.White.copy(0.15f), focusedTextColor = MvText, unfocusedTextColor = MvText)
                    )
                    OutlinedTextField(
                        value = newPass,
                        onValueChange = { newPass = it },
                        label = { Text("كلمة المرور") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MvSky, unfocusedBorderColor = Color.White.copy(0.15f), focusedTextColor = MvText, unfocusedTextColor = MvText)
                    )
                }
                Button(
                    enabled = !addingBusy && newServer.isNotBlank() && newUser.isNotBlank() && newPass.isNotBlank(),
                    onClick = {
                        addingBusy = true
                        cfgScope.launch {
                            val rawAcc = XtreamAccount(
                                label = newLabel.trim().ifBlank { "حساب ${accounts.size + 1}" },
                                serverUrl = newServer.trim().trimEnd('/'),
                                username = newUser.trim(),
                                password = newPass.trim(),
                                enabled = true
                            )
                            val checked = XtreamAccountsManager.fetchAccountInfo(rawAcc)
                            accounts = accounts + checked
                            XtreamAccountsManager.saveAccounts(ctx, accounts)
                            newLabel = ""; newServer = ""; newUser = ""; newPass = ""
                            addingBusy = false
                            Toast.makeText(ctx, "تمت إضافة الحساب وقراءة معلوماته ✅", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MvEmerald),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (addingBusy) "جارٍ فحص الحساب..." else "إضافة وفحص الحساب تلقائياً ✅", color = MvBg, fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp)
                }
            }

            OutlinedTextField(
                value = m3uVodUrl,
                onValueChange = { m3uVodUrl = it },
                label = { Text("رابط M3U VOD (اختياري)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MvEmerald, unfocusedBorderColor = Color.White.copy(0.15f), focusedTextColor = MvText, unfocusedTextColor = MvText)
            )
            OutlinedTextField(
                value = tmdbKey,
                onValueChange = { tmdbKey = it },
                label = { Text("مفتاح TMDB API المجاني (اختياري)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MvGold, unfocusedBorderColor = Color.White.copy(0.15f), focusedTextColor = MvText, unfocusedTextColor = MvText)
            )
            Button(
                onClick = {
                    HakTvStore.setVodM3uUrl(ctx, m3uVodUrl)
                    HakTvStore.setTmdbApiKey(ctx, tmdbKey)
                    onSaved()
                },
                colors = ButtonDefaults.buttonColors(containerColor = MvSky),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("حفظ ونقل الكل إلى PRO الآن ✅", color = MvBg, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun TonightMovieCard(
    movie: MovieItem,
    isLiveNow: Boolean,
    countdownLabel: String,
    isResolving: Boolean,
    onWatch: () -> Unit,
    onDetails: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF281223), MvCard, Color(0xFF1A1409))))
            .border(1.2.dp, if (isLiveNow) MvCrimson else MvGold.copy(0.65f), RoundedCornerShape(20.dp))
            .clickable { onDetails() }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("🌙 فيلم السهرة · 21:00 الجزائر", color = MvGold, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(if (isLiveNow) MvCrimson else MvEmerald.copy(0.18f))
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(countdownLabel, color = if (isLiveNow) Color.White else MvEmerald, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            MoviePosterImage(movie.title, movie.posterUrl, Modifier.width(78.dp).height(108.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(movie.title, color = MvText, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = buildCleanMetaLine(movie)
                if (meta.isNotBlank()) {
                    Text(meta, color = MvSky, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (movie.description.isNotBlank()) {
                    Text(movie.description, color = MvAsh, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    enabled = !isResolving,
                    onClick = onWatch,
                    colors = ButtonDefaults.buttonColors(containerColor = if (isLiveNow) MvCrimson else MvGold),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        if (isLiveNow) "▶ شاهد العرض الآن" else "▶ مشاهدة / معاينة",
                        color = if (isLiveNow) Color.White else MvBg,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}

@Composable
private fun MoviePosterShelfCard(
    movie: MovieItem,
    isFav: Boolean,
    onClick: () -> Unit,
    onToggleFav: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(126.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MvCard)
            .border(0.7.dp, sourceBadgeColor(movie.source).copy(0.32f), RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(162.dp)) {
            MoviePosterImage(movie.title, movie.posterUrl, Modifier.fillMaxSize())
            if (movie.year.isNotBlank()) {
                Box(
                    modifier = Modifier.align(Alignment.TopStart).padding(5.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC060509)).padding(horizontal = 6.dp, vertical = 2.dp)
                ) { Text(movie.year, color = MvGold, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold) }
            }
            if (movie.rating.isNotBlank()) {
                Box(
                    modifier = Modifier.align(Alignment.BottomStart).padding(5.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC060509)).padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    val rTxt = if (movie.rating.startsWith("⭐")) movie.rating else "⭐ ${movie.rating}"
                    Text(rTxt, color = MvGold, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            Box(
                modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(24.dp).clip(CircleShape).background(Color(0xAA060509)).clickable { onToggleFav() },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Star, "مفضلة", tint = if (isFav) MvGold else Color.White.copy(0.4f), modifier = Modifier.size(14.dp)) }
        }
        Text(movie.title, color = MvText, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 14.sp)
    }
}

@Composable
private fun MovieRowCard(movie: MovieItem, isFav: Boolean, onClick: () -> Unit, onToggleFav: () -> Unit) {
    val srcColor = sourceBadgeColor(movie.source)
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MvCard).border(0.7.dp, srcColor.copy(0.28f), RoundedCornerShape(14.dp)).clickable { onClick() }.padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MoviePosterImage(movie.title, movie.posterUrl, Modifier.width(62.dp).height(86.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(movie.title, color = MvText, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(srcColor.copy(0.18f)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                    Text(sourceBadgeLabel(movie.source), color = srcColor, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                }
                if (movie.year.isNotBlank()) {
                    Box(modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(MvGold.copy(0.18f)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                        Text(movie.year, color = MvGold, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                if (movie.rating.isNotBlank()) {
                    val rTxt = if (movie.rating.startsWith("⭐")) movie.rating else "⭐ ${movie.rating}"
                    Text(rTxt, color = MvGold, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (movie.description.isNotBlank()) {
                Text(movie.description, color = MvAsh, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else {
                Text(buildCleanMetaLine(movie), color = MvAsh, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = onToggleFav) { Icon(Icons.Rounded.Star, "مفضلة", tint = if (isFav) MvGold else Color.White.copy(0.28f)) }
    }
}

@Composable
private fun MovieDetailDialog(
    movie: MovieItem,
    isFav: Boolean,
    isResolving: Boolean,
    onToggleFav: () -> Unit,
    onWatch: () -> Unit,
    onDismiss: () -> Unit
) {
    val srcColor = sourceBadgeColor(movie.source)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.86f).clip(RoundedCornerShape(22.dp)).background(MvBg).border(1.dp, MvGold.copy(0.45f), RoundedCornerShape(22.dp))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().background(MvCard).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${MovieRepository.genreIcon(movie.genre)} ${movie.genre}", color = MvGold, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "إغلاق", tint = MvAsh) }
            }
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MoviePosterImage(movie.title, movie.posterUrl, Modifier.width(156.dp).height(216.dp))
                Text(movie.title, color = MvText, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (movie.year.isNotBlank()) {
                        Box(modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(MvGold.copy(0.18f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                            Text(movie.year, color = MvGold, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    if (movie.rating.isNotBlank()) {
                        Box(modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(MvGold.copy(0.18f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                            val rTxt = if (movie.rating.startsWith("⭐")) movie.rating else "⭐ ${movie.rating}"
                            Text(rTxt, color = MvGold, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    Box(modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(srcColor.copy(0.16f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text(sourceBadgeLabel(movie.source), color = srcColor, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (movie.description.isNotBlank()) {
                    Text(movie.description, color = MvAsh, fontSize = 12.sp, textAlign = TextAlign.Center)
                }
                Button(enabled = !isResolving, onClick = onWatch, colors = ButtonDefaults.buttonColors(containerColor = if (movie.source == "tmdb") MvGold else MvCrimson), modifier = Modifier.fillMaxWidth()) {
                    if (isResolving) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("جارٍ تجهيز الرابط...", color = Color.White, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Rounded.PlayArrow, null, tint = if (movie.source == "tmdb") MvBg else Color.White)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (movie.source == "tmdb") "فتح صفحة التفاصيل ↗" else "مشاهدة الآن",
                            color = if (movie.source == "tmdb") MvBg else Color.White,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
                OutlinedButton(onClick = onToggleFav, border = BorderStroke(1.dp, MvGold.copy(0.55f)), modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Star, null, tint = if (isFav) MvGold else MvAsh, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (isFav) "مُضاف في المفضلة" else "إضافة إلى المفضلة", color = MvGold, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
