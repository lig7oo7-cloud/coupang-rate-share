package com.coupangrate.share

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.os.Bundle
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.Switch
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity(), SharedPreferences.OnSharedPreferenceChangeListener {
    private lateinit var store: Store
    private lateinit var rateText: TextView
    private lateinit var weekText: TextView
    private lateinit var acceptHint: TextView
    private lateinit var rejectHint: TextView
    private lateinit var progress: RateProgress
    private lateinit var distanceText: TextView
    private lateinit var acceptedText: TextView
    private lateinit var rejectedText: TextView
    private lateinit var cancelledText: TextView
    private lateinit var extraText: TextView
    private lateinit var diagnosis: LinearLayout
    private lateinit var setup: SetupSection
    private lateinit var overlaySwitch: Switch
    private lateinit var autoSwitch: Switch
    private var updatingSwitches = false
    private lateinit var todayText: TextView
    private lateinit var stateText: TextView
    private lateinit var pointText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        store.migrateKeywords()
        Apps.guessTargetOnce(this, store)
        setup = SetupSection(this, store)
        buildHome(Ui.tabPage(this, Ui.Tab.HOME))
        if (!store.prefs.getBoolean("setup_guide_seen", false)) showSetupGuide()
    }

    private fun showSetupGuide() {
        AlertDialog.Builder(this)
            .setTitle("처음 쓰는 분께")
            .setMessage(
                "1. 이 앱의 설정에서 [접근성 켜러 가기]를 눌러 배달 수락률을 켜세요.\n\n" +
                "2. 스위치가 회색이면 폰 설정 → 앱 → 배달 수락률 → 오른쪽 위 ⋮ → [제한된 설정 허용]을 누르세요. 그다음 접근성을 켜세요.\n\n" +
                "3. 이 앱의 설정에서 [배터리 제한 풀기]를 누르세요. 버튼이 안 보이면 앱 정보 → 배터리 → [제한 없음]을 고르세요.\n\n" +
                "4. 기록은 0건부터 시작해요. 수요일 0시부터 새 주예요. 지난주 기록을 반영하려면 [수락률 맞추기]에서 [주 시작 맞추기]를 쓰세요."
            )
            .setPositiveButton("설정 열기") { _, _ -> Ui.navigate(this, Ui.Tab.SETTINGS) }
            .setNegativeButton("확인", null)
            .setOnDismissListener { store.prefs.edit().putBoolean("setup_guide_seen", true).apply() }
            .show()
    }

    private fun buildHome(col: LinearLayout) {
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = Ui.size(context, R.dimen.touch_target)
        }
        val title = Ui.text(this, "쿠팡 배달 수락률", 22f, bold = true).apply {
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        stateText = chip(Ui.GRAY, R.color.neutral)
        header.addView(stateText)
        header.addView(ImageButton(this).apply {
            val target = Ui.size(context, R.dimen.touch_target)
            layoutParams = LinearLayout.LayoutParams(target, target)
            setImageResource(R.drawable.nav_settings)
            imageTintList = android.content.res.ColorStateList.valueOf(Ui.color(context, Ui.GRAY))
            setBackgroundResource(android.R.drawable.list_selector_background)
            contentDescription = "설정"
            setOnClickListener { Ui.navigate(this@MainActivity, Ui.Tab.SETTINGS) }
        })
        col.addView(header)
        col.addView(Ui.gap(this, 8f))

        val rateCard = Ui.card(this)
        rateText = Ui.text(this, "", bold = true).apply { Ui.type(this, R.dimen.type_rate) }
        rateCard.addView(rateText)
        progress = RateProgress()
        rateCard.addView(progress, LinearLayout.LayoutParams(-1, Ui.size(this, R.dimen.progress_height)))
        weekText = Ui.text(this, "", 14f, color = Ui.GRAY)
        rateCard.addView(weekText)
        acceptHint = chip(Ui.GREEN, R.color.positive_soft)
        rejectHint = chip(Ui.RED, R.color.negative_soft)
        rateCard.addView(Ui.row(this, acceptHint, rejectHint))
        col.addView(rateCard)
        col.addView(Ui.gap(this))

        val switches = Ui.card(this, compact = true)
        overlaySwitch = toggle("쿠팡 화면에 수락률 띄우기") { store.overlayOn = it }
        autoSwitch = toggle("수락·거절 자동으로 세기") { store.autoCount = it }
        switches.addView(overlaySwitch)
        switches.addView(autoSwitch)
        col.addView(switches)
        col.addView(Ui.gap(this, 8f))

        col.addView(Ui.text(this, "오늘 배달 요약", 19f, bold = true).apply { androidx.core.view.ViewCompat.setAccessibilityHeading(this, true) })
        val summary = Ui.card(this, compact = true)
        todayText = Ui.text(this, "", 24f, bold = true)
        distanceText = Ui.text(this, "", 15f, color = Ui.GRAY)
        summary.addView(todayText)
        summary.addView(distanceText)
        summary.setOnClickListener { Ui.navigate(this, Ui.Tab.TRIPS) }
        col.addView(summary)
        col.addView(Ui.gap(this, 8f))

        fun stat(label: String, color: Int): Pair<LinearLayout, TextView> {
            val card = Ui.card(this, compact = true)
            card.addView(Ui.text(this, label, 14f, color = Ui.GRAY))
            val value = Ui.text(this, "", 22f, bold = true, color = color)
            card.addView(value)
            return card to value
        }
        val (accepted, a) = stat("오늘 수락", Ui.GREEN)
        val (rejected, r) = stat("오늘 거절", Ui.RED)
        val (cancelled, c) = stat("이번주 취소", Ui.BLUE)
        acceptedText = a
        rejectedText = r
        cancelledText = c
        cancelled.setOnClickListener { Ui.navigate(this, Ui.Tab.TRIPS) }
        col.addView(Ui.row(this, accepted, rejected, cancelled))
        col.addView(Ui.gap(this))

        col.addView(Ui.row(this,
            Ui.button(this, "수락 +1", Ui.GREEN) { store.add(true, auto = false) },
            Ui.button(this, "거절 +1", Ui.RED) { store.add(false, auto = false) },
            Ui.button(this, "↶ 되돌리기", Ui.GRAY) {
                val e = store.undo()
                toast(if (e == null) "지울 게 없어요" else "${if (e.accept) "수락" else "거절"} 1건을 지웠어요")
            },
        ))
        col.addView(Ui.gap(this))
        diagnosis = Ui.card(this)
        col.addView(diagnosis)
        col.addView(Ui.gap(this))

        val details = Ui.card(this)
        extraText = Ui.text(this, "", 15f, color = Ui.GRAY)
        details.addView(extraText)
        pointText = Ui.button(this, "포인트 기록", Ui.GRAY) { showPoints() }
        details.addView(pointText)
        col.addView(details)
        col.addView(Ui.gap(this))
        col.addView(Ui.button(this, "앱 종료", Ui.RED) {
            AlertDialog.Builder(this).setMessage("세기를 멈추고 떠 있는 표시를 숨길까요?\n센 기록은 그대로 남아요.")
                .setPositiveButton("종료") { _, _ -> exitApp() }.setNegativeButton("취소", null).show()
        })
        col.addView(Ui.text(this,
            "종료하면 세기를 멈추고 떠 있는 표시를 숨깁니다. 센 기록은 그대로 남아요. " +
                "앱 아이콘을 다시 누르거나 쿠팡에서 온(운행 시작)을 하면 저절로 다시 셉니다.", 16f, color = Ui.GRAY))
        col.addView(Ui.gap(this, 30f))
    }

    /** 접근성 설정은 그대로 두고, 세기만 멈추고 표시를 숨긴 뒤 화면을 닫는다. */
    private fun exitApp() {
        store.paused = true
        TripRepo.closeAll(this) // GPS 도 멈춘다
        LocationService.sync(this)
        toast("종료했어요. 다시 쓰려면 앱 아이콘을 누르세요")
        finishAndRemoveTask()
    }

    override fun onResume() {
        super.onResume()
        // 앱을 열 때마다 만료된 학습·진단 기록을 정리한다.
        Cleanup.run(this)
        // 주가 바뀐 뒤 처음 열면 한 번 안내 (앱이 자동으로 넘긴 지난주 숫자는 앱 깔기 전 몫이 빠져 틀릴 수 있다).
        store.rolloverIfNeeded()
        if (store.prefs.getBoolean(Store.K_WEEK_NOTICE, false)) {
            store.prefs.edit().putBoolean(Store.K_WEEK_NOTICE, false).apply()
            AlertDialog.Builder(this)
                .setTitle("새 주가 시작됐어요")
                .setMessage("쿠팡 수락률을 넣어 맞춰 주세요.\n\n'수락률 맞추기' 탭의 '② 주 시작 맞추기'에 지난주 수락 건수와 " +
                    "지금 쿠팡에 보이는 수락률을 넣고 [주 시작 맞추기]를 누르면 돼요.")
                .setPositiveButton("맞추러 가기") { _, _ -> Ui.navigate(this, Ui.Tab.CALIB) }
                .setNegativeButton("나중에", null)
                .show()
        }
        // 앱을 열면 자동으로 다시 시작한다.
        if (store.paused) store.paused = false
        store.prefs.registerOnSharedPreferenceChangeListener(this)
        refresh()
        // 앱을 열면 서비스가 막 다시 붙는 중일 수 있어 잠시 뒤 한 번 더 점검한다.
        window.decorView.postDelayed({ if (!isFinishing && !isDestroyed) refresh() }, 1500)
    }

    override fun onPause() {
        store.prefs.unregisterOnSharedPreferenceChangeListener(this)
        super.onPause()
    }

    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) = refresh()

    private fun refresh() {
        val running = !store.paused && store.autoCount && Health.settingsOn(this) && Health.connected()
        stateText.text = if (running) "● 세는 중" else "⏸ 멈춤"
        styleChip(stateText, if (running) Ui.GREEN else Ui.GRAY,
            if (running) R.color.positive_soft else R.color.neutral)
        updatingSwitches = true
        overlaySwitch.isChecked = store.overlayOn
        autoSwitch.isChecked = store.autoCount
        updatingSwitches = false

        val r = store.result()
        rateText.text = "${Store.pct(r.rate)}%"
        progress.update(r.rate, r.nextTarget?.toDouble())
        acceptHint.text = r.acceptsToNextPercent?.let { "▲ 수락 ${it}건 더 → ${r.nextTarget}%" }.orEmpty()
        rejectHint.text = r.rejectsToDropPercent?.let { "▼ 거절 ${it}건 → ${r.dropTarget}%" }.orEmpty()
        acceptHint.visibility = if (acceptHint.text.isEmpty()) View.GONE else View.VISIBLE
        rejectHint.visibility = if (rejectHint.text.isEmpty()) View.GONE else View.VISIBLE
        val pt = PointRepo.latest(this)
        pointText.text = if (pt == null) "포인트: 아직 못 읽음 (쿠팡 앱 '리워드 프로그램' 탭을 한 번 열어 주세요)" else {
            val ch = PointRepo.todayChange(this)
            "최근 포인트 ${TripRepo.won(pt.value)}P (" +
                java.text.SimpleDateFormat("M/d HH:mm", java.util.Locale.KOREA).format(java.util.Date(pt.timeMs)) + ")" +
                (ch?.let { "\n오늘 변화 " + (if (it >= 0) "+" else "") + TripRepo.won(it) + "P" } ?: "")
        }
        val (ta, tr) = store.todayCounts()
        val lw = store.lastWeekCounts
        val tw = store.thisWeekCounts()
        weekText.text = "지난주 ${lw.accepted}/${lw.offered}건 · 이번주 ${tw.accepted}/${tw.offered}건 (수락/받은 콜)"
        acceptedText.text = "${ta}건"
        rejectedText.text = "${tr}건"
        val allTrips = TripRepo.all(this)
        val today = summarizeToday(allTrips)
        todayText.text = "${today.orders}건 · ${TripRepo.won(today.fee)}원"
        distanceText.text = "쿠팡 ${TripRepo.km(today.coupangKm)}km · 실제 ${TripRepo.km(today.realKm)}km" +
            (if (today.open) " · 배달 중" else "")
        val week = allTrips.filter { it.startMs >= store.weekStartMs() }
        val cancelled = week.count { it.canceled }
        cancelledText.text = "${cancelled}건"
        val seen = store.prefs.getString("coupang_seen", null)
        extraText.text = "한 번 수락하면 ${signed(r.ifAccept)}, 거절하면 ${signed(r.ifReject)}" +
            (CoreBridge.wonPerKm(today.units.filter { it.fee != null }.sumOf { it.fee!! }, today.realKm)
                ?.let { "\n실제 거리 기준 ${TripRepo.won(it)}원/km" } ?: "") +
            (seen?.let { "\n쿠팡 화면: $it" } ?: "") + weekCancelLine(week.size, cancelled)
        diagnosis.removeAllViews()
        setup.addDiagnosis(diagnosis)
    }

    private fun signed(v: Double) = (if (v >= 0) "+" else "") + String.format(java.util.Locale.US, "%.2f", v) + "%p"

    /** 포인트 기록 목록 (최근 것부터). */
    private fun showPoints() {
        val list = PointRepo.all(this).asReversed()
        if (list.isEmpty()) { toast("아직 포인트 기록이 없어요"); return }
        val f = java.text.SimpleDateFormat("M/d HH:mm", java.util.Locale.KOREA)
        val lines = list.take(200).mapIndexed { i, p ->
            val prev = list.getOrNull(i + 1)
            val ch = prev?.let { p.value - it.value }?.takeIf { it != 0 }
                ?.let { "  (" + (if (it > 0) "+" else "") + TripRepo.won(it) + ")" } ?: ""
            f.format(java.util.Date(p.timeMs)) + "  " + TripRepo.won(p.value) + "P" + ch
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("포인트 기록").setItems(lines, null)
            .setPositiveButton("닫기", null).show()
    }

    /** 이번주 취소 건수와 완료율(참고): 취소는 수락률에 영향 없음, 완료율 = (주문 - 취소) / 주문. */
    private fun weekCancelLine(orders: Int, cancelled: Int): String {
        if (orders == 0) return ""
        val done = com.coupangrate.share.core.CancelDetector.completionRate(orders, cancelled)
        return "\n이번주 취소 ${cancelled}건 (수락률 영향 없음)" +
            (done?.let { " · 완료율(참고) ${Store.pct(it)}%" } ?: "")
    }

    private fun toggle(label: String, onChange: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        Ui.type(this, R.dimen.type_body)
        minHeight = Ui.size(context, R.dimen.touch_target)
        val p = Ui.size(context, R.dimen.space_small)
        setPadding(p, 0, p, 0)
        switchPadding = p
        setOnCheckedChangeListener { _, enabled -> if (!updatingSwitches) onChange(enabled) }
    }

    private fun chip(ink: Int, fill: Int) = Ui.text(this, "", 14f, bold = true).apply {
        val p = Ui.size(context, R.dimen.space_small)
        val v = Ui.size(context, R.dimen.text_padding)
        setPadding(p, v, p, v)
        gravity = Gravity.CENTER
        styleChip(this, ink, fill)
    }

    private fun styleChip(view: TextView, ink: Int, fill: Int) {
        view.setTextColor(Ui.color(this, ink))
        view.background = Ui.shape(this, fill, R.dimen.pill_radius)
    }

    private inner class RateProgress : View(this@MainActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var rate = 0.0
        private var goal: Double? = null

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun update(rate: Double, goal: Double?) {
            this.rate = rate.coerceIn(0.0, 100.0)
            this.goal = goal
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val half = Ui.size(context, R.dimen.progress_track) / 2f
            val middle = height / 2f
            paint.color = Ui.color(context, R.color.neutral)
            canvas.drawRoundRect(0f, middle - half, width.toFloat(), middle + half, half, half, paint)
            paint.color = Ui.color(context, R.color.progress)
            val end = (width * rate / 100).toFloat()
            val start = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - end else 0f
            canvas.drawRoundRect(start, middle - half, start + end, middle + half, half, half, paint)
            goal?.let {
                paint.color = Ui.color(context, R.color.muted)
                paint.strokeWidth = Ui.size(context, R.dimen.border).toFloat()
                val marker = (width * it / 100).toFloat()
                val x = (if (layoutDirection == LAYOUT_DIRECTION_RTL) width - marker else marker)
                    .coerceIn(0.5f, (width - 0.5f).coerceAtLeast(0.5f))
                canvas.drawLine(x, 0f, x, height.toFloat(), paint)
            }
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
