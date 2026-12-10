package com.openai.pixivbatchbookmark

import android.animation.ArgbEvaluator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.TextView
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Perceptually balanced color tokens for Pixiv Art Gallery 2.0.
 *
 * Implements a strict 3-layer material hierarchy inspired by iOS Liquid Glass & HIG Materials:
 * - Artwork layer: untouched image fidelity with adaptive scrims only when controls float over media.
 * - Content layer: stable, legible solid surfaces (graphite dark / warm paper light).
 * - Control layer: translucent floating glass capsules with subtle top-edge specular rim highlights.
 *
 * Wallpaper accent extraction is hue-preserved with contrast-corrected saturation/value bounds so
 * extremely bright, dark, or hyper-saturated artworks never degrade legibility.
 */
internal data class StudioColors(val light: Boolean, val art: Int) {
    private val hue: Float = FloatArray(3).apply { Color.colorToHSV(art, this) }[0]

    // Graphite dark canvas (#141416) / Warm gray light canvas (#F2EFEA) with subtle ambient tint
    val background: Int = mix(
        if (light) 0xFFF2EFEA.toInt() else 0xFF141416.toInt(),
        art,
        if (light) 0.032f else 0.028f
    )
    // Content layer solid surfaces: paper white in light, elevated graphite in dark
    val surface: Int = mix(
        if (light) 0xFFFBF9F5.toInt() else 0xFF1E1E21.toInt(),
        art,
        if (light) 0.024f else 0.036f
    )
    val raised: Int = mix(
        if (light) 0xFFFFFFFF.toInt() else 0xFF28282C.toInt(),
        art,
        if (light) 0.018f else 0.030f
    )
    val text: Int = if (light) 0xFF1C1B19.toInt() else 0xFFF5F1EA.toInt()
    val muted: Int = if (light) 0xFF635E58.toInt() else 0xFFB0A9A0.toInt()
    val subtle: Int = if (light) 0xFF8C857D.toInt() else 0xFF7E7871.toInt()
    val line: Int = if (light) 0xFFE3DDD5.toInt() else 0xFF323136.toInt()

    // Control layer translucent glass tokens (floating tab bar, preview toolbars, transient pills)
    val glassFill: Int = withAlpha(
        mix(if (light) 0xFFFBF9F5.toInt() else 0xFF222226.toInt(), art, 0.04f),
        if (light) 0xDC else 0xD4
    )
    val glassStrong: Int = withAlpha(
        mix(if (light) 0xFFFBF9F5.toInt() else 0xFF1D1D21.toInt(), art, 0.03f),
        if (light) 0xEC else 0xE6
    )
    val glassRim: Int = if (light) 0x80FFFFFF.toInt() else 0x26FFFFFF.toInt()
    val glassShadow: Int = if (light) 0x1F181512.toInt() else 0x66000000.toInt()
    val mediaPillFill: Int = 0xB818181B.toInt()
    val mediaPillRim: Int = 0x33FFFFFF.toInt()

    // Contrast-corrected low-saturation art accent
    val accent: Int = correctedAccent(hue, light, surface)
    val onAccent: Int = if (relativeLuminance(accent) > 0.36) 0xFF171410.toInt() else 0xFFFFFCF7.toInt()
    val accentSoft: Int = withAlpha(accent, if (light) 0x22 else 0x2A)
    val danger: Int = if (light) 0xFFA4382A.toInt() else 0xFFFF9B8A.toInt()
    val dangerSoft: Int = withAlpha(danger, if (light) 0x18 else 0x22)

    companion object {
        fun mix(a: Int, b: Int, fraction: Float): Int =
            ArgbEvaluator().evaluate(fraction.coerceIn(0f, 1f), a, b) as Int

        fun withAlpha(color: Int, alpha: Int): Int =
            (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)

        /** WCAG 2.1 relative luminance. */
        fun relativeLuminance(color: Int): Double {
            fun channel(v: Int): Double {
                val s = v / 255.0
                return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * channel(Color.red(color)) +
                0.7152 * channel(Color.green(color)) +
                0.0722 * channel(Color.blue(color))
        }

        fun contrastRatio(fg: Int, bg: Int): Double {
            val l1 = relativeLuminance(fg)
            val l2 = relativeLuminance(bg)
            val hi = maxOf(l1, l2)
            val lo = minOf(l1, l2)
            return (hi + 0.05) / (lo + 0.05)
        }

        /**
         * Derives a refined, low-saturation art accent from [hue] and adjusts value iteratively
         * until contrast against [surface] reaches at least 4.5:1.
         */
        private fun correctedAccent(hue: Float, light: Boolean, surface: Int): Int {
            var sat = if (light) 0.44f else 0.32f
            var value = if (light) 0.44f else 0.86f
            var candidate = Color.HSVToColor(floatArrayOf(hue, sat, value))
            repeat(10) {
                if (contrastRatio(candidate, surface) >= 4.5) return candidate
                if (light) {
                    value = (value - 0.045f).coerceAtLeast(0.22f)
                    sat = (sat + 0.03f).coerceAtMost(0.62f)
                } else {
                    value = (value + 0.03f).coerceAtMost(0.96f)
                    sat = (sat - 0.025f).coerceAtLeast(0.18f)
                }
                candidate = Color.HSVToColor(floatArrayOf(hue, sat, value))
            }
            return candidate
        }
    }
}

internal class StudioDesign(private val context: Context) {
    var colors = StudioColors(false, DEFAULT_ACCENT)
        private set
    private val styles = java.util.WeakHashMap<View, String>()

    fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).roundToInt()
    fun dpf(value: Float): Float = value * context.resources.displayMetrics.density

    /** Respects Android system animator duration scale (0f == reduced motion). */
    fun reducedMotion(): Boolean {
        return try {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (_: Exception) {
            false
        }
    }

    fun duration(baseMs: Long): Long = if (reducedMotion()) 0L else baseMs

    /** Subtle tactile feedback on discrete confirmations, tab switches, or detent snaps. */
    fun hapticTick(view: View) {
        val code = if (Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.TEXT_HANDLE_MOVE
        else HapticFeedbackConstants.CLOCK_TICK
        view.performHapticFeedback(code, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
    }

    fun hapticConfirm(view: View) {
        val code = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.CONTEXT_CLICK
        view.performHapticFeedback(code)
    }

    fun apply(view: View, role: String) {
        styles[view] = role
        paint(view, role)
    }

    fun update(next: StudioColors) {
        colors = next
        for ((view, role) in styles.toList()) paint(view, role)
    }

    fun text(value: String, sp: Int, role: String = "text", weight: Boolean = false): TextView {
        return TextView(context).apply {
            text = value
            textSize = sp.toFloat()
            includeFontPadding = false
            setLineSpacing(dp(3).toFloat(), 1.06f)
            typeface = when {
                role == "heading" -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
                role == "mono" -> Typeface.MONOSPACE
                weight -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
                else -> Typeface.create("sans-serif", Typeface.NORMAL)
            }
            if (role == "heading") letterSpacing = -0.025f
            apply(this, role)
        }
    }

    fun button(value: String, primary: Boolean = false, action: (() -> Unit)? = null): Button =
        Button(context).apply {
            text = value
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            isAllCaps = false
            minHeight = dp(46)
            minimumHeight = dp(46)
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(16), dp(6), dp(16), dp(6))
            apply(this, if (primary) "primary" else "button")
            attachSpringPress(this, scale = 0.968f)
            if (action != null) setOnClickListener {
                hapticTick(this)
                action()
            }
        }

    /**
     * Press-to-shrink + short spring release motion:
     * Trigger (ACTION_DOWN) -> follow shrink -> release spring back -> reduced-motion skip.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun attachSpringPress(view: View, scale: Float = 0.97f) {
        view.setOnTouchListener { target, event ->
            if (!target.isEnabled || reducedMotion()) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    target.animate().cancel()
                    target.animate()
                        .scaleX(scale).scaleY(scale)
                        .setDuration(90L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    target.animate().cancel()
                    target.animate()
                        .scaleX(1f).scaleY(1f)
                        .setDuration(190L)
                        .setInterpolator(OvershootInterpolator(1.35f))
                        .start()
                }
            }
            false
        }
    }

    fun shape(color: Int, radius: Int = 14, stroke: Int? = null, strokeWidthDp: Float = 1f): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dpf(radius.toFloat())
            if (stroke != null) setStroke(dpf(strokeWidthDp).roundToInt().coerceAtLeast(1), stroke)
        }

    fun topRoundedShape(color: Int, radius: Int = 26, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            val r = dpf(radius.toFloat())
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            if (stroke != null) setStroke(dp(1), stroke)
        }

    /** Translucent floating glass surface with subtle top/outer specular rim highlight. */
    fun glassCapsule(radius: Int = 28, strong: Boolean = false): LayerDrawable {
        val fill = shape(if (strong) colors.glassStrong else colors.glassFill, radius, colors.glassRim, 0.85f)
        val highlight = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                if (colors.light) 0x45FFFFFF else 0x18FFFFFF,
                Color.TRANSPARENT
            )
        ).apply { cornerRadius = dpf(radius.toFloat()) }
        return LayerDrawable(arrayOf(fill, highlight))
    }

    fun mediaGlassPill(radius: Int = 24): GradientDrawable =
        shape(colors.mediaPillFill, radius, colors.mediaPillRim, 0.85f)

    fun ripple(color: Int, radius: Int = 14, stroke: Int? = null): RippleDrawable =
        RippleDrawable(
            ColorStateList.valueOf(StudioColors.mix(color, colors.text, 0.16f)),
            shape(color, radius, stroke),
            shape(Color.WHITE, radius)
        )

    fun page(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(16), dp(20), dp(28))
    }

    fun add(parent: LinearLayout, child: View, top: Int = 0) {
        parent.addView(child, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
    }

    fun split(parent: LinearLayout, vararg views: View, gapDp: Int = 10) {
        for ((index, child) in views.withIndex()) {
            parent.addView(child, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (index > 0) marginStart = dp(gapDp)
            })
        }
    }

    private fun paint(view: View, role: String) {
        val c = colors
        when (role) {
            "page" -> view.setBackgroundColor(c.background)
            "tool-page" -> view.setBackgroundColor(StudioColors.withAlpha(c.background, 0xEE))
            "surface" -> view.background = shape(c.surface, 18, c.line, 0.75f)
            "raised" -> view.background = shape(c.raised, 14)
            "line" -> view.setBackgroundColor(c.line)
            "nav-glass" -> view.background = glassCapsule(28, strong = false)
            "nav-rail" -> view.background = shape(c.surface, 0, c.line, 0.75f)
            "topbar-glass" -> view.background = shape(c.glassStrong, 0)
            "primary", "button", "danger", "ghost" -> {
                val button = view as Button
                button.setTextColor(
                    ColorStateList(
                        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                        intArrayOf(
                            c.muted,
                            when (role) {
                                "primary" -> c.onAccent
                                "danger" -> c.danger
                                "ghost" -> c.muted
                                else -> c.text
                            }
                        )
                    )
                )
                val bgColor = when (role) {
                    "primary" -> if (button.isEnabled) c.accent else c.raised
                    "danger" -> c.dangerSoft
                    "ghost" -> Color.TRANSPARENT
                    else -> c.raised
                }
                val stroke = if (role == "button") c.line else null
                button.background = ripple(bgColor, 13, stroke)
                button.stateListAnimator = null
                if (role == "primary") {
                    button.backgroundTintList = ColorStateList(
                        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                        intArrayOf(c.raised, c.accent)
                    )
                } else {
                    button.backgroundTintList = null
                }
            }
            "field" -> {
                val input = view as EditText
                input.setTextColor(c.text)
                input.setHintTextColor(c.subtle)
                input.background = shape(c.raised, 13, c.line, 0.75f)
                input.backgroundTintList = null
            }
            "radio" -> {
                val radio = view as RadioButton
                radio.setTextColor(c.text)
                radio.buttonTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(c.accent, c.muted)
                )
            }
            "progress" -> {
                val progress = view as ProgressBar
                progress.progressTintList = ColorStateList.valueOf(c.accent)
                progress.progressBackgroundTintList = ColorStateList.valueOf(c.line)
            }
            "mono" -> {
                val text = view as TextView
                text.setTextColor(c.muted)
                text.typeface = Typeface.MONOSPACE
                text.background = shape(c.raised, 12, c.line, 0.75f)
            }
            else -> (view as? TextView)?.setTextColor(
                when (role) {
                    "muted" -> c.muted
                    "subtle" -> c.subtle
                    "accent" -> c.accent
                    else -> c.text
                }
            )
        }
    }

    companion object {
        val DEFAULT_ACCENT: Int = 0xFFC59B78.toInt()
        const val SHORT = 160L
        const val NORMAL = 260L
        const val IMAGE = 380L
        const val WIDE_BREAKPOINT_DP = 600
    }
}

internal class StudioIcon(context: Context, private val type: String) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.75f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val path = Path()
    private var active = false

    fun tint(color: Int, selected: Boolean = false) {
        ink.color = color
        fill.color = StudioColors.withAlpha(color, if (selected) 0x38 else 0x00)
        active = selected
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val factor = minOf(width, height) / 26f
        canvas.save()
        canvas.translate((width - 24 * factor) / 2f, (height - 24 * factor) / 2f)
        canvas.scale(factor, factor)
        path.rewind()
        when (type) {
            "home" -> {
                path.moveTo(3.5f, 10.5f)
                path.lineTo(12f, 3.5f)
                path.lineTo(20.5f, 10.5f)
                path.lineTo(20.5f, 20.5f)
                path.lineTo(3.5f, 20.5f)
                path.close()
                if (active) canvas.drawPath(path, fill)
                canvas.drawPath(path, ink)
                path.rewind()
                path.moveTo(9.2f, 20.5f)
                path.lineTo(9.2f, 14.5f)
                path.lineTo(14.8f, 14.5f)
                path.lineTo(14.8f, 20.5f)
                canvas.drawPath(path, ink)
            }
            "art" -> {
                if (active) canvas.drawRoundRect(3.2f, 4.2f, 20.8f, 19.8f, 2.8f, 2.8f, fill)
                canvas.drawRoundRect(3.2f, 4.2f, 20.8f, 19.8f, 2.8f, 2.8f, ink)
                canvas.drawCircle(8.2f, 9.2f, 1.45f, ink)
                path.moveTo(3.4f, 16.4f)
                path.lineTo(8.5f, 12.2f)
                path.lineTo(12.4f, 15.8f)
                path.lineTo(16.6f, 11.4f)
                path.lineTo(20.6f, 16.0f)
                canvas.drawPath(path, ink)
            }
            "batch" -> {
                for (y in listOf(6.5f, 12f, 17.5f)) {
                    canvas.drawLine(8.5f, y, 20.5f, y, ink)
                    canvas.drawCircle(4.4f, y, 1.15f, if (active) fill else ink)
                    canvas.drawCircle(4.4f, y, 1.15f, ink)
                }
            }
            "shuffle" -> {
                path.moveTo(3.5f, 7.5f); path.lineTo(8.5f, 7.5f); path.lineTo(15.5f, 16.5f); path.lineTo(20.5f, 16.5f)
                path.moveTo(17.8f, 14f); path.lineTo(20.5f, 16.5f); path.lineTo(17.8f, 19f)
                path.moveTo(3.5f, 16.5f); path.lineTo(8.5f, 16.5f); path.lineTo(15.5f, 7.5f); path.lineTo(20.5f, 7.5f)
                path.moveTo(17.8f, 5f); path.lineTo(20.5f, 7.5f); path.lineTo(17.8f, 10f)
                canvas.drawPath(path, ink)
            }
            else -> {
                for (index in 0..2) {
                    val y = 6.5f + 5.5f * index
                    val x = if (index == 1) 15.2f else 8.8f
                    canvas.drawLine(3.5f, y, x - 2.2f, y, ink)
                    if (active) canvas.drawCircle(x, y, 2.2f, fill)
                    canvas.drawCircle(x, y, 2.2f, ink)
                    canvas.drawLine(x + 2.2f, y, 20.5f, y, ink)
                }
            }
        }
        canvas.restore()
    }
}
