package com.gbalink.online

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** The app's look: dark forest, gold frames, a colour per hero. Screens are built in code. */
object Ui {
    const val GOLD = 0xFFEAC45C.toInt()
    const val GOLD_LIGHT = 0xFFFFEDAA.toInt()
    const val GOLD_DARK = 0xFF8C6418.toInt()
    const val INK = 0xFF2A1805.toInt()
    const val TEXT = 0xFFF4EBD0.toInt()
    const val MUTED = 0xFFA9BCA5.toInt()
    const val CARD = 0xE00D2519.toInt()
    const val WARN = 0xFFFFC857.toInt()
    // Kept for older call sites: ACCENT means "primary" (gold), anything else "secondary".
    const val ACCENT = GOLD
    const val ACCENT2 = 0xFF1E5A3A.toInt()
    /** Tunic colours of heroes 1-4. */
    val HERO = intArrayOf(0xFF3FC24E.toInt(), 0xFFE8473C.toInt(), 0xFF4C8DF0.toInt(), 0xFFB266E0.toInt())

    private var fDeco: Typeface? = null
    private var fSerif: Typeface? = null
    private var fPixel: Typeface? = null
    fun deco(c: Context) = fDeco ?: (ResourcesCompat.getFont(c, R.font.cinzel_deco) ?: Typeface.SERIF).also { fDeco = it }
    fun serif(c: Context) = fSerif ?: (ResourcesCompat.getFont(c, R.font.cinzel) ?: Typeface.SERIF).let { Typeface.create(it, Typeface.BOLD) }.also { fSerif = it }
    fun pixel(c: Context) = fPixel ?: (ResourcesCompat.getFont(c, R.font.pixel) ?: Typeface.MONOSPACE).also { fPixel = it }

    fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    fun Context.dpf(v: Float) = v * resources.displayMetrics.density

    // ---- Drawables ----

    /** Deep forest gradient, a soft light from above, a faint golden lattice and a vignette. */
    class Backdrop(private val ctx: Context) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = GOLD; alpha = 14; strokeWidth = ctx.dpf(1f) }
        override fun draw(c: Canvas) {
            val b = bounds; val w = b.width().toFloat(); val h = b.height().toFloat()
            p.shader = LinearGradient(0f, 0f, 0f, h, 0xFF123B27.toInt(), 0xFF030A06.toInt(), Shader.TileMode.CLAMP)
            c.drawRect(b, p)
            p.shader = RadialGradient(w / 2, h * 0.12f, w * 0.9f, 0x5547C47A, 0x0047C47A, Shader.TileMode.CLAMP)
            c.drawRect(b, p)
            val s = ctx.dpf(46f)
            var x = -h
            while (x < w + h) { c.drawLine(x, 0f, x + h, h, line); c.drawLine(x, h, x + h, 0f, line); x += s }
            p.shader = RadialGradient(w / 2, h / 2, maxOf(w, h) * 0.75f, intArrayOf(0x00000000, 0x00000000, 0x99000000.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(b, p)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
    }

    /** Panel with a double golden border and little diamonds on the corners. */
    class Frame(private val ctx: Context, private val fill: Int = CARD, private val edge: Int = GOLD, private val radius: Float = 10f) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(c: Canvas) {
            val d = ctx.resources.displayMetrics.density
            val r = RectF(bounds).apply { inset(d * 1.5f, d * 1.5f) }
            p.style = Paint.Style.FILL; p.color = fill; p.shader = null
            c.drawRoundRect(r, radius * d, radius * d, p)
            p.style = Paint.Style.STROKE; p.color = edge; p.strokeWidth = 1.6f * d; p.alpha = 210
            c.drawRoundRect(r, radius * d, radius * d, p)
            val r2 = RectF(r).apply { inset(4f * d, 4f * d) }
            p.strokeWidth = 0.8f * d; p.alpha = 80
            c.drawRoundRect(r2, (radius - 3) * d, (radius - 3) * d, p)
            p.style = Paint.Style.FILL; p.alpha = 230
            val k = 4f * d
            for ((x, y) in listOf(r.left + 9 * d to r.top, r.right - 9 * d to r.top, r.left + 9 * d to r.bottom, r.right - 9 * d to r.bottom)) {
                val path = Path().apply { moveTo(x, y - k); lineTo(x + k, y); lineTo(x, y + k); lineTo(x - k, y); close() }
                c.drawPath(path, p)
            }
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun goldFace(ctx: Context, pressed: Boolean) = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        if (pressed) intArrayOf(0xFFD9AE45.toInt(), 0xFFB98A2A.toInt(), 0xFF7A5512.toInt())
        else intArrayOf(GOLD_LIGHT, GOLD, 0xFFB0811F.toInt()),
    ).apply { cornerRadius = ctx.dpf(9f); setStroke(ctx.dp(2), 0xFF5A3D0B.toInt()) }

    private fun darkFace(ctx: Context, pressed: Boolean) = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        if (pressed) intArrayOf(0xFF2C6E48.toInt(), 0xFF194D31.toInt()) else intArrayOf(0xCC1D5236.toInt(), 0xCC0E2E1E.toInt()),
    ).apply { cornerRadius = ctx.dpf(9f); setStroke(ctx.dp(1) + 1, 0xCCEAC45C.toInt()) }

    private fun states(normal: Drawable, pressed: Drawable) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), pressed)
        addState(intArrayOf(-android.R.attr.state_enabled), normal.constantState!!.newDrawable().mutate().apply { alpha = 90 })
        addState(intArrayOf(), normal)
    }

    // ---- Screen scaffolding ----

    /** A scrolling themed screen that keeps clear of the status bar, notch and keyboard. */
    class Screen(val activity: Activity) {
        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val p = activity.dp(20); setPadding(p, p, p, p)
        }
        val root: View

        init {
            WindowCompat.setDecorFitsSystemWindows(activity.window, false)
            val scroll = ScrollView(activity).apply { isFillViewport = true; addView(col) }
            root = FrameLayout(activity).apply { background = Backdrop(activity); addView(scroll) }
            ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
                val i = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
                v.setPadding(i.left, i.top, i.right, i.bottom)
                WindowInsetsCompat.CONSUMED
            }
        }

        fun fill(build: LinearLayout.() -> Unit) {
            col.removeAllViews(); col.build()
        }
    }

    fun screen(activity: Activity, build: LinearLayout.() -> Unit): View = Screen(activity).also { it.fill(build) }.root

    // ---- Building blocks ----

    /** Emblem + gold title, the top of the home screen. */
    fun LinearLayout.header(titleText: String, subtitle: String) {
        val img = ImageView(context).apply { setImageResource(R.drawable.emblem); adjustViewBounds = true }
        addView(img, LinearLayout.LayoutParams(context.dp(150), context.dp(150)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        ObjectAnimator.ofFloat(img, View.ROTATION, -4f, 4f).apply {
            duration = 3200; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; start()
        }
        val t = goldText(titleText, 34f).apply { gravity = Gravity.CENTER }
        addView(t, LinearLayout.LayoutParams(-1, -2).apply { topMargin = -context.dp(6) })
        val s = TextView(context).apply {
            text = subtitle; textSize = 13f; setTextColor(MUTED); gravity = Gravity.CENTER; letterSpacing = 0.12f
            typeface = serif(context)
        }
        addView(s, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = context.dp(8) })
    }

    fun LinearLayout.goldText(text: String, size: Float): TextView = object : TextView(context) {
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            super.onSizeChanged(w, h, ow, oh)
            paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(GOLD_LIGHT, GOLD, 0xFFB0811F.toInt()), null, Shader.TileMode.CLAMP)
        }
    }.apply {
        this.text = text; textSize = size; typeface = deco(context); setTextColor(GOLD)
        setShadowLayer(context.dpf(6f), 0f, context.dpf(2f), 0xCC000000.toInt())
    }

    fun LinearLayout.title(text: String, size: Float = 26f) = goldText(text, size).apply {
        setPadding(0, 0, 0, context.dp(8))
    }.also { addView(it) }

    /** Small caps heading between two golden rules. */
    fun LinearLayout.section(text: String) {
        val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun rule() = View(context).apply { setBackgroundColor(0x66EAC45C) }
        r.addView(rule(), LinearLayout.LayoutParams(0, context.dp(1), 1f))
        r.addView(TextView(context).apply {
            this.text = text.uppercase(); textSize = 13f; setTextColor(GOLD); typeface = serif(context); letterSpacing = 0.2f
            setPadding(context.dp(12), 0, context.dp(12), 0)
        })
        r.addView(rule(), LinearLayout.LayoutParams(0, context.dp(1), 1f))
        addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(18); bottomMargin = context.dp(4) })
    }

    fun LinearLayout.label(text: String, color: Int = MUTED, size: Float = 14f) = TextView(context).apply {
        this.text = text; textSize = size
        setTextColor(if (color == Color.WHITE) TEXT else color)
        if (color == Color.WHITE) typeface = serif(context)
        setPadding(0, context.dp(3), 0, context.dp(3))
        setLineSpacing(0f, 1.1f)
    }.also { addView(it) }

    fun LinearLayout.card(build: LinearLayout.() -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val p = context.dp(18); setPadding(p, context.dp(14), p, context.dp(14))
        background = Frame(context)
        build()
    }.also {
        addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(12) })
    }

    fun styleButton(b: TextView, primary: Boolean, big: Boolean = false) {
        val c = b.context
        b.gravity = Gravity.CENTER
        b.typeface = serif(c)
        b.textSize = if (big) 19f else 16f
        b.letterSpacing = 0.04f
        b.setTextColor(if (primary) INK else GOLD)
        b.background = if (primary) states(goldFace(c, false), goldFace(c, true)) else states(darkFace(c, false), darkFace(c, true))
        b.isClickable = true; b.isFocusable = true
        b.setPadding(c.dp(12), 0, c.dp(12), 0)
    }

    /** Primary (gold) when [color] is ACCENT/GOLD, otherwise a dark button with a gold edge. */
    fun LinearLayout.button(text: String, color: Int = ACCENT2, big: Boolean = false, onClick: () -> Unit) = TextView(context).apply {
        this.text = text
        styleButton(this, color == GOLD, big)
        setOnClickListener { onClick() }
    }.also {
        addView(it, LinearLayout.LayoutParams(-1, context.dp(if (big) 60 else 50)).apply { topMargin = context.dp(10) })
    }

    /** Two buttons side by side. */
    fun LinearLayout.buttonPair(a: String, onA: () -> Unit, b: String, onB: () -> Unit) {
        val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for ((i, pair) in listOf(a to onA, b to onB).withIndex()) {
            val btn = TextView(context).apply { text = pair.first; styleButton(this, false); setOnClickListener { pair.second() } }
            r.addView(btn, LinearLayout.LayoutParams(0, context.dp(50), 1f).apply { if (i == 0) marginEnd = context.dp(8) })
        }
        addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(10) })
    }

    fun LinearLayout.row(build: LinearLayout.() -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; build()
    }.also { addView(it, LinearLayout.LayoutParams(-1, -2)) }

    fun weight(v: View, w: Float = 1f, gapDp: Int = 6) {
        val lp = v.layoutParams as? LinearLayout.LayoutParams
        v.layoutParams = LinearLayout.LayoutParams(0, lp?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT, w).apply {
            topMargin = lp?.topMargin ?: 0
            marginEnd = v.context.dp(gapDp)
        }
    }

    fun input(c: Context, value: String, hint: String, max: Int) = EditText(c).apply {
        setText(value); this.hint = hint; setTextColor(TEXT); setHintTextColor(0x88A9BCA5.toInt())
        textSize = 20f; typeface = serif(c); setSingleLine()
        filters = arrayOf(InputFilter.LengthFilter(max))
        backgroundTintList = android.content.res.ColorStateList.valueOf(GOLD)
        setSelection(text.length)
    }

    /** Shield with the hero's colour and number. */
    fun heroBadge(c: Context, index: Int, filled: Boolean): View = object : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val d = c.resources.displayMetrics.density
            val col = HERO[index % 4]
            val path = Path().apply {
                moveTo(w * 0.5f, h * 0.97f)
                cubicTo(w * 0.08f, h * 0.75f, w * 0.06f, h * 0.35f, w * 0.08f, h * 0.12f)
                lineTo(w * 0.5f, h * 0.03f); lineTo(w * 0.92f, h * 0.12f)
                cubicTo(w * 0.94f, h * 0.35f, w * 0.92f, h * 0.75f, w * 0.5f, h * 0.97f); close()
            }
            p.style = Paint.Style.FILL
            p.shader = if (filled) LinearGradient(0f, 0f, 0f, h, col, darker(col), Shader.TileMode.CLAMP) else null
            if (!filled) p.color = 0x33FFFFFF
            cv.drawPath(path, p)
            p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 2f * d
            p.color = if (filled) GOLD else 0x55EAC45C
            cv.drawPath(path, p)
            p.style = Paint.Style.FILL; p.color = if (filled) Color.WHITE else 0x66FFFFFF
            p.textAlign = Paint.Align.CENTER; p.textSize = h * 0.42f; p.typeface = deco(c)
            p.setShadowLayer(3 * d, 0f, d, 0x99000000.toInt())
            cv.drawText("${index + 1}", w / 2, h * 0.62f, p)
            p.clearShadowLayer()
        }
    }

    fun darker(c: Int) = Color.rgb(Color.red(c) * 55 / 100, Color.green(c) * 55 / 100, Color.blue(c) * 55 / 100)
}
