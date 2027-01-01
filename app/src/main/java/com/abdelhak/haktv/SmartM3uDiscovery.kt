package com.abdelhak.haktv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object SmartM3uDiscovery {
    data class DiscoveryResult(
        val playlists: List<PlaylistSource>,
        val channels: List<TvChannel>,
        val blockedCount: Int,
        val sourceCount: Int,
        val summary: String
    )

    // 101 strictly legal, public, free-to-air (FTA) M3U/M3U8 sources
    // Prioritizing Algeria, Maghreb, Tamazight, and Arabic countries first!
    private val VERIFIED_PUBLIC_SOURCES = listOf(
        // Algeria & Maghreb & Arabic priority
        M3uParser.PackSource("🇩🇿 قنوات الجزائر", "https://iptv-org.github.io/iptv/countries/dz.m3u", hintCountry = "🇩🇿 الجزائر"),
        M3uParser.PackSource("ⵣ أمازيغية (Tamazight)", "https://iptv-org.github.io/iptv/languages/tzm.m3u", hintCountry = "🇩🇿 الجزائر"),
        M3uParser.PackSource("🌍 باقة عربية شاملة", "https://iptv-org.github.io/iptv/languages/ara.m3u"),
        M3uParser.PackSource("🇲🇦 قنوات المغرب", "https://iptv-org.github.io/iptv/countries/ma.m3u", hintCountry = "🇲🇦 المغرب"),
        M3uParser.PackSource("🇹🇳 قنوات تونس", "https://iptv-org.github.io/iptv/countries/tn.m3u", hintCountry = "🇹🇳 تونس"),
        M3uParser.PackSource("🇱🇾 قنوات ليبيا", "https://iptv-org.github.io/iptv/countries/ly.m3u", hintCountry = "🇱🇾 ليبيا"),
        M3uParser.PackSource("🇲🇷 قنوات موريتانيا", "https://iptv-org.github.io/iptv/countries/mr.m3u", hintCountry = "🇲🇷 موريتانيا"),
        M3uParser.PackSource("🇪🇬 قنوات مصر", "https://iptv-org.github.io/iptv/countries/eg.m3u", hintCountry = "🇪🇬 مصر"),
        M3uParser.PackSource("🇸🇦 قنوات السعودية", "https://iptv-org.github.io/iptv/countries/sa.m3u", hintCountry = "🇸🇦 السعودية"),
        M3uParser.PackSource("🇶🇦 قنوات قطر", "https://iptv-org.github.io/iptv/countries/qa.m3u", hintCountry = "🇶🇦 قطر"),
        M3uParser.PackSource("🇦🇪 قنوات الإمارات", "https://iptv-org.github.io/iptv/countries/ae.m3u", hintCountry = "🇦🇪 الإمارات"),
        M3uParser.PackSource("🇵🇸 قنوات فلسطين", "https://iptv-org.github.io/iptv/countries/ps.m3u", hintCountry = "🇵🇸 فلسطين"),
        M3uParser.PackSource("🇸🇾 قنوات سوريا", "https://iptv-org.github.io/iptv/countries/sy.m3u", hintCountry = "🇸🇾 سوريا"),
        M3uParser.PackSource("🇾🇪 قنوات اليمن", "https://iptv-org.github.io/iptv/countries/ye.m3u", hintCountry = "🇾🇪 اليمن"),
        M3uParser.PackSource("🇯🇴 قنوات الأردن", "https://iptv-org.github.io/iptv/countries/jo.m3u", hintCountry = "🇯🇴 الأردن"),
        M3uParser.PackSource("🇮🇶 قنوات العراق", "https://iptv-org.github.io/iptv/countries/iq.m3u", hintCountry = "🇮🇶 العراق"),
        M3uParser.PackSource("🇰🇼 قنوات الكويت", "https://iptv-org.github.io/iptv/countries/kw.m3u", hintCountry = "🇰🇼 الكويت"),
        M3uParser.PackSource("🇱🇧 قنوات لبنان", "https://iptv-org.github.io/iptv/countries/lb.m3u", hintCountry = "🇱🇧 لبنان"),
        M3uParser.PackSource("🇴🇲 قنوات عُمان", "https://iptv-org.github.io/iptv/countries/om.m3u", hintCountry = "🇴🇲 عُمان"),
        M3uParser.PackSource("🇧🇭 قنوات البحرين", "https://iptv-org.github.io/iptv/countries/bh.m3u", hintCountry = "🇧🇭 البحرين"),
        M3uParser.PackSource("🇸🇩 قنوات السودان", "https://iptv-org.github.io/iptv/countries/sd.m3u", hintCountry = "🇸🇩 السودان"),

        // Curated HD & Global Languages (public FTA)
        M3uParser.PackSource("⭐ Free-TV HD المختارة", "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8"),
        M3uParser.PackSource("🇫🇷 باقة فرنسية عامة", "https://iptv-org.github.io/iptv/languages/fra.m3u"),
        M3uParser.PackSource("🇬🇧 باقة إنجليزية عامة", "https://iptv-org.github.io/iptv/languages/eng.m3u"),
        M3uParser.PackSource("🇪🇸 باقة إسبانية عامة", "https://iptv-org.github.io/iptv/languages/spa.m3u"),
        M3uParser.PackSource("🇹🇷 باقة تركية عامة", "https://iptv-org.github.io/iptv/languages/tur.m3u"),
        M3uParser.PackSource("🇩🇪 باقة ألمانية عامة", "https://iptv-org.github.io/iptv/languages/deu.m3u"),
        M3uParser.PackSource("🇮🇹 باقة إيطالية عامة", "https://iptv-org.github.io/iptv/languages/ita.m3u"),
        M3uParser.PackSource("🇳🇱 باقة هولندية عامة", "https://iptv-org.github.io/iptv/languages/nld.m3u"),
        M3uParser.PackSource("🇮🇳 باقة هندية عامة", "https://iptv-org.github.io/iptv/languages/hin.m3u"),
        M3uParser.PackSource("🇮🇩 باقة إندونيسية عامة", "https://iptv-org.github.io/iptv/languages/ind.m3u"),

        // International countries
        M3uParser.PackSource("🇫🇷 قنوات فرنسا", "https://iptv-org.github.io/iptv/countries/fr.m3u", hintCountry = "🇫🇷 فرنسا"),
        M3uParser.PackSource("🇪🇸 قنوات إسبانيا", "https://iptv-org.github.io/iptv/countries/es.m3u", hintCountry = "🇪🇸 إسبانيا"),
        M3uParser.PackSource("🇹🇷 قنوات تركيا", "https://iptv-org.github.io/iptv/countries/tr.m3u", hintCountry = "🇹🇷 تركيا"),
        M3uParser.PackSource("🇬🇧 قنوات بريطانيا", "https://iptv-org.github.io/iptv/countries/gb.m3u", hintCountry = "🇬🇧 بريطانيا"),
        M3uParser.PackSource("🇩🇪 قنوات ألمانيا", "https://iptv-org.github.io/iptv/countries/de.m3u", hintCountry = "🇩🇪 ألمانيا"),
        M3uParser.PackSource("🇮🇹 قنوات إيطاليا", "https://iptv-org.github.io/iptv/countries/it.m3u", hintCountry = "🇮🇹 إيطاليا"),
        M3uParser.PackSource("🇵🇹 قنوات البرتغال", "https://iptv-org.github.io/iptv/countries/pt.m3u", hintCountry = "🇵🇹 البرتغال"),
        M3uParser.PackSource("🇺🇸 قنوات أمريكا", "https://iptv-org.github.io/iptv/countries/us.m3u", hintCountry = "🇺🇸 أمريكا"),

        // Categories (SafeFilter always enforced!)
        M3uParser.PackSource("⚽ رياضة عامة", "https://iptv-org.github.io/iptv/categories/sports.m3u", hintCategory = "رياضة"),
        M3uParser.PackSource("🎬 أفلام مجانية", "https://iptv-org.github.io/iptv/categories/movies.m3u", hintCategory = "أفلام"),
        M3uParser.PackSource("📺 مسلسلات وترفيه", "https://iptv-org.github.io/iptv/categories/series.m3u", hintCategory = "ترفيه"),
        M3uParser.PackSource("📰 أخبار", "https://iptv-org.github.io/iptv/categories/news.m3u", hintCategory = "أخبار"),
        M3uParser.PackSource("🧸 أطفال", "https://iptv-org.github.io/iptv/categories/kids.m3u", hintCategory = "أطفال"),
        M3uParser.PackSource("👨‍👩‍👧 عائلي", "https://iptv-org.github.io/iptv/categories/family.m3u", hintCategory = "عائلي"),
        M3uParser.PackSource("🎨 أنمي وكرتون", "https://iptv-org.github.io/iptv/categories/animation.m3u", hintCategory = "أطفال"),
        M3uParser.PackSource("🕌 إسلامي وقرآن", "https://iptv-org.github.io/iptv/categories/religious.m3u", hintCategory = "إسلامي"),
        M3uParser.PackSource("🌍 وثائقي", "https://iptv-org.github.io/iptv/categories/documentary.m3u", hintCategory = "وثائقي"),
        M3uParser.PackSource("📺 قنوات عامة", "https://iptv-org.github.io/iptv/categories/general.m3u", hintCategory = "عام"),
        M3uParser.PackSource("🎭 ترفيه ومنوعات", "https://iptv-org.github.io/iptv/categories/entertainment.m3u", hintCategory = "ترفيه"),
        M3uParser.PackSource("🏛 ثقافة", "https://iptv-org.github.io/iptv/categories/culture.m3u", hintCategory = "ثقافة"),
        M3uParser.PackSource("🎓 تعليمية", "https://iptv-org.github.io/iptv/categories/education.m3u", hintCategory = "تعليم"),
        M3uParser.PackSource("🔬 علوم وتقنية", "https://iptv-org.github.io/iptv/categories/science.m3u", hintCategory = "وثائقي"),
        M3uParser.PackSource("💼 أعمال واقتصاد", "https://iptv-org.github.io/iptv/categories/business.m3u", hintCategory = "أخبار"),
        M3uParser.PackSource("🏕 طبيعة ومغامرات", "https://iptv-org.github.io/iptv/categories/outdoor.m3u", hintCategory = "وثائقي"),
        M3uParser.PackSource("🌿 استرخاء وهدوء", "https://iptv-org.github.io/iptv/categories/relax.m3u", hintCategory = "ثقافة"),
        M3uParser.PackSource("🏛 برلمانية ورسمية", "https://iptv-org.github.io/iptv/categories/legislative.m3u", hintCategory = "أخبار"),
        M3uParser.PackSource("🍳 طبخ", "https://iptv-org.github.io/iptv/categories/cooking.m3u", hintCategory = "ترفيه"),
        M3uParser.PackSource("✈️ سفر وطبيعة", "https://iptv-org.github.io/iptv/categories/travel.m3u", hintCategory = "وثائقي"),
        M3uParser.PackSource("😂 كوميديا", "https://iptv-org.github.io/iptv/categories/comedy.m3u", hintCategory = "ترفيه"),
        M3uParser.PackSource("🎞️ كلاسيكيات", "https://iptv-org.github.io/iptv/categories/classic.m3u", hintCategory = "أفلام"),
        M3uParser.PackSource("🌦️ طقس", "https://iptv-org.github.io/iptv/categories/weather.m3u", hintCategory = "أخبار"),
        M3uParser.PackSource("🚗 سيارات", "https://iptv-org.github.io/iptv/categories/auto.m3u", hintCategory = "ترفيه"),
        M3uParser.PackSource("🌿 نمط حياة", "https://iptv-org.github.io/iptv/categories/lifestyle.m3u", hintCategory = "ترفيه"),

        // Daily auto-updated FAST TV playlists (Samsung TV Plus, Pluto TV, Plex, Tubi, Roku)
        M3uParser.PackSource("📺 Samsung TV Plus · US", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/samsungtvplus_us.m3u"),
        M3uParser.PackSource("📺 Samsung TV Plus · GB", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/samsungtvplus_gb.m3u"),
        M3uParser.PackSource("📺 Samsung TV Plus · FR", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/samsungtvplus_fr.m3u"),
        M3uParser.PackSource("📺 Samsung TV Plus · ES", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/samsungtvplus_es.m3u"),
        M3uParser.PackSource("📺 Samsung TV Plus · IT", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/samsungtvplus_it.m3u"),
        M3uParser.PackSource("📺 Samsung TV Plus · DE", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/samsungtvplus_de.m3u"),
        M3uParser.PackSource("📺 Samsung TV Plus · CA", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/samsungtvplus_ca.m3u"),
        M3uParser.PackSource("📺 Samsung TV Plus · BR", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/samsungtvplus_br.m3u"),
        M3uParser.PackSource("📺 Samsung TV Plus · IN", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/samsungtvplus_in.m3u"),
        M3uParser.PackSource("🪐 Pluto TV · FR", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/plutotv_fr.m3u"),
        M3uParser.PackSource("🪐 Pluto TV · US", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/plutotv_us.m3u"),
        M3uParser.PackSource("🪐 Pluto TV · GB", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/plutotv_gb.m3u"),
        M3uParser.PackSource("🪐 Pluto TV · ES", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/plutotv_es.m3u"),
        M3uParser.PackSource("🪐 Pluto TV · IT", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/plutotv_it.m3u"),
        M3uParser.PackSource("🪐 Pluto TV · DE", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/plutotv_de.m3u"),
        M3uParser.PackSource("🎬 Plex TV · US", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/plex_us.m3u"),
        M3uParser.PackSource("🎬 Plex TV · FR", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/plex_fr.m3u"),
        M3uParser.PackSource("🎬 Plex TV · GB", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/plex_gb.m3u"),
        M3uParser.PackSource("🎬 Plex TV · ES", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/plex_es.m3u"),
        M3uParser.PackSource("🎬 Tubi Live · US", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/tubi_us.m3u"),
        M3uParser.PackSource("📡 Roku Live · US", "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/main/playlists/roku_us.m3u"),

        // Extra regional & global public FTA countries
        M3uParser.PackSource("🇨🇦 قنوات كندا", "https://iptv-org.github.io/iptv/countries/ca.m3u", hintCountry = "🇨🇦 كندا"),
        M3uParser.PackSource("🇧🇪 قنوات بلجيكا", "https://iptv-org.github.io/iptv/countries/be.m3u", hintCountry = "🇧🇪 بلجيكا"),
        M3uParser.PackSource("🇨🇭 قنوات سويسرا", "https://iptv-org.github.io/iptv/countries/ch.m3u", hintCountry = "🇨🇭 سويسرا"),
        M3uParser.PackSource("🇳🇱 قنوات هولندا", "https://iptv-org.github.io/iptv/countries/nl.m3u", hintCountry = "🇳🇱 هولندا"),
        M3uParser.PackSource("🇸🇪 قنوات السويد", "https://iptv-org.github.io/iptv/countries/se.m3u", hintCountry = "🇸🇪 السويد"),
        M3uParser.PackSource("🇵🇱 قنوات بولندا", "https://iptv-org.github.io/iptv/countries/pl.m3u", hintCountry = "🇵🇱 بولندا"),
        M3uParser.PackSource("🇷🇺 قنوات روسيا", "https://iptv-org.github.io/iptv/countries/ru.m3u", hintCountry = "🇷🇺 روسيا"),
        M3uParser.PackSource("🇯🇵 قنوات اليابان", "https://iptv-org.github.io/iptv/countries/jp.m3u", hintCountry = "🇯🇵 اليابان"),
        M3uParser.PackSource("🇰🇷 قنوات كوريا", "https://iptv-org.github.io/iptv/countries/kr.m3u", hintCountry = "🇰🇷 كوريا"),
        M3uParser.PackSource("🇮🇳 قنوات الهند", "https://iptv-org.github.io/iptv/countries/in.m3u", hintCountry = "🇮🇳 الهند"),
        M3uParser.PackSource("🇧🇷 قنوات البرازيل", "https://iptv-org.github.io/iptv/countries/br.m3u", hintCountry = "🇧🇷 البرازيل"),
        M3uParser.PackSource("🇲🇽 قنوات المكسيك", "https://iptv-org.github.io/iptv/countries/mx.m3u", hintCountry = "🇲🇽 المكسيك"),
        M3uParser.PackSource("🇦🇷 قنوات الأرجنتين", "https://iptv-org.github.io/iptv/countries/ar.m3u", hintCountry = "🇦🇷 الأرجنتين"),
        M3uParser.PackSource("🇸🇳 قنوات السنغال", "https://iptv-org.github.io/iptv/countries/sn.m3u", hintCountry = "🇸🇳 السنغال"),
        M3uParser.PackSource("🇨🇲 قنوات الكاميرون", "https://iptv-org.github.io/iptv/countries/cm.m3u", hintCountry = "🇨🇲 الكاميرون"),
        M3uParser.PackSource("🇳🇬 قنوات نيجيريا", "https://iptv-org.github.io/iptv/countries/ng.m3u", hintCountry = "🇳🇬 نيجيريا"),
        // ⚡ Pluto TV 6-Hour Auto-Updated HD FAST Playlists (BuddyChewChew/pluto)
        M3uParser.PackSource("⚡ Pluto TV HD (الكل)", "https://raw.githubusercontent.com/BuddyChewChew/pluto/refs/heads/main/pluto_all.m3u"),
        M3uParser.PackSource("⚡ Pluto TV HD فرنسا", "https://raw.githubusercontent.com/BuddyChewChew/pluto/refs/heads/main/pluto_fr.m3u", hintCountry = "🇫🇷 فرنسا"),
        M3uParser.PackSource("⚡ Pluto TV HD إسبانيا", "https://raw.githubusercontent.com/BuddyChewChew/pluto/refs/heads/main/pluto_es.m3u", hintCountry = "🇪🇸 إسبانيا"),
        M3uParser.PackSource("⚡ Pluto TV HD بريطانيا", "https://raw.githubusercontent.com/BuddyChewChew/pluto/refs/heads/main/pluto_gb.m3u", hintCountry = "🇬🇧 بريطانيا"),
        M3uParser.PackSource("⚡ Pluto TV HD أمريكا", "https://raw.githubusercontent.com/BuddyChewChew/pluto/refs/heads/main/pluto_us.m3u", hintCountry = "🇺🇸 أمريكا"),
        M3uParser.PackSource("⚡ Pluto TV HD ألمانيا", "https://raw.githubusercontent.com/BuddyChewChew/pluto/refs/heads/main/pluto_de.m3u", hintCountry = "🇩🇪 ألمانيا"),
        M3uParser.PackSource("⚡ Pluto TV HD إيطاليا", "https://raw.githubusercontent.com/BuddyChewChew/pluto/refs/heads/main/pluto_it.m3u", hintCountry = "🇮🇹 إيطاليا"),
        // 🏟 Apsattv Open Sports & LG FAST
        M3uParser.PackSource("🏟 Apsattv Sports (مفتوحة)", "https://www.apsattv.com/sportstv.m3u", hintCategory = "رياضة"),
        M3uParser.PackSource("📺 Apsattv LG FAST", "https://www.apsattv.com/lg.m3u")
    )

    // Fast Core Tier for instant light startup (Algeria + Arabic + Free-TV HD + Pluto HD + Apsattv Sports)
    private val CORE_FAST_SOURCES = listOf(
        M3uParser.PackSource("🇩🇿 قنوات الجزائر", "https://iptv-org.github.io/iptv/countries/dz.m3u", hintCountry = "🇩🇿 الجزائر"),
        M3uParser.PackSource("🌍 باقة عربية شاملة", "https://iptv-org.github.io/iptv/languages/ara.m3u"),
        M3uParser.PackSource("⭐ Free-TV HD المختارة", "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8"),
        M3uParser.PackSource("🏟 Apsattv Sports (مفتوحة)", "https://www.apsattv.com/sportstv.m3u", hintCategory = "رياضة"),
        M3uParser.PackSource("⚡ Pluto TV HD فرنسا", "https://raw.githubusercontent.com/BuddyChewChew/pluto/refs/heads/main/pluto_fr.m3u", hintCountry = "🇫🇷 فرنسا")
    )

    suspend fun discoverCoreFastOnly(): DiscoveryResult = withContext(Dispatchers.IO) {
        val (pls, rawChs, blocked) = M3uParser.fetchPackParallel(CORE_FAST_SOURCES)
        val deduped = rawChs.distinctBy { it.url.trim().lowercase() }
        val summary = "الانطلاق الخفيف ⚡ ${pls.size} مصادر أساسية · ${deduped.size} قناة جاهزة · حُجبت $blocked"
        DiscoveryResult(
            playlists = pls,
            channels = deduped,
            blockedCount = blocked,
            sourceCount = pls.size,
            summary = summary
        )
    }

    fun totalSourceCount(): Int = VERIFIED_PUBLIC_SOURCES.size

    private fun isTrustedFreeHost(url: String): Boolean {
        val u = url.lowercase().trim()
        if (!u.startsWith("https://")) return false
        if (!(u.endsWith(".m3u") || u.endsWith(".m3u8"))) return false
        val trusted = listOf(
            "iptv-org.github.io",
            "raw.githubusercontent.com/free-tv/",
            "raw.githubusercontent.com/iptv-org/",
            "raw.githubusercontent.com/junguler/",
            "raw.githubusercontent.com/samy",
            "raw.githubusercontent.com/buddychewchew/",
            "www.apsattv.com"
        )
        return trusted.any { u.contains(it) }
    }

    private fun askGeminiForPublicM3uUrls(apiKey: String): List<M3uParser.PackSource> {
        val key = apiKey.trim()
        if (key.isBlank()) return emptyList()
        return try {
            val prompt = "List up to 6 verified, free, legal, public IPTV M3U or M3U8 playlist URLs hosted on iptv-org.github.io or raw.githubusercontent.com/Free-TV/IPTV focused on Arabic, Algerian, Maghreb, Sports, Documentary, Kids, or News channels. Output ONLY raw URLs, one per line, with no extra text."
            val payload = JSONObject().put(
                "contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                )
            )
            // Active Gemini 3.x models
            val models = listOf("gemini-3.8-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite")
            for (model in models) {
                val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key"
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 10000
                    readTimeout = 14000
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("x-goog-api-key", key)
                }
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                conn.disconnect()
                if (code in 200..299) {
                    val txt = JSONObject(raw)
                        .optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?.optJSONObject(0)
                        ?.optString("text")
                        .orEmpty()
                    val urls = Regex("https://[^\\s\"'<>]+\\.m3u8?").findAll(txt)
                        .map { it.value.trimEnd('.', ',', ';', ')') }
                        .filter { isTrustedFreeHost(it) }
                        .distinct()
                        .take(6)
                        .toList()
                    if (urls.isNotEmpty()) {
                        return urls.mapIndexed { idx, u ->
                            val label = u.substringAfterLast('/').substringBefore('.').replaceFirstChar { it.uppercase() }
                            M3uParser.PackSource("🤖 AI · $label #${idx + 1}", u)
                        }
                    }
                }
                if (code == 401 || code == 403) break
            }
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun searchGlobalIndex(query: String, limit: Int = 60): List<TvChannel> = withContext(Dispatchers.IO) {
        val q = query.trim().lowercase()
        if (q.length < 2) return@withContext emptyList()
        try {
            val conn = (URL("https://iptv-org.github.io/iptv/index.m3u").openConnection() as HttpURLConnection).apply {
                connectTimeout = 9000
                readTimeout = 14000
                setRequestProperty("User-Agent", "AbdelhakTV/10.9.1")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return@withContext emptyList()
            }
            val results = mutableListOf<TvChannel>()
            var lastName = ""
            var lastLogo = ""
            var lastGroup = "عام"
            var matched = false
            conn.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (rawLine in lines) {
                    if (results.size >= limit) break
                    val line = rawLine.trim()
                    if (line.startsWith("#EXTINF")) {
                        val name = line.substringAfterLast(',').trim()
                        val group = Regex("group-title=\"([^\"]*)\"").find(line)?.groupValues?.getOrNull(1).orEmpty().ifBlank { "عام" }
                        val logo = Regex("tvg-logo=\"([^\"]*)\"").find(line)?.groupValues?.getOrNull(1).orEmpty()
                        lastName = name
                        lastLogo = logo
                        lastGroup = group
                        val nl = name.lowercase()
                        val isGeoOrTemp = nl.contains("geo-blocked") || nl.contains("[not 24/7]") || nl.contains("(not 24/7)")
                        matched = !isGeoOrTemp && (nl.contains(q) || group.lowercase().contains(q))
                    } else if (line.startsWith("http") && matched) {
                        if (!SafeFilter.isBlocked(lastName, lastGroup, line)) {
                            results.add(
                                TvChannel(
                                    id = "global_${(lastName + line).hashCode()}",
                                    name = lastName.ifBlank { "قناة عامة" },
                                    url = line,
                                    group = lastGroup,
                                    country = "🌍 عالمي",
                                    logoUrl = lastLogo,
                                    sourceId = "global_index",
                                    isOnline = true
                                )
                            )
                        }
                        matched = false
                    }
                }
            }
            conn.disconnect()
            results.distinctBy { it.url.trim().lowercase() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun discoverAndFetchAll(geminiKey: String): DiscoveryResult = withContext(Dispatchers.IO) {
        val aiExtras = askGeminiForPublicM3uUrls(geminiKey)
        val combinedSources = (VERIFIED_PUBLIC_SOURCES + aiExtras)
            .distinctBy { it.url.lowercase().trim() }

        val (pls, rawChs, blocked) = M3uParser.fetchPackParallel(combinedSources)

        // Smart Auto-Dedupe keeping unique URLs and prioritizing Algeria / Maghreb / Arabic channels first!
        val beforeCount = rawChs.size
        val deduped = rawChs
            .distinctBy { it.url.trim().lowercase() }
            .sortedByDescending { ch ->
                when {
                    ch.country.contains("الجزائر") || ch.name.contains("الجزائر") || ch.name.contains("ENTV", true) -> 100
                    ch.country.contains("المغرب") || ch.country.contains("تونس") || ch.country.contains("ليبيا") || ch.country.contains("موريتانيا") -> 80
                    ch.country.contains("مصر") || ch.country.contains("السعودية") || ch.country.contains("قطر") || ch.country.contains("الإمارات") -> 70
                    ch.group == "رياضة" || ch.group == "إسلامي" -> 50
                    else -> 10
                }
            }
        val removedDupes = (beforeCount - deduped.size).coerceAtLeast(0)
        val aiTag = if (aiExtras.isNotEmpty()) " (+${aiExtras.size} عبر Gemini 3.x)" else ""
        val summary = "تم تحديث ${pls.size} مصدراً مجانياً$aiTag · ${deduped.size} قناة آمنة · أُزيلت $removedDupes مكررة · حُجبت $blocked"

        DiscoveryResult(
            playlists = pls,
            channels = deduped,
            blockedCount = blocked,
            sourceCount = pls.size,
            summary = summary
        )
    }
}
