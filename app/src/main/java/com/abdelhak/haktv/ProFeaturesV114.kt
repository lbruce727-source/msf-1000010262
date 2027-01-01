package com.abdelhak.haktv

import android.app.Activity
import android.content.Context
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import org.json.JSONObject

object ProFeaturesV114 {
    private const val PREF = "haktv_pro_v114"
    private const val KEY_LAST = "last_ch_id"
    private const val KEY_PREV = "prev_ch_id"
    private const val KEY_RESUME = "resume_last_enabled"
    private const val KEY_PULSE = "pulse_map_json"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun recordChannelOpen(ctx: Context, channelId: String) {
        if (channelId.isBlank()) return
        val p = sp(ctx)
        val curLast = p.getString(KEY_LAST, "") ?: ""
        val editor = p.edit()
        if (curLast.isNotBlank() && curLast != channelId) {
            editor.putString(KEY_PREV, curLast)
        }
        editor.putString(KEY_LAST, channelId).apply()
    }

    fun getLastChannelId(ctx: Context): String = sp(ctx).getString(KEY_LAST, "") ?: ""
    fun getPreviousChannelId(ctx: Context): String = sp(ctx).getString(KEY_PREV, "") ?: ""

    fun isResumeLastEnabled(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_RESUME, false)
    fun setResumeLastEnabled(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean(KEY_RESUME, enabled).apply()
    }

    /** Records quick local stream health pulse (ok/fail) for Community Pulse badge. */
    fun recordPulse(ctx: Context, channelId: String, ok: Boolean) {
        if (channelId.isBlank()) return
        runCatching {
            val raw = sp(ctx).getString(KEY_PULSE, "") ?: ""
            val root = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
            val cur = root.optJSONObject(channelId) ?: JSONObject()
            val okCnt = cur.optInt("ok", 0) + if (ok) 1 else 0
            val failCnt = cur.optInt("fail", 0) + if (!ok) 1 else 0
            cur.put("ok", okCnt.coerceAtMost(99))
            cur.put("fail", failCnt.coerceAtMost(99))
            cur.put("t", System.currentTimeMillis())
            root.put(channelId, cur)
            // Keep preferences lightweight
            if (root.length() > 300) {
                val keys = root.keys()
                val drop = mutableListOf<String>()
                var i = 0
                while (keys.hasNext() && i < 60) { drop.add(keys.next()); i++ }
                drop.forEach { root.remove(it) }
            }
            sp(ctx).edit().putString(KEY_PULSE, root.toString()).apply()
        }
    }

    /** Returns (label, color) or null when no pulse recorded yet. */
    fun pulseBadge(ctx: Context, channelId: String): Pair<String, Color>? {
        val raw = sp(ctx).getString(KEY_PULSE, "") ?: return null
        if (raw.isBlank()) return null
        return runCatching {
            val cur = JSONObject(raw).optJSONObject(channelId) ?: return null
            val ok = cur.optInt("ok", 0)
            val fail = cur.optInt("fail", 0)
            val total = ok + fail
            if (total == 0) return null
            val ratio = ok.toFloat() / total.toFloat()
            when {
                ok >= 2 && ratio >= 0.75f -> "🔥 تعمل ممتاز" to Color(0xFF10D98D)
                ratio >= 0.5f -> "🟢 مستقرة" to Color(0xFF38BDF8)
                else -> "⚠️ تقطيع" to Color(0xFFF87171)
            }
        }.getOrNull()
    }
}

@Composable
fun DualScreenPlayerDialog(
    firstChannel: TvChannel,
    secondChannel: TvChannel,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var audioSlot by remember { mutableStateOf(0) } // 0 = top, 1 = bottom

    val player1 = remember(firstChannel.url) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(firstChannel.url))
            prepare()
            playWhenReady = true
            volume = 1f
        }
    }
    val player2 = remember(secondChannel.url) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(secondChannel.url))
            prepare()
            playWhenReady = true
            volume = 0f
        }
    }

    LaunchedEffect(audioSlot) {
        player1.volume = if (audioSlot == 0) 1f else 0f
        player2.volume = if (audioSlot == 1) 1f else 0f
    }

    DisposableEffect(Unit) {
        val act = ctx as? Activity
        act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            runCatching { player1.release() }
            runCatching { player2.release() }
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF06090F))
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("◫ وضع الشاشتين — اضغط على أي قناة للصوت", color = Color(0xFFF5B942), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "إغلاق", tint = Color.White) }
            }

            listOf(Triple(0, firstChannel, player1), Triple(1, secondChannel, player2)).forEach { (slot, ch, exo) ->
                val activeAudio = audioSlot == slot
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(if (activeAudio) 2.dp else 1.dp, if (activeAudio) Color(0xFF10D98D) else Color.White.copy(0.18f), RoundedCornerShape(14.dp))
                        .clickable { audioSlot = slot }
                ) {
                    AndroidView(
                        factory = { c ->
                            PlayerView(c).apply {
                                player = exo
                                useController = false
                                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color.Black.copy(0.68f))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (activeAudio) "🔊" else "🔇", fontSize = 11.sp)
                        Text(ch.name, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
