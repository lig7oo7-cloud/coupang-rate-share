package com.coupangrate.share.core

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.max

/**
 * 2주 합산 수락률:
 *  - 수락률 = (지난주 수락 + 이번주 수락) / (지난주 받은 콜 + 이번주 받은 콜). 두 주 비율의 평균이 아니다.
 *  - 한 주는 기본 수요일 0시 ~ 다음 주 화요일 23:59:59 (요일은 설정에서 바꿀 수 있다).
 *  - 주가 바뀌면 이번주 → 지난주로 넘기고 이번주는 0부터.
 */
object WeekCalc {
    const val DEFAULT_START_DAY = Calendar.WEDNESDAY
    const val WEEK_MS = 7 * 24 * 60 * 60 * 1000L

    /** 수락·거절 건수 (받은 콜 = 수락 + 거절). */
    data class Counts(val accepted: Int, val rejected: Int) {
        val offered get() = accepted + rejected
        operator fun plus(o: Counts) = Counts(accepted + o.accepted, rejected + o.rejected)
        fun rateText(): String = "$accepted/$offered"
    }

    /** now 가 속한 주의 시작 시각 (startDay 의 0시). */
    fun weekStart(now: Long, startDay: Int = DEFAULT_START_DAY, tz: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(tz).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val back = (c.get(Calendar.DAY_OF_WEEK) - startDay + 7) % 7
        c.add(Calendar.DAY_OF_MONTH, -back)
        return c.timeInMillis
    }

    /** 두 주 합산 결과. */
    fun result(lastWeek: Counts, thisWeek: Counts): RateResult = fromCounts(
        (lastWeek + thisWeek).accepted, (lastWeek + thisWeek).offered,
    )

    /**
     * 주 바뀜 처리. 저장된 주 시작과 지금 주 시작을 비교해서
     * 한 주가 지났으면 이번주 → 지난주, 두 주 이상 지났으면 지난주는 0.
     * 반환: (새 지난주, 이번주를 비워야 하는지)
     */
    fun rollover(storedStart: Long, newStart: Long, lastWeek: Counts, thisWeek: Counts): Pair<Counts, Boolean> {
        if (storedStart <= 0L || newStart <= storedStart) return lastWeek to false
        val weeks = Math.round((newStart - storedStart).toDouble() / WEEK_MS)
        return (if (weeks == 1L) thisWeek else Counts(0, 0)) to true
    }

    /**
     * 쿠팡 앱에 보이는 수락률(%)에 맞추려면 '앱 깔기 전 몫'에 더할 수락·거절 수.
     * 지금 합계 accepted/offered 가 target 보다 높으면 거절을, 낮으면 수락을 더한다.
     */
    fun calibrate(accepted: Int, offered: Int, targetPercent: Double): Counts {
        val r = targetPercent / 100.0
        if (offered <= 0 || r <= 0.0 || r >= 1.0) {
            // 아무 기록이 없으면 비율만 맞춰 100건 기준으로 넣는다.
            if (offered <= 0 && r > 0.0 && r <= 1.0) {
                val a = Math.round(r * 100).toInt()
                return Counts(a, 100 - a)
            }
            return Counts(0, 0)
        }
        val now = accepted.toDouble() / offered
        return when {
            now > r + 1e-9 -> Counts(0, max(0, ceil(accepted / r - offered - 1e-9).toInt()))
            now < r - 1e-9 -> Counts(max(0, ceil((r * offered - accepted) / (1 - r) - 1e-9).toInt()), 0)
            else -> Counts(0, 0)
        }
    }

    /** 예전 설정(지난주 수락 건수 + 지난주 수락률 %)에서 지난주 거절 수를 구한다. */
    fun rejectsFromRate(accepted: Int, ratePercent: Double): Int =
        if (accepted <= 0 || ratePercent <= 0.0) 0
        else max(0, Math.round(accepted / (ratePercent / 100.0)).toInt() - accepted)
}

/**
 * 쿠팡 앱 화면에 보이는 수락률·배달 완료율 읽기 (앱 계산과 비교용).
 * 실기기에서 본 모양: "배달 완료율 / 70% 이상 / 82 / %" (조건 "70% 이상"은 건너뛴다).
 * "수락률 85.3%" 처럼 같은 칸에 있어도 읽는다.
 */
object CoupangStatsParser {
    private val NUM = Regex("([0-9]{1,3}(?:\\.[0-9]+)?)\\s*%?")

    data class Stats(val acceptRate: Double?, val completionRate: Double?)

    fun parse(texts: List<String>): Stats? {
        val lines = texts.map { it.trim() }.filter { it.isNotEmpty() }
        val acc = find(lines, "수락률")
        val done = find(lines, "완료율")
        return if (acc == null && done == null) null else Stats(acc, done)
    }

    private fun find(lines: List<String>, key: String): Double? {
        for ((i, line) in lines.withIndex()) {
            val at = line.indexOf(key)
            if (at < 0) continue
            val rest = line.substring(at + key.length)
            if (!rest.contains("이상") && !rest.contains("이하")) {
                NUM.find(rest)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it <= 100 }?.let { return it }
            }
            for (j in i + 1..minOf(lines.size - 1, i + 4)) {
                val t = lines[j]
                if (t.contains("이상") || t.contains("이하") || t == "%") continue
                if (!Regex("^[0-9]{1,3}(\\.[0-9]+)?\\s*%?$").matches(t)) break
                return t.removeSuffix("%").trim().toDoubleOrNull()?.takeIf { it <= 100 }
            }
        }
        return null
    }
}
