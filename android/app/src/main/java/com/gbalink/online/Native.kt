package com.gbalink.online

import android.content.Context

import android.view.Surface

/** Bridge to libfsjni (mGBA splitscreen core + our libretro frontend). Not thread-safe:
 *  every call except setSurface/present must come from the emulation thread. */
object Native {
    init {
        System.loadLibrary("fsjni")
    }

    @JvmStatic external fun load(rom: ByteArray, players: Int, fsAssist: Boolean): Boolean
    @JvmStatic external fun unload()
    @JvmStatic external fun setViewer(player: Int, showAll: Boolean)
    @JvmStatic external fun sramGet(seat: Int): ByteArray?
    @JvmStatic external fun sramSet(seat: Int, data: ByteArray): Boolean
    @JvmStatic external fun reset()
    @JvmStatic external fun stateCrc(): Int
    @JvmStatic external fun runFrame(keys: IntArray): Int
    @JvmStatic external fun audio(out: ShortArray): Int
    @JvmStatic external fun sampleRate(): Int
    @JvmStatic external fun setSurface(surface: Surface?)
    /** Emulation thread: grab the frame just emulated (optionally blended with the previous one). */
    @JvmStatic external fun capture(blend: Boolean)
    /** Render thread: wait up to timeoutMs for a new frame and show it. */
    @JvmStatic external fun present(timeoutMs: Int): Boolean
    @JvmStatic external fun videoSize(): IntArray
}

/** GBA key bits (same order as the core). */
object Gba {
    const val A = 1 shl 0
    const val B = 1 shl 1
    const val SELECT = 1 shl 2
    const val START = 1 shl 3
    const val RIGHT = 1 shl 4
    const val LEFT = 1 shl 5
    const val UP = 1 shl 6
    const val DOWN = 1 shl 7
    const val R = 1 shl 8
    const val L = 1 shl 9

    val ALL = listOf(A, B, L, R, START, SELECT, UP, DOWN, LEFT, RIGHT)

    fun name(c: Context, bit: Int) = when (bit) {
        A -> "A"; B -> "B"; L -> "L"; R -> "R"; START -> "Start"; SELECT -> "Select"
        UP -> c.getString(com.gbalink.online.R.string.dir_up); DOWN -> c.getString(com.gbalink.online.R.string.dir_down)
        LEFT -> c.getString(com.gbalink.online.R.string.dir_left); RIGHT -> c.getString(com.gbalink.online.R.string.dir_right)
        else -> "?"
    }
}
