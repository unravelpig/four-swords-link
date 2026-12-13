package com.gbalink.online

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/** Multi-touch GBA pad drawn over the game. Writes the pressed keys to [onKeys]. */
class TouchControlsView(ctx: Context) : View(ctx) {
    var onKeys: (Int) -> Unit = {}
    var scale = 1f
        set(v) { field = v; requestLayout(); invalidate() }
    var opacity = 0.45f
        set(v) { field = v; invalidate() }
    var haptics = true

    private class Btn(val bit: Int, val label: String, var cx: Float = 0f, var cy: Float = 0f, var r: Float = 0f, val pill: Boolean = false)

    private val buttons = listOf(
        Btn(Gba.A, "A"), Btn(Gba.B, "B"),
        Btn(Gba.L, "L", pill = true), Btn(Gba.R, "R", pill = true),
        Btn(Gba.SELECT, "SELECT", pill = true), Btn(Gba.START, "START", pill = true),
    )
    private var padCx = 0f
    private var padCy = 0f
    private var padR = 0f
    private var keys = 0

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true; typeface = Ui.serif(ctx) }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layoutButtons(w.toFloat(), h.toFloat())
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        layoutButtons(width.toFloat(), height.toFloat())
    }

    private fun layoutButtons(w: Float, h: Float) {
        if (w <= 0 || h <= 0) return
        val portrait = h > w
        val u = min(w, h) * 0.1f * scale // base unit
        if (portrait) {
            // Game on top, pad in the bottom half.
            padR = u * 1.9f; padCx = u * 2.6f; padCy = h - u * 4.2f
            buttons[0].set(w - u * 1.7f, h - u * 5.0f, u * 1.05f)
            buttons[1].set(w - u * 3.9f, h - u * 3.8f, u * 1.05f)
            buttons[2].set(u * 1.6f, h - u * 7.4f, u * 0.75f)
            buttons[3].set(w - u * 1.6f, h - u * 7.4f, u * 0.75f)
            buttons[4].set(w / 2 - u * 1.4f, h - u * 1.1f, u * 0.55f)
            buttons[5].set(w / 2 + u * 1.4f, h - u * 1.1f, u * 0.55f)
        } else {
            padR = u * 1.8f; padCx = u * 2.6f; padCy = h - u * 3.0f
            buttons[0].set(w - u * 1.6f, h - u * 3.8f, u * 1.0f)
            buttons[1].set(w - u * 3.7f, h - u * 2.6f, u * 1.0f)
            buttons[2].set(u * 1.6f, u * 1.0f, u * 0.75f)
            buttons[3].set(w - u * 1.6f, u * 1.0f, u * 0.75f)
            buttons[4].set(w / 2 - u * 1.4f, h - u * 0.8f, u * 0.55f)
            buttons[5].set(w / 2 + u * 1.4f, h - u * 0.8f, u * 0.55f)
        }
        text.textSize = u * 0.55f
    }

    private fun Btn.set(x: Float, y: Float, rad: Float) { cx = x; cy = y; r = rad }

    private fun hit(b: Btn, x: Float, y: Float): Boolean {
        val slop = b.r * 0.35f
        return if (b.pill) abs(x - b.cx) < b.r * 1.6f + slop && abs(y - b.cy) < b.r * 0.8f + slop
        else hypot(x - b.cx, y - b.cy) < b.r + slop
    }

    private fun padKeys(x: Float, y: Float): Int {
        val dx = x - padCx; val dy = y - padCy
        val d = hypot(dx, dy)
        if (d > padR * 1.6f || d < padR * 0.18f) return 0
        // 8 sectors of 45°: diagonals press two directions.
        val a = Math.toDegrees(atan2(-dy, dx).toDouble()).let { if (it < 0) it + 360 else it }
        val sector = ((a + 22.5) / 45).toInt() % 8
        return when (sector) {
            0 -> Gba.RIGHT; 1 -> Gba.RIGHT or Gba.UP; 2 -> Gba.UP; 3 -> Gba.UP or Gba.LEFT
            4 -> Gba.LEFT; 5 -> Gba.LEFT or Gba.DOWN; 6 -> Gba.DOWN; else -> Gba.DOWN or Gba.RIGHT
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        var k = 0
        val up = e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL
        if (!up) {
            for (i in 0 until e.pointerCount) {
                if (e.actionMasked == MotionEvent.ACTION_POINTER_UP && i == e.actionIndex) continue
                val x = e.getX(i); val y = e.getY(i)
                k = k or padKeys(x, y)
                for (b in buttons) if (hit(b, x, y)) k = k or b.bit
            }
        }
        if (k != keys) {
            if (haptics && (k and keys.inv()) != 0) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            keys = k
            onKeys(k)
            invalidate()
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val base = (255 * opacity).toInt()
        // D-pad
        drawCircle(c, padCx, padCy, padR, base, false)
        val arm = padR * 0.36f
        val dirs = listOf(Gba.UP to (0f to -1f), Gba.DOWN to (0f to 1f), Gba.LEFT to (-1f to 0f), Gba.RIGHT to (1f to 0f))
        for ((bit, v) in dirs) {
            val (vx, vy) = v
            val cx = padCx + vx * padR * 0.58f; val cy = padCy + vy * padR * 0.58f
            fill.color = if (keys and bit != 0) Color.argb(min(255, base + 120), 0xEA, 0xC4, 0x5C) else Color.argb(min(255, base + 40), 0x1D, 0x52, 0x36)
            c.drawRoundRect(RectF(cx - arm, cy - arm, cx + arm, cy + arm), arm * 0.3f, arm * 0.3f, fill)
            stroke.color = Color.argb(base, 0xEA, 0xC4, 0x5C)
            c.drawRoundRect(RectF(cx - arm, cy - arm, cx + arm, cy + arm), arm * 0.3f, arm * 0.3f, stroke)
        }
        for (b in buttons) {
            val pressed = keys and b.bit != 0
            if (b.pill) {
                val rect = RectF(b.cx - b.r * 1.6f, b.cy - b.r * 0.7f, b.cx + b.r * 1.6f, b.cy + b.r * 0.7f)
                fill.color = if (pressed) Color.argb(min(255, base + 120), 0xEA, 0xC4, 0x5C) else Color.argb(base / 2 + 20, 0x0E, 0x2E, 0x1E)
                c.drawRoundRect(rect, b.r * 0.7f, b.r * 0.7f, fill)
                stroke.color = Color.argb(base, 0xEA, 0xC4, 0x5C)
                c.drawRoundRect(rect, b.r * 0.7f, b.r * 0.7f, stroke)
            } else {
                drawCircle(c, b.cx, b.cy, b.r, base, pressed)
            }
            text.color = if (pressed) Color.argb(255, 0x2A, 0x18, 0x05) else Color.argb(min(255, base + 90), 0xF4, 0xEB, 0xD0)
            val ts = text.textSize
            if (b.pill && b.label.length > 1) text.textSize = ts * 0.6f
            c.drawText(b.label, b.cx, b.cy + text.textSize * 0.35f, text)
            text.textSize = ts
        }
    }

    private fun drawCircle(c: Canvas, x: Float, y: Float, r: Float, base: Int, pressed: Boolean) {
        fill.color = if (pressed) Color.argb(min(255, base + 120), 0xEA, 0xC4, 0x5C) else Color.argb(base / 2 + 20, 0x0E, 0x2E, 0x1E)
        c.drawCircle(x, y, r, fill)
        stroke.color = Color.argb(base, 0xEA, 0xC4, 0x5C)
        c.drawCircle(x, y, r, stroke)
    }
}
