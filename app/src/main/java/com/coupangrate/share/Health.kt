package com.coupangrate.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 진단 기록: 세기 서비스가 언제 붙고 끊겼는지, 오류가 났는지, 절전 모드가 바뀌었는지를 남긴다.
 * [진단 기록 공유하기]로 공유한다.
 */
object DiagLog {
    private const val MAX_BYTES = 400_000L
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.KOREA)

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, "diag.txt")

    @Synchronized
    fun add(ctx: Context, text: String) {
        runCatching {
            val f = file(ctx)
            if (f.exists() && f.length() > MAX_BYTES) f.writeText(f.readText().takeLast((MAX_BYTES / 2).toInt()))
            f.appendText("${fmt.format(Date())} $text\n")
        }
    }

    /** 보관 기간이 지난 줄을 지운다. 지운 바이트 수. */
    @Synchronized
    fun purgeOld(ctx: Context, days: Int, now: Long = System.currentTimeMillis()): Long {
        val f = file(ctx)
        if (!f.exists()) return 0
        val before = f.length()
        val kept = com.coupangrate.share.core.Retention.filterLog(f.readText(), now, days)
        if (kept.length.toLong() == before) return 0
        f.writeText(kept)
        return before - f.length()
    }

    fun error(ctx: Context, where: String, t: Throwable) {
        val sw = StringWriter()
        t.printStackTrace(PrintWriter(sw))
        add(ctx, "[오류] $where: ${t.javaClass.simpleName}: ${t.message}\n" + sw.toString().lines().take(12).joinToString("\n"))
        if (Store(ctx).learning) LearnLog.note(ctx, "오류 $where: ${t.javaClass.simpleName}: ${t.message}")
    }

    /** 지금 상태 요약 + 진단 기록 파일을 공유하는 Intent. */
    fun shareIntent(ctx: Context): Intent {
        val store = Store(ctx)
        val pi = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        val head = buildString {
            append("== 배달 수락률 진단 ==\n")
            append("시각: ${fmt.format(Date())}\n")
            append("앱 버전: ${pi?.versionName}\n")
            append("폰: ${Build.MANUFACTURER} ${Build.MODEL}, 안드로이드 ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n")
            append("접근성 설정 켜짐: ${Health.settingsOn(ctx)}\n")
            append("세기 서비스 연결됨: ${Health.connected()}\n")
            append("마지막 이벤트: ${Health.lastEventText()}\n")
            append("배터리 제한 없음: ${Health.batteryUnrestricted(ctx)}\n")
            append("절전 모드: ${Health.powerSave(ctx)}\n")
            append("멈춤(앱 종료): ${store.paused}, 자동 세기: ${store.autoCount}\n")
            append("읽는 앱: ${store.targetPackage}\n")
            for (k in listOf(Store.D_SCREEN, Store.D_OFFER, Store.D_CLICK, Store.D_RESULT, Store.D_OTHER_PKG))
                append("$k: ${store.diag(k)}\n")
            append("\n== 기록 ==\n")
        }
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val out = File(dir, "수락률기록-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.KOREA).format(Date()) + ".txt")
        dir.listFiles()?.forEach { if (it.name.startsWith("수락률기록-") || it.name.startsWith("diag-")) it.delete() }
        val learn = LearnLog.text(ctx).ifEmpty { "(없음)" }
        out.writeText(head + (runCatching { file(ctx).readText() }.getOrDefault("(없음)")) +
            "\n\n== 화면 배우기 기록 (콜 앞뒤 화면·판정 근거 포함) ==\n" + learn)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", out)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "수락률 앱 기록")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "기록 공유하기")
    }

    /** 개인정보 안내 한 줄을 보여 준 뒤 진단+화면 배우기 기록을 한 파일로 보낸다. */
    fun confirmAndShare(act: android.app.Activity) {
        android.app.AlertDialog.Builder(act)
            .setMessage("기록에는 가게 이름·주소 같은 개인정보가 들어 있어요. 공유창에서 받을 사람이나 앱을 직접 골라 주세요.")
            .setPositiveButton("공유하기") { _, _ -> act.startActivity(shareIntent(act)) }
            .setNegativeButton("취소", null)
            .show()
    }
}

/** 자동 세기가 살아 있는지, 배터리 제한이 있는지 점검. */
object Health {
    /** 세기 서비스가 이 앱 안에서 실제로 붙어 있는지 (설정 스위치와 다를 수 있다). */
    fun connected() = RateAccessibilityService.running

    @Volatile var lastEventMs = 0L

    fun lastEventText(): String =
        if (lastEventMs == 0L) "없음" else SimpleDateFormat("MM-dd HH:mm:ss", Locale.KOREA).format(Date(lastEventMs))

    fun settingsOn(ctx: Context) = Ui.accessibilityEnabled(ctx)

    fun batteryUnrestricted(ctx: Context): Boolean =
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

    fun powerSave(ctx: Context): Boolean = ctx.getSystemService(PowerManager::class.java).isPowerSaveMode

    /** 우리 앱의 접근성 상세 화면 (안 되면 접근성 목록). */
    fun accessibilityDetailIntent(ctx: Context): Intent =
        Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").apply {
            putExtra(Intent.EXTRA_COMPONENT_NAME,
                android.content.ComponentName(ctx, RateAccessibilityService::class.java).flattenToString())
        }

    fun openAccessibility(ctx: Context, detail: Boolean) {
        if (detail) {
            try { ctx.startActivity(accessibilityDetailIntent(ctx)); return } catch (_: Exception) {}
        }
        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    /** "배터리 사용량 최적화 중지" 허용 창. */
    @android.annotation.SuppressLint("BatteryLife")
    fun requestUnrestricted(ctx: Context) {
        try {
            ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${ctx.packageName}")))
        } catch (_: Exception) {
            openAppInfo(ctx)
        }
    }

    fun openAppInfo(ctx: Context) {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${ctx.packageName}")))
    }
}
