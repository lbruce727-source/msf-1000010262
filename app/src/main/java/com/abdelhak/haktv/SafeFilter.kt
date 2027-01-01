package com.abdelhak.haktv

object SafeFilter {
    private val BLOCKED_TOKENS = listOf(
        // Adult / explicit core
        "xxx", "porn", "porno", "pornography", "adult", "erotic", "erotica", "érotique", "erotico",
        "nsfw", "18+", "+18", "21+", "r18", "r-18", "nc-17", "x-rated", "unrated",
        "playboy", "hustler", "penthouse", "brazzers", "redlight", "bluehustler",
        "dorcel", "venus", "vivid", "sex", "sexy", "sexual", "fetish", "bdsm",
        "babestation", "strip", "stripper", "striptease", "nude", "nudity", "naked",
        "camgirl", "onlyfans", "fansly", "softcore", "hardcore", "beate", "private tv",
        "extasy", "exotica", "passie", "dusk!", "visit-x", "satan", "sensual", "steamy",
        "lingerie", "bikini", "boob", "boobs", "breast", "busty", "milf", "bbw",
        "escort", "massage parlor", "spank", "orgy", "threesome", "kamasutra", "seduction",
        "lewd", "slut", "whore", "taboo", "incest", "lesbian", "gay", "shemale", "transsexual",
        "uncensored", "jav", "hot girl", "hot girls", "twerk", "booty", "ass ", "tits",
        "pussy", "cock", "dick", "fuck", "fucker", "bitch", "blowjob", "handjob",
        "masturbat", "orgasm", "dildo", "vibrator", "intimate", "affair", "cheating wife",
        // Anime / manga NSFW tokens blocked from movie library
        "hentai", "ecchi", "oppai", "yaoi", "yuri", "waifu", "harem", "doujin", "doujinshi",
        "futa", "loli", "shota", "ahegao", "fanservice", "panties", "schoolgirl", "anime",
        "manga", "ova ", "seinen", "shoujo",
        // Arabic explicit tokens
        "إباحي", "اباحي", "إباحية", "اباحية", "سكس", "للكبار فقط", "للكبار",
        "جنسي", "جنسية", "عاري", "عراة", "عارية", "بورنو", "هينتاي", "مثير",
        "ساخن", "إغراء", "اغراء", "شهوة", "فاحش", "شاذ", "مثلي", "انمي للكبار", "أنمي للكبار",
        // French explicit tokens
        "sexe", "porno", "érotique", "erotique", "nu ", "nue ", "adulte", "interdit aux moins"
    )

    fun isBlocked(name: String, group: String, url: String): Boolean {
        val hay = "$name $group $url".lowercase()
        return BLOCKED_TOKENS.any { token ->
            val t = token.trim().lowercase()
            if (t.length <= 3) {
                Regex("(^|[^a-z0-9])${Regex.escape(t)}([^a-z0-9]|$)").containsMatchIn(hay)
            } else {
                hay.contains(t)
            }
        }
    }

    fun isChannelSafe(ch: TvChannel): Boolean = !isBlocked(ch.name, ch.group, ch.url)

    private val NON_MOVIE_EXTS = listOf(
        ".srt", ".vtt", ".ass", ".ssa", ".sub", ".idx", ".txt", ".pdf",
        ".jpg", ".jpeg", ".png", ".gif", ".webp", ".json", ".xml", ".zip"
    )

    private val JUNK_MOVIE_TOKENS = listOf(
        "blender 2.", "blender 3.", "blender 4.", "blender 5.",
        "features reel", "feature reel", "official overview", "grease pencil",
        "refactor", "release notes", "changelog", "lts new features",
        "iss0", "inflight", "in-flight", "elementary_school", "elementary school",
        "press conference", "briefing", "telemetry", "demo reel", "showreel",
        "test pattern", "tutorial", "webinar", "how to ", "behind the scenes",
        "making of", "work in progress", "viewport", "geometry nodes"
    )

    fun isNonMovieJunk(title: String, url: String): Boolean {
        val t = title.trim().lowercase()
        val u = url.trim().lowercase()
        val uNoQuery = u.substringBefore('?')
        if (NON_MOVIE_EXTS.any { t.endsWith(it) || uNoQuery.endsWith(it) }) return true
        if (JUNK_MOVIE_TOKENS.any { t.contains(it) || u.contains(it) }) return true
        // Raw underscore-heavy filename like iss062m260441818_EXP_62_...
        if (title.count { it == '_' } >= 3 && !title.contains(' ')) return true
        return false
    }

    fun isMovieSafe(m: MovieItem): Boolean {
        if (isNonMovieJunk(m.title, m.streamUrl)) return false
        return !isBlocked(m.title, m.genre, m.id) &&
            !isBlocked(m.description, "", m.streamUrl)
    }
}
