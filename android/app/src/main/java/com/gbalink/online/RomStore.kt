package com.gbalink.online

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** The imported ROM (one at a time) and the battery saves of each seat. */
class RomStore(private val ctx: Context) {
    private val romFile = File(ctx.filesDir, "rom.gba")
    private val prefs = ctx.getSharedPreferences("rom", Context.MODE_PRIVATE)

    val hasRom get() = romFile.exists() && romFile.length() > 0
    val sha1: String get() = prefs.getString("sha1", "") ?: ""
    val title: String get() = prefs.getString("title", "") ?: ""
    val gameCode: String get() = prefs.getString("code", "") ?: ""

    /** Copies the picked file into private storage; returns an error message or null. */
    fun import(uri: Uri): String? {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return ctx.getString(R.string.rom_read_failed)
        if (bytes.size < 0x200 || bytes.size > 32 * 1024 * 1024) return ctx.getString(R.string.rom_not_gba)
        // Fixed logo checksum byte of every GBA header.
        if ((bytes[0xB2].toInt() and 0xFF) != 0x96) return ctx.getString(R.string.rom_bad_header)
        romFile.writeBytes(bytes)
        val clean = { from: Int, n: Int -> String(bytes, from, n, Charsets.US_ASCII).filter { it in ' '..'~' }.trim() }
        val title = clean(0xA0, 12) // blank = untitled, shown localized
        val code = clean(0xAC, 4)
        prefs.edit().putString("sha1", sha1Hex(bytes)).putString("title", title).putString("code", code).apply()
        return null
    }

    fun readRom(): ByteArray = romFile.readBytes()

    val isFourSwords get() = gameCode.startsWith("AZL")

    private fun saveDir() = File(ctx.filesDir, "saves/$sha1").apply { mkdirs() }

    /** Gzipped battery save of a seat, or null if none yet. */
    fun loadSeatGz(seat: Int): ByteArray? = File(saveDir(), "seat$seat.sav.gz").takeIf { it.exists() }?.readBytes()

    fun storeSeat(seat: Int, raw: ByteArray) {
        val f = File(saveDir(), "seat$seat.sav.gz")
        val tmp = File(saveDir(), "seat$seat.tmp")
        tmp.writeBytes(gzip(raw))
        tmp.renameTo(f)
    }

    // ---- Saves per player name (what the game writes to its "cartridge") ----
    // Every device keeps every player's save after each session (all peers run
    // the same emulation), so whoever hosts next time has them all.

    private fun playerFile(name: String) = File(saveDir(), "p_" + sha1Hex(normName(name).toByteArray()).take(16) + ".sav.gz")

    fun loadPlayerGz(name: String): ByteArray? = playerFile(name).takeIf { it.exists() }?.readBytes()

    fun playerSavedAt(name: String): Long = playerFile(name).let { if (it.exists()) it.lastModified() else 0L }

    fun storePlayer(name: String, raw: ByteArray) {
        if (raw.all { it == 0xFF.toByte() } || raw.all { it == 0.toByte() }) return // nothing saved in-game yet
        val f = playerFile(name)
        val tmp = File(f.path + ".tmp")
        tmp.writeBytes(gzip(raw))
        tmp.renameTo(f)
        prefs.edit().putBoolean("legacyDone", true).apply()
    }

    /** Save to use for a player: theirs, or (first time after updating) the old per-seat one. */
    fun saveForPlayer(name: String, seat: Int): ByteArray? =
        loadPlayerGz(name) ?: if (!prefs.getBoolean("legacyDone", false)) loadSeatGz(seat) else null

    companion object {
        fun normName(n: String) = n.trim().lowercase()

        fun sha1Hex(b: ByteArray): String =
            MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }

        fun gzip(raw: ByteArray): ByteArray {
            val bos = ByteArrayOutputStream()
            GZIPOutputStream(bos).use { it.write(raw) }
            return bos.toByteArray()
        }

        fun gunzip(gz: ByteArray): ByteArray = GZIPInputStream(gz.inputStream()).use { it.readBytes() }
    }
}
