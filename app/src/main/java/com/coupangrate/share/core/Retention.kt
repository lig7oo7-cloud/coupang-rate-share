package com.coupangrate.share.core

import java.util.Calendar
import java.util.TimeZone

/**
 * 보관 기간 규칙:
 * - 배달 기록은 저절로 지우지 않는다. 배달 기록 화면의
 *   [3일 지난 기록 지우기] 버튼으로 메모·사진 없는 오래된 기록만 직접 지운다 (purgeIds).
 * - 화면 배우기·진단 기록(filterLog)은 보관 기간(기본 3일, 1~7일)이 지나면 계속 저절로 지운다.
 */
object Retention {
    const val DEFAULT_DAYS = 3
    const val MIN_DAYS = 1
    const val MAX_DAYS = 7
    const val DAY_MS = 24 * 60 * 60 * 1000L

    fun clampDays(d: Int) = d.coerceIn(MIN_DAYS, MAX_DAYS)

    /** 이 시각 이전 것은 개인정보를 지운다. */
    fun cutoff(nowMs: Long, days: Int) = nowMs - clampDays(days) * DAY_MS

    fun expired(timeMs: Long, nowMs: Long, days: Int) = timeMs < cutoff(nowMs, days)

    private val HEAD = Regex("^(\\d{2})-(\\d{2}) (\\d{2}):(\\d{2}):(\\d{2})")

    /**
     * 기록 파일(화면 배우기·진단)에서 보관 기간이 지난 항목을 뺀다.
     * 한 항목은 "MM-dd HH:mm:ss…" 로 시작하는 줄과 그 아래 이어지는 줄들이다.
     * 연도가 없으므로 지금보다 미래로 읽히면 작년으로 본다 (해 넘김).
     * 맨 앞의 시각 없는 줄들(옛 형식)은 지운다.
     */
    fun filterLog(text: String, nowMs: Long, days: Int, tz: TimeZone = TimeZone.getDefault()): String {
        if (text.isEmpty()) return text
        val cut = cutoff(nowMs, days)
        val lines = text.removeSuffix("\n").split('\n')
        val out = StringBuilder()
        var keep = false
        for (line in lines) {
            val m = HEAD.find(line)
            if (m != null) keep = entryTime(m, nowMs, tz) >= cut
            if (keep) out.append(line).append('\n')
        }
        return out.toString()
    }

    private fun entryTime(m: MatchResult, nowMs: Long, tz: TimeZone): Long {
        val (mo, d, h, mi, s) = m.destructured
        val cal = Calendar.getInstance(tz).apply { timeInMillis = nowMs }
        val year = cal.get(Calendar.YEAR)
        cal.clear()
        cal.timeZone = tz
        cal.set(year, mo.toInt() - 1, d.toInt(), h.toInt(), mi.toInt(), s.toInt())
        if (cal.timeInMillis > nowMs + DAY_MS) cal.add(Calendar.YEAR, -1)
        return cal.timeInMillis
    }

    /** 찾기: 주소·주문번호·가게 이름에 검색어가 들어 있는지 (띄어쓰기·대소문자 무시). */
    fun matches(query: String, vararg fields: String?): Boolean {
        val q = norm(query)
        if (q.isEmpty()) return true
        return fields.any { it != null && norm(it).contains(q) }
    }

    /** [3일 지난 기록 지우기]가 보는 배달 한 건. */
    data class Item(val id: Long, val bundleId: Long?, val startMs: Long, val open: Boolean, val hasNote: Boolean)

    /**
     * 지울 기록 id: 자동 삭제는 하지 않고, 버튼을 누를 때만
     * days 일보다 오래된 끝난 기록 중 메모·사진이 없는 것을 통째로 지운다.
     * 묶음은 한 덩어리로 본다: 한 건이라도 메모·사진이 있거나 진행 중이거나 기간 안이면 묶음 전체를 남긴다.
     */
    fun purgeIds(items: List<Item>, nowMs: Long, days: Int = DEFAULT_DAYS): Set<Long> {
        val cut = nowMs - days.coerceAtLeast(1) * DAY_MS
        return items.groupBy { it.bundleId ?: -it.id }.values
            .filter { g -> g.all { !it.open && !it.hasNote && it.startMs < cut } }
            .flatten().map { it.id }.toSet()
    }

    private fun norm(s: String) = s.replace(" ", "").lowercase()
}
