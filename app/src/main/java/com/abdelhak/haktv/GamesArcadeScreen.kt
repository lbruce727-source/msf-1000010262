package com.abdelhak.haktv

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

data class ArcadeGameCard(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: String, // "أكشن", "ألغاز", "كلاسيك", "ذكاء"
    val emoji: String,
    val c1: Color,
    val c2: Color,
    val url: String
)

private val GITHUB_ARCADE_HOME = "https://bytenimble.github.io/free-html5-games/"

private val ARCADE_CATALOG = listOf(
    ArcadeGameCard(
        id = "hub_all_25",
        title = "مكتبة 25 لعبة GitHub مجانية",
        subtitle = "Snake · Tetris · Racing · Hoops · Match-3 · Tower Defense (بدون إعلانات)",
        category = "كلاسيك",
        emoji = "🕹️",
        c1 = Color(0xFF7C3AED),
        c2 = Color(0xFF06B6D4),
        url = GITHUB_ARCADE_HOME
    ),
    ArcadeGameCard(
        id = "gh_sunset",
        title = "سباق السيارات (Sunset Sprint)",
        subtitle = "سباق طريق سريع ثلاثي الأبعاد عبر GitHub HTML5",
        category = "أكشن",
        emoji = "🏎️",
        c1 = Color(0xFFEA580C),
        c2 = Color(0xFFF59E0B),
        url = GITHUB_ARCADE_HOME
    ),
    ArcadeGameCard(
        id = "gh_hoops",
        title = "كرة السلة (Buzzer Hoops)",
        subtitle = "تحدّي رميات السلة بالوقت مع فيزياء واقعية",
        category = "أكشن",
        emoji = "🏀",
        c1 = Color(0xFFDC2626),
        c2 = Color(0xFFFB923C),
        url = GITHUB_ARCADE_HOME
    ),
    ArcadeGameCard(
        id = "gh_gem",
        title = "مطابقة الجواهر (Gem Swap)",
        subtitle = "لعبة ألغاز Match-3 ملونة وسريعة",
        category = "ألغاز",
        emoji = "💎",
        c1 = Color(0xFF0284C7),
        c2 = Color(0xFF38BDF8),
        url = GITHUB_ARCADE_HOME
    ),
    ArcadeGameCard(
        id = "gh_tower",
        title = "دفاع الأبراج (Grove Guard)",
        subtitle = "استراتيجية موجات وأبراج وترقيات",
        category = "ذكاء",
        emoji = "🏰",
        c1 = Color(0xFF059669),
        c2 = Color(0xFF10D98D),
        url = GITHUB_ARCADE_HOME
    ),
    ArcadeGameCard(
        id = "gh_nova",
        title = "حرب الفضاء (Nova Patrol)",
        subtitle = "سفن فضائية وصواريخ وموجات أعداء",
        category = "أكشن",
        emoji = "🚀",
        c1 = Color(0xFF4F46E5),
        c2 = Color(0xFFEC4899),
        url = GITHUB_ARCADE_HOME
    ),
    ArcadeGameCard(
        id = "gh_block",
        title = "سقوط المكعبات (Block Drop)",
        subtitle = "تتريس الكلاسيكي بتحكم لمس سلس",
        category = "كلاسيك",
        emoji = "🧱",
        c1 = Color(0xFF0891B2),
        c2 = Color(0xFF22D3EE),
        url = GITHUB_ARCADE_HOME
    ),
    ArcadeGameCard(
        id = "gh_maze",
        title = "سباق المتاهة (Maze Dash)",
        subtitle = "متاهات عشوائية وتحدّي سرعة",
        category = "ألغاز",
        emoji = "🧩",
        c1 = Color(0xFF9333EA),
        c2 = Color(0xFFC084FC),
        url = GITHUB_ARCADE_HOME
    ),
    ArcadeGameCard(
        id = "gh_runner",
        title = "الجري اللانهائي (Sprint Bot)",
        subtitle = "اقفز وتفادَ العقبات بأعلى سرعة",
        category = "أكشن",
        emoji = "🤖",
        c1 = Color(0xFF0F766E),
        c2 = Color(0xFF2DD4BF),
        url = GITHUB_ARCADE_HOME
    ),
    ArcadeGameCard(
        id = "gh_ttt",
        title = "إكس أو الذكية (Tic-Tac-Toe)",
        subtitle = "العب ضد ذكاء اصطناعي لا يُهزم",
        category = "ذكاء",
        emoji = "❌",
        c1 = Color(0xFF334155),
        c2 = Color(0xFF64748B),
        url = GITHUB_ARCADE_HOME
    ),
    ArcadeGameCard(
        id = "ext_hextris",
        title = "Hextris (لغز سداسي)",
        subtitle = "لعبة GitHub مفتوحة المصدر سريعة وممتعة",
        category = "ألغاز",
        emoji = "⬡",
        c1 = Color(0xFFB91C1C),
        c2 = Color(0xFF3B82F6),
        url = "https://hextris.io/"
    ),
    ArcadeGameCard(
        id = "ext_lichess",
        title = "Lichess (شطرنج مجاني)",
        subtitle = "شطرنج مفتوح المصدر بالكامل بدون إعلانات",
        category = "ذكاء",
        emoji = "♟️",
        c1 = Color(0xFF1F2937),
        c2 = Color(0xFFD4AF37),
        url = "https://lichess.org/"
    )
)

@Composable
fun GamesArcadeScreen(accentPrimary: Color = Color(0xFFF5B942)) {
    var selectedCategory by remember { mutableStateOf("الكل") }
    var activeGame by remember { mutableStateOf<Pair<String, String>?>(null) }

    val cats = listOf("الكل", "بدون نت", "أكشن", "ألغاز", "ذكاء", "كلاسيك")
    val filtered = remember(selectedCategory) {
        when (selectedCategory) {
            "الكل" -> ARCADE_CATALOG
            "بدون نت" -> emptyList()
            else -> ARCADE_CATALOG.filter { it.category == selectedCategory }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header Banner
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFF19132E), Color(0xFF0E1D2B))))
                .border(1.dp, Color(0xFF06B6D4).copy(0.45f), RoundedCornerShape(18.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF7C3AED), Color(0xFF06B6D4)))),
                contentAlignment = Alignment.Center
            ) {
                Text("🎮", fontSize = 24.sp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("صالة الألعاب PRO", color = Color(0xFFF8F7FA), fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                Text("4 ألعاب بدون إنترنت + 25 لعبة GitHub مجانية بدون إعلانات", color = Color(0xFF9C98A8), fontSize = 10.sp)
            }
        }

        // Category pills
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(cats) { c ->
                val sel = selectedCategory == c
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(
                            if (sel) Brush.horizontalGradient(listOf(Color(0xFF7C3AED), Color(0xFF06B6D4)))
                            else Brush.horizontalGradient(listOf(Color(0xFF141824), Color(0xFF141824)))
                        )
                        .border(0.7.dp, if (sel) Color.Transparent else Color.White.copy(0.14f), RoundedCornerShape(99.dp))
                        .clickable { selectedCategory = c }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(c, color = if (sel) Color.White else Color(0xFF9C98A8), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            // Built-in Offline Games (always shown in "الكل" and "بدون نت")
            if (selectedCategory == "الكل" || selectedCategory == "بدون نت") {
                item(key = "offline_native_games") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("⚡ ألعاب سريعة بدون إنترنت (مدمجة)", color = Color(0xFF10D98D), fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                        GamesHubSection(accentPrimary = accentPrimary)
                    }
                }
            }

            if (filtered.isNotEmpty()) {
                item(key = "gh_games_header") {
                    Text("🌐 ألعاب GitHub المجانية (العب مباشرة بدون إعلانات)", color = Color(0xFF38BDF8), fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                }
                items(filtered, key = { it.id }) { g ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF111521))
                            .border(0.8.dp, g.c2.copy(0.35f), RoundedCornerShape(16.dp))
                            .clickable { activeGame = g.title to g.url }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Brush.linearGradient(listOf(g.c1, g.c2))),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(g.emoji, fontSize = 26.sp)
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(g.title, color = Color(0xFFF8F7FA), fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(g.subtitle, color = Color(0xFF9C98A8), fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(g.c2.copy(0.18f))
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Text(g.category, color = g.c2, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(g.c1.copy(0.28f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.PlayArrow, "العب", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
        }
    }

    val game = activeGame
    if (game != null) {
        Html5GameDialog(
            title = game.first,
            url = game.second,
            onDismiss = { activeGame = null }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Html5GameDialog(
    title: String,
    url: String,
    onDismiss: () -> Unit
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }

    BackHandler {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) wv.goBack() else onDismiss()
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(modifier = Modifier.fillMaxSize().background(Color(0xFF06080E)).statusBarsPadding().navigationBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0E1320))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(title, color = Color(0xFFF5B942), fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = { webViewRef?.reload() }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Refresh, "إعادة تحميل", tint = Color(0xFF10D98D), modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Close, "إغلاق", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }
            if (loading) {
                LinearProgressIndicator(color = Color(0xFF06B6D4), trackColor = Color(0xFF111827), modifier = Modifier.fillMaxWidth().height(3.dp))
            }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                loading = false
                            }
                        }
                        loadUrl(url)
                        webViewRef = this
                    }
                },
                onRelease = { wv ->
                    runCatching {
                        wv.stopLoading()
                        wv.destroy()
                    }
                }
            )
        }
    }
}
