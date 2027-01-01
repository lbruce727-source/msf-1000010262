package com.abdelhak.haktv

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.net.URLEncoder

object XtreamM3uTools {
    private const val PREF = "haktv_xtream_prefs_v113"
    private const val KEY_AUTO_DEL = "auto_delete_expired_7d"

    private fun cleanBase(serverUrl: String): String =
        serverUrl.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" }

    private fun enc(v: String): String =
        runCatching { URLEncoder.encode(v.trim(), "UTF-8") }.getOrDefault(v.trim())

    fun buildM3uTsUrl(acc: XtreamAccount): String {
        val base = cleanBase(acc.serverUrl)
        return "$base/get.php?username=${enc(acc.username)}&password=${enc(acc.password)}&type=m3u_plus&output=ts"
    }

    fun buildM3u8HlsUrl(acc: XtreamAccount): String {
        val base = cleanBase(acc.serverUrl)
        return "$base/get.php?username=${enc(acc.username)}&password=${enc(acc.password)}&type=m3u_plus&output=m3u8"
    }

    fun buildEpgXmltvUrl(acc: XtreamAccount): String {
        val base = cleanBase(acc.serverUrl)
        return "$base/xmltv.php?username=${enc(acc.username)}&password=${enc(acc.password)}"
    }

    /** Hides username & password on screen so screenshots never expose private subscriptions */
    fun maskUrlCredentials(url: String): String =
        url.replace(Regex("username=[^&]+"), "username=****")
            .replace(Regex("password=[^&]+"), "password=****")

    fun copyFullUrl(ctx: Context, url: String, label: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, url))
        Toast.makeText(ctx, "تم نسخ رابط $label بالكامل ✅", Toast.LENGTH_SHORT).show()
    }

    fun shareUrl(ctx: Context, url: String, label: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, label)
                putExtra(Intent.EXTRA_TEXT, url)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(Intent.createChooser(intent, "مشاركة $label"))
        }
    }

    fun expiryColor(acc: XtreamAccount): Color {
        val days = acc.daysRemaining()
        val st = acc.status.trim().lowercase()
        return when {
            st == "expired" || st == "banned" || (days != null && days <= 3) -> Color(0xFFF87171)
            days != null && days <= 14 -> Color(0xFFF5B942)
            else -> Color(0xFF10D98D)
        }
    }

    fun isAutoDeleteExpiredEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_DEL, false)

    fun setAutoDeleteExpiredEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTO_DEL, enabled).apply()
    }

    fun isExpired(acc: XtreamAccount, graceDays: Int = 0): Boolean {
        val st = acc.status.trim().lowercase()
        val days = acc.daysRemaining()
        if (graceDays == 0 && (st == "expired" || st == "banned" || st == "disabled")) return true
        return days != null && days < -graceDays
    }
}

@Composable
fun XtreamM3uExportDialog(
    acc: XtreamAccount,
    onAddAsLocalPlaylist: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var reveal by remember { mutableStateOf(false) }

    val tsUrl = remember(acc) { XtreamM3uTools.buildM3uTsUrl(acc) }
    val hlsUrl = remember(acc) { XtreamM3uTools.buildM3u8HlsUrl(acc) }
    val epgUrl = remember(acc) { XtreamM3uTools.buildEpgXmltvUrl(acc) }

    val items = listOf(
        Triple("M3U Plus (TS)", "الأفضل لتطبيقات TV وTiviMate وVLC", tsUrl),
        Triple("HLS (M3U8)", "الأفضل للويب والهواتف ومشغلات M3U8", hlsUrl),
        Triple("EPG (XMLTV)", "دليل القنوات والبرامج الزمني", epgUrl)
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .windowInsetsPadding(WindowInsets.systemBars)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF0E1420))
                .border(1.2.dp, Color(0xFF38BDF8).copy(0.65f), RoundedCornerShape(18.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("تحويل ${acc.label} إلى M3U / M3U8", color = Color(0xFF38BDF8), fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                    Text("بيانات الدخول مخفية لحمايتك عند تصوير الشاشة", color = Color(0xFF94A3B8), fontSize = 10.sp)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "إغلاق", tint = Color.White) }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("إظهار كلمة المرور على الشاشة", color = Color(0xFFF5B942), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Switch(checked = reveal, onCheckedChange = { reveal = it })
            }

            items.forEach { (title, sub, fullUrl) ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(0.05f))
                        .border(0.8.dp, Color.White.copy(0.12f), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    Text(sub, color = Color(0xFF94A3B8), fontSize = 10.sp)
                    Text(
                        text = if (reveal) fullUrl else XtreamM3uTools.maskUrlCredentials(fullUrl),
                        color = Color(0xFF10D98D),
                        fontSize = 10.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            modifier = Modifier.weight(1f).height(36.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10D98D), contentColor = Color(0xFF041A12)),
                            onClick = { XtreamM3uTools.copyFullUrl(ctx, fullUrl, title) }
                        ) { Text("نسخ الرابط", fontSize = 10.5.sp, fontWeight = FontWeight.Black) }
                        OutlinedButton(
                            modifier = Modifier.weight(1f).height(36.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            onClick = { XtreamM3uTools.shareUrl(ctx, fullUrl, title) }
                        ) { Text("مشاركة", color = Color(0xFF38BDF8), fontSize = 10.5.sp, fontWeight = FontWeight.Bold) }
                        if (!title.startsWith("EPG")) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f).height(36.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                onClick = {
                                    onAddAsLocalPlaylist("${acc.label} ($title)", fullUrl)
                                    Toast.makeText(ctx, "تمت إضافة القائمة محلياً ✅", Toast.LENGTH_SHORT).show()
                                }
                            ) { Text("إضافة محلياً", color = Color(0xFFF5B942), fontSize = 9.5.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }

            Text(
                "تنبيه أمان: يحتوي الرابط على اسم المستخدم وكلمة المرور الخاصة بك — لا تشاركه مع أشخاص غير موثوقين.",
                color = Color(0xFFF5B942).copy(0.9f),
                fontSize = 10.sp
            )
        }
    }
}

@Composable
fun XtreamRenameDialog(
    acc: XtreamAccount,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(acc.label) }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0E1420))
                .border(1.dp, Color(0xFFF5B942), RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("تعديل اسم الحساب", color = Color(0xFFF5B942), fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("الاسم الجديد", fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text("إلغاء", color = Color.White)
                }
                Button(
                    onClick = { onSave(name.trim().ifBlank { acc.label }) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF5B942), contentColor = Color(0xFF14100D))
                ) {
                    Text("حفظ", fontWeight = FontWeight.Black)
                }
            }
        }
    }
}
