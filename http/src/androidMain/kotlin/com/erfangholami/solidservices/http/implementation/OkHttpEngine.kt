package com.erfangholami.solidservices.http.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.http.SolidHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

@InternalSolidApi
public actual fun createHttpEngine(keepsConnections: Boolean): HttpEngine =
    if (keepsConnections) OkHttpEngine() else OkHttpEngine(singleUseClient())

private fun singleUseClient(): OkHttpClient = OkHttpClient.Builder()
    .retryOnConnectionFailure(false)
    .connectionPool(ConnectionPool(0, 1, TimeUnit.NANOSECONDS))
    .build()

/** The engine for Android. It is the only class that uses OkHttp. */
internal class OkHttpEngine(client: OkHttpClient = OkHttpClient()) : HttpEngine {

    private val client = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    private val webSocketClient by lazy {
        this.client.newBuilder().pingInterval(WEB_SOCKET_PING_SECONDS, TimeUnit.SECONDS).build()
    }

    override suspend fun execute(request: HttpRequest): SolidRawResponse = withContext(Dispatchers.IO) {
        val call = client.newCall(request.toOkHttp())
        if (request.stopsOnCancellation) call.stoppable({ read(request) }) else call.read(request)
    }

    override suspend fun open(request: HttpRequest): HttpStream = withContext(Dispatchers.IO) {
        client.newCall(request.toOkHttp()).stoppable({ stream() }, HttpStream::close)
    }

    override fun webSocket(url: String, headers: List<Pair<String, String>>): Flow<String> = callbackFlow {
        val listener = object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                trySendBlocking(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(t)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
                channel.close()
            }
        }
        val request = Request.Builder().url(url).apply { headers.forEach { (name, value) -> addHeader(name, value) } }
        val webSocket = webSocketClient.newWebSocket(request.build(), listener)
        awaitClose { webSocket.cancel() }
    }

    private fun Call.read(request: HttpRequest): SolidRawResponse = execute().use { response ->
        val hasNoContent = request.method == "HEAD" || response.code in STATUSES_WITHOUT_CONTENT
        SolidRawResponse(
            statusCode = response.code,
            headers = response.solidHeaders(),
            bodyBytes = if (hasNoContent) ByteArray(0) else response.body.bytes(),
            uri = request.url,
        )
    }

    private fun Call.stream(): HttpStream {
        val response = execute()
        val body = response.body
        return HttpStream(response.code, response.solidHeaders(), body.contentLength(), body.byteStream(), response::close)
    }

    /** Runs [block], and cancels this call when the coroutine is cancelled. */
    private suspend fun <T> Call.stoppable(block: Call.() -> T, release: (T) -> Unit = {}): T =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { cancel() }
            runCatching { block() }
                .onSuccess { value -> continuation.resume(value) { _, unused, _ -> release(unused) } }
                .onFailure { continuation.resumeWithException(it) }
        }

    private fun HttpRequest.toOkHttp(): Request {
        val builder = Request.Builder().url(url)
        headers.forEach { (name, value) -> builder.addHeader(name, value) }
        return builder.method(method, body?.toOkHttp()).build()
    }

    private fun HttpBody.toOkHttp(): RequestBody = when (this) {
        is HttpBody.Bytes -> bytes.toRequestBody()
        is HttpBody.Stream -> StreamBody(this)
    }

    private fun Response.solidHeaders() = SolidHeaders(headers.toMultimap())

    private class StreamBody(private val source: HttpBody.Stream) : RequestBody() {

        override fun contentType(): MediaType? = null

        override fun contentLength(): Long = source.length ?: -1L

        override fun isOneShot(): Boolean = false

        override fun writeTo(sink: BufferedSink) {
            source.open().use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                var written = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count == -1) break
                    sink.write(buffer, 0, count)
                    written += count
                    source.onProgress?.invoke(written, source.length)
                }
            }
        }
    }

    private companion object {
        const val WEB_SOCKET_PING_SECONDS = 30L
        const val BUFFER_SIZE = 8 * 1024
        val STATUSES_WITHOUT_CONTENT = setOf(204, 304)
    }
}
