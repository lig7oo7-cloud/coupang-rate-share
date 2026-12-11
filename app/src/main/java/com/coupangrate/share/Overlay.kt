package com.coupangrate.share

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * 쿠팡 화면 위에 떠 있는 작은 알약 모양 표시.
 * 접근성 서비스 안에서 TYPE_ACCESSIBILITY_OVERLAY 로 띄우므로
 * "다른 앱 위에 표시" 권한이 따로 필요 없다.
 */
class Overlay(private val ctx: Context, private val store: Store) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private lateinit var label: TextView
    private lateinit var undoBtn: TextView
    private lateinit var closeBtn: TextView
    private lateinit var tripRow: LinearLayout
    private lateinit var tripText: TextView
    private lateinit var askRow: LinearLayout
    private lateinit var cancelRow: LinearLayout
    private val hideCancel = Runnable { cancelRow.visibility = View.GONE }
    private var onPick: ((Boolean) -> Unit)? = null
    private val hideAsk = Runnable { askRow.visibility = View.GONE; onPick = null }
    private var offer: OfferSnapshot? = null
    private lateinit var params: WindowManager.LayoutParams
    private var flashing = false
    private val bg = GradientDrawable().apply { cornerRadius = Ui.size(ctx, R.dimen.pill_radius).toFloat() }

    private fun dp(v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics)

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (root != null) { refresh(); return }
        label = TextView(ctx).apply {
            setTextColor(Ui.color(ctx, R.color.on_button))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        undoBtn = TextView(ctx).apply {
            text = "↶"
            setTextColor(Ui.color(ctx, R.color.on_button))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setPadding(Ui.size(ctx, R.dimen.button_radius).toFloat().toInt(), 0, dp(4f).toInt(), 0)
            contentDescription = "되돌리기"
            setOnClickListener { undo() }
        }
        // 실수 방지: 짧게 누르면 안내만, 길게 누르면 종료(세기 멈춤 + 표시 숨김).
        closeBtn = TextView(ctx).apply {
            text = "✕"
            setTextColor(Ui.color(ctx, R.color.on_button))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(Ui.size(ctx, R.dimen.button_radius).toFloat().toInt(), 0, dp(4f).toInt(), 0)
            contentDescription = "종료 (길게 누르기)"
            setOnClickListener { message("✕ 길게 누르면 종료", Ui.color(ctx, R.color.overlay)) }
            setOnLongClickListener { store.paused = true; true }
        }
        val pad = dp(10f).toInt()
        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label)
            addView(undoBtn)
            addView(closeBtn)
        }
        // 배달 중일 때만 보이는 줄: 지금까지 달린 거리 + [완료]
        tripText = TextView(ctx).apply {
            setTextColor(Ui.color(ctx, R.color.on_button))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        val doneBtn = TextView(ctx).apply {
            text = "완료"
            setTextColor(Ui.color(ctx, R.color.on_button))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            val p = dp(6f).toInt()
            setPadding(p * 2, p, p * 2, p)
            background = GradientDrawable().apply {
                cornerRadius = Ui.size(ctx, R.dimen.button_radius).toFloat(); setColor(Ui.color(ctx, R.color.positive_button))
            }
            contentDescription = "배달 완료"
            setOnClickListener { finishTrip() }
        }
        // (예전 [취소] 단추: 픽업 뒤에도 눌려 잘못 취소돼서 v1.10에서 뺐다. 취소는 배달 기록에서 길게 누르기로만.)
        val cancelBtn = TextView(ctx).apply {
            text = "취소"
            setTextColor(Ui.color(ctx, R.color.on_button))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            val p = dp(6f).toInt()
            setPadding(p * 2, p, p * 2, p)
            background = GradientDrawable().apply { cornerRadius = Ui.size(ctx, R.dimen.button_radius).toFloat(); setColor(Ui.color(ctx, R.color.negative_button)) }
            contentDescription = "주문 취소 표시"
            setOnClickListener { showCancelReasons() }
        }
        // 콜 결과를 못 읽었을 때 5초 동안 보이는 [수락][거절] 바로 누르기 줄
        fun pill(text: String, color: Int, accept: Boolean) = TextView(ctx).apply {
            this.text = text
            setTextColor(Ui.color(ctx, R.color.on_button))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            val p = dp(7f).toInt()
            setPadding(p * 2, p, p * 2, p)
            background = GradientDrawable().apply { cornerRadius = Ui.size(ctx, R.dimen.button_radius).toFloat(); setColor(color) }
            setOnClickListener {
                val cb = onPick
                askHandler.removeCallbacks(hideAsk)
                hideAsk.run()
                cb?.invoke(accept)
            }
        }
        askRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6f).toInt(), 0, 0)
            visibility = View.GONE
            addView(TextView(ctx).apply {
                text = "방금 콜은?"
                setTextColor(Ui.color(ctx, R.color.on_button))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            })
            val lp = { LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(10f).toInt() } }
            addView(pill("수락", Ui.color(ctx, R.color.positive_button), true), lp())
            addView(pill("거절", Ui.color(ctx, R.color.negative_button), false), lp())
        }
        tripRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6f).toInt(), 0, 0)
            addView(tripText)
            addView(doneBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(12f).toInt() })
        }
        fun reasonPill(label: String, reason: String) = TextView(ctx).apply {
            text = label
            setTextColor(Ui.color(ctx, R.color.on_button))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            val p = dp(7f).toInt()
            setPadding(p * 2, p, p * 2, p)
            background = GradientDrawable().apply { cornerRadius = Ui.size(ctx, R.dimen.button_radius).toFloat(); setColor(Ui.color(ctx, R.color.negative_button)) }
            setOnClickListener {
                askHandler.removeCallbacks(hideCancel)
                hideCancel.run()
                val t = TripRepo.cancel(ctx, null, reason)
                LocationService.sync(ctx)
                LearnLog.note(ctx, "직접 취소 표시: ${t?.storeName ?: "-"} · $reason")
                notice(if (t == null) "진행 중 배달 없음" else "취소 1건 기록 (수락률 영향 없음)")
                refreshTrip()
            }
        }
        cancelRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6f).toInt(), 0, 0)
            visibility = View.GONE
            addView(TextView(ctx).apply {
                text = "취소 이유?"
                setTextColor(Ui.color(ctx, R.color.on_button))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            })
            val lp = { LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(10f).toInt() } }
            addView(reasonPill("조리 지연", com.coupangrate.share.core.CancelDetector.REASON_COOKING), lp())
            addView(reasonPill("기타", com.coupangrate.share.core.CancelDetector.REASON_OTHER), lp())
        }
        val layout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(pad + pad / 2, pad, pad + pad / 2, pad)
            addView(top)
            addView(tripRow)
            addView(askRow)
        }
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = store.overlayX
            y = store.overlayY
        }
        layout.setOnTouchListener(DragListener())
        root = layout
        refresh()
        try {
            wm.addView(layout, params)
        } catch (e: Exception) {
            root = null
        }
    }

    /** 판정 못 한 콜: 5초 동안 [수락][거절] 버튼을 띄운다. */
    fun askResult(pick: (Boolean) -> Unit) {
        if (root == null) return
        onPick = pick
        askRow.visibility = View.VISIBLE
        askHandler.removeCallbacks(hideAsk)
        askHandler.postDelayed(hideAsk, 5_000)
    }

    private val askHandler = Handler(Looper.getMainLooper())

    private fun showCancelReasons() {
        if (root == null) return
        cancelRow.visibility = View.VISIBLE
        askHandler.removeCallbacks(hideCancel)
        askHandler.postDelayed(hideCancel, 6_000)
    }

    fun hide() {
        if (root != null) { askHandler.removeCallbacks(hideAsk); onPick = null }
        root?.let { runCatching { wm.removeView(it) } }
        root = null
        handler.removeCallbacksAndMessages(null)
        flashing = false
    }

    fun refresh() {
        if (root == null || flashing) return
        val r = store.result()
        val compact = store.overlayCompact
        val o = offer
        if (o != null) {
            // 콜이 떠 있는 동안은 금액·거리를 크게
            label.text = CoreBridge.offerLine(o).ifEmpty { "콜 금액·거리 못 읽음" } +
                (CoreBridge.bundleLine(o)?.let { "\n$it" } ?: "") +
                if (compact) "" else "\n" + Store.summary(r)
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            bg.setColor(Ui.color(ctx, R.color.overlay))
        } else {
            label.text = if (compact) "${Store.pct(r.rate)}%" else Store.summary(r)
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 16f else 15f)
            bg.setColor(Ui.color(ctx, R.color.overlay))
        }
        undoBtn.visibility = if (compact) View.GONE else View.VISIBLE
        closeBtn.visibility = if (compact) View.GONE else View.VISIBLE
        refreshTrip()
        root?.alpha = 1f
    }

    /** 콜 화면에서 읽은 금액·거리를 보여 준다. null 이면 원래 표시로. */
    fun setOffer(o: OfferSnapshot?) {
        if (o == offer) return
        offer = o
        refresh()
    }

    fun refreshTrip() {
        if (root == null) return
        val open = TripRepo.openTrips(ctx)
        val err = LocationService.lastError
        if (open.isEmpty()) { tripRow.visibility = View.GONE; return }
        tripRow.visibility = View.VISIBLE
        // 묶음은 한 덩어리로: "📦묶음 3건 2.1km", 나머지는 건마다
        val parts = open.groupBy { it.bundleId ?: -it.id }.values.map { g ->
            if (g.first().bundleId != null) "📦묶음 ${g.size}건 " + TripRepo.km(TripRepo.bundleRealKm(g)) + "km"
            else TripRepo.km(g.first().realKm) + "km" + (g.first().orderNo?.let { n -> " #$n" } ?: "")
        }
        val km = parts.joinToString(" / ")
        tripText.text = (if (open.size > 1) "🚗 배달 ${open.size}건 " else "🚗 배달 중 ") + km +
            (if (err != null) "\n⚠ $err" else "")
    }

    private fun finishTrip() {
        val t = TripRepo.closeOldest(ctx, reason = "떠 있는 표시 [완료]")
        LocationService.sync(ctx)
        message(if (t == null) "진행 중 배달 없음" else "배달 완료 · 실제 ${TripRepo.km(t.realKm)}km",
            Ui.color(ctx, R.color.positive_button))
        refreshTrip()
    }

    fun flash(accept: Boolean) {
        if (root == null) return
        flashing = true
        label.text = if (accept) "+수락" else "-거절"
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        undoBtn.visibility = View.VISIBLE
        bg.setColor(if (accept) Ui.color(ctx, R.color.positive_button) else Ui.color(ctx, R.color.negative_button))
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ flashing = false; refresh() }, 1800)
    }

    private fun undo() {
        val e = store.undo()
        message(
            if (e == null) "지울 것 없음" else "되돌림 (${if (e.accept) "수락" else "거절"} 1건 지움)",
            Ui.color(ctx, R.color.overlay),
        )
    }

    /** 잠깐 알림 글자. warn 이면 노란색 (예: 콜 결과를 못 읽어 세지 않았을 때), 아니면 파란색 (자동 시작 등). */
    fun notice(text: String, warn: Boolean = false) {
        if (root == null) return
        message(text, if (warn) Ui.color(ctx, R.color.overlay) else Ui.color(ctx, R.color.overlay))
    }

    private fun message(text: String, color: Int) {
        handler.removeCallbacksAndMessages(null)
        flashing = true
        label.text = text
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        bg.setColor(color)
        handler.postDelayed({ flashing = false; refresh() }, 1500)
    }

    private inner class DragListener : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var moved = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY
                    startX = params.x; startY = params.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (!moved && (abs(dx) > dp(8f) || abs(dy) > dp(8f))) moved = true
                    if (moved) {
                        params.x = (startX + dx).toInt().coerceAtLeast(0)
                        params.y = (startY + dy).toInt().coerceAtLeast(0)
                        runCatching { wm.updateViewLayout(v, params) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        store.overlayX = params.x
                        store.overlayY = params.y
                    } else {
                        store.overlayCompact = !store.overlayCompact
                        flashing = false
                        refresh()
                    }
                }
            }
            return true
        }
    }
}
