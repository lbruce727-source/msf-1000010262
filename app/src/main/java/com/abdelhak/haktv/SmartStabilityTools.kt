package com.abdelhak.haktv

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import org.json.JSONObject

object SmartShareHelper {
    fun shareChannel(ctx: Context, title: String, category: String = "", country: String = "") {
        val parts = buildList {
            add("📺 شاهد الآن عبر ABDELHAK TV:")
            add("• $title")
            if (category.isNotBlank()) add("• التصنيف: $category")
            if (country.isNotBlank()) add("• الدولة: $country")
            add("📲 القناة الرسمية: https://t.me/kasim335")
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, parts.joinToString("\n"))
        }
        runCatching { ctx.startActivity(Intent.createChooser(intent, "مشاركة القناة")) }
    }
}

object BatteryGuard {
    fun getBatteryPercent(ctx: Context): Int {
        return runCatching {
            val ifilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val batteryStatus = ctx.registerReceiver(null, ifilter) ?: return@runCatching -1
            val level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) (level * 100) / scale else -1
        }.getOrDefault(-1)
    }

    fun isLowBattery(ctx: Context, threshold: Int = 10): Boolean {
        val pct = getBatteryPercent(ctx)
        return pct in 1..threshold
    }
}

object SmartHealthTracker {
    private const val PREF = "haktv_health_v1091"
    private const val KEY_OK_MAP = "last_ok_ms"
    private const val KEY_AMOLED = "amoled_mode_on"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun isAmoledMode(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_AMOLED, false)
    fun setAmoledMode(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean(KEY_AMOLED, enabled).apply()
    }

    fun recordChannelSuccess(ctx: Context, channelId: String) {
        if (channelId.isBlank()) return
        runCatching {
            val raw = sp(ctx).getString(KEY_OK_MAP, "{}").orEmpty()
            val obj = JSONObject(raw.ifBlank { "{}" })
            obj.put(channelId, System.currentTimeMillis())
            // Cap map size to keep prefs fast
            if (obj.length() > 250) {
                val first = obj.keys().next()
                obj.remove(first)
            }
            sp(ctx).edit().putString(KEY_OK_MAP, obj.toString()).apply()
        }
    }

    fun getLastSuccessIds(ctx: Context): Set<String> {
        return runCatching {
            val raw = sp(ctx).getString(KEY_OK_MAP, "{}").orEmpty()
            val obj = JSONObject(raw.ifBlank { "{}" })
            buildSet {
                val it = obj.keys()
                while (it.hasNext()) add(it.next())
            }
        }.getOrDefault(emptySet())
    }

    fun sortChannelsSmart(ctx: Context, channels: List<TvChannel>): List<TvChannel> {
        val okIds = getLastSuccessIds(ctx)
        return channels.sortedWith(
            compareByDescending<TvChannel> { it.isOnline }
                .thenByDescending { it.id in okIds }
                .thenByDescending { it.backupUrls.isNotEmpty() }
                .thenBy { if (it.pingMs > 0) it.pingMs else 9999 }
        )
    }

    fun buildSourceQualitySummary(channels: List<TvChannel>): String {
        val bySrc = channels.groupBy { it.sourceId.ifBlank { "default" } }
        if (bySrc.isEmpty()) return "لا توجد بيانات فحص بعد."
        val top = bySrc.entries
            .map { (src, list) ->
                val ok = list.count { it.isOnline }
                val pct = if (list.isNotEmpty()) (ok * 100) / list.size else 0
                Triple(src, ok, pct)
            }
            .sortedByDescending { it.third }
            .take(5)
        return top.joinToString("\n") { (src, ok, pct) -> "• $src: $ok قناة ($pct% شغّال)" }
    }
}
