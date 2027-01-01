package com.abdelhak.haktv

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Base64
import android.widget.Toast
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
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private val XGold = Color(0xFFF5B942)
private val XEmerald = Color(0xFF10D98D)
private val XCyan = Color(0xFF06B6D4)
private val XAsh = Color(0xFF9CA3AF)
private val XBg = Color(0xFF070B12)
private val XCard = Color(0xFF111927)
private val XRed = Color(0xFFF87171)

enum class XtreamBufferProfile(val label: String, val ms: Int) {
    LIGHT("خفيف (4G)", 8000),
    BALANCED("متوازن", 15000),
    STRONG("قوي (ثبات)", 25000)
}

object XtreamHubStore {
    private const val PREF = "haktv_xtream_hub_prefs"
    private const val KEY_FAVS = "xt_fav_ids"
    private const val KEY_RECENTS = "xt_recent_ids"
    private const val KEY_BUFFER = "xt_buffer_profile"
    private const val KEY_KIDS = "xt_kids_mode"
    private const val KEY_KIDS_PIN = "xt_kids_pin"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun getFavIds(ctx: Context): Set<String> {
        return sp(ctx).getStringSet(KEY_FAVS, emptySet())?.toSet() ?: emptySet()
    }

    fun toggleFav(ctx: Context, channelId: String): Set<String> {
        val next = getFavIds(ctx).toMutableSet()
        if (!next.add(channelId)) next.remove(channelId)
        sp(ctx).edit().putStringSet(KEY_FAVS, next).apply()
        return next
    }

    fun getRecentIds(ctx: Context): List<String> {
        val raw = sp(ctx).getString(KEY_RECENTS, "") ?: ""
        return raw.split(",").filter { it.isNotBlank() }.take(10)
    }

    fun pushRecent(ctx: Context, channelId: String): List<String> {
        val list = getRecentIds(ctx).toMutableList()
        list.remove(channelId)
        list.add(0, channelId)
        val trimmed = list.take(10)
        sp(ctx).edit().putString(KEY_RECENTS, trimmed.joinToString(",")).apply()
        return trimmed
    }

    fun getBufferProfile(ctx: Context): XtreamBufferProfile {
        val name = sp(ctx).getString(KEY_BUFFER, XtreamBufferProfile.BALANCED.name)
        return runCatching { XtreamBufferProfile.valueOf(name ?: "") }
            .getOrDefault(XtreamBufferProfile.BALANCED)
    }

    fun setBufferProfile(ctx: Context, profile: XtreamBufferProfile) {
        sp(ctx).edit().putString(KEY_BUFFER, profile.name).apply()
    }

    fun isKidsMode(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_KIDS, false)

    fun setKidsMode(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean(KEY_KIDS, enabled).apply()
    }

    fun getKidsPin(ctx: Context): String = sp(ctx).getString(KEY_KIDS_PIN, "") ?: ""

    fun setKidsPin(ctx: Context, pin: String) {
        sp(ctx).edit().putString(KEY_KIDS_PIN, pin.trim()).apply()
    }

    fun toggleStreamFormat(url: String): String {
        val u = url.trim()
        return when {
            u.endsWith(".m3u8", ignoreCase = true) -> u.dropLast(5) + ".ts"
            u.endsWith(".ts", ignoreCase = true) -> u.dropLast(3) + ".m3u8"
            else -> u
        }
    }

    fun exportBackupJson(ctx: Context): String {
        val obj = JSONObject()
        obj.put("favs", JSONArray(getFavIds(ctx).toList()))
        obj.put("recents", JSONArray(getRecentIds(ctx)))
        obj.put("buffer", getBufferProfile(ctx).name)
        obj.put("kidsMode", isKidsMode(ctx))
        val accs = XtreamAccountsManager.loadAccounts(ctx)
        val accArr = JSONArray()
        for (a in accs) {
            val ao = JSONObject()
            ao.put("id", a.id)
            ao.put("label", a.label)
            ao.put("serverUrl", a.serverUrl)
            ao.put("username", a.username)
            ao.put("password", a.password)
            ao.put("enabled", a.enabled)
            accArr.put(ao)
        }
        obj.put("accounts", accArr)
        return obj.toString()
    }

    fun importBackupJson(ctx: Context, jsonText: String): Boolean {
        return runCatching {
            val obj = JSONObject(jsonText.trim())
            val favArr = obj.optJSONArray("favs")
            if (favArr != null) {
                val set = mutableSetOf<String>()
                for (i in 0 until favArr.length()) set.add(favArr.optString(i))
                sp(ctx).edit().putStringSet(KEY_FAVS, set).apply()
            }
            val recArr = obj.optJSONArray("recents")
            if (recArr != null) {
                val list = mutableListOf<String>()
                for (i in 0 until recArr.length()) list.add(recArr.optString(i))
                sp(ctx).edit().putString(KEY_RECENTS, list.joinToString(",")).apply()
            }
            val buf = obj.optString("buffer", "")
            if (buf.isNotBlank()) {
                runCatching { setBufferProfile(ctx, XtreamBufferProfile.valueOf(buf)) }
            }
            val accArr = obj.optJSONArray("accounts")
            if (accArr != null && accArr.length() > 0) {
                val imported = mutableListOf<XtreamAccount>()
                for (i in 0 until accArr.length()) {
                    val ao = accArr.optJSONObject(i) ?: continue
                    val host = ao.optString("serverUrl", "").trim()
                    val user = ao.optString("username", "").trim()
                    val pass = ao.optString("password", "").trim()
                    if (host.isBlank() || user.isBlank() || pass.isBlank()) continue
                    imported.add(
                        XtreamAccount(
                            id = ao.optString("id", "").ifBlank { "imp_$i" },
                            label = ao.optString("label", "حساب ${i + 1}"),
                            serverUrl = host,
                            username = user,
                            password = pass,
                            enabled = ao.optBoolean("enabled", true)
                        )
                    )
                }
                if (imported.isNotEmpty()) {
                    XtreamAccountsManager.saveAccounts(ctx, imported)
                }
            }
            true
        }.getOrDefault(false)
    }
}

object XtreamEpgHelper {
    private fun decodeMaybeBase64(raw: String): String {
        val s = raw.trim()
        if (s.isBlank()) return ""
        return runCatching {
            val decoded = String(Base64.decode(s, Base64.DEFAULT), Charsets.UTF_8).trim()
            if (decoded.isNotBlank() && decoded.none { it.code < 32 && it != '\n' }) decoded else s
        }.getOrDefault(s)
    }

    suspend fun fetchShortEpgNow(account: XtreamAccount, channelId: String): String = withContext(Dispatchers.IO) {
        val sid = channelId.substringAfterLast("_").trim()
        if (sid.isBlank() || account.serverUrl.isBlank()) return@withContext "لا يوجد دليل برامج"
        runCatching {
            val base = account.serverUrl.trim().trimEnd('/')
            val u = URLEncoder.encode(account.username.trim(), "UTF-8")
            val p = URLEncoder.encode(account.password.trim(), "UTF-8")
            val api = "$base/player_api.php?username=$u&password=$p&action=get_short_epg&stream_id=$sid&limit=2"
            val conn = (URL(api).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "ABDELHAK-TV/11.2")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return@withContext "لا يتوفر EPG حالياً"
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val arr = JSONObject(body).optJSONArray("epg_listings") ?: return@withContext "لا يتوفر EPG"
            if (arr.length() == 0) return@withContext "لا يتوفر EPG"
            val nowItem = arr.optJSONObject(0) ?: return@withContext "لا يتوفر EPG"
            val title = decodeMaybeBase64(nowItem.optString("title", ""))
            val start = nowItem.optString("start", "").takeLast(8).take(5)
            val end = nowItem.optString("end", "").takeLast(8).take(5)
            if (title.isBlank()) "لا يتوفر EPG"
            else if (start.isNotBlank() && end.isNotBlank()) "📺 $title ($start - $end)"
            else "📺 $title"
        }.getOrDefault("تعذّر جلب EPG")
    }
}


object XtreamSmartOrganizer {
    private val COUNTRY_RULES = listOf(
        "🇩🇿 الجزائر" to listOf("dz", "alger", "algérie", "algeria", "الجزائر", "جزائر", "entv", "echorouk", "ennahar", "elbilad", "samira tv", "al24", "bahia"),
        "🇲🇦 المغرب" to listOf("ma:", "ma ", "morocco", "maroc", "المغرب", "مغرب", "2m", "arryadia", "al aoula", "medi1"),
        "🇹🇳 تونس" to listOf("tn:", "tn ", "tunisia", "tunisie", "تونس", "watania", "elhiwar", "nessma", "hannibal"),
        "🇱🇾 ليبيا" to listOf("ly:", "libya", "ليبيا"),
        "🇲🇷 موريتانيا" to listOf("mr:", "mauritania", "موريتانيا"),
        "🇪🇬 مصر" to listOf("eg:", "eg ", "egypt", "مصر", "dmc", "cbc", "ontime", "on e", "alhayat", "nile"),
        "🇸🇦 السعودية" to listOf("sa:", "ksa", "saudi", "السعودية", "سعودي", "ssc", "mbc", "rotana", "al arabiya", "saudi sport"),
        "🇶🇦 قطر" to listOf("qa:", "qatar", "قطر", "alkass", "al jazeera", "aljazeera"),
        "🇦🇪 الإمارات" to listOf("ae:", "uae", "emirat", "الإمارات", "امارات", "dubai", "abu dhabi", "ad sport", "osn"),
        "🇮🇶 العراق" to listOf("iq:", "iraq", "العراق", "عراق"),
        "🇸🇾 سوريا" to listOf("sy:", "syria", "سوريا"),
        "🇱🇧 لبنان" to listOf("lb:", "lebanon", "لبنان", "mtv lb", "lbc", "al jadeed"),
        "🇯🇴 الأردن" to listOf("jo:", "jordan", "الأردن", "اردن"),
        "🇵🇸 فلسطين" to listOf("ps:", "palestine", "فلسطين"),
        "🇰🇼 الكويت" to listOf("kw:", "kuwait", "الكويت"),
        "🇴🇲 عُمان" to listOf("om:", "oman", "عمان"),
        "🇧🇭 البحرين" to listOf("bh:", "bahrain", "البحرين"),
        "🇾🇪 اليمن" to listOf("ye:", "yemen", "اليمن"),
        "🇸🇩 السودان" to listOf("sd:", "sudan", "السودان"),
        "🇫🇷 فرنسا" to listOf("fr:", "fr ", "france", "french", "فرنسا", "canal+", "tf1", "bfm", "rmc", "m6"),
        "🇪🇸 إسبانيا" to listOf("es:", "spain", "españa", "إسبانيا", "movistar", "la liga"),
        "🇬🇧 بريطانيا" to listOf("uk:", "gb:", "united kingdom", "بريطانيا", "sky sport", "bbc", "itv", "tnt sport"),
        "🇩🇪 ألمانيا" to listOf("de:", "germany", "deutsch", "ألمانيا", "zdf", "dazn de"),
        "🇮🇹 إيطاليا" to listOf("it:", "italy", "italia", "إيطاليا", "rai ", "sky it"),
        "🇹🇷 تركيا" to listOf("tr:", "turkey", "turk", "تركيا", "trt "),
        "🇺🇸 أمريكا" to listOf("us:", "usa", "united states", "أمريكا", "espn", "fox ")
    )

    fun isSports(ch: TvChannel): Boolean {
        val hay = "${ch.group} ${ch.name}".lowercase()
        return listOf(
            "sport", "رياض", "bein", "ssc", "alkass", "koora", "dazn",
            "eurosport", "rmc sport", "canal+ sport", "canal+ foot",
            "ad sport", "dubai sport", "on sport", "ontime", "arryadia",
            "sky sport", "tnt sport", "arena sport", "fox sport", "espn", "laliga", "serie a"
        ).any { hay.contains(it) }
    }

    fun isNews(ch: TvChannel): Boolean {
        val hay = "${ch.group} ${ch.name}".lowercase()
        return listOf(
            "news", "أخبار", "اخبار", "jazeera", "arabiya", "france 24",
            "sky news", "bbc", "cnn", "dw ", "trt ", "al24", "echorouk news", "ennahar"
        ).any { hay.contains(it) }
    }

    fun isKids(ch: TvChannel): Boolean {
        val hay = "${ch.group} ${ch.name}".lowercase()
        return listOf(
            "kid", "أطفال", "اطفال", "cartoon", "spacetoon", "mbc 3",
            "baraem", "jeem", "disney", "nick", "toyor", "karameesh"
        ).any { hay.contains(it) }
    }

    fun isIslamic(ch: TvChannel): Boolean {
        val hay = "${ch.group} ${ch.name}".lowercase()
        return listOf(
            "islam", "إسلام", "اسلام", "قرآن", "قران", "quran", "coran",
            "sunnah", "makkah", "madinah", "iqraa", "almajd", "al majd", "religious", "ديني"
        ).any { hay.contains(it) }
    }

    fun detectCountry(ch: TvChannel): String {
        val g = ch.group.lowercase()
        val n = ch.name.lowercase()
        for ((label, keys) in COUNTRY_RULES) {
            if (keys.any { g.contains(it) }) return label
        }
        for ((label, keys) in COUNTRY_RULES) {
            if (keys.any { n.contains(it) }) return label
        }
        return "🌍 أخرى / دولية"
    }

    fun sortPriority(ch: TvChannel): Int {
        val c = detectCountry(ch)
        return when {
            isSports(ch) && c.contains("الجزائر") -> 1000
            c.contains("الجزائر") -> 900
            isSports(ch) -> 850
            c.contains("المغرب") || c.contains("تونس") || c.contains("ليبيا") || c.contains("موريتانيا") -> 750
            c.contains("قطر") || c.contains("السعودية") || c.contains("مصر") || c.contains("الإمارات") -> 650
            isIslamic(ch) -> 550
            isNews(ch) -> 500
            isKids(ch) -> 450
            else -> 100
        }
    }
}

@Composable
fun XtreamHubScreen(
    allChannels: List<TvChannel>,
    onPlayChannel: (TvChannel) -> Unit,
    onManageAccounts: () -> Unit,
    onRefreshSync: () -> Unit,
    onClose: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var accounts by remember { mutableStateOf(XtreamAccountsManager.loadAccounts(ctx)) }
    val enabledAccounts = remember(accounts) { accounts.filter { it.enabled } }
    var selectedAccountId by remember { mutableStateOf(enabledAccounts.firstOrNull()?.id ?: accounts.firstOrNull()?.id ?: "") }
    val activeAccount = remember(accounts, selectedAccountId) {
        accounts.firstOrNull { it.id == selectedAccountId } ?: enabledAccounts.firstOrNull() ?: accounts.firstOrNull()
    }

    var favIds by remember { mutableStateOf(XtreamHubStore.getFavIds(ctx)) }
    var recentIds by remember { mutableStateOf(XtreamHubStore.getRecentIds(ctx)) }
    var bufferProfile by remember { mutableStateOf(XtreamHubStore.getBufferProfile(ctx)) }
    var kidsMode by remember { mutableStateOf(XtreamHubStore.isKidsMode(ctx)) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var smartMode by remember { mutableStateOf(true) }
    var selectedCategory by remember { mutableStateOf("الكل") }
    var selectedCountryChip by remember { mutableStateOf("الكل") }
    var epgTextMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var loadingEpgId by remember { mutableStateOf<String?>(null) }

    // Filter only Xtream channels (and optionally scope by active account)
    val xtreamAll = remember(allChannels, activeAccount) {
        val onlyXt = allChannels.filter { it.sourceId.startsWith("xtream_") }
        if (activeAccount != null && enabledAccounts.size > 1) {
            onlyXt.filter { it.sourceId == "xtream_${activeAccount.id}" }
        } else {
            onlyXt
        }
    }

    val kidsFiltered = remember(xtreamAll, kidsMode) {
        if (!kidsMode) xtreamAll
        else xtreamAll.filter { ch ->
            val g = ch.group.lowercase()
            val n = ch.name.lowercase()
            g.contains("أطفال") || g.contains("اطفال") || g.contains("kid") || g.contains("cart") ||
                g.contains("islam") || g.contains("إسلام") || g.contains("quran") || g.contains("doc") ||
                n.contains("spacetoon") || n.contains("mbc 3") || n.contains("cartoon") || n.contains("kids")
        }
    }

    val countryChips = remember(kidsFiltered) {
        val counts = kidsFiltered.groupingBy { XtreamSmartOrganizer.detectCountry(it) }.eachCount()
        val ordered = counts.entries.sortedWith(
            compareByDescending<Map.Entry<String, Int>> {
                when {
                    it.key.contains("الجزائر") -> 1000
                    it.key.contains("المغرب") || it.key.contains("تونس") || it.key.contains("ليبيا") -> 800
                    it.key.contains("مصر") || it.key.contains("السعودية") || it.key.contains("قطر") || it.key.contains("الإمارات") -> 600
                    it.key.contains("فرنسا") || it.key.contains("إسبانيا") || it.key.contains("بريطانيا") -> 400
                    it.key.contains("أخرى") -> -100
                    else -> 100
                }
            }.thenByDescending { it.value }
        )
        listOf("الكل" to kidsFiltered.size) + ordered.map { it.key to it.value }
    }

    val categories = remember(kidsFiltered, smartMode, favIds) {
        if (smartMode) {
            listOf(
                "الكل" to kidsFiltered.size,
                "⚽ الرياضة" to kidsFiltered.count { XtreamSmartOrganizer.isSports(it) },
                "⭐ المفضلة" to kidsFiltered.count { it.id in favIds },
                "📰 الأخبار" to kidsFiltered.count { XtreamSmartOrganizer.isNews(it) },
                "🧸 الأطفال" to kidsFiltered.count { XtreamSmartOrganizer.isKids(it) },
                "🕌 الإسلامية" to kidsFiltered.count { XtreamSmartOrganizer.isIslamic(it) }
            )
        } else {
            val counts = kidsFiltered.groupingBy { it.group.ifBlank { "عام" } }.eachCount()
            listOf("الكل" to kidsFiltered.size, "⭐ المفضلة" to kidsFiltered.count { it.id in favIds }) +
                counts.entries.sortedByDescending { it.value }.map { it.key to it.value }
        }
    }

    val displayedChannels = remember(kidsFiltered, smartMode, selectedCategory, selectedCountryChip, searchQuery, favIds) {
        val byCat = if (smartMode) {
            when (selectedCategory) {
                "الكل" -> kidsFiltered
                "⚽ الرياضة" -> kidsFiltered.filter { XtreamSmartOrganizer.isSports(it) }
                "⭐ المفضلة" -> kidsFiltered.filter { it.id in favIds }
                "📰 الأخبار" -> kidsFiltered.filter { XtreamSmartOrganizer.isNews(it) }
                "🧸 الأطفال" -> kidsFiltered.filter { XtreamSmartOrganizer.isKids(it) }
                "🕌 الإسلامية" -> kidsFiltered.filter { XtreamSmartOrganizer.isIslamic(it) }
                else -> kidsFiltered
            }
        } else {
            when (selectedCategory) {
                "الكل" -> kidsFiltered
                "⭐ المفضلة" -> kidsFiltered.filter { it.id in favIds }
                else -> kidsFiltered.filter { it.group.ifBlank { "عام" } == selectedCategory }
            }
        }
        val byCountry = if (smartMode && selectedCountryChip != "الكل") {
            byCat.filter { XtreamSmartOrganizer.detectCountry(it) == selectedCountryChip }
        } else byCat
        val q = searchQuery.trim()
        val bySearch = if (q.isBlank()) byCountry else byCountry.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.group.contains(q, ignoreCase = true) ||
                XtreamSmartOrganizer.detectCountry(it).contains(q, ignoreCase = true)
        }
        if (smartMode) bySearch.sortedByDescending { XtreamSmartOrganizer.sortPriority(it) } else bySearch
    }

    val recentChannels = remember(kidsFiltered, recentIds) {
        recentIds.mapNotNull { id -> kidsFiltered.firstOrNull { it.id == id } }
    }

    // Smart switch suggestion if active account reached max connections
    val alternateAvailableAccount = remember(enabledAccounts, activeAccount) {
        if (activeAccount != null && activeAccount.maxCons > 0 && activeAccount.activeCons >= activeAccount.maxCons) {
            enabledAccounts.firstOrNull { it.id != activeAccount.id && (it.maxCons <= 0 || it.activeCons < it.maxCons) }
        } else null
    }

    if (showBackupDialog) {
        BackupRestoreDialog(
            onDismiss = { showBackupDialog = false },
            onRestored = {
                accounts = XtreamAccountsManager.loadAccounts(ctx)
                favIds = XtreamHubStore.getFavIds(ctx)
                recentIds = XtreamHubStore.getRecentIds(ctx)
                bufferProfile = XtreamHubStore.getBufferProfile(ctx)
                onRefreshSync()
            }
        )
    }

    if (showPinDialog) {
        KidsModePinDialog(
            currentlyEnabled = kidsMode,
            onDismiss = { showPinDialog = false },
            onToggle = { enabled ->
                kidsMode = enabled
                XtreamHubStore.setKidsMode(ctx, enabled)
                selectedCategory = "الكل"
                showPinDialog = false
            }
        )
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(XBg)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Premium Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF0A2429), Color(0xFF101827))
                        )
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("👑", fontSize = 16.sp)
                        Text(
                            "Xtream VIP Hub",
                            color = XGold,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.sp
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(XCyan.copy(0.22f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text("${kidsFiltered.size} قناة", color = XCyan, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(
                        "قسم اشتراكاتك المنفصل · بدون حذف تلقائي للروابط",
                        color = XAsh,
                        fontSize = 10.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (kidsMode) XEmerald.copy(0.25f) else Color.White.copy(0.08f))
                        .border(0.8.dp, if (kidsMode) XEmerald else Color.White.copy(0.18f), RoundedCornerShape(10.dp))
                        .clickable { showPinDialog = true }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(if (kidsMode) "🧸 أطفال ON" else "🧸 أطفال", color = if (kidsMode) XEmerald else Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = { showBackupDialog = true }, modifier = Modifier.size(34.dp)) {
                    Text("💾", fontSize = 15.sp)
                }
                IconButton(onClick = {
                    accounts = XtreamAccountsManager.loadAccounts(ctx)
                    onRefreshSync()
                }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Refresh, "تحديث", tint = XCyan, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Close, "إغلاق", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. VIP Account Info Card
                item(key = "vip_card") {
                    if (activeAccount == null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(XCard)
                                .border(1.dp, XCyan.copy(0.45f), RoundedCornerShape(16.dp))
                                .padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("لم يتم إضافة أي حساب Xtream بعد", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Button(
                                onClick = onManageAccounts,
                                colors = ButtonDefaults.buttonColors(containerColor = XCyan)
                            ) {
                                Text("➕ إضافة حساب Xtream", color = Color(0xFF061018), fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    } else {
                        val (stText, stOk) = activeAccount.statusBadge()
                        val days = activeAccount.daysRemaining()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF0F2B31), Color(0xFF131B2E))
                                    )
                                )
                                .border(1.dp, XCyan.copy(0.5f), RoundedCornerShape(16.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(activeAccount.label, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                    Text(
                                        "$stText · ${activeAccount.typeLabel()}${if (days != null) " · متبقٍ $days يوم" else ""}",
                                        color = if (stOk) XEmerald else XRed,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                TextButton(onClick = onManageAccounts) {
                                    Text("⚙ الحسابات", color = XGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            // Buffer Profile + Connections Bar
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "الاتصالات: ${activeAccount.activeCons}/${if (activeAccount.maxCons > 0) activeAccount.maxCons else "∞"}",
                                    color = XAsh,
                                    fontSize = 10.5.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    XtreamBufferProfile.values().forEach { bp ->
                                        val sel = bufferProfile == bp
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(99.dp))
                                                .background(if (sel) XGold.copy(0.24f) else Color.White.copy(0.06f))
                                                .border(0.6.dp, if (sel) XGold else Color.White.copy(0.14f), RoundedCornerShape(99.dp))
                                                .clickable {
                                                    bufferProfile = bp
                                                    XtreamHubStore.setBufferProfile(ctx, bp)
                                                    Toast.makeText(ctx, "وضع التخزين المؤقت: ${bp.label}", Toast.LENGTH_SHORT).show()
                                                }
                                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                        ) {
                                            Text(bp.label, color = if (sel) XGold else XAsh, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }

                            // Multi-account switcher if >1 account
                            if (enabledAccounts.size > 1) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(enabledAccounts, key = { it.id }) { acc ->
                                        val sel = acc.id == activeAccount.id
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(99.dp))
                                                .background(if (sel) XCyan else Color.White.copy(0.08f))
                                                .clickable {
                                                    selectedAccountId = acc.id
                                                    selectedCategory = "الكل"
                                                }
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                acc.label,
                                                color = if (sel) Color(0xFF04131A) else Color.White,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }

                            // Smart switch recommendation when maxed out
                            if (alternateAvailableAccount != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(XGold.copy(0.15f))
                                        .clickable {
                                            selectedAccountId = alternateAvailableAccount.id
                                            selectedCategory = "الكل"
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "⚠ الحساب ممتلئ! اضغط للتبديل إلى ${alternateAvailableAccount.label}",
                                        color = XGold,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text("تبديل →", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }

                // 2. Recent channels shelf
                if (recentChannels.isNotEmpty()) {
                    item(key = "recents_shelf") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("🕒 آخر القنوات المشاهَدة", color = XGold, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(recentChannels, key = { "rec_${it.id}" }) { ch ->
                                    Column(
                                        modifier = Modifier
                                            .width(104.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(XCard)
                                            .border(0.7.dp, Color.White.copy(0.14f), RoundedCornerShape(12.dp))
                                            .clickable {
                                                recentIds = XtreamHubStore.pushRecent(ctx, ch.id)
                                                onPlayChannel(ch)
                                            }
                                            .padding(8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        ChannelLogoBadge(
                                            name = ch.name,
                                            logoUrl = ch.logoUrl
                                        )
                                        Text(
                                            ch.name,
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Search Bar
                item(key = "xt_search") {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("ابحث داخل قنوات Xtream فقط...", fontSize = 12.sp, color = XAsh) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )
                }

                // 4. Smart Mode Toggle + Category Chips + Country Chips
                item(key = "xt_mode_toggle") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (smartMode) XEmerald.copy(0.24f) else XCard)
                                .border(0.8.dp, if (smartMode) XEmerald else Color.White.copy(0.14f), RoundedCornerShape(10.dp))
                                .clickable {
                                    smartMode = true
                                    selectedCategory = "الكل"
                                    selectedCountryChip = "الكل"
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("⚡ فرز ذكي (رياضة ودول)", color = if (smartMode) XEmerald else Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (!smartMode) XCyan.copy(0.24f) else XCard)
                                .border(0.8.dp, if (!smartMode) XCyan else Color.White.copy(0.14f), RoundedCornerShape(10.dp))
                                .clickable {
                                    smartMode = false
                                    selectedCategory = "الكل"
                                    selectedCountryChip = "الكل"
                                }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("📁 باقات السيرفر الأصلية", color = if (!smartMode) XCyan else Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                item(key = "xt_categories") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(categories, key = { it.first }) { (cat, count) ->
                            val sel = selectedCategory == cat
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(
                                        if (sel) Brush.horizontalGradient(listOf(XCyan, XEmerald))
                                        else Brush.horizontalGradient(listOf(XCard, XCard))
                                    )
                                    .border(
                                        0.7.dp,
                                        if (sel) Color.White.copy(0.45f) else Color.White.copy(0.14f),
                                        RoundedCornerShape(99.dp)
                                    )
                                    .clickable { selectedCategory = cat }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    "$cat ($count)",
                                    color = if (sel) Color(0xFF051318) else Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                if (smartMode && countryChips.size > 1) {
                    item(key = "xt_countries") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(countryChips, key = { "ct_${it.first}" }) { (ctry, cnt) ->
                                val sel = selectedCountryChip == ctry
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(if (sel) XGold.copy(0.28f) else Color.White.copy(0.05f))
                                        .border(0.7.dp, if (sel) XGold else Color.White.copy(0.12f), RoundedCornerShape(99.dp))
                                        .clickable { selectedCountryChip = ctry }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        "$ctry ($cnt)",
                                        color = if (sel) XGold else Color.White.copy(0.86f),
                                        fontSize = 10.5.sp,
                                        fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Channel Cards
                if (displayedChannels.isEmpty()) {
                    item(key = "xt_empty") {
                        Text(
                            "لا توجد قنوات مطابقة في هذا التصنيف حالياً.",
                            color = XAsh,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }
                } else {
                    items(displayedChannels.take(400), key = { it.id }) { ch ->
                        val isFav = ch.id in favIds
                        val epg = epgTextMap[ch.id]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(XCard)
                                .border(0.8.dp, if (isFav) XGold.copy(0.55f) else Color.White.copy(0.10f), RoundedCornerShape(14.dp))
                                .clickable {
                                    recentIds = XtreamHubStore.pushRecent(ctx, ch.id)
                                    onPlayChannel(ch)
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ChannelLogoBadge(
                                name = ch.name,
                                logoUrl = ch.logoUrl
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(XEmerald)
                                    )
                                    Text(
                                        ch.name,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    "${ch.group.ifBlank { "عام" }} · ${if (ch.url.endsWith(".m3u8", true)) "HLS" else "TS"} + احتياطي",
                                    color = XAsh,
                                    fontSize = 10.sp,
                                    maxLines = 1
                                )
                                if (!epg.isNullOrBlank()) {
                                    Text(epg, color = XCyan, fontSize = 9.8.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (activeAccount != null) {
                                TextButton(
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                    onClick = {
                                        loadingEpgId = ch.id
                                        scope.launch {
                                            val info = XtreamEpgHelper.fetchShortEpgNow(activeAccount, ch.id)
                                            epgTextMap = epgTextMap + (ch.id to info)
                                            loadingEpgId = null
                                        }
                                    }
                                ) {
                                    Text(if (loadingEpgId == ch.id) "..." else "EPG", color = XCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            IconButton(
                                onClick = { favIds = XtreamHubStore.toggleFav(ctx, ch.id) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Star,
                                    "مفضلة",
                                    tint = if (isFav) XGold else Color.White.copy(0.28f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KidsModePinDialog(
    currentlyEnabled: Boolean,
    onDismiss: () -> Unit,
    onToggle: (Boolean) -> Unit
) {
    val ctx = LocalContext.current
    val savedPin = remember { XtreamHubStore.getKidsPin(ctx) }
    var inputPin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(XCard)
                .border(1.dp, XEmerald.copy(0.5f), RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                if (currentlyEnabled) "إيقاف وضع الأطفال 🧸" else "تفعيل وضع الأطفال 🧸",
                color = XEmerald,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.5.sp
            )
            Text(
                if (currentlyEnabled) "أدخل الرمز القصير لإيقاف الوضع (إن وجد)" else "يُظهر قنوات الأطفال والإسلامية والوثائقيات فقط. يمكنك وضع رمز اختياري (4 أرقام).",
                color = XAsh,
                fontSize = 11.sp
            )
            OutlinedTextField(
                value = inputPin,
                onValueChange = { inputPin = it.take(6) },
                label = { Text("الرمز القصير (اختياري)", fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (errorMsg.isNotBlank()) {
                Text(errorMsg, color = XRed, fontSize = 11.sp)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = XEmerald),
                    onClick = {
                        if (currentlyEnabled) {
                            if (savedPin.isNotBlank() && inputPin.trim() != savedPin) {
                                errorMsg = "الرمز غير صحيح"
                                return@Button
                            }
                            onToggle(false)
                        } else {
                            if (inputPin.isNotBlank()) XtreamHubStore.setKidsPin(ctx, inputPin.trim())
                            onToggle(true)
                        }
                    }
                ) {
                    Text(if (currentlyEnabled) "إيقاف" else "تفعيل", color = Color(0xFF04130D), fontWeight = FontWeight.ExtraBold)
                }
                OutlinedButton(onClick = onDismiss) {
                    Text("إلغاء", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun BackupRestoreDialog(
    onDismiss: () -> Unit,
    onRestored: () -> Unit
) {
    val ctx = LocalContext.current
    var pasteText by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(XCard)
                .border(1.dp, XGold.copy(0.55f), RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("💾 نسخ احتياطي واستعادة (Xtream Hub)", color = XGold, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            Text("يحفظ حسابات Xtream ومفضلتك وآخر القنوات في الحافظة لاستعادتها في أي تحديث قادم.", color = XAsh, fontSize = 10.5.sp)
            Button(
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = XGold),
                onClick = {
                    val json = XtreamHubStore.exportBackupJson(ctx)
                    val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("abdelhak_tv_backup", json))
                    msg = "تم نسخ النسخة الاحتياطية إلى الحافظة ✅"
                }
            ) {
                Text("نسخ البيانات إلى الحافظة", color = Color(0xFF0A0D12), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
            }
            OutlinedTextField(
                value = pasteText,
                onValueChange = { pasteText = it },
                label = { Text("الصق نص النسخة الاحتياطية هنا للاستعادة", fontSize = 10.5.sp) },
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
            if (msg.isNotBlank()) {
                Text(msg, color = XEmerald, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = XCyan),
                    onClick = {
                        if (pasteText.isBlank()) {
                            msg = "الصق النص أولاً"
                            return@Button
                        }
                        val ok = XtreamHubStore.importBackupJson(ctx, pasteText)
                        if (ok) {
                            msg = "تمت الاستعادة بنجاح ✅"
                            onRestored()
                        } else {
                            msg = "تعذّر قراءة النص، تأكد من النسخة"
                        }
                    }
                ) {
                    Text("استعادة", color = Color(0xFF04131A), fontWeight = FontWeight.ExtraBold)
                }
                OutlinedButton(onClick = onDismiss) {
                    Text("إغلاق", color = Color.White)
                }
            }
        }
    }
}
