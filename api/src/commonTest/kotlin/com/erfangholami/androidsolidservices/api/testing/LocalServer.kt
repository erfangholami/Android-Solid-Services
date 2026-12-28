package com.erfangholami.androidsolidservices.api.testing

import com.erfangholami.androidsolidservices.api.sharing.implementation.sha1
import com.erfangholami.androidsolidservices.shared.concurrent.Lock
import com.erfangholami.androidsolidservices.shared.concurrent.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlin.io.encoding.Base64

/**
 * A web server on this device for the tests of both platforms.
 *
 * It answers with [answer]. Without this function, it gives the answers of [enqueue] in their order, and it
 * waits while there is none. After a [Reply.content] or a [Reply.webSocket], it closes the connection.
 */
internal class LocalServer(private val answer: ((Request) -> Reply)? = null) : AutoCloseable {

    class Request(
        val method: String,
        val path: String,
        val headers: List<Pair<String, String>>,
        val body: ByteArray,
    ) {
        val text: String get() = body.decodeToString()

        fun header(name: String): String? = headers.lastOrNull { it.first.equals(name, ignoreCase = true) }?.second
    }

    class Reply(
        val status: Int = 200,
        val headers: List<Pair<String, String>> = emptyList(),
        val body: ByteArray = ByteArray(0),
        val webSocket: (suspend WebSocketPeer.() -> Unit)? = null,
        val content: (suspend Connection.() -> Unit)? = null,
    )

    private val port = ServerPort()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Lock()
    private val replies = Channel<Reply>(Channel.UNLIMITED)
    private val received = ArrayList<Request>()
    private val connections = ArrayList<Connection>()
    private var taken = 0

    val address: String = "http://127.0.0.1:${port.number}"

    val requestCount: Int get() = lock.withLock { received.size }

    init {
        scope.launch {
            while (true) {
                val connection = port.accept() ?: break
                lock.withLock { connections += connection }
                launch { connection.serve() }
            }
        }
    }

    fun url(path: String): String = address + path

    fun enqueue(reply: Reply) {
        replies.trySend(reply)
    }

    fun enqueue(status: Int, vararg headers: Pair<String, String>, body: String = "") {
        enqueue(Reply(status, headers.toList(), body.encodeToByteArray()))
    }

    fun takeRequest(): Request = lock.withLock { received[taken++] }

    override fun close() {
        port.close()
        lock.withLock { connections.forEach { it.close() } }
        scope.cancel()
    }

    private suspend fun Connection.serve() {
        try {
            do {
                val request = readRequest()
                val isOpen = request != null && answer(request)
            } while (isOpen)
        } finally {
            close()
        }
    }

    private suspend fun Connection.answer(request: Request): Boolean {
        lock.withLock { received += request }
        val reply = answer?.invoke(request) ?: replies.receive()
        if (reply.webSocket != null) {
            acceptWebSocket(request)
            reply.webSocket.invoke(WebSocketPeer(this))
            return false
        }
        write(reply.head(request.method != "HEAD"))
        if (request.method != "HEAD") write(reply.body)
        reply.content?.invoke(this)
        return reply.content == null
    }

    private fun Reply.head(hasContent: Boolean): ByteArray = buildString {
        append("HTTP/1.1 $status Test\r\n")
        headers.forEach { (name, value) -> append("$name: $value\r\n") }
        val saysLength = headers.any { it.first.equals("Content-Length", ignoreCase = true) }
        val needsLength = hasContent && status !in STATUS_WITHOUT_CONTENT
        if (needsLength && !saysLength) append("Content-Length: ${body.size}\r\n")
        append("\r\n")
    }.encodeToByteArray()

    private fun Connection.acceptWebSocket(request: Request) {
        val key = request.header("Sec-WebSocket-Key").orEmpty() + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        write(
            (
                "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: ${Base64.encode(sha1(key.encodeToByteArray()))}\r\n\r\n"
                ).encodeToByteArray(),
        )
    }

    private fun Connection.readRequest(): Request? {
        val (method, path) = readLine()?.split(' ') ?: return null
        val headers = ArrayList<Pair<String, String>>()
        while (true) {
            val line = readLine().orEmpty().ifEmpty { break }
            headers += line.substringBefore(':') to line.substringAfter(':').trim()
        }
        val request = Request(method, path, headers, ByteArray(0))
        val body = when {
            request.header("Transfer-Encoding").equals("chunked", ignoreCase = true) -> readChunks() ?: return null
            else -> readBytes(request.header("Content-Length")?.toInt() ?: 0)
        }
        return Request(method, path, headers, body)
    }

    /** Returns `null` when the client closes the connection before the end of the content. */
    private fun Connection.readChunks(): ByteArray? {
        var all = ByteArray(0)
        while (true) {
            val size = readLine()?.substringBefore(';')?.toIntOrNull(16) ?: return null
            val chunk = readBytes(size)
            readLine()
            if (chunk.isEmpty()) return all
            all += chunk
        }
    }

    private fun Connection.readLine(): String? {
        val line = ArrayList<Byte>()
        while (true) {
            val byte = read()
            if (byte == -1) return null
            if (byte == '\n'.code) return line.toByteArray().decodeToString().trimEnd('\r')
            line += byte.toByte()
        }
    }

    private companion object {
        val STATUS_WITHOUT_CONTENT = setOf(204, 304)
    }
}

/** The side of the server of an open WebSocket. */
internal class WebSocketPeer(private val connection: Connection) {

    class Frame(val opcode: Int, val content: ByteArray)

    fun send(text: String): Unit = write(TEXT, text.encodeToByteArray())

    fun answerPing(ping: Frame): Unit = write(PONG, ping.content)

    fun sendClose(code: Int): Unit = write(CLOSE, byteArrayOf((code shr 8).toByte(), code.toByte()))

    /** Waits for the next frame of the client. Returns `null` when the connection is closed. */
    fun receive(): Frame? {
        val opcode = connection.read().takeIf { it != -1 } ?: return null
        val size = when (val short = connection.read() and 0x7F) {
            126 -> (connection.read() shl 8) or connection.read()
            else -> short
        }
        val mask = connection.readBytes(4)
        val content = connection.readBytes(size)
        return Frame(opcode and 0x0F, ByteArray(size) { (content[it].toInt() xor mask[it % 4].toInt()).toByte() })
    }

    private fun write(opcode: Int, content: ByteArray) {
        val head = if (content.size < 126) {
            byteArrayOf((0x80 or opcode).toByte(), content.size.toByte())
        } else {
            byteArrayOf((0x80 or opcode).toByte(), 126, (content.size shr 8).toByte(), content.size.toByte())
        }
        connection.write(head + content)
    }

    companion object {
        const val TEXT = 1
        const val CLOSE = 8
        const val PING = 9
        const val PONG = 10
    }
}

private fun Connection.readBytes(size: Int): ByteArray = ByteArray(size) { read().toByte() }
