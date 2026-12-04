package com.spongycode.jamwave.playback

import android.os.SystemClock
import com.spongycode.jamwave.data.OkHttpDownloader
import com.spongycode.jamwave.data.OutgoingClockReport
import com.spongycode.jamwave.data.OutgoingPing
import com.spongycode.jamwave.data.PongDto
import com.spongycode.jamwave.data.ReactionDto
import com.spongycode.jamwave.data.RoomStateDto
import com.spongycode.jamwave.data.SeekingStatusDto
import com.spongycode.jamwave.data.protocolJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
}

interface RoomSocketListener {
    fun onConnectionChanged(state: ConnectionState, errorMessage: String? = null)
    fun onRoomState(state: RoomStateDto)
    fun onSeekingStatus(status: SeekingStatusDto)
    fun onReaction(reaction: ReactionDto)
    fun onClockUpdated(bestRttMs: Long, offsetMs: Long)
    fun onRoomRejected(message: String)
}

/**
 * Resilient WebSocket transport handling automatic reconnection and SNTP ping bursts.
 *
 * Every [RoomSocketListener] callback is delivered on the main thread, in the order it was
 * raised (OkHttp's reader thread and the reconnect/ping coroutines never call it directly).
 */
class RoomWebSocketClient(
    private val clockSync: ClockSyncTracker,
    private val listener: RoomSocketListener,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Non-immediate main dispatcher: always posts, so callbacks keep FIFO order. */
    private val callbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var activeSession: SessionTarget? = null

    @Volatile
    private var manualClose = false

    private fun notifyListener(block: RoomSocketListener.() -> Unit) {
        callbackScope.launch { listener.block() }
    }

    /** Like [notifyListener], but dropped if [socket] is no longer the active one by delivery time. */
    private fun notifyIfCurrent(socket: WebSocket, block: RoomSocketListener.() -> Unit) {
        callbackScope.launch {
            if (webSocket === socket) listener.block()
        }
    }

    private var pingJob: Job? = null
    private var reconnectJob: Job? = null
    private var reconnectAttempt = 0

    private data class SessionTarget(
        val baseUrl: String,
        val roomCode: String,
        val clientId: String,
        val displayName: String,
        val createRoom: Boolean,
    )

    fun connect(
        serverBaseUrl: String,
        roomCode: String,
        clientId: String,
        displayName: String,
        createRoom: Boolean = false,
    ) {
        disconnect(notifyListener = false)
        manualClose = false
        reconnectAttempt = 0
        clockSync.reset()

        val target = SessionTarget(
            baseUrl = normalizeWsBaseUrl(serverBaseUrl),
            roomCode = roomCode.trim().uppercase(),
            clientId = clientId,
            displayName = displayName.trim(),
            createRoom = createRoom,
        )
        activeSession = target
        openSocket(target)
    }

    fun updateDisplayName(newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        activeSession = activeSession?.copy(displayName = clean)
    }

    fun disconnect(notifyListener: Boolean = true) {
        manualClose = true
        activeSession = null
        pingJob?.cancel()
        reconnectJob?.cancel()
        webSocket?.close(1000, "User left room")
        webSocket = null
        if (notifyListener) {
            notifyListener { onConnectionChanged(ConnectionState.DISCONNECTED) }
        }
    }

    fun sendJson(encoded: String): Boolean {
        return webSocket?.send(encoded) ?: false
    }

    inline fun <reified T> send(payload: T): Boolean {
        val text = protocolJson.encodeToString(payload)
        return sendJson(text)
    }

    private fun openSocket(target: SessionTarget) {
        notifyListener { onConnectionChanged(ConnectionState.CONNECTING) }
        val encodedName = URLEncoder.encode(target.displayName, "UTF-8")
        val encodedId = URLEncoder.encode(target.clientId, "UTF-8")
        val url = "${target.baseUrl}/ws/${target.roomCode}?clientId=$encodedId&name=$encodedName&create=${target.createRoom}"

        val request = Request.Builder().url(url).build()
        webSocket = OkHttpDownloader.sharedHttpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (this@RoomWebSocketClient.webSocket !== webSocket) return
                    reconnectAttempt = 0
                    notifyIfCurrent(webSocket) { onConnectionChanged(ConnectionState.CONNECTED) }
                    startPingLoop()
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val t4 = SystemClock.elapsedRealtime()
                    if (this@RoomWebSocketClient.webSocket !== webSocket) return
                    handleIncomingMessage(webSocket, text, t4)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    // The server closed the socket (e.g. a restart). Answer the close so OkHttp
                    // completes the handshake and calls onClosed, which reconnects unless the user
                    // left on purpose. Without this the app waited forever on a dead socket.
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    // Reached after our own close (disconnect) or after answering a server close in
                    // onClosing; room rejections arrive as ROOM_ERROR before the server closes.
                    handleSocketEnd(webSocket, null)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    handleSocketEnd(webSocket, t.message ?: "Connection failed")
                }
            },
        )
    }

    private fun handleIncomingMessage(socket: WebSocket, text: String, t4: Long) {
        try {
            val obj = protocolJson.parseToJsonElement(text).jsonObject
            when (obj["type"]?.jsonPrimitive?.content) {
                "PONG" -> {
                    val pong = protocolJson.decodeFromString<PongDto>(text)
                    clockSync.recordPong(pong.t1, pong.t2, pong.t3, t4)
                    val bestRttMs = clockSync.bestRttMs
                    val offsetMs = clockSync.clockOffsetMs
                    notifyIfCurrent(socket) { onClockUpdated(bestRttMs, offsetMs) }
                    send(OutgoingClockReport(rttMs = clockSync.bestRttMs.toInt()))
                }
                "ROOM_STATE" -> {
                    if (activeSession?.createRoom == true) {
                        activeSession = activeSession?.copy(createRoom = false)
                    }
                    val state = protocolJson.decodeFromString<RoomStateDto>(text)
                    notifyIfCurrent(socket) { onRoomState(state) }
                }
                "ROOM_ERROR" -> {
                    val msg = obj["message"]?.jsonPrimitive?.content ?: "Room does not exist or has expired"
                    disconnect(notifyListener = true)
                    notifyListener { onRoomRejected(msg) }
                }
                "SEEKING_STATUS" -> {
                    val status = protocolJson.decodeFromString<SeekingStatusDto>(text)
                    notifyIfCurrent(socket) { onSeekingStatus(status) }
                }
                "REACTION" -> {
                    val reaction = protocolJson.decodeFromString<ReactionDto>(text)
                    notifyIfCurrent(socket) { onReaction(reaction) }
                }
            }
        } catch (_: Exception) {
            // Ignore malformed transient frames without crashing the socket loop.
        }
    }

    private fun handleSocketEnd(closedSocket: WebSocket, error: String?) {
        if (webSocket !== closedSocket) return
        pingJob?.cancel()
        webSocket = null

        val target = activeSession
        if (manualClose || target == null) {
            notifyListener { onConnectionChanged(ConnectionState.DISCONNECTED, error) }
            return
        }

        notifyListener { onConnectionChanged(ConnectionState.DISCONNECTED, error ?: "Reconnecting...") }
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            val backoffMs = (1000L shl reconnectAttempt.coerceAtMost(4)).coerceAtMost(15_000L)
            reconnectAttempt++
            delay(backoffMs)
            val latestTarget = activeSession
            if (!manualClose &&
                latestTarget != null &&
                latestTarget.baseUrl == target.baseUrl &&
                latestTarget.roomCode == target.roomCode &&
                latestTarget.clientId == target.clientId
            ) {
                openSocket(latestTarget)
            }
        }
    }

    private fun startPingLoop() {
        pingJob?.cancel()
        pingJob = scope.launch {
            // Initial 6-ping burst builds a tight lowest-RTT baseline within ~1 second.
            repeat(6) {
                if (!isActive) return@launch
                send(OutgoingPing(t1 = SystemClock.elapsedRealtime()))
                delay(140L)
            }
            while (isActive) {
                delay(15_000L)
                send(OutgoingPing(t1 = SystemClock.elapsedRealtime()))
            }
        }
    }

    companion object {
        fun normalizeWsBaseUrl(input: String): String {
            val trimmed = input.trim().trimEnd('/')
            return when {
                trimmed.startsWith("https://", ignoreCase = true) ->
                    "wss://" + trimmed.removePrefix("https://")
                trimmed.startsWith("http://", ignoreCase = true) ->
                    "ws://" + trimmed.removePrefix("http://")
                trimmed.startsWith("wss://", ignoreCase = true) ||
                    trimmed.startsWith("ws://", ignoreCase = true) -> trimmed
                else -> "ws://$trimmed"
            }
        }
    }
}
