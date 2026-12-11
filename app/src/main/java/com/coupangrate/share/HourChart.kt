package com.coupangrate.share

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.TypedValue
import android.view.View
import com.coupangrate.share.core.District

/** 시간대별 쌓은 막대: 한 시간에 동네별로 몇 건 했는지 색으로 나눠 보여 준다. */
class HourChart(ctx: Context) : View(ctx) {
    private var data: District.Summary? = null
    private var colors: Map<String, Int> = emptyMap()

    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.color(ctx, Ui.LINE); strokeWidth = dp(1f) }
    private val axis = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.color(ctx, Ui.SUB); textSize = sp(11f); textAlign = Paint.Align.CENTER
    }
    private val total = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.color(ctx, Ui.INK); textSize = sp(12f); textAlign = Paint.Align.CENTER; isFakeBoldText = true
    }
    private val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.color(ctx, Ui.SUB); textSize = sp(15f); textAlign = Paint.Align.CENTER
    }

    fun set(d: District.Summary, c: Map<String, Int>) {
        data = d; colors = c; invalidate()
    }

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), dp(200f).toInt())
    }

    override fun onDraw(c: Canvas) {
        val d = data
        val w = width.toFloat(); val h = height.toFloat()
        if (d == null || d.byHour.isEmpty()) {
            c.drawText("이 기간에는 배달 기록이 없어요", w / 2, h / 2, empty); return
        }
        // 보여 줄 시간: 기록 있는 처음~끝, 최소 6시간 폭
        var from = d.hours.first(); var to = d.hours.last()
        while (to - from < 5) { if (from > 0) from--; if (to - from < 5 && to < 23) to++ }
        val n = to - from + 1
        val maxV = d.maxPerHour.coerceAtLeast(1)
        // 눈금: 1,2,5 단위로 3~4줄
        val step = listOf(1, 2, 5, 10, 20, 50).firstOrNull { maxV / it <= 4 } ?: 100
        val top = ((maxV + step - 1) / step) * step

        val left = dp(22f); val right = w - dp(4f)
        val topY = dp(18f); val bottomY = h - dp(22f)
        val plotH = bottomY - topY
        axis.textAlign = Paint.Align.RIGHT
        var g = 0
        while (g <= top) {
            val y = bottomY - plotH * g / top
            c.drawLine(left, y, right, y, grid)
            c.drawText(g.toString(), left - dp(5f), y + sp(4f), axis)
            g += step
        }
        axis.textAlign = Paint.Align.CENTER
        val slot = (right - left) / n
        val bw = (slot * 0.62f).coerceAtMost(dp(28f))
        val labelEvery = if (n <= 8) 1 else if (n <= 14) 2 else 3
        val r = RectF()
        for (k in 0 until n) {
            val hour = from + k
            val cx = left + slot * (k + 0.5f)
            val m = d.byHour[hour]
            if (m != null) {
                var y = bottomY
                // 아래부터 많이 한 동네 순으로 쌓는다
                for (dist in d.districts) {
                    val v = m[dist] ?: continue
                    val bh = plotH * v / top
                    bar.color = colors[dist] ?: Ui.color(context, Ui.SUB)
                    r.set(cx - bw / 2, y - bh + dp(1f), cx + bw / 2, y)
                    c.drawRoundRect(r, dp(4f), dp(4f), bar)
                    y -= bh
                }
                c.drawText(m.values.sum().toString(), cx, y - dp(4f), total)
            }
            if (k % labelEvery == 0) c.drawText("${hour}시", cx, h - dp(5f), axis)
        }
    }
}
