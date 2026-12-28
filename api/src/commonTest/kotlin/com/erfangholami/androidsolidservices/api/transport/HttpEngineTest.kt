package com.erfangholami.androidsolidservices.api.transport

import com.erfangholami.androidsolidservices.api.testing.LocalServer
import com.erfangholami.androidsolidservices.api.testing.LocalServer.Reply
import com.erfangholami.androidsolidservices.api.testing.WebSocketPeer
import com.erfangholami.androidsolidservices.shared.io.IOException
import com.erfangholami.androidsolidservices.shared.io.InputStream
import com.erfangholami.androidsolidservices.shared.io.asInputStream
import com.erfangholami.androidsolidservices.shared.io.readBytes
import com.erfangholami.androidsolidservices.shared.result.SolidError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** The contract of an [HttpEngine]. It runs with the engine of each platform. */
class HttpEngineTest {

    private val server = LocalServer()
    private val engine = createHttpEngine()

    private class BrokenStream(private var good: Int) : InputStream() {
        override fun read(): Int = if (good-- > 0) 1 else throw IOException("The file is not there any more.")
    }

    @AfterTest
    fun tearDown() = server.close()

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(20.seconds) { block() } }

    private suspend fun get(path: String = "/"): SolidRawResponse = engine.execute(HttpRequest("GET", server.url(path)))

    private suspend fun open(): HttpStream = engine.open(HttpRequest("GET", server.url("/")))

    private suspend fun HttpStream.text(): String = use { withContext(Dispatchers.IO) { content.readBytes() }.decodeToString() }

    @Test
    fun `a request arrives as it was made`() = test {
        val bytes = ByteArray(300) { it.toByte() }
        server.enqueue(201)

        engine.execute(
            HttpRequest(
                method = "PUT",
                url = server.url("/caf%C3%A9/a%20b%2Fc;d='1'?q=%20x&y=1+2"),
                headers = listOf("Content-Type" to "application/octet-stream", "Authorization" to "DPoP token", "DPoP" to "proof"),
                body = HttpBody.Bytes(bytes),
            ),
        )

        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/caf%C3%A9/a%20b%2Fc;d='1'?q=%20x&y=1+2", request.path)
        assertEquals("application/octet-stream", request.header("Content-Type"))
        assertEquals("DPoP token", request.header("Authorization"))
        assertEquals("proof", request.header("DPoP"))
        assertContentEquals(bytes, request.body)
    }

    @Test
    fun `each method of the protocol arrives`() = test {
        val methods = listOf("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE")
        methods.forEach { method ->
            server.enqueue(204)
            val body = if (method.startsWith("P")) HttpBody.Bytes(ByteArray(0)) else null
            assertEquals(204, engine.execute(HttpRequest(method, server.url("/"), body = body)).statusCode)
        }

        val requests = methods.map { server.takeRequest() }
        assertEquals(methods, requests.map { it.method })
        assertEquals(listOf("0", "0", "0"), requests.filter { it.method.startsWith("P") }.map { it.header("Content-Length") })
    }

    @Test
    fun `the answer has the status and the headers and the content`() = test {
        val bytes = ByteArray(100_000) { it.toByte() }
        server.enqueue(Reply(418, listOf("Content-Type" to "image/png", "X-Solid" to "yes"), bytes))

        val answer = get("/tea?with=milk")

        assertEquals(418, answer.statusCode)
        assertEquals("image/png", answer.headers["content-type"])
        assertEquals("yes", answer.headers["X-SOLID"])
        assertContentEquals(bytes, answer.bodyBytes)
        assertEquals(server.url("/tea?with=milk"), answer.uri)
    }

    @Test
    fun `an answer without a content does not wait for one`() = test {
        val length = "Content-Length" to "1229"
        server.enqueue(Reply(200, listOf(length)))
        server.enqueue(Reply(304, listOf(length, "ETag" to "\"1\"")))

        val head = engine.execute(HttpRequest("HEAD", server.url("/")))
        val notModified = engine.execute(HttpRequest("GET", server.url("/"), listOf("If-None-Match" to "\"1\"")))

        assertEquals("1229", head.headers["Content-Length"])
        assertEquals(304, notModified.statusCode)
        assertEquals("\"1\"", notModified.headers["ETag"])
        assertEquals(0, head.bodyBytes.size + notModified.bodyBytes.size)
    }

    @Test
    fun `a redirect is an answer`() = test {
        server.enqueue(302, "Location" to "/other")
        server.enqueue(307, "Location" to server.url("/other"))

        val get = get()
        val put = engine.execute(HttpRequest("PUT", server.url("/"), body = HttpBody.Bytes(ByteArray(3))))

        assertEquals(302 to "/other", get.statusCode to get.headers["Location"])
        assertEquals(307, put.statusCode)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a request for credentials is an answer`() = test {
        val challenges = listOf("Bearer realm=\"pod\", scope=\"openid webid\"", "DPoP error=\"use_dpop_nonce\"")
        challenges.forEach { challenge ->
            server.enqueue(401, "WWW-Authenticate" to challenge)
            server.enqueue(401, "WWW-Authenticate" to challenge)

            val answer = get()
            val put = engine.execute(HttpRequest("PUT", server.url("/"), body = HttpBody.Bytes(ByteArray(3))))

            assertEquals(401 to challenge, answer.statusCode to answer.headers["WWW-Authenticate"])
            assertEquals(401 to challenge, put.statusCode to put.headers["WWW-Authenticate"])
        }
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `an engine has no credentials of its own`() = test {
        listOf("Basic realm=\"pod\"", "Digest realm=\"pod\", nonce=\"1\"").forEach { challenge ->
            LocalServer { Reply(401, listOf("WWW-Authenticate" to challenge)) }.use { closed ->
                assertEquals(401, engine.execute(HttpRequest("GET", closed.url("/"))).statusCode)
                repeat(closed.requestCount) { assertNull(closed.takeRequest().header("Authorization")) }
            }
        }
    }

    @Test
    fun `an engine remembers nothing`() = test {
        repeat(2) { server.enqueue(200, "Set-Cookie" to "id=1; Path=/", "Cache-Control" to "max-age=600", "ETag" to "\"1\"", body = "text") }

        assertEquals("text", get().body)
        assertEquals("text", get().body)

        server.takeRequest()
        val second = server.takeRequest()
        assertNull(second.header("Cookie"))
        assertNull(second.header("If-None-Match"))
    }

    @Test
    fun `headers with the same name all count`() = test {
        server.enqueue(200, "Link" to "</a.acl>; rel=\"acl\"", "Link" to "</a.meta>; rel=\"describedby\"")

        val links = get().headers.values("Link").joinToString()

        assertEquals("</a.acl>; rel=\"acl\", </a.meta>; rel=\"describedby\"", links)
    }

    @Test
    fun `a compressed content is given back without the compression`() = test {
        val zipped = "1f8b08000000000000034bafca2c50c84dd55128c8494d2c4e0500b2754a650f000000".hexToByteArray()
        repeat(2) { server.enqueue(Reply(200, listOf("Content-Encoding" to "gzip"), zipped)) }

        val answer = get()
        val stream = open()

        assertEquals("gzip me, please", answer.body)
        assertNull(answer.headers["Content-Length"])
        assertEquals(-1L, stream.contentLength)
        assertEquals("gzip me, please", stream.text())
    }

    @Test
    fun `a stream is sent with its length and reports its progress`() = test {
        val bytes = ByteArray(700_000) { (it % 251).toByte() }
        val progress = ArrayList<Pair<Long, Long?>>()
        server.enqueue(201)
        val body = HttpBody.Stream(bytes.size.toLong(), { sent, total -> progress += sent to total }) { bytes.asInputStream() }

        engine.execute(HttpRequest("PUT", server.url("/large"), body = body))

        val request = server.takeRequest()
        assertContentEquals(bytes, request.body)
        assertEquals("700000", request.header("Content-Length"))
        assertEquals(700_000L to 700_000L, progress.last())
        assertEquals(progress.sortedBy { it.first }, progress)
    }

    @Test
    fun `a stream without a known length arrives completely`() = test {
        server.enqueue(201)
        val body = HttpBody.Stream(length = null, onProgress = null) { ByteArray(100_000).asInputStream() }

        assertEquals(201, engine.execute(HttpRequest("PUT", server.url("/"), body = body)).statusCode)

        assertEquals(100_000, server.takeRequest().body.size)
    }

    @Test
    fun `a stream that breaks is a failure and not a short upload`() = test {
        val body = HttpBody.Stream(length = null, onProgress = null) { BrokenStream(good = 100_000) }

        val failure = assertFailsWith<IOException> { engine.execute(HttpRequest("PUT", server.url("/"), body = body)) }

        assertEquals("The file is not there any more.", failure.message)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a listener that fails ends the upload`() = test {
        val body = HttpBody.Stream(3L, { _, _ -> error("No screen.") }) { ByteArray(3).asInputStream() }

        val failure = assertFailsWith<IllegalStateException> { engine.execute(HttpRequest("PUT", server.url("/"), body = body)) }

        assertEquals("No screen.", failure.message)
    }

    @Test
    fun `a stream can be read before the server is ready`() = test {
        val isRead = CompletableDeferred<Unit>()
        server.enqueue(
            Reply(200, listOf("Content-Type" to "text/plain", "Content-Length" to "10005")) {
                write(ByteArray(10_000) { 'a'.code.toByte() })
                isRead.await()
                write("after".encodeToByteArray())
            },
        )

        val stream = open()

        assertEquals(200, stream.statusCode)
        assertEquals("text/plain", stream.headers["Content-Type"])
        assertEquals(10_005L, stream.contentLength)
        assertTrue(withContext(Dispatchers.IO) { List(10_000) { stream.content.read() } }.all { it == 'a'.code })
        isRead.complete(Unit)
        assertEquals("after", stream.text())
    }

    @Test
    fun `a large stream arrives completely at a slow reader`() = test {
        val bytes = ByteArray(6_000_000) { (it % 249).toByte() }
        server.enqueue(Reply(200, body = bytes))

        val stream = open()
        delay(300.milliseconds)
        val received = withContext(Dispatchers.IO) {
            val buffer = ByteArray(bytes.size + 1)
            var size = 0
            while (true) {
                val count = stream.content.read(buffer, size, minOf(50_000, buffer.size - size))
                if (count == -1) break
                size += count
            }
            buffer.copyOf(size)
        }

        stream.close()
        assertContentEquals(bytes, received)
    }

    @Test
    fun `a stream of an answer without a content is at its end`() = test {
        server.enqueue(404)

        val stream = open()

        assertEquals(404, stream.statusCode)
        assertEquals("", stream.text())
    }

    @Test
    fun `a closed stream gives no more bytes`() = test {
        server.enqueue(Reply(200, body = ByteArray(3_000_000)))
        val stream = open()

        stream.close()
        stream.close()

        assertFailsWith<IOException> { withContext(Dispatchers.IO) { stream.content.readBytes() } }
    }

    @Test
    fun `a connection that breaks is a failure`() = test {
        repeat(2) {
            server.enqueue(Reply(200, listOf("Content-Length" to "500000")) { write(ByteArray(1000)) })
        }

        assertIs<SolidError.Network>(SolidError.fromThrowable(assertFailsWith<IOException> { get() }))

        val stream = open()
        assertFailsWith<IOException> { withContext(Dispatchers.IO) { stream.content.readBytes() } }
        stream.close()
    }

    @Test
    fun `a server that is not there is a failure`() = test {
        val gone = LocalServer().also { it.close() }
        delay(200.milliseconds)

        val failure = assertFailsWith<IOException> { engine.execute(HttpRequest("GET", gone.url("/"))) }

        assertIs<SolidError.Network>(SolidError.fromThrowable(failure))
        assertFailsWith<IOException> { engine.open(HttpRequest("GET", gone.url("/"))) }
    }

    @Test
    fun `a server that does not answer is a timeout`() = test {
        val impatient = engineWithTimeout(500.milliseconds)

        val failure = assertFailsWith<IOException> { impatient.execute(HttpRequest("GET", server.url("/"))) }

        assertIs<SolidError.Timeout>(SolidError.fromThrowable(failure))
    }

    @Test
    fun `a cancelled read does not wait for the server`() = runBlocking<Unit> {
        val requests = listOf<suspend () -> Unit>({ get() }, { open() })
        requests.forEachIndexed { index, request ->
            val job = launch(Dispatchers.IO) { request() }
            withTimeout(5.seconds) { while (server.requestCount <= index) delay(10.milliseconds) }

            withTimeout(2.seconds) { job.cancelAndJoin() }
        }
    }

    @Test
    fun `requests run at the same time`() = test {
        val both = CompletableDeferred<Unit>()
        repeat(2) {
            server.enqueue(
                Reply(200, listOf("Content-Length" to "2")) {
                    if (server.requestCount == 2) both.complete(Unit)
                    both.await()
                    write("ok".encodeToByteArray())
                },
            )
        }

        val answers = withContext(Dispatchers.IO) { List(2) { async { get().body } }.map { it.await() } }

        assertEquals(listOf("ok", "ok"), answers)
    }

    @Test
    fun `only a plain address on the web can be used`() = test {
        listOf("file:///etc/hosts", "ftp://pod.example/", "data:text/plain,a", "/relative", "https://alice:secret@pod.example/").forEach {
            assertFailsWith<IllegalArgumentException> { HttpRequest("GET", it) }
        }
    }

    private fun socket(script: suspend WebSocketPeer.() -> Unit) = Reply(webSocket = script)

    @Test
    fun `a WebSocket gives the text messages and ends with the close of the server`() = test {
        val long = "é".repeat(5_000)
        server.enqueue(
            socket {
                send("one")
                send(long)
                sendClose(1001)
                receive()
            },
        )

        val texts = engine.webSocket(server.url("/ws?id=1"), listOf("Authorization" to "DPoP token", "DPoP" to "proof")).toList()

        assertEquals(listOf("one", long), texts)
        val handshake = server.takeRequest()
        assertEquals("/ws?id=1", handshake.path)
        assertEquals("DPoP token", handshake.header("Authorization"))
        assertEquals("proof", handshake.header("DPoP"))
    }

    @Test
    fun `a WebSocket that breaks is a failure`() = test {
        val texts = ArrayList<String>()
        server.enqueue(socket { send("one") })
        server.enqueue(401)

        assertFailsWith<IOException> { engine.webSocket(server.url("/ws"), emptyList()).collect { texts += it } }
        assertFailsWith<IOException> { engine.webSocket(server.url("/ws"), emptyList()).collect { texts += it } }

        assertEquals(listOf("one"), texts)
    }

    @Test
    fun `a WebSocket closes when nobody listens any more`() = test {
        val end = CompletableDeferred<Int?>()
        server.enqueue(
            socket {
                send("one")
                send("two")
                end.complete(receive()?.opcode)
            },
        )

        assertEquals("one", engine.webSocket(server.url("/ws"), emptyList()).first())

        assertTrue(end.await() in setOf(null, WebSocketPeer.CLOSE))
    }

    @Test
    fun `a slow listener gets each message`() = test {
        val all = List(300) { "message $it" }
        server.enqueue(
            socket {
                all.forEach(::send)
                sendClose(1000)
                receive()
            },
        )

        val texts = ArrayList<String>()
        engine.webSocket(server.url("/ws"), emptyList()).collect {
            if (texts.size < 5) delay(50.milliseconds)
            texts += it
        }

        assertEquals(all, texts)
    }
}
