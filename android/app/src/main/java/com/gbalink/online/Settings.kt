package com.gbalink.online

import android.content.Context
import android.view.KeyEvent

/** User preferences: name, server, on-screen controls, gamepad mapping. */
class Settings(ctx: Context) {
    private val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var name: String
        get() = p.getString("name", "") ?: ""
        set(v) = p.edit().putString("name", v).apply()

    var server: String
        get() = p.getString("server", DEFAULT_SERVER) ?: DEFAULT_SERVER
        set(v) = p.edit().putString("server", v.trim().trimEnd('/')).apply()

    /** 0 = auto (hide when a gamepad is connected), 1 = always, 2 = never. */
    var touchMode: Int
        get() = p.getInt("touchMode", 0)
        set(v) = p.edit().putInt("touchMode", v).apply()

    var touchScale: Float
        get() = p.getFloat("touchScale", 1f)
        set(v) = p.edit().putFloat("touchScale", v).apply()

    var touchAlpha: Float
        get() = p.getFloat("touchAlpha", 0.45f)
        set(v) = p.edit().putFloat("touchAlpha", v).apply()

    var vibrate: Boolean
        get() = p.getBoolean("vibrate", true)
        set(v) = p.edit().putBoolean("vibrate", v).apply()

    /** Blend each frame with the previous one (GBA LCD ghosting): removes sprite flicker. */
    var frameBlend: Boolean
        get() = p.getBoolean("frameBlend", true)
        set(v) = p.edit().putBoolean("frameBlend", v).apply()

    /** keycode -> GBA bits. */
    var padMap: Map<Int, Int>
        get() {
            val s = p.getString("padMap", null) ?: return DEFAULT_MAP
            return s.split(',').mapNotNull {
                val kv = it.split(':')
                if (kv.size == 2) kv[0].toIntOrNull()?.let { k -> kv[1].toIntOrNull()?.let { b -> k to b } } else null
            }.toMap()
        }
        set(m) = p.edit().putString("padMap", m.entries.joinToString(",") { "${it.key}:${it.value}" }).apply()

    fun resetPadMap() = p.edit().remove("padMap").apply()

    /** Assigns `keyCode` to `bit`, removing that bit from any other key. */
    fun assign(bit: Int, keyCode: Int) {
        val m = padMap.toMutableMap()
        for (k in m.keys.toList()) {
            val v = m[k]!! and bit.inv()
            if (v == 0) m.remove(k) else m[k] = v
        }
        m[keyCode] = (m[keyCode] ?: 0) or bit
        padMap = m
    }

    companion object {
        val DEFAULT_SERVER: String = BuildConfig.ROOMS_SERVER

        /** GBA layout by position: right face button = A, bottom = B. */
        val DEFAULT_MAP = mapOf(
            KeyEvent.KEYCODE_BUTTON_B to Gba.A,
            KeyEvent.KEYCODE_BUTTON_A to Gba.B,
            KeyEvent.KEYCODE_BUTTON_Y to Gba.B,
            KeyEvent.KEYCODE_BUTTON_X to Gba.A,
            KeyEvent.KEYCODE_BUTTON_L1 to Gba.L,
            KeyEvent.KEYCODE_BUTTON_R1 to Gba.R,
            KeyEvent.KEYCODE_BUTTON_L2 to Gba.L,
            KeyEvent.KEYCODE_BUTTON_R2 to Gba.R,
            KeyEvent.KEYCODE_BUTTON_START to Gba.START,
            KeyEvent.KEYCODE_BUTTON_SELECT to Gba.SELECT,
            KeyEvent.KEYCODE_DPAD_UP to Gba.UP,
            KeyEvent.KEYCODE_DPAD_DOWN to Gba.DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT to Gba.LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT to Gba.RIGHT,
            // Keyboards (also handy with emulators / Bluetooth keyboards)
            KeyEvent.KEYCODE_X to Gba.A,
            KeyEvent.KEYCODE_Z to Gba.B,
            KeyEvent.KEYCODE_A to Gba.L,
            KeyEvent.KEYCODE_S to Gba.R,
            KeyEvent.KEYCODE_ENTER to Gba.START,
            KeyEvent.KEYCODE_DEL to Gba.SELECT,
        )
    }
}
