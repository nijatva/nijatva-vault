package com.nijatva.vault

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The prototype's look in one place: AMOLED black, charcoal cards, haldi gold.
 *
 * Black is #000000 rather than near-black on purpose — on an OLED panel those pixels
 * are off, so the vault costs no battery and leaks no glow.
 */
object Ui {

    const val BG = 0xFF000000.toInt()
    const val CARD = 0xFF121215.toInt()
    const val CARD_HI = 0xFF1A1A1F.toInt()
    const val STROKE = 0xFF26262C.toInt()

    const val TEXT = 0xFFFFFFFF.toInt()
    const val MUTED = 0xFFA1A1AA.toInt()
    const val DIM = 0xFF71717A.toInt()

    const val GOLD = 0xFFF59E0B.toInt()
    const val TERRA = 0xFFE05A47.toInt()
    const val ROSE = 0xFFFB7185.toInt()
    const val EMERALD = 0xFF34D399.toInt()
    const val SKY = 0xFF38BDF8.toInt()
    const val VIOLET = 0xFFC084FC.toInt()

    fun dp(c: Context, v: Float): Int = Math.round(
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.resources.displayMetrics),
    )

    /** Kotlin does not widen Int to Float, and every call site passes a literal. */
    fun dp(c: Context, v: Int): Int = dp(c, v.toFloat())

    fun round(fill: Int, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(fill)
        cornerRadius = radiusPx
    }

    fun round(fill: Int, radiusPx: Float, stroke: Int, strokePx: Float): GradientDrawable =
        round(fill, radiusPx).apply { setStroke(Math.max(1, Math.round(strokePx)), stroke) }

    fun column(c: Context): LinearLayout = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }

    fun row(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun text(c: Context, s: String, sp: Float, color: Int): TextView = TextView(c).apply {
        text = s
        textSize = sp
        setTextColor(color)
        includeFontPadding = false
    }

    fun bold(c: Context, s: String, sp: Float, color: Int): TextView =
        text(c, s, sp, color).apply { typeface = Typeface.DEFAULT_BOLD }

    fun section(c: Context, s: String): TextView = text(c, s.uppercase(), 10f, MUTED).apply {
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.09f
    }

    fun card(c: Context): LinearLayout = column(c).apply {
        background = round(CARD, dp(c, 16).toFloat(), STROKE, dp(c, 1).toFloat())
        val p = dp(c, 14)
        setPadding(p, p, p, p)
    }

    fun button(c: Context, label: String, primary: Boolean): TextView = text(
        c, label, 12f, if (primary) 0xFF1A1206.toInt() else TEXT,
    ).apply {
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(c, 14), dp(c, 11), dp(c, 14), dp(c, 11))
        background = if (primary) round(GOLD, dp(c, 12).toFloat())
        else round(CARD_HI, dp(c, 12).toFloat(), STROKE, dp(c, 1).toFloat())
        isClickable = true
    }

    fun outline(c: Context, label: String, color: Int): TextView =
        text(c, label, 11f, color).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(c, 12), dp(c, 9), dp(c, 12), dp(c, 9))
            background = round(alpha(color, 0.15f), dp(c, 12).toFloat(), alpha(color, 0.4f),
                dp(c, 1).toFloat())
            isClickable = true
        }

    fun pill(c: Context, label: String, fg: Int, bg: Int, border: Int): TextView =
        text(c, label, 10f, fg).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(c, 8), dp(c, 3), dp(c, 8), dp(c, 3))
            background = round(bg, dp(c, 20).toFloat(), border, dp(c, 1).toFloat())
        }

    fun iconButton(c: Context, glyph: String, tint: Int, fill: Int, stroke: Int): TextView =
        text(c, glyph, 15f, tint).apply {
            gravity = Gravity.CENTER
            background = round(fill, dp(c, 12).toFloat(), stroke, dp(c, 1).toFloat())
            isClickable = true
        }

    fun divider(c: Context): View = View(c).apply {
        setBackgroundColor(STROKE)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1)),
        )
    }

    fun pad(v: View, c: Context, l: Int, t: Int, r: Int, b: Int) {
        v.setPadding(dp(c, l), dp(c, t), dp(c, r), dp(c, b))
    }

    fun matchWrap(c: Context): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    fun lp(w: Int, h: Int, topMarginDp: Int, c: Context): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h).apply { topMargin = dp(c, topMarginDp) }

    fun alpha(color: Int, factor: Float): Int = Color.argb(
        Math.round(255 * factor.coerceIn(0f, 1f)), Color.red(color), Color.green(color),
        Color.blue(color),
    )

    /** The shield mark from the launcher, drawn in gold. */
    class Glyph(c: Context, private val tint: Int = GOLD) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val top = h * 0.10f
            val height = h * 0.80f
            val half = w * 0.30f

            path.reset()
            path.moveTo(cx, top)
            path.cubicTo(cx + half * 0.6f, top + height * 0.06f, cx + half, top + height * 0.10f,
                cx + half, top + height * 0.16f)
            path.cubicTo(cx + half, top + height * 0.62f, cx + half * 0.55f, top + height * 0.88f,
                cx, top + height)
            path.cubicTo(cx - half * 0.55f, top + height * 0.88f, cx - half, top + height * 0.62f,
                cx - half, top + height * 0.16f)
            path.cubicTo(cx - half, top + height * 0.10f, cx - half * 0.6f, top + height * 0.06f,
                cx, top)
            path.close()

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(context, 1.75f).toFloat()
            paint.color = tint
            canvas.drawPath(path, paint)
        }
    }
}
