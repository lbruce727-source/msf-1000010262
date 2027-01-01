package com.abdelhak.haktv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.TimeZone

data class UpcomingMatchAlert(
    val fixture: MatchFixture,
    val minutesUntilKickoff: Int,
    val matchedChannel: TvChannel?,
    val suggestedBroadcaster: String
)

object SmartMatchEngine {
    private val TIME_RX = Regex("(\\d{1,2}):(\\d{2})")

    // Competition -> preferred legal/Arabic broadcaster hints (matches user's loaded channels / Xtream)
    private fun broadcasterHintsFor(fixture: MatchFixture): List<String> {
        val hay = "${fixture.league} ${fixture.homeTeam} ${fixture.awayTeam} ${fixture.channelHint}".lowercase()
        val hints = mutableListOf<String>()
        if (fixture.channelHint.isNotBlank()) hints.add(fixture.channelHint)
        when {
            hay.contains("champions") || hay.contains("أبطال أوروبا") || hay.contains("europa") ||
                hay.contains("premier") || hay.contains("إنجليزي") || hay.contains("laliga") || hay.contains("إسباني") ||
                hay.contains("ligue 1") || hay.contains("فرنسي") || hay.contains("bundesliga") || hay.contains("ألماني") ||
                hay.contains("caf") || hay.contains("afcon") || hay.contains("أمم إفريقيا") || hay.contains("أبطال إفريقيا") -> {
                hints.addAll(listOf("beIN Sports", "beIN", "بين سبور", "Canal+"))
            }
            hay.contains("saudi") || hay.contains("سعودي") || hay.contains("roshn") -> {
                hints.addAll(listOf("SSC", "MBC Action", "Thmanyah"))
            }
            hay.contains("algeria") || hay.contains("جزائر") || hay.contains("الرابطة") || hay.contains("mca") ||
                hay.contains("usma") || hay.contains("jsk") || hay.contains("crb") || hay.contains("ess") -> {
                hints.addAll(listOf("TV6", "TV1", "ENTV", "El-Heddaf", "الهداف", "الشبابية", "الجزائرية"))
            }
            hay.contains("serie a") || hay.contains("إيطالي") -> {
                hints.addAll(listOf("AD Sports", "أبو ظبي", "STARZPLAY", "beIN Sports"))
            }
            hay.contains("world") || hay.contains("كأس") || hay.contains("arab") || hay.contains("عرب") -> {
                hints.addAll(listOf("Al Kass", "الكأس", "beIN Sports", "AD Sports", "SSC"))
            }
        }
        hints.addAll(listOf("El-Heddaf", "TV6", "beIN", "SSC", "AD Sports", "Al Kass", "Sport"))
        return hints.distinct()
    }

    /**
     * Scores and selects the exact best channel from the user's loaded channels (including Xtream/M3U).
     * Never invents pirated streams — strictly selects from loaded channels.
     */
    fun findBestChannelForMatch(fixture: MatchFixture, channels: List<TvChannel>): TvChannel? {
        if (channels.isEmpty()) return null
        val hints = broadcasterHintsFor(fixture)
        var best: TvChannel? = null
        var bestScore = 0

        for (ch in channels) {
            if (!ch.isOnline) continue
            val nameL = ch.name.lowercase()
            val grpL = ch.group.lowercase()
            var score = 0
            for ((idx, hint) in hints.withIndex()) {
                val h = hint.lowercase()
                if (nameL.contains(h)) {
                    score += (100 - idx * 8).coerceAtLeast(15)
                    break
                }
            }
            if (grpL.contains("رياض") || grpL.contains("sport")) score += 18
            if (nameL.contains("hd") || nameL.contains("1080") || nameL.contains("fhd")) score += 6
            if (ch.pingMs in 1..400) score += 8
            if (score > bestScore) {
                bestScore = score
                best = ch
            }
        }
        return if (bestScore >= 25) best else null
    }

    /**
     * Optional Gemini AI refinement when the user has configured their Gemini API key.
     */
    suspend fun aiRefineMatchChannel(
        apiKey: String,
        fixture: MatchFixture,
        channels: List<TvChannel>
    ): TvChannel? = withContext(Dispatchers.IO) {
        val localBest = findBestChannelForMatch(fixture, channels)
        val key = apiKey.trim()
        if (key.isBlank() || channels.isEmpty()) return@withContext localBest
        val sportsSample = channels.filter {
            it.isOnline && (it.group.contains("رياض") || it.group.contains("sport", ignoreCase = true) ||
                it.name.contains("bein", ignoreCase = true) || it.name.contains("ssc", ignoreCase = true) ||
                it.name.contains("heddaf", ignoreCase = true) || it.name.contains("tv6", ignoreCase = true))
        }.take(35)
        if (sportsSample.isEmpty()) return@withContext localBest

        return@withContext runCatching {
            val listText = sportsSample.joinToString("\n") { "- ${it.id}: ${it.name}" }
            val prompt = "اختر أفضل قناة من القائمة التالية لبث مباراة ${fixture.homeTeam} ضد ${fixture.awayTeam} (${fixture.league}). أرجع فقط معرف القناة id بدون أي نص إضافي:\n$listText"
            val payload = JSONObject().put(
                "contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                )
            )
            val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$key"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 7000
                readTimeout = 9000
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode in 200..299) {
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()
                val pickId = JSONObject(raw)
                    .optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    .orEmpty()
                    .trim()
                sportsSample.firstOrNull { pickId.contains(it.id) } ?: localBest
            } else {
                conn.disconnect()
                localBest
            }
        }.getOrDefault(localBest)
    }

    /**
     * Checks matches happening right now or starting within the next 15 minutes (Africa/Algiers).
     */
    fun findUpcoming15MinAlert(
        fixtures: List<MatchFixture>,
        channels: List<TvChannel>
    ): UpcomingMatchAlert? {
        if (fixtures.isEmpty()) return null
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Africa/Algiers"))
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)

        val candidates = fixtures.mapNotNull { f ->
            if (f.isLive) {
                val bestCh = findBestChannelForMatch(f, channels)
                return@mapNotNull UpcomingMatchAlert(f, 0, bestCh, broadcasterHintsFor(f).firstOrNull().orEmpty())
            }
            val m = TIME_RX.find(f.timeLabel) ?: return@mapNotNull null
            val h = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val min = m.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            val matchMin = h * 60 + min
            val diff = matchMin - nowMin
            if (diff in -5..15) {
                val bestCh = findBestChannelForMatch(f, channels)
                UpcomingMatchAlert(f, diff.coerceAtLeast(0), bestCh, broadcasterHintsFor(f).firstOrNull().orEmpty())
            } else null
        }
        return candidates.minByOrNull { it.minutesUntilKickoff }
    }
}
