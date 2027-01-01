package com.abdelhak.haktv

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

data class QuranStream(val id: String, val name: String, val subtitle: String, val url: String)

object BackgroundQuranPlayer {
    private var mediaPlayer: MediaPlayer? = null
    var activeStreamId by mutableStateOf<String?>(null)
        private set
    var activeStreamName by mutableStateOf("")
        private set

    // Verified legal public MP3 Quran radio streams (mp3quran.net public stations)
    val STATIONS = listOf(
        QuranStream("alafasy", "مشاري راشد العفاسي", "تلاوة متواصلة 24/7", "https://backup.qurango.net/radio/mishary_alafasi"),
        QuranStream("abdulbasit", "عبد الباسط عبد الصمد", "ترتيل وتجويد · 24/7", "https://backup.qurango.net/radio/abdulbasit_abdulsamad_mojawwad"),
        QuranStream("minshawi", "محمد صديق المنشاوي", "تلاوة خاشعة · 24/7", "https://backup.qurango.net/radio/mohammed_siddiq_alminshawi"),
        QuranStream("muaiqly", "ماهر المعيقلي", "الحرم المكي · 24/7", "https://backup.qurango.net/radio/maher"),
        QuranStream("ghamdi", "سعد الغامدي", "تلاوة هادئة · 24/7", "https://backup.qurango.net/radio/saad_alghamdi"),
        QuranStream("general", "إذاعة القرآن الكريم العامة", "بث صوتي مباشر في الخلفية", "https://backup.qurango.net/radio/tarateel")
    )

    fun play(station: QuranStream) {
        stop()
        activeStreamId = station.id
        activeStreamName = station.name
        Thread {
            runCatching {
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .build()
                    )
                    setDataSource(station.url)
                    setOnPreparedListener { it.start() }
                    setOnErrorListener { _, _, _ ->
                        activeStreamId = null
                        activeStreamName = ""
                        true
                    }
                    prepareAsync()
                }
                mediaPlayer = mp
            }.onFailure {
                activeStreamId = null
                activeStreamName = ""
            }
        }.start()
    }

    fun stop() {
        val old = mediaPlayer
        mediaPlayer = null
        activeStreamId = null
        activeStreamName = ""
        if (old != null) {
            Thread {
                runCatching { old.stop() }
                runCatching { old.release() }
            }.start()
        }
    }
}

@Composable
fun QuranRadioDialog(onDismiss: () -> Unit) {
    val activeId = BackgroundQuranPlayer.activeStreamId
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF070C10))
                .border(1.dp, Color(0xFF10D98D).copy(0.55f), RoundedCornerShape(22.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("🕌 القرآن الكريم مباشر (في الخلفية)", color = Color(0xFF10D98D), fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                    Text("يستمر الصوت حتى عند إغلاق الشاشة وتوفير الإنترنت", color = Color(0xFF9C98A8), fontSize = 10.sp)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "إغلاق", tint = Color(0xFF9C98A8)) }
            }

            LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(BackgroundQuranPlayer.STATIONS, key = { it.id }) { st ->
                    val isPlaying = activeId == st.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(13.dp))
                            .background(if (isPlaying) Color(0xFF10D98D).copy(0.18f) else Color(0xFF111820))
                            .border(0.8.dp, if (isPlaying) Color(0xFF10D98D) else Color.White.copy(0.1f), RoundedCornerShape(13.dp))
                            .clickable { if (isPlaying) BackgroundQuranPlayer.stop() else BackgroundQuranPlayer.play(st) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(st.name, color = Color(0xFFF8F7FA), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(st.subtitle, color = Color(0xFF9C98A8), fontSize = 10.sp)
                        }
                        if (isPlaying) {
                            Text("إيقاف ■", color = Color(0xFFFF2E5B), fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                        } else {
                            Icon(Icons.Rounded.PlayArrow, "تشغيل", tint = Color(0xFF10D98D))
                        }
                    }
                }
            }

            if (activeId != null) {
                Button(
                    onClick = { BackgroundQuranPlayer.stop() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF2E5B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("إيقاف البث الصوتي", color = Color.White, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}
