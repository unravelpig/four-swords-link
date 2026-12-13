package com.gbalink.online

import android.graphics.Color
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.gbalink.online.Ui.button
import com.gbalink.online.Ui.card
import com.gbalink.online.Ui.label
import com.gbalink.online.Ui.title

class ControlsActivity : AppCompatActivity() {
    private lateinit var settings: Settings
    private lateinit var mapBox: LinearLayout
    private lateinit var padsInfo: TextView
    private var capturing: Int = 0
    private var captureDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        setContentView(Ui.screen(this) {
            title(getString(R.string.controls_title))

            card {
                label(getString(R.string.touch_controls), Color.WHITE, 16f)
                val group = RadioGroup(context)
                listOf(R.string.touch_auto, R.string.touch_always, R.string.touch_never).map { getString(it) }.forEachIndexed { i, t ->
                    group.addView(RadioButton(context).apply {
                        text = t; id = 100 + i; setTextColor(Color.WHITE); isChecked = settings.touchMode == i
                    })
                }
                group.setOnCheckedChangeListener { _, id -> settings.touchMode = id - 100 }
                addView(group)
                label(getString(R.string.size))
                addView(seek(((settings.touchScale - 0.6f) * 100).toInt(), 100) { settings.touchScale = 0.6f + it / 100f })
                label(getString(R.string.opacity))
                addView(seek((settings.touchAlpha * 100).toInt(), 100) { settings.touchAlpha = (it / 100f).coerceAtLeast(0.1f) })
                addView(CheckBox(context).apply {
                    text = getString(R.string.vibrate); setTextColor(Color.WHITE); isChecked = settings.vibrate
                    setOnCheckedChangeListener { _, c -> settings.vibrate = c }
                })
            }

            card {
                label(getString(R.string.gamepad), Color.WHITE, 16f)
                padsInfo = label("")
                label(getString(R.string.gamepad_help))
                mapBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                addView(mapBox)
                button(getString(R.string.reset_mapping), 0xFF555B66.toInt()) { settings.resetPadMap(); renderMap() }
            }

            card {
                label(getString(R.string.room_server), Color.WHITE, 16f)
                val edit = EditText(context).apply { setText(settings.server); setTextColor(Color.WHITE); setSingleLine(); textSize = 13f }
                addView(edit)
                button(getString(R.string.save_server), 0xFF555B66.toInt()) {
                    settings.server = edit.text.toString().ifBlank { Settings.DEFAULT_SERVER }
                    edit.setText(settings.server)
                }
            }
        })
        renderMap()
    }

    override fun onResume() {
        super.onResume()
        val pads = ArrayList<InputDevice>()
        for (id in InputDevice.getDeviceIds()) {
            val d = InputDevice.getDevice(id) ?: continue
            val src = d.sources
            val isPad = (src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            if (!d.isVirtual && isPad) pads.add(d)
        }
        padsInfo.text = if (pads.isEmpty()) getString(R.string.no_gamepad) else getString(R.string.gamepad_connected, pads.joinToString(", ") { d -> d.name })
    }

    private fun seek(value: Int, max: Int, onChange: (Int) -> Unit) = SeekBar(this).apply {
        this.max = max; progress = value
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) onChange(p) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }

    private fun renderMap() {
        mapBox.removeAllViews()
        val map = settings.padMap
        for (bit in Gba.ALL) {
            val keys = map.filter { (it.value and bit) != 0 }.keys
            val names = keys.joinToString(", ") { KeyEvent.keyCodeToString(it).removePrefix("KEYCODE_").removePrefix("BUTTON_") }
            mapBox.addView(TextView(this).apply {
                text = "${Gba.name(this@ControlsActivity, bit)}  →  ${names.ifEmpty { getString(R.string.unassigned) }}"
                textSize = 16f; setTextColor(Color.WHITE); setPadding(0, 14, 0, 14)
                setOnClickListener { capture(bit) }
            })
        }
    }

    private fun capture(bit: Int) {
        capturing = bit
        captureDialog = AlertDialog.Builder(this).setTitle(getString(R.string.capture_title, Gba.name(this, bit)))
            .setMessage(R.string.capture_message)
            .setNegativeButton(R.string.cancel) { _, _ -> capturing = 0 }
            .setOnKeyListener { _, code, e -> handleCapture(code, e) }
            .show()
    }

    private fun handleCapture(code: Int, e: KeyEvent): Boolean {
        if (capturing == 0 || code == KeyEvent.KEYCODE_BACK) return false
        if (e.action != KeyEvent.ACTION_UP) return true
        settings.assign(capturing, code)
        capturing = 0
        captureDialog?.dismiss()
        renderMap()
        return true
    }
}
