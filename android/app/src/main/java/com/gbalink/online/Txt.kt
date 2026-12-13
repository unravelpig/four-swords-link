package com.gbalink.online

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes

/**
 * A user-facing text that is resolved later, against the Context of whatever
 * screen shows it (so it follows the in-app language). Lets classes without a
 * Context of their own (Net, GameSession) produce messages.
 */
class Txt private constructor(
    private val res: Int,
    private val quantity: Int?,
    private val raw: String?,
    private val args: Array<out Any>,
) {
    fun get(c: Context): String = when {
        raw != null -> raw
        quantity != null -> c.resources.getQuantityString(res, quantity, *resolved(c))
        else -> c.getString(res, *resolved(c))
    }

    private fun resolved(c: Context): Array<Any> = Array(args.size) { i -> args[i].let { if (it is Txt) it.get(c) else it } }

    companion object {
        fun of(@StringRes res: Int, vararg args: Any) = Txt(res, null, null, args)
        fun plural(@PluralsRes res: Int, quantity: Int, vararg args: Any) = Txt(res, quantity, null, args)
        fun raw(text: String) = Txt(0, null, text, emptyArray())

        /**
         * The rooms server sends its rejections in Spanish (server/worker.js, reject()).
         * Map the known ones to localized strings; anything else is shown as is.
         */
        fun serverError(message: String): Txt {
            val m = message.trim()
            if (m.startsWith("Ya hay alguien llamado")) {
                val name = m.substringAfter('«', "").substringBefore('»', "")
                return of(R.string.err_name_taken, name)
            }
            val known = listOf(
                "Versión de la app distinta" to R.string.err_version,
                "Ese código de sala ya está en uso" to R.string.err_code_in_use,
                "La sala no existe" to R.string.err_no_room,
                "La sala está llena" to R.string.err_room_full,
                "La partida ya ha empezado" to R.string.err_started,
                "Tu ROM no es la misma" to R.string.err_rom_mismatch,
            )
            for ((prefix, res) in known) if (m.startsWith(prefix)) return of(res)
            return raw(message)
        }
    }
}
