package com.coupangrate.share

import android.content.Context
import com.coupangrate.share.core.Retention

/**
 * 보관 기간 정리: 화면 배우기·진단 기록에서 기간(기본 3일)이 지난 줄을 지운다.
 * 배달 기록은 건드리지 않는다 (배달 기록 화면의 버튼으로 직접 지움).
 * 앱을 열 때와 하루 한 번(세기 서비스가 돌고 있을 때) 한다.
 */
object Cleanup {
    private const val K_LAST = "cleanup_last"

    data class Result(val trips: Int, val learnBytes: Long, val diagBytes: Long)

    @Synchronized
    fun run(ctx: Context, now: Long = System.currentTimeMillis()): Result {
        val store = Store(ctx)
        val days = store.retentionDays
        val trips = 0 // 배달 기록은 자동으로 지우지 않는다
        val learn = runCatching { LearnLog.purgeOld(ctx, days, now) }.getOrDefault(0L)
        val diag = runCatching { DiagLog.purgeOld(ctx, days, now) }.getOrDefault(0L)
        store.prefs.edit().putLong(K_LAST, now).apply()
        if (trips > 0 || learn > 0 || diag > 0) {
            DiagLog.add(ctx, "보관 기간(${days}일) 정리: 기록 ${(learn + diag) / 1024}KB 지움")
        }
        return Result(trips, learn, diag)
    }

    /** 마지막 정리 뒤 하루가 지났으면 정리한다. */
    fun maybeRun(ctx: Context, now: Long = System.currentTimeMillis()) {
        val last = Store(ctx).prefs.getLong(K_LAST, 0)
        if (now - last >= Retention.DAY_MS) run(ctx, now)
    }
}
