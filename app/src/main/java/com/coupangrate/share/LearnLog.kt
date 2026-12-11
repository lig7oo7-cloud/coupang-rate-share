package com.coupangrate.share

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "화면 배우기" 기록. 쿠팡 앱에서 본 글자와 누른 글자를 텍스트 파일에 남긴다. */
object LearnLog {
    private const val MAX_BYTES = 3_000_000L
    private var lastScreenKey = ""
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.KOREA)

    private fun file(ctx: Context) = File(ctx.filesDir, "learn.txt")

    @Synchronized
    fun screen(ctx: Context, pkg: String, texts: List<String>) {
        val key = pkg + texts.joinToString("|")
        if (key == lastScreenKey) return
        lastScreenKey = key
        append(ctx, "[화면] $pkg\n" + texts.joinToString("\n") { "  · $it" })
    }

    @Synchronized
    fun click(ctx: Context, pkg: String, text: String) {
        append(ctx, "[누름] $pkg ▶ $text")
    }

    @Synchronized
    fun note(ctx: Context, text: String) = append(ctx, "[알림] $text")

    /** 제목과 화면 글자 전부 (콜 앞뒤 화면 기록용). */
    @Synchronized
    fun block(ctx: Context, title: String, texts: List<String>) =
        append(ctx, "[$title] 글자 ${texts.size}개\n" + texts.joinToString("\n") { "  · $it" })

    private fun append(ctx: Context, body: String) {
        val f = file(ctx)
        if (f.exists() && f.length() > MAX_BYTES) {
            // 너무 커지면 뒤쪽 절반만 남긴다.
            val keep = f.readText().takeLast((MAX_BYTES / 2).toInt())
            f.writeText(keep)
        }
        f.appendText("${fmt.format(Date())} $body\n")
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

    fun text(ctx: Context): String = runCatching { file(ctx).readText() }.getOrDefault("")

    fun size(ctx: Context): Long = file(ctx).let { if (it.exists()) it.length() else 0 }

    fun clear(ctx: Context) {
        file(ctx).delete()
        lastScreenKey = ""
    }

    /** 공유용 Intent. 기록이 없으면 null. */
    fun shareIntent(ctx: Context): Intent? {
        val src = file(ctx)
        if (!src.exists() || src.length() == 0L) return null
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val name = "coupang-screen-log-" +
            SimpleDateFormat("yyyyMMdd-HHmm", Locale.KOREA).format(Date()) + ".txt"
        val out = File(dir, name)
        dir.listFiles()?.forEach { if (it != out) it.delete() }
        src.copyTo(out, overwrite = true)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", out)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "쿠팡 화면 기록")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "기록 공유하기")
    }
}
