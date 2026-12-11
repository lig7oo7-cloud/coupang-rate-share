package com.coupangrate.share

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

/**
 * 쿠팡 앱에서 '온'을 감지하면 세기를 다시 시작하고 같이 켤 앱(예: 드림라이더)을 차례로 연다.
 * 접근성 서비스 안에서 돌기 때문에 안드로이드의 '백그라운드에서 화면 열기' 제한에서 빠진다.
 * 그래도 앱이 안 열리면 알림을 띄워 눌러서 열게 한다.
 */
class AutoStart(
    private val ctx: Context,
    private val store: Store,
    private val say: (String) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var lastForeground = ""
    /** 지금 열어 본 앱과 그 앱 화면이 실제로 떴는지 */
    private var waitingFor: String? = null
    private var appeared = false

    /** 켜고 끄는 버튼 글자 맞추기. 짧은 글자(온, ON)는 버튼 글자 전체가 같을 때만 맞는 것으로 본다. */
    private fun hit(text: String, keywords: String): Boolean {
        val t = text.trim()
        return Store.splitKeywords(keywords).any { k ->
            if (k.length <= 2) t.equals(k, ignoreCase = true) ||
                t.split(' ', '\n', '/', '|').any { it.equals(k, ignoreCase = true) }
            else t.contains(k, ignoreCase = true)
        }
    }

    /** 화면이 바뀐 앱 이름. 키보드·상단바는 빼고 본다. */
    fun onWindow(pkg: String) {
        if (pkg == waitingFor) appeared = true
        if (pkg == ctx.packageName || ignored(pkg)) return
        val target = store.targetPackage
        val cameToFront = pkg == target && lastForeground != target
        lastForeground = pkg
        if (cameToFront && store.startMode == "screen") {
            // 방금 직접 멈췄다면 잠깐은 다시 켜지 않는다 (종료하자마자 다시 켜지는 것 방지).
            if (System.currentTimeMillis() - store.lastStopMs < 2 * 60_000) return
            start("쿠팡 화면")
        }
    }

    private fun ignored(pkg: String) =
        pkg == "com.android.systemui" || pkg.contains("inputmethod") ||
            pkg.contains("honeyboard") || pkg.contains("keyboard")

    /** 쿠팡 화면이 온라인인지(true) 오프라인인지(false), 모르면 null. */
    private var lastOnline: Boolean? = null

    /**
     * 쿠팡 화면 글자로 온/오프 감지 (실제 쿠팡은 누른 단추 글자가 비어 있어서 화면으로 보는 게 확실하다).
     * 오프라인("배달을 시작해보세요") → 온라인("온라인 상태입니다", "가까운 주문을 찾는 중") 으로 바뀌면 온.
     */
    fun onTargetScreen(texts: List<String>) {
        val on = com.coupangrate.share.core.ScreenMarks.hasAny(texts,
            com.coupangrate.share.core.CoupangDefaults.split(com.coupangrate.share.core.CoupangDefaults.ON_SCREEN))
        val off = com.coupangrate.share.core.ScreenMarks.hasAny(texts,
            com.coupangrate.share.core.CoupangDefaults.split(com.coupangrate.share.core.CoupangDefaults.OFF_SCREEN))
        val now = when { on && !off -> true; off && !on -> false; else -> return }
        val before = lastOnline
        lastOnline = now
        if (before == now) return
        if (now && before == false) {
            store.onSeen = true
            if (store.learning) LearnLog.note(ctx, "온 감지: 온라인 화면")
            start("쿠팡 온라인")
        } else if (!now && before == true) {
            if (store.learning) LearnLog.note(ctx, "오프 감지: 오프라인 화면")
            stop()
        }
    }

    /** 쿠팡 앱에서 누른 버튼 글자. 온/오프 감지. */
    fun onTargetClick(text: String, event: AccessibilityEvent) {
        if (text.isEmpty()) return
        // 스위치라면 눌린 뒤 상태(켜짐/꺼짐)를 함께 본다.
        val switchOn = if (event.isChecked) true else null
        when {
            hit(text, store.offKeywords) && switchOn != true -> {
                if (store.learning) LearnLog.note(ctx, "오프 감지: $text")
                stop()
            }
            hit(text, store.onKeywords) -> {
                store.onSeen = true
                if (store.learning) LearnLog.note(ctx, "온 감지: $text")
                if (store.startMode == "click") start("온 버튼")
            }
        }
    }

    private fun start(why: String) {
        // 같은 운행 중에는 한 번만 (오프나 앱 종료 전까지). 12시간 넘으면 새 운행으로 본다.
        if (store.shiftActive && !store.paused &&
            System.currentTimeMillis() - store.shiftStartMs < 12 * 3600_000L) return
        val wasPaused = store.paused
        store.shiftActive = true
        if (wasPaused) store.paused = false
        say("▶ 자동 시작 ($why)")
        launchCompanions()
    }

    private fun stop() {
        if (!store.shiftActive && store.paused) return
        store.shiftActive = false
        if (store.autoStopOnOff && !store.paused) {
            store.paused = true
            store.lastStopMs = System.currentTimeMillis()
        }
    }

    /** 같이 켤 앱을 2.5초 간격으로 차례로 열고, 마지막에 쿠팡 앱을 다시 앞으로. */
    private fun launchCompanions() {
        val apps = store.launchApps.filter { it != ctx.packageName }
        if (apps.isEmpty()) return
        handler.removeCallbacksAndMessages(null)
        var delay = 600L
        for (pkg in apps) {
            handler.postDelayed({ open(pkg) }, delay)
            handler.postDelayed({ checkOpened(pkg) }, delay + 2300)
            delay += 2500
        }
        if (store.returnToTarget) {
            val target = store.targetPackage
            handler.postDelayed({ open(target, check = false) }, delay)
        }
    }

    private fun open(pkg: String, check: Boolean = true) {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: run {
            if (check) say("⚠ 앱을 찾지 못함: $pkg")
            return
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (check) { waitingFor = pkg; appeared = false }
        try {
            ctx.startActivity(i)
        } catch (e: Exception) {
            if (check) notifyToOpen(pkg)
        }
    }

    private fun checkOpened(pkg: String) {
        if (waitingFor != pkg) return
        waitingFor = null
        if (!appeared) notifyToOpen(pkg)
    }

    /** 안드로이드가 막아서 앱이 안 열렸을 때: 알림을 눌러서 열게 한다. */
    private fun notifyToOpen(pkg: String) {
        val pm = ctx.packageManager
        val launch = pm.getLaunchIntentForPackage(pkg) ?: return
        val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }
            .getOrDefault(pkg)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "같이 켤 앱", NotificationManager.IMPORTANCE_HIGH),
        )
        val pi = PendingIntent.getActivity(
            ctx, pkg.hashCode(), launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = android.app.Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("$label 켜기")
            .setContentText("자동으로 못 열었어요. 여기를 누르면 열려요.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(1000 + (pkg.hashCode() and 0xffff), n) }
        say("⚠ $label 은(는) 알림을 눌러 켜 주세요")
    }

    fun cancel() = handler.removeCallbacksAndMessages(null)

    companion object {
        private const val CHANNEL = "companion"

        /** 드림라이더처럼 보이는 앱이면 추천 표시 */
        fun recommended(label: String, pkg: String) =
            label.replace(" ", "").contains("드림라이더") || label.contains("dream", true) ||
                pkg.contains("dream", true)
    }
}
