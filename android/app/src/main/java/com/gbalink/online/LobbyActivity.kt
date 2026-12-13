package com.gbalink.online

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.os.ConfigurationCompat
import com.gbalink.online.Ui.button
import com.gbalink.online.Ui.card
import com.gbalink.online.Ui.dp
import com.gbalink.online.Ui.label
import com.gbalink.online.Ui.buttonPair
import com.gbalink.online.Ui.section
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

class LobbyActivity : AppCompatActivity(), Net.Listener {
    private lateinit var store: RomStore
    private lateinit var settings: Settings
    private lateinit var code: String
    private lateinit var playersBox: LinearLayout
    private lateinit var info: TextView
    private lateinit var startBtn: TextView
    private lateinit var advanced: LinearLayout
    private lateinit var delaySpinner: Spinner
    private var roster: List<RosterPlayer> = emptyList()
    private var you = -1
    private val latency = HashMap<Int, Int>() // slot -> server RTT ms
    private val handler = Handler(Looper.getMainLooper())
    private var starting = false
    private var leaving = false

    private val pinger = object : Runnable {
        override fun run() {
            if (!Net.connected) return
            Net.ping()
            handler.postDelayed({
                latency[Net.mySlot] = Net.serverRttMs
                Net.send(JSONObject().put("t", "lat").put("ms", Net.serverRttMs))
                renderPlayers()
            }, 800)
            handler.postDelayed(this, 2500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = RomStore(this)
        settings = Settings(this)
        code = intent.getStringExtra("code")!!
        val create = intent.getBooleanExtra("create", false)
        setContentView(Ui.screen(this) {
            label(getString(R.string.lobby_room_label), Ui.GOLD, 13f).apply { gravity = Gravity.CENTER; letterSpacing = 0.4f; typeface = Ui.serif(context) }
            val codeView = TextView(context).apply {
                text = code; typeface = Ui.pixel(context); textSize = 44f; setTextColor(Ui.GOLD); gravity = Gravity.CENTER
                letterSpacing = 0.15f; setShadowLayer(dp(8).toFloat(), 0f, dp(3).toFloat(), 0xCC000000.toInt())
                setPadding(0, dp(6), 0, dp(6))
                setOnClickListener { copyCode() }
            }
            addView(codeView, LinearLayout.LayoutParams(-1, -2))
            buttonPair(getString(R.string.share), { shareCode() }, getString(R.string.copy), { copyCode() })

            section(getString(R.string.section_heroes))
            playersBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            addView(playersBox)

            info = label(getString(R.string.connecting), Ui.TEXT, 14f).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) }
            startBtn = button(getString(R.string.start_game), Ui.GOLD, big = true) { startGame() }
            startBtn.visibility = View.GONE

            advanced = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
            val toggle = label(getString(R.string.advanced_settings), Ui.MUTED, 13f).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(4))
                setOnClickListener { advanced.visibility = if (advanced.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
            }
            toggle.tag = "advToggle"
            advanced.addView(TextView(context).apply {
                text = getString(R.string.input_delay_info)
                setTextColor(Ui.MUTED); textSize = 13f
            })
            delaySpinner = Spinner(context).apply {
                adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item,
                    listOf(getString(R.string.delay_auto)) + (2..10).map { resources.getQuantityString(R.plurals.delay_frames, it, it, it * 17) })
            }
            advanced.addView(delaySpinner)
            addView(advanced)

            card {
                label(getString(R.string.link_help_title), android.graphics.Color.WHITE, 15f)
                label(getString(R.string.link_help_body), Ui.MUTED, 13f)
            }
        })
        Net.listener = this
        Net.connect(settings.server, code, create, intent.getStringExtra("name") ?: getString(R.string.default_hero_name), store.sha1)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        if (isFinishing && !starting) Net.close()
    }

    private fun shareCode() {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, getString(R.string.share_text, code)), getString(R.string.share_chooser)))
    }

    private fun copyCode() {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(getString(R.string.clip_label), code))
        Toast.makeText(this, R.string.code_copied, Toast.LENGTH_SHORT).show()
    }

    // ---- Room events ----

    override fun onRoster(players: List<RosterPlayer>, you: Int) {
        if (roster.isEmpty()) handler.post(pinger)
        roster = players
        this.you = you
        val host = you == 0
        startBtn.visibility = if (host) View.VISIBLE else View.GONE
        startBtn.isEnabled = players.size >= 2
        (advanced.parent as LinearLayout).findViewWithTag<View>("advToggle")?.visibility = if (host) View.VISIBLE else View.GONE
        if (!host) advanced.visibility = View.GONE
        val hostName = players.firstOrNull { it.slot == 0 }?.name ?: getString(R.string.the_host)
        info.text = when {
            host && players.size < 2 -> getString(R.string.lobby_host_waiting)
            host -> getString(R.string.lobby_host_ready)
            else -> getString(R.string.lobby_guest_waiting, hostName)
        }
        renderPlayers()
    }

    override fun onMessage(msg: JSONObject) {
        when (msg.optString("t")) {
            "lat" -> { latency[msg.optInt("from")] = msg.optInt("ms"); renderPlayers() }
            "start" -> beginSession(msg)
            else -> GameSession.current?.onRoomMessage(msg)
        }
    }

    override fun onClosed(reason: Txt) {
        if (leaving || isFinishing) return
        GameSession.current?.stop(reason)
        AlertDialog.Builder(this).setTitle(getString(R.string.room_title, code)).setMessage(reason.get(this)).setCancelable(false)
            .setPositiveButton(R.string.back) { _, _ -> finish() }.show()
    }

    private val dateFmt by lazy {
        val locale = ConfigurationCompat.getLocales(resources.configuration)[0] ?: Locale.getDefault()
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "dMMMHHmm"), locale)
    }

    private fun renderPlayers() {
        playersBox.removeAllViews()
        for (i in 0 until 4) {
            val p = roster.getOrNull(i)
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = Ui.Frame(context, fill = if (p != null) 0xE0123322.toInt() else 0x80081A10.toInt(),
                    edge = if (p != null) Ui.HERO[i] else 0x55EAC45C)
                setPadding(dp(14), dp(10), dp(14), dp(10))
            }
            rowView.addView(Ui.heroBadge(this, i, p != null), LinearLayout.LayoutParams(dp(40), dp(46)))
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
            texts.addView(TextView(this).apply {
                text = p?.name ?: getString(R.string.waiting_hero)
                textSize = 18f; typeface = Ui.serif(context)
                setTextColor(if (p != null) Ui.TEXT else 0x66F4EBD0)
            })
            if (p != null) {
                val ms = latency[p.slot]
                val saved = store.playerSavedAt(p.name)
                val bits = mutableListOf<String>()
                if (p.slot == 0) bits += getString(R.string.tag_host)
                if (p.slot == Net.mySlot) bits += getString(R.string.tag_you)
                if (ms != null && ms > 0) bits += "$ms ms"
                texts.addView(TextView(this).apply {
                    text = bits.joinToString(" · "); textSize = 12f; setTextColor(Ui.MUTED)
                })
                texts.addView(TextView(this).apply {
                    text = if (saved > 0) getString(R.string.saved_game, dateFmt.format(Date(saved))) else getString(R.string.new_game)
                    textSize = 12f; setTextColor(if (saved > 0) 0xFFE9D9A0.toInt() else 0xFF9BE08F.toInt())
                })
            }
            rowView.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            playersBox.addView(rowView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
    }

    /** Input delay that covers the worst one-way trip between two players, plus margin. */
    private fun autoDelay(): Int {
        val rtts = roster.map { latency[it.slot] ?: 80 }.sortedDescending()
        val worstPair = if (rtts.size >= 2) (rtts[0] + rtts[1]) / 2.0 else 40.0
        return (ceil(worstPair / 16.74).toInt() + 2).coerceIn(2, 10)
    }

    private fun startGame() {
        if (roster.size < 2) {
            info.text = getString(R.string.need_two_heroes); return
        }
        val delay = if (delaySpinner.selectedItemPosition == 0) autoDelay() else delaySpinner.selectedItemPosition + 1
        val saves = JSONArray()
        roster.forEachIndexed { seat, p ->
            saves.put(store.saveForPlayer(p.name, seat)?.let { Base64.encodeToString(it, Base64.NO_WRAP) } ?: "")
        }
        val msg = JSONObject().put("t", "start")
            .put("slots", JSONArray(roster.map { it.slot }))
            .put("names", JSONArray(roster.map { it.name }))
            .put("delay", delay).put("fsAssist", false).put("saves", saves)
        Net.send(msg)
        beginSession(msg)
    }

    private fun beginSession(msg: JSONObject) {
        if (starting) return
        val slots = msg.getJSONArray("slots").let { a -> (0 until a.length()).map { a.getInt(it) } }
        val me = slots.indexOf(Net.mySlot)
        if (me < 0) { info.text = getString(R.string.started_without_you); return }
        val names = msg.getJSONArray("names").let { a -> (0 until a.length()).map { a.getString(it) } }
        val savesArr = msg.getJSONArray("saves")
        val saves = (0 until savesArr.length()).map { i ->
            savesArr.getString(i).takeIf { it.isNotEmpty() }?.let { Base64.decode(it, Base64.NO_WRAP) }
        }
        starting = true
        val cfg = SessionConfig(
            players = slots.size, me = me, delay = msg.getInt("delay"), fsAssist = false,
            online = true, names = names, savesGz = saves, frameBlend = settings.frameBlend,
        )
        val session = GameSession(cfg, store)
        GameSession.current = session
        session.start() // boots now so "ready" flows even before the game screen is up
        startActivity(Intent(this, GameActivity::class.java))
        finish()
    }
}
