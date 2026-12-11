package com.coupangrate.share

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

object Ui {
    val GREEN = R.color.positive
    val RED = R.color.negative
    val BLUE = R.color.accent
    val GRAY = R.color.muted

    val INK = R.color.ink
    val SUB = R.color.muted
    val LINE = R.color.line

    enum class Tab(val label: String, val icon: Int, val activity: Class<out Activity>) {
        HOME("홈", R.drawable.nav_home, MainActivity::class.java),
        TRIPS("배달 기록", R.drawable.nav_trips, TripsActivity::class.java),
        CALIB("수락률 맞추기", R.drawable.nav_target, CalibrateActivity::class.java),
        SETTINGS("설정", R.drawable.nav_settings, SettingsActivity::class.java),
    }

    fun color(ctx: Context, id: Int) = ctx.getColor(id)
    fun size(ctx: Context, id: Int) = ctx.resources.getDimensionPixelSize(id)
    fun type(view: TextView, id: Int) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, view.resources.getDimension(id))
    }

    fun dp(ctx: Context, value: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, ctx.resources.displayMetrics).toInt()

    fun shape(ctx: Context, fill: Int, radius: Int, border: Int? = null) = GradientDrawable().apply {
        setColor(color(ctx, fill))
        cornerRadius = size(ctx, radius).toFloat()
        border?.let { setStroke(size(ctx, R.dimen.border), color(ctx, it)) }
    }

    fun tabPage(act: Activity, selected: Tab): LinearLayout {
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(act, R.color.page))
        }
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            isFocusableInTouchMode = true
            val p = size(act, R.dimen.page_padding)
            setPadding(p, p, p, p)
        }
        val scroll = ScrollView(act).apply {
            clipToPadding = false
            addView(col)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val bar = row(act, *Tab.entries.map { tab ->
            val selectedColor = color(act, if (tab == selected) BLUE else GRAY)
            TextView(act).apply {
                text = tab.label
                type(this, R.dimen.type_nav)
                setTextColor(selectedColor)
                gravity = Gravity.CENTER
                minHeight = size(act, R.dimen.nav_height)
                isSelected = tab == selected
                val iconSize = size(act, R.dimen.icon_size)
                val icon = act.getDrawable(tab.icon)?.mutate()?.apply {
                    setTint(selectedColor)
                    setBounds(0, 0, iconSize, iconSize)
                }
                setCompoundDrawables(null, icon, null, null)
                val p = size(act, R.dimen.space_small)
                setPadding(0, p, 0, p)
                background = RippleDrawable(ColorStateList.valueOf(color(act, R.color.accent_soft)), null,
                    shape(act, R.color.surface, R.dimen.button_radius))
                setOnClickListener { if (tab != selected) navigate(act, tab) }
            }
        }.toTypedArray(), spacing = false).apply {
            background = shape(act, R.color.surface, R.dimen.border, R.color.line)
        }
        root.addView(bar)
        WindowCompat.setDecorFitsSystemWindows(act.window, false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime(),
            )
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        act.setContentView(root)
        ViewCompat.requestApplyInsets(root)
        return col
    }

    fun navigate(act: Activity, tab: Tab) {
        act.startActivity(Intent(act, tab.activity).addFlags(
            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION,
        ))
        @Suppress("DEPRECATION")
        act.overridePendingTransition(0, 0)
    }

    fun header(ctx: Context, title: String, vararg actions: View) = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        val heading = text(ctx, title, 22f, bold = true)
        ViewCompat.setAccessibilityHeading(heading, true)
        addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        actions.forEach { action ->
            addView(action, LinearLayout.LayoutParams(-2, -2).apply {
                marginStart = size(ctx, R.dimen.space_small)
            })
        }
    }

    fun pill(ctx: Context, label: String, ink: Int, fill: Int) =
        text(ctx, label, 14f, bold = true, color = ink).apply {
            val p = size(ctx, R.dimen.space_small)
            setPadding(p, 0, p, 0)
            minHeight = size(ctx, R.dimen.touch_target)
            gravity = Gravity.CENTER
            background = shape(ctx, fill, R.dimen.pill_radius)
        }

    fun text(ctx: Context, s: String, sp: Float = 16f, bold: Boolean = false, color: Int = R.color.ink) =
        TextView(ctx).apply {
            text = s
            val designSize = when {
                sp >= 24 -> R.dimen.type_total
                sp >= 21 -> R.dimen.type_title
                sp >= 18 -> R.dimen.type_action
                sp >= 16 -> R.dimen.type_body
                else -> R.dimen.type_small
            }
            type(this, designSize)
            setTextColor(Ui.color(ctx, color))
            if (bold) setTypeface(typeface, Typeface.BOLD)
            val p = size(ctx, R.dimen.text_padding)
            setPadding(0, p, 0, p)
        }

    fun button(ctx: Context, s: String, color: Int, sp: Float = 18f, onClick: () -> Unit) =
        Button(ctx).apply {
            text = s
            isAllCaps = false
            type(this, if (sp >= 21) R.dimen.type_title else R.dimen.type_body)
            val fill = when (color) {
                GREEN -> R.color.positive_button
                RED -> R.color.negative_button
                GRAY -> R.color.surface
                else -> R.color.overlay
            }
            setTextColor(Ui.color(ctx, if (color == GRAY) R.color.ink else R.color.on_button))
            setTypeface(typeface, Typeface.BOLD)
            backgroundTintList = null
            stateListAnimator = null
            background = RippleDrawable(
                ColorStateList.valueOf(0x227F7F7F),
                shape(ctx, fill, R.dimen.button_radius, if (color == GRAY) R.color.line else null),
                null,
            )
            val p = size(ctx, R.dimen.space_small)
            setPadding(p, p, p, p)
            minHeight = size(ctx, R.dimen.touch_target)
            setOnClickListener { onClick() }
        }

    fun row(ctx: Context, vararg views: View, spacing: Boolean = true) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        views.forEachIndexed { i, v ->
            addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                if (spacing && i > 0) marginStart = size(ctx, R.dimen.space_small)
            })
        }
    }

    fun card(ctx: Context, compact: Boolean = false) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        val p = size(ctx, if (compact) R.dimen.space_small else R.dimen.card_padding)
        setPadding(p, p, p, p)
        background = shape(ctx, R.color.surface, R.dimen.card_radius, R.color.line)
    }

    fun gap(ctx: Context, h: Float = 12f) = View(ctx).apply {
        val spacing = if (h <= 10f) R.dimen.space_small else R.dimen.space
        layoutParams = LinearLayout.LayoutParams(1, size(ctx, spacing))
    }

    fun number(ctx: Context, value: String, decimal: Boolean) = EditText(ctx).apply {
        setText(value)
        type(this, R.dimen.type_total)
        gravity = Gravity.CENTER
        inputType = InputType.TYPE_CLASS_NUMBER or
            (if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
        setSelectAllOnFocus(true)
        minimumHeight = size(ctx, R.dimen.touch_target)
    }

    fun field(ctx: Context, value: String) = EditText(ctx).apply {
        setText(value)
        type(this, R.dimen.type_action)
        inputType = InputType.TYPE_CLASS_TEXT
        minimumHeight = size(ctx, R.dimen.touch_target)
    }

    fun accessibilityEnabled(ctx: Context): Boolean {
        val me = ComponentName(ctx, RateAccessibilityService::class.java)
        val list = Settings.Secure.getString(
            ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return list.split(':').any { ComponentName.unflattenFromString(it) == me }
    }
}
