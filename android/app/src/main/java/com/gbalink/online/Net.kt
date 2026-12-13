package com.gbalink.online

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class RosterPlayer(val slot: Int, val name: String)

/** Room connection (one at a time, shared by the lobby and the game). */
object Net {
    const val PROTOCOL = 1

    interface Listener {
        fun onRoster(players: List<RosterPlayer>, you: Int) {}
        fun onMessage(msg: JSONObject) {}
        fun onClosed(reason: Txt) {}
    }

    /** Binary frames go straight to this handler on the socket thread (game inputs). */
    @Volatile var binaryHandler: ((ByteArray) -> Unit)? = null
    @Volatile var listener: Listener? = null
    @Volatile var mySlot = -1
        private set
    @Volatile var roster: List<RosterPlayer> = emptyList()
        private set
    @Volatile var serverRttMs = 0
        private set

    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .pingInterval(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
    private var ws: WebSocket? = null
    private var closedNotified = false
    private val pingSent = HashMap<Int, Long>()
    private var pingId = 0

    val connected get() = ws != null

    fun connect(server: String, code: String, create: Boolean, name: String, sha: String) {
        close()
        closedNotified = false
        val enc = { s: String -> URLEncoder.encode(s, "UTF-8") }
        val url = "$server/room/$code?v=$PROTOCOL&name=${enc(name)}&sha=$sha" + if (create) "&create=1" else ""
        val req = Request.Builder().url(url.replaceFirst("wss://", "https://").replaceFirst("ws://", "http://")).build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (webSocket !== ws) return
                val msg = try { JSONObject(text) } catch (e: Exception) { return }
                when (msg.optString("t")) {
                    "pong" -> {
                        val sent = synchronized(pingSent) { pingSent.remove(msg.optInt("id")) }
                        if (sent != null) serverRttMs = ((System.nanoTime() - sent) / 1_000_000).toInt()
                        return
                    }
                    "roster" -> {
                        val arr = msg.getJSONArray("players")
                        val list = (0 until arr.length()).map {
                            val o = arr.getJSONObject(it); RosterPlayer(o.getInt("slot"), o.getString("name"))
                        }
                        roster = list
                        mySlot = msg.getInt("you")
                        main.post { listener?.onRoster(list, mySlot) }
                        return
                    }
                    "error" -> {
                        val text = msg.optString("message")
                        notifyClosed(if (text.isBlank()) Txt.of(R.string.server_error) else Txt.serverError(text))
                        return
                    }
                }
                main.post { listener?.onMessage(msg) }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (webSocket !== ws) return
                binaryHandler?.invoke(bytes.toByteArray())
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket === ws) notifyClosed(Txt.of(R.string.connection_closed))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket === ws) notifyClosed(Txt.of(R.string.no_server, t.javaClass.simpleName))
            }
        })
    }

    private fun notifyClosed(reason: Txt) {
        if (closedNotified) return
        closedNotified = true
        ws = null
        main.post { listener?.onClosed(reason) }
    }

    fun ping() {
        val id = ++pingId
        synchronized(pingSent) { pingSent[id] = System.nanoTime() }
        send(JSONObject().put("t", "ping").put("id", id))
    }

    fun send(msg: JSONObject) {
        ws?.send(msg.toString())
    }

    fun send(bytes: ByteArray) {
        ws?.send(bytes.toByteString())
    }

    fun close() {
        closedNotified = true
        ws?.close(1000, "bye")
        ws = null
        roster = emptyList()
        mySlot = -1
        binaryHandler = null
    }
}
