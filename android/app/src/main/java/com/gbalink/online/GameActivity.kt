package com.gbalink.online

import android.content.Context
import android.graphics.Color
import android.hardware.input.InputManager
import android.os.Bundle
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import com.gbalink.online.Ui.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONObject

/** Keeps its single child at a fixed aspect ratio, as large as fits, top-aligned in portrait. */
class AspectFrame(ctx: Context) : ViewGroup(ctx) {
    var aspect = 1.5f
        set(v) { field = v; requestLayout() }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec); val h = MeasureSpec.getSize(hSpec)
        setMeasuredDimension(w, h)
        var cw = w; var ch = (w / aspect).toInt()
        if (ch > h) { ch = h; cw = (h * aspect).toInt() }
        getChildAt(0)?.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val c = getChildAt(0) ?: return
        val w = r - l; val h = b - t
        val x = (w - c.measuredWidth) / 2
        // Portrait: leave room above the picture for the menu button.
        val y = if (h > w) minOf((resources.displayMetrics.density * 54).toInt(), h - c.measuredHeight) else (h - c.measuredHeight) / 2
        c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
    }
}

class GameActivity : AppCompatActivity(), GameSession.Ui, Net.Listener, InputManager.InputDeviceListener {
    private lateinit var settings: Settings
    private lateinit var touch: TouchControlsView
    private lateinit var status: TextView
    private lateinit var frame: AspectFrame
    private var session: GameSession? = null
    private val padButtons = HashMap<Int, Int>()
    private val padAxes = HashMap<Int, Int>()
    private var padMap: Map<Int, Int> = emptyMap()
    private var forceTouch = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        session = GameSession.current
        if (session == null) { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val outer = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        // Everything lives inside `root`, padded so nothing sits under the status bar, notch or nav bar.
        val root = FrameLayout(this)
        outer.addView(root, FrameLayout.LayoutParams(-1, -1))
        ViewCompat.setOnApplyWindowInsetsListener(outer) { _, insets ->
            val i = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            root.setPadding(i.left, i.top, i.right, i.bottom)
            WindowInsetsCompat.CONSUMED
        }
        frame = AspectFrame(this)
        val surface = SurfaceView(this)
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) = Native.setSurface(h.surface)
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) = Native.setSurface(h.surface)
            override fun surfaceDestroyed(h: SurfaceHolder) = Native.setSurface(null)
        })
        frame.addView(surface)
        root.addView(frame, FrameLayout.LayoutParams(-1, -1))

        touch = TouchControlsView(this).apply {
            scale = settings.touchScale
            opacity = settings.touchAlpha
            haptics = settings.vibrate
            onKeys = { Input.touch = it }
        }
        root.addView(touch, FrameLayout.LayoutParams(-1, -1))

        status = TextView(this).apply {
            setTextColor(Ui.TEXT); textSize = 14f; gravity = Gravity.CENTER; typeface = Ui.serif(context)
            setPadding(dp(16), dp(8), dp(16), dp(8)); background = Ui.Frame(context, fill = 0xE6081A10.toInt()); visibility = View.GONE
        }
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(8) })

        val menu = TextView(this).apply {
            text = "☰"; textSize = 20f; setTextColor(Ui.GOLD); gravity = Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(0x99081A10.toInt()); setStroke(dp(1), 0x99EAC45C.toInt())
            }
            setOnClickListener { showMenu() }
        }
        root.addView(menu, FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP or Gravity.END).apply { topMargin = dp(6); marginEnd = dp(6) })

        if (RomStore(this).isFourSwords) {
            val tip = TextView(this).apply {
                text = getString(R.string.tip_link)
                setTextColor(Ui.TEXT); textSize = 13f; gravity = Gravity.CENTER
                setPadding(dp(18), dp(10), dp(18), dp(10)); background = Ui.Frame(context, fill = 0xF0102A1D.toInt())
                setOnClickListener { visibility = View.GONE }
            }
            root.addView(tip, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(12)) })
            tip.postDelayed({ tip.animate().alpha(0f).withEndAction { tip.visibility = View.GONE }.start() }, 10_000)
        }
        setContentView(outer)

        padMap = settings.padMap
        Input.clear()
        getSystemService(InputManager::class.java).registerInputDeviceListener(this, null)
        updateTouchVisibility()

        val s = session!!
        s.ui = this
        if (s.cfg.online) Net.listener = this
        if (!s.running) s.start()
    }

    override fun onDestroy() {
        super.onDestroy()
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(this)
        if (isFinishing) {
            session?.ui = null
            session?.stop(Txt.of(R.string.you_left))
            if (session?.cfg?.online == true) Net.close()
            GameSession.current = null
        }
    }

    // ---- Session callbacks ----

    override fun onStatus(text: Txt?, warning: Boolean) {
        status.text = text?.get(this) ?: ""
        status.setTextColor(if (warning) 0xFFFFD54F.toInt() else Color.WHITE)
        status.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    override fun onVideoSize(w: Int, h: Int) {
        if (w > 0 && h > 0) frame.aspect = w.toFloat() / h
    }

    override fun onEnded(reason: Txt) {
        if (isFinishing) return
        AlertDialog.Builder(this).setTitle(R.string.game_ended_title).setMessage(getString(R.string.game_ended_message, reason.get(this)))
            .setCancelable(false).setPositiveButton(R.string.back) { _, _ -> finish() }.show()
    }

    override fun onMessage(msg: JSONObject) {
        session?.onRoomMessage(msg)
    }

    override fun onClosed(reason: Txt) {
        session?.stop(reason)
    }

    private fun showMenu() {
        val s = session ?: return
        val items = arrayOf(
            getString(if (touch.visibility == View.VISIBLE) R.string.menu_hide_touch else R.string.menu_show_touch),
            getString(if (s.blend) R.string.menu_blend_on else R.string.menu_blend_off),
            getString(R.string.menu_performance),
            getString(R.string.menu_exit),
        )
        AlertDialog.Builder(this).setTitle(R.string.menu_title).setItems(items) { _, i ->
            when (i) {
                0 -> { forceTouch = touch.visibility != View.VISIBLE; touch.visibility = if (forceTouch) View.VISIBLE else View.GONE }
                1 -> { s.blend = !s.blend; settings.frameBlend = s.blend }
                2 -> AlertDialog.Builder(this).setTitle(R.string.menu_performance).setMessage(
                    resources.getQuantityString(R.plurals.perf_emulation, s.cfg.players, s.cfg.players, s.emuMs) + "\n\n" +
                        getString(if (s.emuMs < 12) R.string.perf_ok else R.string.perf_tight)
                ).setPositiveButton(R.string.ok, null).show()
                3 -> confirmExit()
            }
        }.show()
    }

    private fun confirmExit() {
        val online = session?.cfg?.online == true
        AlertDialog.Builder(this).setTitle(R.string.exit_title)
            .setMessage(if (online) R.string.exit_online else R.string.exit_local)
            .setPositiveButton(R.string.exit) { _, _ -> finish() }.setNegativeButton(R.string.keep_playing, null).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = showMenu()

    // ---- Gamepads ----

    private fun isPad(dev: InputDevice?): Boolean {
        if (dev == null || dev.isVirtual) return false
        val s = dev.sources
        return (s and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (s and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    }

    private fun updateTouchVisibility() {
        val anyPad = InputDevice.getDeviceIds().any { isPad(InputDevice.getDevice(it)) }
        val show = when (settings.touchMode) { 1 -> true; 2 -> false; else -> !anyPad } || forceTouch
        touch.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) Input.touch = 0
    }

    override fun onInputDeviceAdded(deviceId: Int) = updateTouchVisibility()
    override fun onInputDeviceRemoved(deviceId: Int) {
        padButtons.remove(deviceId); padAxes.remove(deviceId); Input.pads.remove(deviceId)
        updateTouchVisibility()
    }
    override fun onInputDeviceChanged(deviceId: Int) = updateTouchVisibility()

    private fun publish(dev: Int) {
        Input.pads[dev] = (padButtons[dev] ?: 0) or (padAxes[dev] ?: 0)
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_MODE) {
            if (e.action == KeyEvent.ACTION_UP) showMenu()
            return true
        }
        val bit = padMap[code]
        if (bit != null && e.repeatCount == 0) {
            val dev = e.deviceId
            val cur = padButtons[dev] ?: 0
            padButtons[dev] = if (e.action == KeyEvent.ACTION_DOWN) cur or bit else cur and bit.inv()
            publish(dev)
            return true
        }
        if (bit != null) return true
        return super.dispatchKeyEvent(e)
    }

    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.isFromSource(InputDevice.SOURCE_JOYSTICK) && e.action == MotionEvent.ACTION_MOVE) {
            val x = e.getAxisValue(MotionEvent.AXIS_X); val y = e.getAxisValue(MotionEvent.AXIS_Y)
            val hx = e.getAxisValue(MotionEvent.AXIS_HAT_X); val hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y)
            var k = 0
            if (x < -0.5f || hx < -0.5f) k = k or Gba.LEFT
            if (x > 0.5f || hx > 0.5f) k = k or Gba.RIGHT
            if (y < -0.5f || hy < -0.5f) k = k or Gba.UP
            if (y > 0.5f || hy > 0.5f) k = k or Gba.DOWN
            if (e.getAxisValue(MotionEvent.AXIS_LTRIGGER) > 0.5f || e.getAxisValue(MotionEvent.AXIS_BRAKE) > 0.5f) k = k or Gba.L
            if (e.getAxisValue(MotionEvent.AXIS_RTRIGGER) > 0.5f || e.getAxisValue(MotionEvent.AXIS_GAS) > 0.5f) k = k or Gba.R
            padAxes[e.deviceId] = k
            publish(e.deviceId)
            return true
        }
        return super.dispatchGenericMotionEvent(e)
    }
}
