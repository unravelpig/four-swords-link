package com.gbalink.online

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.gbalink.online.Ui.button
import com.gbalink.online.Ui.card
import com.gbalink.online.Ui.dp
import com.gbalink.online.Ui.header
import com.gbalink.online.Ui.label
import com.gbalink.online.Ui.buttonPair
import com.gbalink.online.Ui.section
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {
    private lateinit var store: RomStore
    private lateinit var settings: Settings
    private lateinit var screen: Ui.Screen
    private var importing = false

    private val pickRom = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) importRom(uri, deleteAfter = null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = RomStore(this)
        settings = Settings(this)
        screen = Ui.Screen(this)
        setContentView(screen.root)
        render()
        if (settings.name.isBlank()) askName(first = true)
    }

    override fun onResume() {
        super.onResume()
        // Alternative to the picker: drop the ROM at Android/data/com.gbalink.online/files/import.gba
        val drop = getExternalFilesDir(null)?.let { java.io.File(it, "import.gba") }
        if (drop != null && drop.exists()) importRom(Uri.fromFile(drop), drop)
        else render()
    }

    private fun importRom(uri: Uri, deleteAfter: java.io.File?) {
        importing = true; render()
        thread {
            val err = store.import(uri)
            deleteAfter?.delete()
            runOnUiThread {
                importing = false
                if (err != null) Toast.makeText(this, err, Toast.LENGTH_LONG).show()
                render()
            }
        }
    }

    private fun render() = screen.fill {
        header(getString(R.string.app_name), getString(R.string.home_subtitle))

        // Who am I (the name is also the key of your saved game)
        val who = TextView(context).apply {
            text = "⚔  ${settings.name.ifBlank { getString(R.string.default_hero_name) }}"
            textSize = 20f; setTextColor(Ui.TEXT); typeface = Ui.serif(context); gravity = Gravity.CENTER
            setOnClickListener { askName(first = false) }
        }
        addView(who, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        val change = TextView(context).apply {
            text = getString(R.string.change_name); textSize = 12f; setTextColor(Ui.MUTED); gravity = Gravity.CENTER
            paint.isUnderlineText = true; setOnClickListener { askName(first = false) }
        }
        addView(change, LinearLayout.LayoutParams(-1, -2))

        when {
            importing -> card { label(getString(R.string.reading_game), Ui.TEXT, 16f) }
            !store.hasRom -> card {
                label(getString(R.string.rom_missing_title), android.graphics.Color.WHITE, 18f)
                label(getString(R.string.rom_missing_body))
                button(getString(R.string.load_rom), Ui.GOLD) { pickRom.launch(arrayOf("*/*")) }
            }
            else -> {
                val ok = TextView(context).apply {
                    text = if (store.isFourSwords) getString(R.string.rom_ready_fs, region())
                        else getString(R.string.rom_loaded, store.title.ifBlank { getString(R.string.rom_untitled) })
                    textSize = 13f; setTextColor(if (store.isFourSwords) 0xFF9BE08F.toInt() else Ui.WARN)
                    gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0)
                }
                addView(ok, LinearLayout.LayoutParams(-1, -2))
            }
        }

        section(getString(R.string.section_play))
        button(getString(R.string.create_room), Ui.GOLD, big = true) { createRoom() }
        button(getString(R.string.join_room)) { joinRoom() }

        section(getString(R.string.section_more))
        buttonPair(getString(R.string.play_local), { playLocal() }, getString(R.string.controls), { startActivity(Intent(this@MainActivity, ControlsActivity::class.java)) })
        if (store.hasRom) {
            button(getString(R.string.change_game)) { pickRom.launch(arrayOf("*/*")) }.textSize = 14f
        }
        label(getString(R.string.home_save_hint), Ui.MUTED, 12f).apply {
            gravity = Gravity.CENTER; setPadding(dp(8), dp(18), dp(8), 0)
        }
        languagePicker()
    }

    /** System / English / Español. AppCompat stores the choice (autoStoreLocales) and recreates the screens. */
    private fun LinearLayout.languagePicker() {
        val current = AppCompatDelegate.getApplicationLocales().let { if (it.isEmpty) "" else it[0]?.language ?: "" }
        val options = listOf("" to R.string.language_system, "en" to R.string.language_en, "es" to R.string.language_es)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(TextView(context).apply {
            text = getString(R.string.language_label).uppercase(); textSize = 11f; setTextColor(Ui.MUTED)
            typeface = Ui.serif(context); letterSpacing = 0.15f; setPadding(0, 0, dp(6), 0)
        })
        options.forEachIndexed { i, (tag, label) ->
            if (i > 0) row.addView(TextView(context).apply { text = "·"; textSize = 13f; setTextColor(Ui.MUTED) })
            val selected = tag == current
            row.addView(TextView(context).apply {
                text = getString(label); textSize = 13f; typeface = Ui.serif(context)
                setTextColor(if (selected) Ui.GOLD else Ui.TEXT)
                paint.isUnderlineText = selected
                setPadding(dp(8), dp(10), dp(8), dp(10))
                setOnClickListener {
                    if (!selected) AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
                }
            })
        }
        addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun region() = when (store.gameCode.getOrNull(3)) {
        'P' -> getString(R.string.region_europe); 'E' -> getString(R.string.region_america); 'J' -> getString(R.string.region_japan)
        else -> store.gameCode
    }

    private fun askName(first: Boolean) {
        val edit = Ui.input(this, settings.name, getString(R.string.name_hint), 12)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), 0)
            addView(TextView(context).apply {
                text = getString(R.string.name_dialog_info)
                setTextColor(Ui.MUTED); textSize = 13f; setPadding(0, 0, 0, dp(8))
            })
            addView(edit)
        }
        AlertDialog.Builder(this).setTitle(if (first) R.string.name_dialog_title_first else R.string.name_hint).setView(box)
            .setCancelable(!first)
            .setPositiveButton(R.string.done) { _, _ ->
                settings.name = edit.text.toString().trim().ifEmpty { settings.name.ifBlank { getString(R.string.default_hero_name) } }
                render()
            }
            .apply { if (!first) setNegativeButton(R.string.cancel, null) }
            .show()
    }

    private fun needRom(): Boolean {
        if (store.hasRom) return true
        Toast.makeText(this, R.string.need_rom_first, Toast.LENGTH_SHORT).show()
        return false
    }

    private fun createRoom() {
        if (!needRom()) return
        val alphabet = "ACDEFGHJKLMNPQRTUVWXY34679" // no look-alikes (0/O, 1/I, 8/B/S, 5/S, 2/Z)
        val code = (1..4).map { alphabet.random() }.joinToString("")
        openLobby(code, true)
    }

    private fun joinRoom() {
        if (!needRom()) return
        val edit = Ui.input(this, "", "K7QX", 4).apply {
            typeface = Ui.pixel(context); textSize = 26f; gravity = Gravity.CENTER; letterSpacing = 0.3f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.LengthFilter(4), InputFilter.AllCaps())
        }
        val box = LinearLayout(this).apply { setPadding(dp(24), dp(8), dp(24), 0); addView(edit, LinearLayout.LayoutParams(-1, -2)) }
        val dlg = AlertDialog.Builder(this).setTitle(R.string.room_code_title).setView(box)
            .setPositiveButton(R.string.join) { _, _ ->
                val code = edit.text.toString().trim().uppercase().filter { it.isLetterOrDigit() }
                if (code.length == 4) openLobby(code, false)
                else Toast.makeText(this, R.string.code_four_letters, Toast.LENGTH_SHORT).show()
            }.setNegativeButton(R.string.cancel, null).create()
        dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dlg.show()
        edit.requestFocus()
    }

    private fun openLobby(code: String, create: Boolean) {
        startActivity(Intent(this, LobbyActivity::class.java)
            .putExtra("code", code).putExtra("create", create).putExtra("name", settings.name.ifBlank { getString(R.string.default_hero_name) }))
    }

    private fun playLocal() {
        if (!needRom()) return
        AlertDialog.Builder(this).setTitle(R.string.local_players_title)
            .setItems((2..4).map { resources.getQuantityString(R.plurals.players_count, it, it) }.toTypedArray()) { _, i ->
                val n = i + 2
                // Not translated on purpose: these names are the keys of the local players' saves.
                val names = (1..n).map { "Jugador $it (local)" }
                val cfg = SessionConfig(
                    players = n, me = 0, delay = 0, fsAssist = false, online = false,
                    names = names, savesGz = names.mapIndexed { seat, nm -> store.saveForPlayer(nm, seat) },
                    frameBlend = settings.frameBlend,
                )
                GameSession.current = GameSession(cfg, store)
                startActivity(Intent(this, GameActivity::class.java))
            }.show()
    }
}
