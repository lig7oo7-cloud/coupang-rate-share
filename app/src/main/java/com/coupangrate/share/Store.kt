package com.coupangrate.share

import android.content.Context
import android.content.SharedPreferences
import com.coupangrate.share.core.CoupangDefaults
import com.coupangrate.share.core.WeekCalc
import com.coupangrate.share.core.RateResult
import java.util.Calendar
import java.util.Locale

/** 모든 값을 SharedPreferences 에 저장한다. 폰을 껐다 켜도 남는다. */
class Store(context: Context) {
    val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("rate", Context.MODE_PRIVATE)

    data class Event(val timeMs: Long, val accept: Boolean, val auto: Boolean)

    var targetPackage: String
        get() = prefs.getString(K_PACKAGE, DEFAULT_PACKAGE) ?: DEFAULT_PACKAGE
        set(v) = prefs.edit().putString(K_PACKAGE, v.trim()).apply()

    var offerKeywords: String
        get() = prefs.getString(K_OFFER_KW, DEFAULT_OFFER_KW) ?: DEFAULT_OFFER_KW
        set(v) = prefs.edit().putString(K_OFFER_KW, v).apply()

    var acceptKeywords: String
        get() = prefs.getString(K_ACCEPT_KW, DEFAULT_ACCEPT_KW) ?: DEFAULT_ACCEPT_KW
        set(v) = prefs.edit().putString(K_ACCEPT_KW, v).apply()

    var rejectKeywords: String
        get() = prefs.getString(K_REJECT_KW, DEFAULT_REJECT_KW) ?: DEFAULT_REJECT_KW
        set(v) = prefs.edit().putString(K_REJECT_KW, v).apply()

    private fun kw(key: String, def: String) = prefs.getString(key, def) ?: def

    var feeKeywords: String
        get() = kw(K_FEE_KW, DEFAULT_FEE_KW)
        set(v) = prefs.edit().putString(K_FEE_KW, v).apply()

    var totalKeywords: String
        get() = kw(K_TOTAL_KW, DEFAULT_TOTAL_KW)
        set(v) = prefs.edit().putString(K_TOTAL_KW, v).apply()

    var pickupKeywords: String
        get() = kw(K_PICKUP_KW, DEFAULT_PICKUP_KW)
        set(v) = prefs.edit().putString(K_PICKUP_KW, v).apply()

    var dropKeywords: String
        get() = kw(K_DROP_KW, DEFAULT_DROP_KW)
        set(v) = prefs.edit().putString(K_DROP_KW, v).apply()

    var doneKeywords: String
        get() = kw(K_DONE_KW, DEFAULT_DONE_KW)
        set(v) = prefs.edit().putString(K_DONE_KW, v).apply()

    /** 묶음 배달: 켜면 다음 콜을 수락해도 이전 기록을 마감하지 않고 겹쳐서 각각 잰다. */
    var bundleMode: Boolean
        get() = prefs.getBoolean(K_BUNDLE, true)
        set(v) = prefs.edit().putBoolean(K_BUNDLE, v).apply()

    /** 자동 시작 기준: "click" = 온 버튼 누를 때, "screen" = 쿠팡 앱이 화면에 뜰 때 */
    var startMode: String
        get() = prefs.getString(K_START_MODE, "click") ?: "click"
        set(v) = prefs.edit().putString(K_START_MODE, v).apply()

    var onKeywords: String
        get() = kw(K_ON_KW, DEFAULT_ON_KW)
        set(v) = prefs.edit().putString(K_ON_KW, v).apply()

    var offKeywords: String
        get() = kw(K_OFF_KW, DEFAULT_OFF_KW)
        set(v) = prefs.edit().putString(K_OFF_KW, v).apply()

    /** 쿠팡에서 오프를 누르면 자동으로 멈추기 (기본 끔) */
    var autoStopOnOff: Boolean
        get() = prefs.getBoolean(K_AUTO_STOP, false)
        set(v) = prefs.edit().putBoolean(K_AUTO_STOP, v).apply()

    /** 온 감지 때 같이 켤 앱 패키지들 (순서대로) */
    var launchApps: List<String>
        get() = splitKeywords(prefs.getString(K_LAUNCH_APPS, "") ?: "")
        set(v) = prefs.edit().putString(K_LAUNCH_APPS, v.joinToString(",")).apply()

    /** 같이 켤 앱을 다 연 뒤 쿠팡 앱을 다시 앞으로 */
    var returnToTarget: Boolean
        get() = prefs.getBoolean(K_RETURN, true)
        set(v) = prefs.edit().putBoolean(K_RETURN, v).apply()

    /** 이번 운행에서 이미 자동 시작했는지 (오프·앱 종료 때 풀림) */
    var shiftActive: Boolean
        get() = prefs.getBoolean(K_SHIFT, false)
        set(v) = prefs.edit().putBoolean(K_SHIFT, v).putLong(K_SHIFT_MS, System.currentTimeMillis()).apply()

    val shiftStartMs: Long get() = prefs.getLong(K_SHIFT_MS, 0)

    /** '온' 버튼을 한 번이라도 잡았는지 (안내용) */
    var onSeen: Boolean
        get() = prefs.getBoolean(K_ON_SEEN, false)
        set(v) = prefs.edit().putBoolean(K_ON_SEEN, v).apply()

    var lastStopMs: Long
        get() = prefs.getLong(K_STOP_MS, 0)
        set(v) = prefs.edit().putLong(K_STOP_MS, v).apply()

    /** 콜이 이 초 이상 떠 있다가 누름 없이 사라지면 시간 초과 거절로 센다. */
    var timeoutSec: Int
        get() = prefs.getInt(K_TIMEOUT, 15)
        set(v) = prefs.edit().putInt(K_TIMEOUT, v).apply()

    // ── 2주 합산 수락률 (지난주 + 이번주) ──
    private fun initializeWeek() {
        if (prefs.contains(K_WEEK_START)) return
        prefs.edit().putLong(K_WEEK_START, WeekCalc.weekStart(System.currentTimeMillis(), weekStartDay)).apply()
    }

    /** 한 주가 시작하는 요일 (Calendar.WEDNESDAY 등). 기본 수요일 0시. */
    var weekStartDay: Int
        get() = prefs.getInt(K_WEEK_DAY, WeekCalc.DEFAULT_START_DAY)
        set(v) = prefs.edit().putInt(K_WEEK_DAY, v).apply()

    /** 묶음 콜(주문 여러 건)을 콜 1번으로 셀지(false, 기본) 주문 수만큼 셀지(true). */
    var bundleCountsEach: Boolean
        get() = prefs.getBoolean("bundle_counts_each", false)
        set(v) = prefs.edit().putBoolean("bundle_counts_each", v).apply()

    var lastWeekCounts: WeekCalc.Counts
        get() { initializeWeek(); return WeekCalc.Counts(prefs.getInt(K_PREV_A, 0), prefs.getInt(K_PREV_R, 0)) }
        set(v) { initializeWeek(); prefs.edit().putInt(K_PREV_A, v.accepted).putInt(K_PREV_R, v.rejected).apply() }

    /**
     * 주 시작 맞추기: 이번주가 막 시작돼 아직 0건일 때 쿠팡에 보이는 수락률은 곧 지난주 수락률이다.
     * 지난주 수락 건수와 그 수락률로 지난주 받은 콜을 계산해 넣고, 이번주 앞부분은 0으로 한다.
     */
    fun setWeekStart(lastWeekAccepted: Int, shownRate: Double) {
        lastWeekCounts = WeekCalc.Counts(lastWeekAccepted, WeekCalc.rejectsFromRate(lastWeekAccepted, shownRate))
        thisWeekBase = WeekCalc.Counts(0, 0)
        prefs.edit().putBoolean(K_WEEK_NOTICE, false).apply()
    }

    /** 이번주 중 이 앱이 세기 전 몫 (직접 넣거나 [쿠팡 숫자로 맞추기]로 정해짐). */
    var thisWeekBase: WeekCalc.Counts
        get() = WeekCalc.Counts(prefs.getInt(K_BASE_A, 0), prefs.getInt(K_BASE_R, 0))
        set(v) = prefs.edit().putInt(K_BASE_A, v.accepted).putInt(K_BASE_R, v.rejected).apply()

    fun weekStartMs(): Long { initializeWeek(); return prefs.getLong(K_WEEK_START, 0) }

    /** 주가 바뀌었으면 이번주 → 지난주로 넘기고 이번주는 0부터. 넘겼으면 true. */
    fun rolloverIfNeeded(now: Long = System.currentTimeMillis()): Boolean {
        initializeWeek()
        val stored = prefs.getLong(K_WEEK_START, 0)
        val newStart = WeekCalc.weekStart(now, weekStartDay)
        if (stored == newStart) return false
        val thisWeek = countsSince(stored, newStart) + thisWeekBase
        val (prev, reset) = WeekCalc.rollover(stored, newStart, lastWeekCounts, thisWeek)
        val e = prefs.edit().putLong(K_WEEK_START, newStart)
        if (reset) e.putInt(K_PREV_A, prev.accepted).putInt(K_PREV_R, prev.rejected)
            .putBoolean(K_WEEK_NOTICE, true)
            .putInt(K_BASE_A, 0).putInt(K_BASE_R, 0)
        e.apply()
        return reset
    }

    private fun countsSince(from: Long, until: Long = Long.MAX_VALUE): WeekCalc.Counts {
        val ev = events().filter { it.timeMs >= from && it.timeMs < until }
        return WeekCalc.Counts(ev.count { it.accept }, ev.count { !it.accept })
    }

    /** 이번주 = 앱 깔기 전 몫 + 이번주에 센 것. */
    fun thisWeekCounts(): WeekCalc.Counts { rolloverIfNeeded(); return thisWeekBase + countsSince(weekStartMs()) }

    /** 이번주 중 이 앱이 센 것만. */
    fun thisWeekCounted(): WeekCalc.Counts { rolloverIfNeeded(); return countsSince(weekStartMs()) }

    /**
     * 쿠팡 앱에 지금 보이는 수락률(2주 합산)로 맞춘다: 이번주 '앱 깔기 전 몫'에 수락이나 거절을 더한다.
     * 지난주와 이번주에 센 것은 그대로 둔다.
     */
    fun calibrate(currentRate: Double) {
        val total = lastWeekCounts + thisWeekCounts()
        val add = WeekCalc.calibrate(total.accepted, total.offered, currentRate)
        thisWeekBase = thisWeekBase + add
    }

    var cancelKeywords: String
        get() = kw("kw_cancel", com.coupangrate.share.core.CancelDetector.DEFAULT_KEYWORDS)
        set(v) = prefs.edit().putString("kw_cancel", v).apply()

    var afterRejectKeywords: String
        get() = kw(K_AFTER_REJECT_KW, DEFAULT_AFTER_REJECT_KW)
        set(v) = prefs.edit().putString(K_AFTER_REJECT_KW, v).apply()

    var addrPickupKeywords: String
        get() = kw(K_ADDR_PICKUP_KW, DEFAULT_ADDR_PICKUP_KW)
        set(v) = prefs.edit().putString(K_ADDR_PICKUP_KW, v).apply()

    var addrDropKeywords: String
        get() = kw(K_ADDR_DROP_KW, DEFAULT_ADDR_DROP_KW)
        set(v) = prefs.edit().putString(K_ADDR_DROP_KW, v).apply()

    var orderKeywords: String
        get() = kw(K_ORDER_KW, DEFAULT_ORDER_KW)
        set(v) = prefs.edit().putString(K_ORDER_KW, v).apply()

    var pointKeywords: String
        get() = kw(K_POINT_KW, DEFAULT_POINT_KW)
        set(v) = prefs.edit().putString(K_POINT_KW, v).apply()

    var pointSuffixes: String
        get() = kw(K_POINT_SUFFIX, DEFAULT_POINT_SUFFIX)
        set(v) = prefs.edit().putString(K_POINT_SUFFIX, v).apply()

    var afterAcceptKeywords: String
        get() = kw(K_AFTER_KW, DEFAULT_AFTER_KW)
        set(v) = prefs.edit().putString(K_AFTER_KW, v).apply()

    // ── 진단: 자동 세기가 어디서 막히는지 보여 주려고 남기는 값 ──
    // 진단 값은 따로 저장한다. 자주 바뀌므로 본 설정 파일을 계속 다시 쓰지 않게.
    private val diagPrefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("diag", Context.MODE_PRIVATE)
    fun diag(key: String, value: String) { diagPrefs.edit().putString(key, value).apply() }
    fun diag(key: String): String? = diagPrefs.getString(key, null)

    /** 포인트 목표 (예: "4000P 필요"). 홈 화면의 "50P 남음"으로 누적 포인트를 계산하는 데 쓴다. */
    var pointsNeeded: Int
        get() = prefs.getInt("points_needed", 0)
        set(v) = prefs.edit().putInt("points_needed", v).apply()

    /**
     * 실제 쿠팡 화면 글자에 맞춘 새 기본 키워드를 쓰도록, 예전 판에서 저장해 둔 키워드는 한 번 지운다.
     * (예전 기본값은 실제 화면과 달라서 판정이 안 됐다)
     */
    fun migrateKeywords() {
        if (prefs.getInt("kw_version", 0) >= KW_VERSION) return
        val e = prefs.edit()
        listOf(K_OFFER_KW, K_ACCEPT_KW, K_REJECT_KW, K_AFTER_KW, K_AFTER_REJECT_KW, K_ADDR_PICKUP_KW,
            K_ADDR_DROP_KW, K_ORDER_KW, K_POINT_KW, K_POINT_SUFFIX, K_DONE_KW, K_ON_KW, K_OFF_KW).forEach { e.remove(it) }
        e.putInt("kw_version", KW_VERSION).apply()
    }

    /** 개인정보(가게·주소·주문번호)와 기록 보관 기간 (1~7일, 기본 3일). */
    var retentionDays: Int
        get() = com.coupangrate.share.core.Retention.clampDays(
            prefs.getInt("retention_days", com.coupangrate.share.core.Retention.DEFAULT_DAYS))
        set(v) = prefs.edit().putInt("retention_days", com.coupangrate.share.core.Retention.clampDays(v)).apply()

    var autoCount: Boolean
        get() = prefs.getBoolean(K_AUTO, true)
        set(v) = prefs.edit().putBoolean(K_AUTO, v).apply()

    var overlayOn: Boolean
        get() = prefs.getBoolean(K_OVERLAY, true)
        set(v) = prefs.edit().putBoolean(K_OVERLAY, v).apply()

    var overlayCompact: Boolean
        get() = prefs.getBoolean(K_COMPACT, false)
        set(v) = prefs.edit().putBoolean(K_COMPACT, v).apply()

    var overlayX: Int
        get() = prefs.getInt(K_OX, 24)
        set(v) = prefs.edit().putInt(K_OX, v).apply()

    var overlayY: Int
        get() = prefs.getInt(K_OY, 240)
        set(v) = prefs.edit().putInt(K_OY, v).apply()

    /** [앱 종료]로 멈춘 상태. 앱을 다시 열면 풀린다. 접근성 설정은 건드리지 않는다. */
    var paused: Boolean
        get() = prefs.getBoolean(K_PAUSED, false)
        set(v) = prefs.edit().putBoolean(K_PAUSED, v).apply()

    var learning: Boolean
        get() = prefs.getBoolean(K_LEARN, false)
        set(v) = prefs.edit().putBoolean(K_LEARN, v).apply()

    /** 지난주 기준 이후 세어진 수락·거절 기록. 한 줄 = "시각,A|R,auto|hand" */
    fun events(): List<Event> =
        (prefs.getString(K_EVENTS, "") ?: "").lineSequence().mapNotNull { line ->
            val p = line.split(',')
            if (p.size < 2) return@mapNotNull null
            val t = p[0].toLongOrNull() ?: return@mapNotNull null
            Event(t, p[1] == "A", p.getOrNull(2) == "auto")
        }.toList()

    private fun saveEvents(list: List<Event>) {
        val s = list.joinToString("\n") {
            "${it.timeMs},${if (it.accept) "A" else "R"},${if (it.auto) "auto" else "hand"}"
        }
        prefs.edit().putString(K_EVENTS, s).apply()
    }

    fun add(accept: Boolean, auto: Boolean, timeMs: Long = System.currentTimeMillis()) {
        saveEvents(events() + Event(timeMs, accept, auto))
    }

    /** 마지막 한 건을 지운다. 지운 것이 있으면 true. */
    fun undo(): Event? {
        val list = events()
        if (list.isEmpty()) return null
        saveEvents(list.dropLast(1))
        return list.last()
    }

    fun resetCounts() = saveEvents(emptyList())

    fun result(): RateResult = WeekCalc.result(lastWeekCounts, thisWeekCounts())

    fun todayCounts(now: Long = System.currentTimeMillis()): Pair<Int, Int> {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val today = events().filter { it.timeMs >= cal.timeInMillis }
        return today.count { it.accept } to today.count { !it.accept }
    }

    companion object {
        const val K_PREV_A = "prev_week_accepted"
        const val K_PREV_R = "prev_week_rejected"
        const val K_BASE_A = "this_week_base_accepted"
        const val K_BASE_R = "this_week_base_rejected"
        const val K_WEEK_START = "week_start_ms"
        const val K_WEEK_DAY = "week_start_day"
        const val K_WEEK_NOTICE = "week_notice_pending"
        const val K_PACKAGE = "target_package"
        const val K_OFFER_KW = "kw_offer"
        const val K_ACCEPT_KW = "kw_accept"
        const val K_REJECT_KW = "kw_reject"
        const val K_AUTO = "auto_count"
        const val K_OVERLAY = "overlay_on"
        const val K_COMPACT = "overlay_compact"
        const val K_OX = "overlay_x"
        const val K_OY = "overlay_y"
        const val K_LEARN = "learning"
        const val K_EVENTS = "events"
        const val KW_VERSION = 5
        const val K_PAUSED = "paused"
        const val K_FEE_KW = "kw_fee"
        const val K_TOTAL_KW = "kw_total"
        const val K_PICKUP_KW = "kw_pickup"
        const val K_DROP_KW = "kw_drop"
        const val K_DONE_KW = "kw_done"
        const val K_BUNDLE = "bundle_mode"
        const val K_START_MODE = "start_mode"
        const val K_ON_KW = "kw_on"
        const val K_OFF_KW = "kw_off"
        const val K_AUTO_STOP = "auto_stop_on_off"
        const val K_LAUNCH_APPS = "launch_apps"
        const val K_RETURN = "return_to_target"
        const val K_SHIFT = "shift_active"
        const val K_SHIFT_MS = "shift_ms"
        const val K_ON_SEEN = "on_seen"
        const val K_STOP_MS = "stop_ms"
        const val DEFAULT_ON_KW = CoupangDefaults.ON_CLICK
        const val DEFAULT_OFF_KW = CoupangDefaults.OFF_CLICK

        const val K_TIMEOUT = "timeout_sec"
        const val K_AFTER_KW = "kw_after_accept"
        const val DEFAULT_AFTER_KW = CoupangDefaults.AFTER_ACCEPT
        const val K_AFTER_REJECT_KW = "kw_after_reject"
        const val DEFAULT_AFTER_REJECT_KW = CoupangDefaults.AFTER_REJECT
        const val K_ADDR_PICKUP_KW = "kw_addr_pickup"
        const val DEFAULT_ADDR_PICKUP_KW = CoupangDefaults.ADDR_PICKUP
        const val K_ADDR_DROP_KW = "kw_addr_drop"
        const val DEFAULT_ADDR_DROP_KW = CoupangDefaults.ADDR_DROP
        const val K_ORDER_KW = "kw_order"
        const val DEFAULT_ORDER_KW = CoupangDefaults.ORDER
        const val K_POINT_KW = "kw_point"
        const val DEFAULT_POINT_KW = CoupangDefaults.POINT_ACC
        const val K_POINT_SUFFIX = "kw_point_suffix"
        const val DEFAULT_POINT_SUFFIX = CoupangDefaults.POINT_REMAIN
        const val D_SCREEN = "diag_screen"
        const val D_OFFER = "diag_offer"
        const val D_CLICK = "diag_click"
        const val D_RESULT = "diag_result"
        const val D_OTHER_PKG = "diag_other_pkg"
        const val D_CONNECTED = "diag_connected"
        const val DEFAULT_FEE_KW = "원"
        const val DEFAULT_TOTAL_KW = "총"
        const val DEFAULT_PICKUP_KW = "픽업, 가게"
        const val DEFAULT_DROP_KW = "배달, 고객"
        const val DEFAULT_DONE_KW = CoupangDefaults.DONE

        /** 짐작한 기본값. 설정에서 설치된 앱 중 고를 수 있다. */
        const val DEFAULT_PACKAGE = "com.coupang.mobile.eats.courier"
        const val DEFAULT_OFFER_KW = CoupangDefaults.OFFER
        const val DEFAULT_ACCEPT_KW = CoupangDefaults.ACCEPT
        const val DEFAULT_REJECT_KW = CoupangDefaults.REJECT

        fun splitKeywords(s: String): List<String> =
            s.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }

        fun pct(v: Double): String {
            val s = String.format(Locale.US, "%.1f", v)
            return if (s.endsWith(".0")) s.dropLast(2) else s
        }

        /** 예: "수락률 75.3% · +3건→76% · 거절2→74%" */
        fun summary(r: RateResult): String {
            val parts = mutableListOf("수락률 ${pct(r.rate)}%")
            if (r.acceptsToNextPercent != null && r.nextTarget != null)
                parts += "+${r.acceptsToNextPercent}건→${r.nextTarget}%"
            if (r.rejectsToDropPercent != null && r.dropTarget != null)
                parts += "거절${r.rejectsToDropPercent}→${r.dropTarget}%"
            return parts.joinToString(" · ")
        }
    }
}
