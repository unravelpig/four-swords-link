package com.gbalink.online

import android.os.Handler
import android.os.Looper
import android.os.Process
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.locks.LockSupport

data class SessionConfig(
    val players: Int,          // 2-4 linked GBAs
    val me: Int,               // my player index (0-based)
    val delay: Int,            // input delay in frames (online)
    val fsAssist: Boolean,
    val online: Boolean,
    val names: List<String>,
    val savesGz: List<ByteArray?>, // battery save per seat (gzip), identical on every peer
    val frameBlend: Boolean = true,
)

/** Live input state written by the UI thread, read by the emulation thread. */
object Input {
    @Volatile var touch = 0
    val pads = ConcurrentHashMap<Int, Int>()          // deviceId -> GBA bits
    private val padPlayer = ConcurrentHashMap<Int, Int>() // local mode: deviceId -> player

    fun clear() {
        touch = 0; pads.clear(); padPlayer.clear()
    }

    /** Online: everything this device has drives my player. */
    fun mine(): Int {
        var k = touch
        for (v in pads.values) k = k or v
        return k
    }

    /** Local mode: player 0 = touch + first gamepad, then one gamepad per player. */
    fun local(players: Int): IntArray {
        val out = IntArray(4)
        out[0] = touch
        for ((dev, keys) in pads) {
            var p = padPlayer[dev]
            if (p == null && keys != 0) {
                val used = padPlayer.values.toSet()
                p = (0 until players).firstOrNull { it !in used } ?: 0
                padPlayer[dev] = p
            }
            if (p != null && p < players) out[p] = out[p] or keys
        }
        return out
    }
}

/**
 * Delay-based lockstep: every peer emulates all GBAs; only inputs travel.
 * At local frame f I publish my input for frames f+D and f+D+1 (one message per
 * two frames), and frame f only runs once every player's input for f is known.
 */
class GameSession(val cfg: SessionConfig, private val store: RomStore) {
    interface Ui {
        /** null = hide the status line. */
        fun onStatus(text: Txt?, warning: Boolean)
        fun onVideoSize(w: Int, h: Int)
        fun onEnded(reason: Txt)
    }

    @Volatile var ui: Ui? = null
    @Volatile var running = false
        private set
    @Volatile private var ended = false
    @Volatile private var goReceived = false
    private val readyFrom = HashSet<Int>()
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var thread: Thread? = null

    private val ring = AtomicLongArray(4 * RING).also { for (i in 0 until it.length()) it.set(i, -1) }
    private val remoteCrc = ConcurrentHashMap<Int, IntArray>()
    private val myCrc = ConcurrentHashMap<Int, Int>()
    @Volatile var frame = 0
        private set
    /** Average emulation time per frame (all GBAs), for the in-game info. */
    @Volatile var emuMs = 0f
        private set
    @Volatile var blend = cfg.frameBlend

    private fun put(p: Int, f: Int, keys: Int) = ring.set(p * RING + (f and (RING - 1)), (f.toLong() shl 16) or keys.toLong())
    private fun get(p: Int, f: Int): Int {
        val v = ring.get(p * RING + (f and (RING - 1)))
        return if (v >= 0 && (v ushr 16).toInt() == f) (v and 0xFFFF).toInt() else -1
    }

    // ---- Lifecycle ----

    /** Boot the emulator (all peers identically), then wait for "go". */
    fun start() {
        if (cfg.online) {
            Net.binaryHandler = ::onBinary
        }
        running = true
        thread = Thread({ runLoop() }, "emu").apply { start() }
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            while (running) Native.present(50)
        }, "render").start()
    }

    fun stop(reason: Txt = Txt.of(R.string.game_ended)) {
        if (!running) return
        running = false
        endReason = reason
    }

    private var endReason = Txt.of(R.string.game_ended)

    /** Lobby/game forward room messages here. */
    fun onRoomMessage(msg: JSONObject) {
        when (msg.optString("t")) {
            "ready" -> synchronized(readyFrom) {
                readyFrom.add(msg.optInt("idx"))
                maybeGo()
            }
            "go" -> goReceived = true
            "left" -> if (running) {
                val name = msg.optString("name")
                stop(if (name.isBlank()) Txt.of(R.string.player_left_unknown) else Txt.of(R.string.player_left, name))
            }
        }
    }

    private fun maybeGo() {
        // Host only: everyone (including me) booted -> go.
        if (cfg.me == 0 && readyFrom.size >= cfg.players && !goReceived) {
            Net.send(JSONObject().put("t", "go"))
            goReceived = true
        }
    }

    private fun onBinary(b: ByteArray) {
        if (b.isEmpty()) return
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        when (b[0].toInt()) {
            MSG_INPUT -> if (b.size >= 10) {
                val p = b[1].toInt(); val f = bb.getInt(2)
                if (p in 0 until cfg.players) {
                    put(p, f, bb.getShort(6).toInt() and 0xFFFF)
                    put(p, f + 1, bb.getShort(8).toInt() and 0xFFFF)
                }
            }
            MSG_CRC -> if (b.size >= 10) {
                val p = b[1].toInt(); val f = bb.getInt(2); val crc = bb.getInt(6)
                if (p in 0 until cfg.players) {
                    val arr = remoteCrc.getOrPut(f) { IntArray(4) }
                    arr[p] = crc
                    myCrc[f]?.let { if (it != crc) desync(p) else android.util.Log.i("gbalink", "sync ok f=$f p=$p") }
                }
            }
        }
    }

    private fun sendInput(f: Int, k1: Int, k2: Int) {
        val bb = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
        bb.put(MSG_INPUT.toByte()).put(cfg.me.toByte()).putInt(f).putShort(k1.toShort()).putShort(k2.toShort())
        Net.send(bb.array())
    }

    private fun sendCrc(f: Int, crc: Int) {
        val bb = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
        bb.put(MSG_CRC.toByte()).put(cfg.me.toByte()).putInt(f).putInt(crc)
        Net.send(bb.array())
    }

    @Volatile private var desynced = false
    private fun desync(p: Int) {
        if (desynced) return
        desynced = true
        status(Txt.of(R.string.desync, cfg.names.getOrElse(p) { "P${p + 1}" }), true)
    }

    private fun status(text: Txt?, warning: Boolean = false) = main.post { ui?.onStatus(text, warning) }

    // ---- Emulation thread ----

    private fun runLoop() = synchronized(Native) { runLoopLocked() }

    private fun runLoopLocked() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        var audio: AudioOut? = null
        try {
            status(Txt.plural(R.plurals.booting, cfg.players, cfg.players))
            if (!Native.load(store.readRom(), cfg.players, cfg.fsAssist)) {
                finish(Txt.of(R.string.rom_load_failed)); return
            }
            Native.setViewer(cfg.me, !cfg.online)
            for (seat in 0 until cfg.players) {
                cfg.savesGz.getOrNull(seat)?.let { Native.sramSet(seat, RomStore.gunzip(it)) }
            }
            Native.reset()
            for (f in 0 until cfg.delay + 1) for (p in 0 until cfg.players) put(p, f, 0)

            if (cfg.online) {
                Net.send(JSONObject().put("t", "ready").put("idx", cfg.me))
                synchronized(readyFrom) { readyFrom.add(cfg.me); maybeGo() }
                status(Txt.of(R.string.waiting_ready))
                val t0 = System.nanoTime()
                while (running && !goReceived) {
                    LockSupport.parkNanos(2_000_000)
                    if (System.nanoTime() - t0 > 30_000_000_000L) { finish(Txt.of(R.string.ready_timeout)); return }
                }
            }
            status(null)

            val keys = IntArray(4)
            val audioBuf = ShortArray(8192 * 2)
            var rate = 0
            var lastW = 0; var lastH = 0
            var next = System.nanoTime()
            var waitingSince = 0L
            var lastPing = 0L
            var emuAcc = 0L
            var f = 0
            while (running) {
                // 1. Publish my input ahead of time.
                if (cfg.online) {
                    if (f % 2 == 0) {
                        val k = Input.mine()
                        val target = f + cfg.delay + 1 // frames 0..delay are pre-filled
                        put(cfg.me, target, k); put(cfg.me, target + 1, k)
                        sendInput(target, k, k)
                    }
                } else {
                    val local = Input.local(cfg.players)
                    for (p in 0 until cfg.players) put(p, f, local[p])
                }

                // 2. Wait for everyone's input for this frame.
                var missing = -1
                for (p in 0 until cfg.players) {
                    val k = get(p, f)
                    if (k < 0) { missing = p; break }
                    keys[p] = k
                }
                if (missing >= 0) {
                    val now = System.nanoTime()
                    if (waitingSince == 0L) waitingSince = now
                    if (now - waitingSince > 400_000_000L) status(Txt.of(R.string.waiting_for, cfg.names.getOrElse(missing) { "P${missing + 1}" }), true)
                    if (now - waitingSince > 20_000_000_000L) { stop(cfg.names.getOrNull(missing)?.let { Txt.of(R.string.conn_lost_with, it) } ?: Txt.of(R.string.conn_lost_unknown)); break }
                    LockSupport.parkNanos(500_000)
                    continue
                }
                if (waitingSince != 0L) {
                    if (System.nanoTime() - waitingSince > 400_000_000L && !desynced) status(null)
                    waitingSince = 0L
                }

                // 3. Emulate, show, play.
                val t0 = System.nanoTime()
                val produced = Native.runFrame(keys)
                emuAcc += System.nanoTime() - t0
                if (f % 60 == 59) { emuMs = emuAcc / 60f / 1e6f; emuAcc = 0 }
                Native.capture(blend)
                if (f % 30 == 0) {
                    val sz = Native.videoSize()
                    if (sz[0] != lastW || sz[1] != lastH) {
                        lastW = sz[0]; lastH = sz[1]
                        main.post { ui?.onVideoSize(lastW, lastH) }
                    }
                    val r = Native.sampleRate()
                    if (r != rate) {
                        audio?.release(); rate = r; audio = if (r > 0) AudioOut(r) else null
                    }
                }
                if (produced > 0 && audio != null) {
                    val n = Native.audio(audioBuf)
                    audio.push(audioBuf, n)
                }

                // 4. Desync check + periodic saves.
                if (cfg.online && f % CRC_EVERY == CRC_EVERY / 2) {
                    val crc = Native.stateCrc()
                    myCrc[f] = crc
                    sendCrc(f, crc)
                    remoteCrc[f]?.let { arr -> for (p in 0 until cfg.players) if (p != cfg.me && arr[p] != 0) { if (arr[p] != crc) desync(p) else android.util.Log.i("gbalink", "sync ok f=$f p=$p") } }
                    myCrc.keys.removeAll { it < f - CRC_EVERY * 8 }
                    remoteCrc.keys.removeAll { it < f - CRC_EVERY * 8 }
                }
                if (f % SAVE_EVERY == SAVE_EVERY - 1) persistSaves()
                if (cfg.online && System.nanoTime() - lastPing > 2_000_000_000L) {
                    lastPing = System.nanoTime(); Net.ping()
                }

                frame = ++f

                // 5. Pace to 59.73 fps; catch up quickly after a stall.
                next += FRAME_NS
                val now = System.nanoTime()
                if (next > now) LockSupport.parkNanos(next - now)
                else if (now - next > 150_000_000L) next = now
            }
            persistSaves()
            finish(endReason)
        } catch (t: Throwable) {
            finish(Txt.of(R.string.error_with, t.message ?: t.javaClass.simpleName))
        } finally {
            audio?.release()
            Native.unload()
        }
    }

    private fun persistSaves() {
        val copies = (0 until cfg.players).map { Native.sramGet(it) }
        val names = cfg.names
        io.execute { copies.forEachIndexed { seat, raw -> if (raw != null) store.storePlayer(names[seat], raw) } }
    }

    private fun finish(reason: Txt) {
        if (ended) return
        ended = true
        running = false
        if (cfg.online) Net.binaryHandler = null
        main.post { ui?.onEnded(reason) }
    }

    companion object {
        const val RING = 512
        const val MSG_INPUT = 1
        const val MSG_CRC = 3
        const val CRC_EVERY = 240
        const val SAVE_EVERY = 3600
        const val FRAME_NS = 1_000_000_000L * 280896L / 16777216L

        /** The session the lobby created and the game screen drives. */
        @Volatile var current: GameSession? = null
    }
}
