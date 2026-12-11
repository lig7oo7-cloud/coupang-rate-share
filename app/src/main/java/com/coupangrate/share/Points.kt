package com.coupangrate.share

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 쿠팡 앱에서 읽은 포인트 한 번. */
data class PointRecord(val timeMs: Long, val value: Int, val raw: String)

/** 포인트 기록. 값이 바뀌었거나 30분이 지났을 때만 새로 남긴다. */
object PointRepo {
    const val K_VERSION = "points_version"
    private const val SAME_VALUE_GAP_MS = 30 * 60_000L
    private const val MAX = 2000
    private var cache: MutableList<PointRecord>? = null

    private fun file(ctx: Context) = File(ctx.filesDir, "points.json")

    @Synchronized
    fun all(ctx: Context): List<PointRecord> = load(ctx).toList()

    private fun load(ctx: Context): MutableList<PointRecord> {
        cache?.let { return it }
        val list = mutableListOf<PointRecord>()
        runCatching {
            val arr = JSONArray(file(ctx).readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list += PointRecord(o.getLong("t"), o.getInt("v"), o.optString("raw"))
            }
        }
        cache = list
        return list
    }

    /** 새로 남겼으면 true. */
    @Synchronized
    fun add(ctx: Context, value: Int, raw: String, now: Long = System.currentTimeMillis()): Boolean {
        val list = load(ctx)
        val last = list.lastOrNull()
        if (last != null && last.value == value && now - last.timeMs < SAME_VALUE_GAP_MS) return false
        list += PointRecord(now, value, raw.take(80))
        while (list.size > MAX) list.removeAt(0)
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("t", it.timeMs).put("v", it.value).put("raw", it.raw)) }
        file(ctx).writeText(arr.toString())
        val p = Store(ctx).prefs
        p.edit().putLong(K_VERSION, p.getLong(K_VERSION, 0) + 1).apply()
        return true
    }

    fun latest(ctx: Context): PointRecord? = all(ctx).lastOrNull()

    /** 오늘 변화량: 지금 값 - (오늘 이전 마지막 값, 없으면 오늘 첫 값). */
    fun todayChange(ctx: Context): Int? {
        val list = all(ctx)
        val last = list.lastOrNull() ?: return null
        val start = TripRepo.startOfToday()
        if (last.timeMs < start) return null
        val base = list.lastOrNull { it.timeMs < start } ?: list.first { it.timeMs >= start }
        return last.value - base.value
    }
}
