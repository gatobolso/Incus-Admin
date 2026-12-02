package com.piciado.incus_admin.core.network

import android.content.Context
import android.util.Base64
import android.util.Log
import com.piciado.incus_admin.core.model.ServerProfile
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class LocalAssetWsProxy(
    private val context: Context,
    private val apiClient: IncusApiClient,
    private val server: ServerProfile,
    private val operationId: String,
    private val dataSecret: String,
    private val onUpstreamOpened: () -> Unit = {},
    private val onUpstreamClosed: (String?) -> Unit = {},
    private val onUpstreamError: (String) -> Unit = {}
) {
    private val token: String = UUID.randomUUID().toString().replace("-", "")
    private val running = AtomicBoolean(false)
    private val executor: ExecutorService = Executors.newCachedThreadPool()
    private val activeBridges = CopyOnWriteArrayList<WsBridge>()

    private var serverSocket: ServerSocket? = null
    var port: Int = 0
        private set

    fun start(): Int {
        if (running.getAndSet(true)) return port
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        val ss = ServerSocket(0, 32, loopback)
        serverSocket = ss
        port = ss.localPort

        executor.submit {
            while (running.get() && !ss.isClosed) {
                try {
                    val clientSocket = ss.accept()
                    executor.submit { handleClient(clientSocket) }
                } catch (t: Throwable) {
                    if (running.get()) {
                        Log.w(TAG, "Accept loop error: ${t.message}")
                    }
                    break
                }
            }
        }
        return port
    }

    fun buildPageUrl(assetRelativePath: String): String {
        val cleanAsset = assetRelativePath.trimStart('/')
        return "http://127.0.0.1:$port/$token/assets/$cleanAsset?ws=" +
            "ws%3A%2F%2F127.0.0.1%3A$port%2F$token%2Fws"
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        runCatching { serverSocket?.close() }
        serverSocket = null
        activeBridges.forEach { it.closeAll() }
        activeBridges.clear()
        executor.shutdownNow()
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val headerBytes = readHttpHeader(input)
            if (headerBytes == null) {
                socket.close()
                return
            }
            val headerText = headerBytes.toString(Charsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull().orEmpty()
            val parts = requestLine.split(' ')
            if (parts.size < 2) {
                sendHttpError(output, 400, "Bad Request")
                socket.close()
                return
            }

            val rawTarget = parts[1]
            val pathOnly = rawTarget.substringBefore('?')
            val headers = mutableMapOf<String, String>()
            lines.drop(1).forEach { line ->
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val k = line.substring(0, idx).trim().lowercase()
                    val v = line.substring(idx + 1).trim()
                    headers[k] = v
                }
            }

            val prefix = "/$token/"
            if (!pathOnly.startsWith(prefix)) {
                sendHttpError(output, 403, "Forbidden")
                socket.close()
                return
            }
            val subPath = pathOnly.removePrefix(prefix)

            if (subPath == "ws") {
                val wsKey = headers["sec-websocket-key"]
                if (wsKey.isNullOrBlank()) {
                    sendHttpError(output, 400, "Missing Sec-WebSocket-Key")
                    socket.close()
                    return
                }
                handleWebSocketUpgrade(socket, input, output, wsKey, headers["sec-websocket-protocol"])
            } else if (subPath.startsWith("assets/")) {
                val assetRel = URLDecoder.decode(subPath.removePrefix("assets/"), "UTF-8")
                serveAsset(output, assetRel)
                socket.close()
            } else {
                sendHttpError(output, 404, "Not Found")
                socket.close()
            }
        } catch (t: Throwable) {
            Log.d(TAG, "Client handler finished: ${t.message}")
            runCatching { socket.close() }
        }
    }

    private fun serveAsset(output: OutputStream, relativePath: String) {
        val clean = relativePath.trimStart('/')
        if (clean.isEmpty() || clean.contains("..")) {
            sendHttpError(output, 403, "Forbidden")
            return
        }
        val bytes = runCatching {
            context.assets.open(clean).use { it.readBytes() }
        }.getOrNull()

        if (bytes == null) {
            sendHttpError(output, 404, "Not Found")
            return
        }

        val mime = guessMimeType(clean)
        val headers = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: $mime\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(headers.toByteArray(Charsets.ISO_8859_1))
        output.write(bytes)
        output.flush()
    }

    private fun handleWebSocketUpgrade(
        socket: Socket,
        input: BufferedInputStream,
        output: OutputStream,
        wsKey: String,
        requestedProtocol: String?
    ) {
        val acceptSeed = "${wsKey.trim()}258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        val sha1 = MessageDigest.getInstance("SHA-1").digest(acceptSeed.toByteArray(Charsets.ISO_8859_1))
        val acceptValue = Base64.encodeToString(sha1, Base64.NO_WRAP)

        val responseHeaders = buildString {
            append("HTTP/1.1 101 Switching Protocols\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Accept: $acceptValue\r\n")
            val protocols = requestedProtocol
                ?.split(',')
                ?.map { it.trim() }
                .orEmpty()
            if (protocols.any { it.equals("binary", ignoreCase = true) }) {
                append("Sec-WebSocket-Protocol: binary\r\n")
            }
            append("\r\n")
        }
        output.write(responseHeaders.toByteArray(Charsets.ISO_8859_1))
        output.flush()

        val bridge = WsBridge(socket, output)
        activeBridges.add(bridge)

        val remoteWs = apiClient.openOperationWebSocket(
            server = server,
            operationId = operationId,
            secret = dataSecret,
            listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    bridge.markRemoteOpen(webSocket)
                    onUpstreamOpened()
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    bridge.sendLocalFrame(opcode = 0x2, payload = bytes.toByteArray())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    bridge.sendLocalFrame(opcode = 0x1, payload = text.toByteArray(Charsets.UTF_8))
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    bridge.closeLocal()
                    onUpstreamClosed(reason.takeIf { it.isNotBlank() })
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    bridge.closeLocal()
                    onUpstreamClosed(reason.takeIf { it.isNotBlank() })
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val msg = t.localizedMessage ?: "Error en WebSocket de Incus"
                    Log.w(TAG, "Upstream WS failure: $msg")
                    bridge.closeLocal()
                    onUpstreamError(msg)
                }
            }
        )
        bridge.attachRemote(remoteWs)

        try {
            val dataIn = DataInputStream(input)
            var fragmentedOpcode = -1
            val fragmentBuffer = ByteArrayOutputStream()

            while (running.get() && !socket.isClosed) {
                val b0 = try {
                    dataIn.readUnsignedByte()
                } catch (_: EOFException) {
                    break
                }
                val b1 = dataIn.readUnsignedByte()
                val fin = (b0 and 0x80) != 0
                val opcode = b0 and 0x0F
                val masked = (b1 and 0x80) != 0
                var payloadLen = (b1 and 0x7F).toLong()

                if (payloadLen == 126L) {
                    payloadLen = dataIn.readUnsignedShort().toLong()
                } else if (payloadLen == 127L) {
                    payloadLen = dataIn.readLong()
                }

                if (payloadLen < 0 || payloadLen > MAX_FRAME_BYTES) {
                    break
                }

                val maskKey = if (masked) ByteArray(4).also { dataIn.readFully(it) } else null
                val payload = ByteArray(payloadLen.toInt())
                if (payload.isNotEmpty()) {
                    dataIn.readFully(payload)
                    if (maskKey != null) {
                        for (i in payload.indices) {
                            payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
                        }
                    }
                }

                when (opcode) {
                    0x8 -> { // Close
                        bridge.sendLocalFrame(0x8, ByteArray(0))
                        break
                    }
                    0x9 -> { // Ping -> Pong
                        bridge.sendLocalFrame(0xA, payload)
                    }
                    0xA -> { // Pong
                        // Ignore
                    }
                    0x0 -> { // Continuation
                        if (fragmentedOpcode != -1) {
                            fragmentBuffer.write(payload)
                            if (fin) {
                                val full = fragmentBuffer.toByteArray()
                                fragmentBuffer.reset()
                                fragmentedOpcode = -1
                                bridge.forwardToRemote(full)
                            }
                        }
                    }
                    0x1, 0x2 -> { // Text or Binary
                        if (fin) {
                            bridge.forwardToRemote(payload)
                        } else {
                            fragmentedOpcode = opcode
                            fragmentBuffer.reset()
                            fragmentBuffer.write(payload)
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.d(TAG, "Local WS read loop ended: ${t.message}")
        } finally {
            bridge.closeAll()
            activeBridges.remove(bridge)
        }
    }

    private class WsBridge(
        private val localSocket: Socket,
        private val localOut: OutputStream
    ) {
        private val writeLock = Any()
        private val pendingOutbound = ArrayList<ByteArray>()
        private val closed = AtomicBoolean(false)

        @Volatile
        private var remoteWs: WebSocket? = null

        @Volatile
        private var remoteOpen = false

        fun attachRemote(ws: WebSocket) {
            synchronized(pendingOutbound) {
                remoteWs = ws
            }
        }

        fun markRemoteOpen(ws: WebSocket) {
            val buffered: List<ByteArray>
            synchronized(pendingOutbound) {
                remoteWs = ws
                remoteOpen = true
                buffered = pendingOutbound.toList()
                pendingOutbound.clear()
            }
            buffered.forEach { bytes ->
                ws.send(ByteString.of(*bytes))
            }
        }

        fun forwardToRemote(bytes: ByteArray) {
            if (closed.get()) return
            val ws: WebSocket?
            synchronized(pendingOutbound) {
                if (!remoteOpen || remoteWs == null) {
                    pendingOutbound.add(bytes)
                    return
                }
                ws = remoteWs
            }
            ws?.send(ByteString.of(*bytes))
        }

        fun sendLocalFrame(opcode: Int, payload: ByteArray) {
            if (closed.get() || localSocket.isClosed) return
            synchronized(writeLock) {
                if (closed.get() || localSocket.isClosed) return
                runCatching {
                    val len = payload.size
                    localOut.write(0x80 or (opcode and 0x0F))
                    when {
                        len <= 125 -> {
                            localOut.write(len)
                        }
                        len <= 65535 -> {
                            localOut.write(126)
                            localOut.write((len shr 8) and 0xFF)
                            localOut.write(len and 0xFF)
                        }
                        else -> {
                            localOut.write(127)
                            val l = len.toLong()
                            for (shift in 56 downTo 0 step 8) {
                                localOut.write(((l ushr shift) and 0xFF).toInt())
                            }
                        }
                    }
                    if (len > 0) {
                        localOut.write(payload)
                    }
                    localOut.flush()
                }
            }
        }

        fun closeLocal() {
            if (closed.getAndSet(true)) return
            runCatching { localSocket.close() }
        }

        fun closeAll() {
            closeLocal()
            runCatching { remoteWs?.close(1000, "Closed") }
        }
    }

    private fun readHttpHeader(input: BufferedInputStream): ByteArray? {
        val baos = ByteArrayOutputStream()
        var state = 0
        while (baos.size() < 16384) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) return baos.toByteArray() else if (b == '\r'.code) 1 else 0
                else -> 0
            }
        }
        return null
    }

    private fun sendHttpError(output: OutputStream, code: Int, message: String) {
        val body = "$code $message".toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $code $message\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        output.write(headers.toByteArray(Charsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }

    private fun guessMimeType(path: String): String {
        val lower = path.lowercase()
        return when {
            lower.endsWith(".html") -> "text/html; charset=utf-8"
            lower.endsWith(".js") || lower.endsWith(".mjs") -> "application/javascript; charset=utf-8"
            lower.endsWith(".css") -> "text/css; charset=utf-8"
            lower.endsWith(".json") -> "application/json; charset=utf-8"
            lower.endsWith(".svg") -> "image/svg+xml"
            lower.endsWith(".png") -> "image/png"
            else -> "application/octet-stream"
        }
    }

    companion object {
        private const val TAG = "LocalAssetWsProxy"
        private const val MAX_FRAME_BYTES = 16L * 1024L * 1024L
    }
}
