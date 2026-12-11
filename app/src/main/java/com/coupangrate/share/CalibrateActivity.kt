package com.coupangrate.share

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.CheckBox
import android.widget.Toast

/** 수락률 맞추기 탭: 쿠팡 앱 숫자로 맞추기, 주 시작 맞추기, 건수 직접 넣기. */
class CalibrateActivity : Activity() {
    private lateinit var store: Store

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        build()
    }

    override fun onNewIntent(intent: android.content.Intent?) {
        super.onNewIntent(intent)
        build() // 탭으로 다시 왔을 때 지금 숫자로 다시 채운다
    }

    private fun build() {
        store = Store(this)
        val col = Ui.tabPage(this, Ui.Tab.CALIB)
        col.addView(Ui.header(this, "수락률 맞추기"))
        var base = Ui.card(this)
        base.addView(Ui.text(this,
            "쿠팡은 직전 2주를 합쳐서 본다고 알려져 있어요 (공식 문서는 아니고 보도·블로그 기준). " +
                "그래서 (지난주 수락 + 이번주 수락) ÷ (지난주 받은 콜 + 이번주 받은 콜)로 계산해요. " +
                "주가 바뀌면 이번주가 저절로 지난주로 넘어가요.", 16f, color = Ui.GRAY))

        base.addView(Ui.text(this, "① 쿠팡 앱 숫자로 맞추기 (제일 쉬움)", 19f, bold = true))
        base.addView(Ui.text(this, "쿠팡 앱에 보이는 지금 수락률 (%)", 18f))
        val nowRate = Ui.number(this, Store.pct(store.result().rate), decimal = true)
        base.addView(nowRate)
        base.addView(Ui.button(this, "쿠팡 숫자로 맞추기", Ui.GREEN) {
            val r = nowRate.text.toString().trim().replace(',', '.').toDoubleOrNull()
            if (r == null || r <= 0 || r > 100) {
                toast("수락률은 1~100 사이로 넣어 주세요")
            } else {
                store.calibrate(r)
                toast("${Store.pct(r)}%로 맞췄어요")
            }
        })

        col.addView(base)
        col.addView(Ui.gap(this))
        base = Ui.card(this)
        base.addView(Ui.text(this, "② 주 시작 맞추기 (수요일, 첫 콜 전에)", 19f, bold = true))
        base.addView(Ui.text(this,
            "주가 바뀌고 아직 한 건도 안 했을 때 쿠팡에 보이는 수락률은 지난주 수락률이에요. " +
                "지난주 수락 건수와 지금 쿠팡 수락률을 넣으면 지난주 받은 콜을 계산해 넣어요.", 15f, color = Ui.GRAY))
        base.addView(Ui.text(this, "지난주 수락 건수", 17f))
        val wsA = Ui.number(this, store.lastWeekCounts.accepted.toString(), decimal = false)
        base.addView(wsA)
        base.addView(Ui.text(this, "지금 쿠팡에 보이는 수락률 (%)", 17f))
        val wsR = Ui.number(this, "", decimal = true)
        base.addView(wsR)
        base.addView(Ui.button(this, "주 시작 맞추기", Ui.GREEN) {
            val a = wsA.text.toString().trim().toIntOrNull()
            val r = wsR.text.toString().trim().replace(',', '.').toDoubleOrNull()
            if (a == null || a <= 0 || r == null || r <= 0 || r > 100) {
                toast("지난주 수락 건수와 수락률(1~100)을 넣어 주세요")
            } else {
                store.setWeekStart(a, r)
                val lw = store.lastWeekCounts
                toast("지난주 ${lw.accepted}/${lw.offered}로 맞췄어요")
                build()
            }
        })

        col.addView(base)
        col.addView(Ui.gap(this))
        base = Ui.card(this)
        base.addView(Ui.text(this, "③ 건수 직접 넣기", 19f, bold = true))
        val lw = store.lastWeekCounts
        val tb = store.thisWeekBase
        fun numField(label: String, v: Int): android.widget.EditText {
            base.addView(Ui.text(this, label, 17f))
            return Ui.number(this, v.toString(), decimal = false).also { base.addView(it) }
        }
        val lwA = numField("지난주 수락 건수", lw.accepted)
        val lwR = numField("지난주 거절 건수 (모르면 아래 수락률로 계산)", lw.rejected)
        base.addView(Ui.text(this, "지난주 수락률 (%) — 거절 건수를 모를 때만", 17f))
        val lwRate = Ui.number(this, "", decimal = true)
        base.addView(lwRate)
        val tbA = numField("이번주, 이 앱이 세기 전에 이미 한 수락", tb.accepted)
        val tbR = numField("이번주, 이 앱이 세기 전에 이미 한 거절", tb.rejected)
        base.addView(Ui.button(this, "건수 저장", Ui.BLUE) {
            val a = lwA.text.toString().trim().toIntOrNull()
            val rate = lwRate.text.toString().trim().replace(',', '.').toDoubleOrNull()
            val r = if (rate != null && a != null) com.coupangrate.share.core.WeekCalc.rejectsFromRate(a, rate)
                else lwR.text.toString().trim().toIntOrNull()
            val ba = tbA.text.toString().trim().toIntOrNull()
            val br = tbR.text.toString().trim().toIntOrNull()
            if (a == null || r == null || ba == null || br == null || a < 0 || r < 0 || ba < 0 || br < 0) {
                toast("숫자를 다시 확인해 주세요")
            } else {
                store.lastWeekCounts = com.coupangrate.share.core.WeekCalc.Counts(a, r)
                store.thisWeekBase = com.coupangrate.share.core.WeekCalc.Counts(ba, br)
                toast("저장했어요 (지난주 $a/${a + r})")
                build()
            }
        })

        base.addView(Ui.gap(this, 16f))
        val days = arrayOf("일요일", "월요일", "화요일", "수요일", "목요일", "금요일", "토요일")
        base.addView(Ui.button(this, "한 주 시작: ${days[store.weekStartDay - 1]} 0시 (바꾸기)", Ui.GRAY, 17f) {
            AlertDialog.Builder(this).setTitle("한 주가 시작하는 요일")
                .setItems(days) { _, i -> store.weekStartDay = i + 1; toast("${days[i]} 0시로 바꿨어요"); build() }
                .setNegativeButton("취소", null).show()
        })
        base.addView(CheckBox(this).apply {
            minimumHeight = Ui.size(context, R.dimen.touch_target)
            text = "묶음 콜(주문 여러 건)을 주문 수만큼 세기 (끄면 콜 1번 = 1건)"
            textSize = 16f
            isChecked = store.bundleCountsEach
            setOnCheckedChangeListener { _, c -> store.bundleCountsEach = c }
        })
        col.addView(base)

    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
