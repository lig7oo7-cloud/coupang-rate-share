package com.coupangrate.share

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.CheckBox
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast

/** 설치된 앱 목록에서 쿠팡이츠 배달파트너 앱을 찾는다. */
object Apps {
    data class App(val label: String, val pkg: String)

    fun launchable(ctx: Context): List<App> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, 0)
            .map { App(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.pkg != ctx.packageName }
            .distinctBy { it.pkg }
            .sortedWith(compareByDescending<App> { score(it) }.thenBy { it.label })
    }

    /** 쿠팡이츠 배달파트너 앱일 가능성 점수. 고객용 쿠팡·쿠팡이츠 앱은 낮게. */
    fun score(a: App): Int {
        var s = 0
        val l = a.label.replace(" ", "")
        if (a.pkg.contains("coupang", true) || l.contains("쿠팡")) s += 1
        if (l.contains("배달") || l.contains("파트너") || l.contains("쿠리어")) s += 2
        if (a.pkg.contains("courier", true) || a.pkg.contains("partner", true) ||
            a.pkg.contains("driver", true) || a.pkg.contains("rider", true) ||
            a.pkg.contains("delivery", true)) s += 2
        if (s < 1) return 0
        return s
    }

    /** 처음 한 번, 쿠팡 배달 앱으로 보이는 것이 깔려 있으면 그걸로 정한다. */
    fun guessTargetOnce(ctx: Context, store: Store) {
        if (store.prefs.getBoolean("package_guessed", false)) return
        store.prefs.edit().putBoolean("package_guessed", true).apply()
        val best = launchable(ctx).firstOrNull { score(it) >= 3 } ?: return
        store.targetPackage = best.pkg
    }
}

class SettingsActivity : Activity(), android.content.SharedPreferences.OnSharedPreferenceChangeListener {
    private lateinit var store: Store
    private lateinit var pkgText: TextView
    private lateinit var appsText: TextView
    private lateinit var stepsBox: android.widget.LinearLayout
    private lateinit var setup: SetupSection
    private lateinit var learnText: TextView
    private lateinit var learnBtn: android.widget.Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        val col = Ui.tabPage(this, Ui.Tab.SETTINGS)
        col.addView(Ui.header(this, "설정"))

        // 자동 세기 준비 (접근성·배터리·위치) — 예전 홈 화면에 있던 것
        setup = SetupSection(this, store)
        stepsBox = Ui.card(this)
        col.addView(stepsBox)

        // 화면 배우기
        col.addView(Ui.gap(this, 14f))
        val learn = Ui.card(this)
        learn.addView(Ui.text(this, "화면 배우기", 21f, bold = true))
        learn.addView(Ui.text(this,
            "켜 두고 쿠팡 앱으로 콜을 몇 번 받으면, 화면에 나온 글자와 누른 버튼 글자가 기록됩니다. " +
                "[기록 공유하기]를 누르면 받을 사람이나 앱을 직접 고를 수 있어요. " +
                "(콜 앞뒤 화면과 판정 근거는 배우기를 꺼 둬도 기록돼요)", 16f, color = Ui.SUB))
        learnText = Ui.text(this, "", 16f, color = Ui.SUB)
        learn.addView(learnText)
        learnBtn = Ui.button(this, "", Ui.BLUE, 18f) { store.learning = !store.learning }
        learn.addView(learnBtn)
        learn.addView(Ui.gap(this, 8f))
        learn.addView(Ui.row(this,
            Ui.button(this, "기록 공유하기", Ui.GREEN, 17f) { DiagLog.confirmAndShare(this) },
            Ui.button(this, "기록 지우기", Ui.GRAY, 17f) { LearnLog.clear(this); toast("기록을 지웠어요"); refresh() },
        ))
        col.addView(learn)

        col.addView(Ui.gap(this, 14f))
        val pkgCard = Ui.card(this)
        pkgCard.addView(Ui.text(this, "읽을 쿠팡 앱", 21f, bold = true))
        pkgText = Ui.text(this, "", 17f)
        pkgCard.addView(pkgText)
        pkgCard.addView(Ui.button(this, "설치된 앱에서 고르기", Ui.BLUE, 19f) { pickApp() })
        col.addView(pkgCard)
        showPackage()

        col.addView(Ui.gap(this, 14f))
        val kwCard = Ui.card(this)
        kwCard.addView(Ui.text(this, "화면 글자 맞추기 (고급)", 21f, bold = true))
        val kw = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; visibility = android.view.View.GONE
        }
        kwCard.addView(Ui.button(this, "펼치기 / 접기", Ui.GRAY, 17f) {
            kw.visibility = if (kw.visibility == android.view.View.GONE) android.view.View.VISIBLE else android.view.View.GONE
        })
        kwCard.addView(kw)
        kw.addView(Ui.text(this, "여러 개는 쉼표(,)로 나눕니다. 보통은 고칠 필요 없어요.", 16f, color = Ui.GRAY))
        kw.addView(Ui.text(this, "콜이 왔을 때 화면에 보이는 글자", 17f))
        val offer = Ui.field(this, store.offerKeywords)
        kw.addView(offer)
        kw.addView(Ui.text(this, "수락 버튼 글자", 17f))
        val acc = Ui.field(this, store.acceptKeywords)
        kw.addView(acc)
        kw.addView(Ui.text(this, "거절 버튼 글자", 17f))
        val rej = Ui.field(this, store.rejectKeywords)
        kw.addView(rej)
        kw.addView(Ui.text(this, "금액 뒤에 붙는 글자 (예: 원)", 17f))
        val fee = Ui.field(this, store.feeKeywords)
        kw.addView(fee)
        kw.addView(Ui.text(this, "전체 거리 앞 글자 (예: 총)", 17f))
        val total = Ui.field(this, store.totalKeywords)
        kw.addView(total)
        kw.addView(Ui.text(this, "가게까지 거리 앞 글자", 17f))
        val pickup = Ui.field(this, store.pickupKeywords)
        kw.addView(pickup)
        kw.addView(Ui.text(this, "고객까지 거리 앞 글자", 17f))
        val drop = Ui.field(this, store.dropKeywords)
        kw.addView(drop)
        kw.addView(Ui.text(this, "배달 완료 버튼 글자", 17f))
        val done = Ui.field(this, store.doneKeywords)
        kw.addView(done)
        kw.addView(Ui.text(this, "수락하면 바로 나오는 화면 글자 (누름을 못 읽을 때 대신 씀)", 17f))
        val after = Ui.field(this, store.afterAcceptKeywords)
        kw.addView(after)
        kw.addView(Ui.text(this, "거절하면 바로 나오는 화면 글자", 17f))
        val afterRej = Ui.field(this, store.afterRejectKeywords)
        kw.addView(afterRej)
        kw.addView(Ui.text(this, "가게 주소 앞 글자", 17f))
        val addrP = Ui.field(this, store.addrPickupKeywords)
        kw.addView(addrP)
        kw.addView(Ui.text(this, "고객 주소 앞 글자", 17f))
        val addrD = Ui.field(this, store.addrDropKeywords)
        kw.addView(addrD)
        kw.addView(Ui.text(this, "주문 취소 글자 (취소가 끝났다는 글자)", 17f))
        val cancelK = Ui.field(this, store.cancelKeywords)
        kw.addView(cancelK)
        kw.addView(Ui.text(this, "주문번호 앞 글자", 17f))
        val orderK = Ui.field(this, store.orderKeywords)
        kw.addView(orderK)
        kw.addView(Ui.text(this, "누적 포인트 글자 (예: 3000P 누적)", 17f))
        val ptK = Ui.field(this, store.pointKeywords)
        kw.addView(ptK)
        kw.addView(Ui.text(this, "남은 포인트 글자 (예: 50P 남음)", 17f))
        val ptS = Ui.field(this, store.pointSuffixes)
        kw.addView(ptS)
        kw.addView(Ui.text(this, "콜이 몇 초 넘게 떠 있다 사라지면 '시간 초과 거절'로 셀까요 (초)", 17f))
        val timeout = Ui.number(this, store.timeoutSec.toString(), decimal = false)
        kw.addView(timeout)
        kw.addView(Ui.row(this,
            Ui.button(this, "저장", Ui.GREEN, 19f) {
                store.offerKeywords = offer.text.toString()
                store.acceptKeywords = acc.text.toString()
                store.rejectKeywords = rej.text.toString()
                store.feeKeywords = fee.text.toString()
                store.totalKeywords = total.text.toString()
                store.pickupKeywords = pickup.text.toString()
                store.dropKeywords = drop.text.toString()
                store.doneKeywords = done.text.toString()
                store.afterAcceptKeywords = after.text.toString()
                store.afterRejectKeywords = afterRej.text.toString()
                store.addrPickupKeywords = addrP.text.toString()
                store.addrDropKeywords = addrD.text.toString()
                store.pointKeywords = ptK.text.toString()
                store.orderKeywords = orderK.text.toString()
                store.cancelKeywords = cancelK.text.toString()
                store.pointSuffixes = ptS.text.toString()
                timeout.text.toString().trim().toIntOrNull()?.takeIf { it in 3..120 }
                    ?.let { store.timeoutSec = it }
                toast("저장했어요")
            },
            Ui.button(this, "처음 값으로", Ui.GRAY, 19f) {
                offer.setText(Store.DEFAULT_OFFER_KW)
                acc.setText(Store.DEFAULT_ACCEPT_KW)
                rej.setText(Store.DEFAULT_REJECT_KW)
                fee.setText(Store.DEFAULT_FEE_KW)
                total.setText(Store.DEFAULT_TOTAL_KW)
                pickup.setText(Store.DEFAULT_PICKUP_KW)
                drop.setText(Store.DEFAULT_DROP_KW)
                done.setText(Store.DEFAULT_DONE_KW)
                timeout.setText("15")
                after.setText(Store.DEFAULT_AFTER_KW)
                afterRej.setText(Store.DEFAULT_AFTER_REJECT_KW)
                addrP.setText(Store.DEFAULT_ADDR_PICKUP_KW)
                addrD.setText(Store.DEFAULT_ADDR_DROP_KW)
                ptK.setText(Store.DEFAULT_POINT_KW)
                orderK.setText(Store.DEFAULT_ORDER_KW)
                cancelK.setText(com.coupangrate.share.core.CancelDetector.DEFAULT_KEYWORDS)
                ptS.setText(Store.DEFAULT_POINT_SUFFIX)
            },
        ))
        col.addView(kwCard)

        col.addView(Ui.gap(this, 14f))
        col.addView(retentionCard())

        col.addView(Ui.gap(this, 14f))
        col.addView(autoStartCard())

        col.addView(Ui.gap(this, 14f))
        col.addView(Ui.text(this,
            "이 앱은 쿠팡 앱 화면의 글자를 읽기만 합니다. 버튼을 대신 누르지 않고, 읽은 내용과 위치를 인터넷으로 보내지 않습니다. 위치는 배달 중에만 폰 안에 기록합니다.",
            15f, color = Ui.GRAY))
    }

    override fun onResume() {
        super.onResume()
        store.prefs.registerOnSharedPreferenceChangeListener(this)
        refresh()
    }

    override fun onPause() {
        store.prefs.unregisterOnSharedPreferenceChangeListener(this)
        super.onPause()
    }

    override fun onSharedPreferenceChanged(p: android.content.SharedPreferences?, key: String?) {
        if (key != TripRepo.K_VERSION) refresh()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        refresh()
    }

    private fun refresh() {
        setup.build(stepsBox)
        learnBtn.text = if (store.learning) "배우기 끄기" else "배우기 켜기"
        val kb = LearnLog.size(this) / 1024
        learnText.text = (if (store.learning) "● 지금 기록하는 중" else "○ 꺼져 있음") + " · 기록 ${kb}KB"
    }

    private fun showPackage() {
        val p = store.targetPackage
        val label = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString()
        }.getOrNull()
        pkgText.text = if (label != null) "✅ $label\n($p)" else "⚠ 이 폰에서 찾지 못한 앱\n($p)\n아래 버튼으로 골라 주세요."
    }

    /** 보관 기간: 화면 배우기·진단 기록 줄을 자동으로 지운다 (배달 기록은 안 지움). */
    private fun retentionCard() = Ui.card(this).apply {
        val ctx = this@SettingsActivity
        addView(Ui.text(ctx, "보관 기간 ${store.retentionDays}일", 21f, bold = true))
        addView(Ui.text(ctx,
            "화면 배우기·진단 기록은 이 기간이 지나면 저절로 지워요. (1~7일)\n" +
                "배달 기록은 저절로 지우지 않아요. 배달 기록 화면의 [3일 지난 기록 지우기]로 직접 지우세요.", 16f, color = Ui.GRAY))
        val days = Ui.number(ctx, store.retentionDays.toString(), decimal = false)
        addView(days)
        addView(Ui.row(ctx,
            Ui.button(ctx, "기간 저장", Ui.GREEN, 18f) {
                val d = days.text.toString().trim().toIntOrNull()
                if (d == null || d !in 1..7) toast("1~7 사이 숫자로 넣어 주세요")
                else { store.retentionDays = d; toast("보관 기간 ${d}일로 바꿨어요"); recreate() }
            },
            Ui.button(ctx, "지금 지우기", Ui.RED, 18f) {
                AlertDialog.Builder(ctx)
                    .setMessage("${store.retentionDays}일 지난 화면 배우기·진단 기록을 지금 지울까요? (배달 기록은 안 지워요)")
                    .setPositiveButton("지우기") { _, _ ->
                        val r = Cleanup.run(ctx)
                        toast("기록 ${(r.learnBytes + r.diagBytes) / 1024}KB 지웠어요")
                    }
                    .setNegativeButton("취소", null)
                    .show()
            },
        ))
    }

    /** 쿠팡에서 온 하면 자동 시작 + 같이 켤 앱 */
    private fun autoStartCard() = Ui.card(this).apply {
        addView(Ui.text(this@SettingsActivity, "쿠팡 켜면 자동 시작", 21f, bold = true))
        addView(Ui.text(this@SettingsActivity,
            "[앱 종료]로 멈춰 있어도, 쿠팡에서 온(운행 시작)을 하면 저절로 다시 세고 떠 있는 표시가 나와요. " +
                "한 번 켜지면 오프나 앱 종료 전까지는 다시 켜지 않아요.", 16f, color = Ui.GRAY))
        val group = RadioGroup(this@SettingsActivity)
        val byClick = RadioButton(this@SettingsActivity).apply {
            id = 101; text = "쿠팡에서 '온' 버튼을 누를 때 (추천)"; textSize = 18f
        }
        val byScreen = RadioButton(this@SettingsActivity).apply {
            id = 102; text = "쿠팡 앱이 화면에 뜰 때"; textSize = 18f
        }
        group.addView(byClick); group.addView(byScreen)
        group.check(if (store.startMode == "screen") 102 else 101)
        group.setOnCheckedChangeListener { _, id -> store.startMode = if (id == 102) "screen" else "click" }
        addView(group)
        if (store.startMode == "click" && !store.onSeen) {
            addView(Ui.text(this@SettingsActivity,
                "아직 쿠팡의 '온' 버튼을 한 번도 잡지 못했어요. 온을 눌러도 안 켜지면 " +
                    "'쿠팡 앱이 화면에 뜰 때'로 바꾸거나, 화면 배우기를 켜고 온을 누른 기록을 보내 주세요.",
                16f, color = Ui.RED))
        }
        addView(Ui.text(this@SettingsActivity, "'온' 버튼 글자", 17f))
        val on = Ui.field(this@SettingsActivity, store.onKeywords)
        addView(on)
        addView(Ui.text(this@SettingsActivity, "'오프' 버튼 글자", 17f))
        val off = Ui.field(this@SettingsActivity, store.offKeywords)
        addView(off)
        addView(Ui.row(this@SettingsActivity,
            Ui.button(this@SettingsActivity, "글자 저장", Ui.GREEN, 18f) {
                store.onKeywords = on.text.toString(); store.offKeywords = off.text.toString()
                toast("저장했어요")
            },
            Ui.button(this@SettingsActivity, "처음 값으로", Ui.GRAY, 18f) {
                on.setText(Store.DEFAULT_ON_KW); off.setText(Store.DEFAULT_OFF_KW)
            },
        ))
        addView(CheckBox(this@SettingsActivity).apply {
            minimumHeight = Ui.size(context, R.dimen.touch_target)
            text = "쿠팡에서 오프를 누르면 자동으로 멈추기"; textSize = 17f
            isChecked = store.autoStopOnOff
            setOnCheckedChangeListener { _, c -> store.autoStopOnOff = c }
        })

        addView(Ui.gap(this@SettingsActivity, 12f))
        addView(Ui.text(this@SettingsActivity, "같이 켤 앱", 19f, bold = true))
        appsText = Ui.text(this@SettingsActivity, "", 17f)
        addView(appsText)
        showLaunchApps()
        addView(Ui.button(this@SettingsActivity, "같이 켤 앱 고르기", Ui.BLUE, 18f) { pickLaunchApps() })
        addView(CheckBox(this@SettingsActivity).apply {
            minimumHeight = Ui.size(context, R.dimen.touch_target)
            text = "다 켠 뒤 쿠팡 앱을 다시 앞으로"; textSize = 17f
            isChecked = store.returnToTarget
            setOnCheckedChangeListener { _, c -> store.returnToTarget = c }
        })
        addView(Ui.text(this@SettingsActivity,
            "자동으로 안 열리는 앱은 알림이 떠요. 알림을 누르면 열려요.", 15f, color = Ui.GRAY))
    }

    private fun label(pkg: String) = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun showLaunchApps() {
        val list = store.launchApps
        appsText.text = if (list.isEmpty()) "아직 없음" else
            list.mapIndexed { i, p -> "${i + 1}. ${label(p)}" }.joinToString("\n")
    }

    private fun pickLaunchApps() {
        val apps = Apps.launchable(this).filter { it.pkg != store.targetPackage }
            .sortedByDescending { AutoStart.recommended(it.label, it.pkg) }
        val chosen = store.launchApps.toMutableList()
        val names = apps.map {
            (if (AutoStart.recommended(it.label, it.pkg)) "★ 추천 " else "") + it.label
        }.toTypedArray()
        val checked = apps.map { it.pkg in chosen }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle("같이 켤 앱 (누른 순서대로 켜요)")
            .setMultiChoiceItems(names, checked) { _, i, c ->
                val p = apps[i].pkg
                if (c) { if (p !in chosen) chosen += p } else chosen.remove(p)
            }
            .setPositiveButton("저장") { _, _ ->
                store.launchApps = chosen
                showLaunchApps()
                toast("저장했어요")
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun pickApp() {
        val apps = Apps.launchable(this)
        val names = apps.map { (if (Apps.score(it) >= 1) "★ " else "") + it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("쿠팡이츠 배달파트너 앱을 고르세요")
            .setItems(names) { _, i ->
                store.targetPackage = apps[i].pkg
                showPackage()
                toast("${apps[i].label} 을(를) 읽습니다")
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
