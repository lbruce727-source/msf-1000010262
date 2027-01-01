package com.abdelhak.haktv

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val Gold = Color(0xFFF5B942)
private val Emerald = Color(0xFF10D98D)
private val TextAsh = Color(0xFF9C98A8)



data class OfficialLiveChannel(
    val id: String,
    val name: String,
    val category: String,
    val emoji: String,
    val url: String,
    val note: String
)

object OfficialLiveCatalog {
    val channels = listOf(
        OfficialLiveChannel(
            id = "aljazeera",
            name = "الجزيرة الإخبارية (البث الرسمي)",
            category = "أخبار",
            emoji = "📰",
            url = "https://www.youtube.com/@aljazeera/live",
            note = "بث رسمي مجاني 24/7"
        ),
        OfficialLiveChannel(
            id = "alarabiya",
            name = "العربية (البث الرسمي)",
            category = "أخبار",
            emoji = "🌍",
            url = "https://www.youtube.com/@AlArabiya/live",
            note = "بث رسمي مباشر"
        ),
        OfficialLiveChannel(
            id = "france24ar",
            name = "فرانس 24 عربي (مباشر)",
            category = "أخبار",
            emoji = "🇫🇷",
            url = "https://www.youtube.com/@France24_ar/live",
            note = "بث رسمي مفتوح"
        ),
        OfficialLiveChannel(
            id = "skynewsar",
            name = "سكاي نيوز عربية (مباشر)",
            category = "أخبار",
            emoji = "📡",
            url = "https://www.youtube.com/@skynewsarabia/live",
            note = "بث رسمي مفتوح"
        ),
        OfficialLiveChannel(
            id = "dw_ar",
            name = "DW عربية (البث الرسمي)",
            category = "أخبار ووثائقي",
            emoji = "🇩🇪",
            url = "https://www.youtube.com/@dwnews/live",
            note = "بث رسمي مباشر"
        ),
        OfficialLiveChannel(
            id = "trt_ar",
            name = "TRT عربي (مباشر)",
            category = "أخبار",
            emoji = "🇹🇷",
            url = "https://www.youtube.com/@TRTArabi/live",
            note = "بث رسمي 24/7"
        ),
        OfficialLiveChannel(
            id = "algeria_news",
            name = "بث القنوات الجزائرية المباشر (يوتيوب)",
            category = "الجزائر",
            emoji = "🇩🇿",
            url = "https://m.youtube.com/results?search_query=%D8%A7%D9%84%D8%AC%D8%B2%D8%A7%D8%A6%D8%B1+%D8%A8%D8%AB+%D9%85%D8%A8%D8%A7%D8%B4%D8%B1",
            note = "بحث مباشر للقنوات الرسمية"
        ),
        OfficialLiveChannel(
            id = "sports_open_yt",
            name = "بث رياضي عربي مفتوح (رسمي)",
            category = "رياضة",
            emoji = "⚽",
            url = "https://m.youtube.com/results?search_query=live+sports+arabic+official",
            note = "تغطيات وملخصات وبرامج رياضية مفتوحة"
        )
    )
}

@Composable
fun OfficialLiveDialog(
    onDismiss: () -> Unit
) {
    var activeChannel by remember { mutableStateOf<OfficialLiveChannel?>(null) }

    if (activeChannel != null) {
        OfficialWebViewerDialog(
            channel = activeChannel!!,
            onDismiss = { activeChannel = null }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF0E1420))
                .border(1.dp, Color(0xFF38BDF8).copy(0.55f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "📡 البث الرسمي المباشر (YouTube / Web)",
                        color = Color(0xFF38BDF8),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                    Text(
                        "قنوات إخبارية ورياضية مفتوحة رسمياً · أثبت من روابط M3U العشوائية",
                        color = TextAsh,
                        fontSize = 10.5.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "إغلاق", tint = Color.White)
                }
            }

            LazyColumn(
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(OfficialLiveCatalog.channels, key = { it.id }) { ch ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF152033), Color(0xFF101827))
                                )
                            )
                            .border(0.8.dp, Color(0xFF38BDF8).copy(0.32f), RoundedCornerShape(14.dp))
                            .clickable { activeChannel = ch }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF38BDF8).copy(0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(ch.emoji, fontSize = 18.sp)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ch.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            Text("${ch.category} · ${ch.note}", color = TextAsh, fontSize = 10.5.sp)
                        }
                        Text("تشغيل ▶", color = Emerald, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun OfficialWebViewerDialog(
    channel: OfficialLiveChannel,
    onDismiss: () -> Unit
) {
    var loading by remember { mutableStateOf(true) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0E1420))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${channel.emoji} ${channel.name}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "إغلاق", tint = Color.White)
                }
            }
            if (loading) {
                LinearProgressIndicator(
                    color = Color(0xFF38BDF8),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                loading = false
                            }
                        }
                        loadUrl(channel.url)
                    }
                }
            )
        }
    }
}
