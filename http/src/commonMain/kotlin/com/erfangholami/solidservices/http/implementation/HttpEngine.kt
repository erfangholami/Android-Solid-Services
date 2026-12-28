package com.erfangholami.solidservices.http.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.io.InputStream
import kotlinx.coroutines.flow.Flow

/**
 * The HTTP client of the platform, behind the smallest interface that the library needs.
 *
 * An engine sends one request and gives back the answer to this request. It follows no redirect, repeats
 * no request, keeps no cache and knows no user. All of that is in [SolidHttpClient], thus it is the same
 * on each platform. A failure without an answer is an `IOException`.
 *
 * The cancellation of the caller stops a read and the upload of a stream. A small write goes on to its
 * end, because nobody knows whether the server already did it.
 */
@InternalSolidApi
public interface HttpEngine {

    /** Sends [request] and reads the complete answer. */
    public suspend fun execute(request: HttpRequest): SolidRawResponse

    /**
     * Sends [request] and returns when the headers of the answer are there. The caller closes the result.
     *
     * The content of [request] is not a [HttpBody.Stream].
     */
    public suspend fun open(request: HttpRequest): HttpStream

    /**
     * Opens a WebSocket at [url] and gives each text message.
     *
     * The socket opens when a caller collects the flow, and it closes when the caller stops. The flow ends
     * when the server closes the socket, and it fails when the connection breaks.
     */
    public fun webSocket(url: String, headers: List<Pair<String, String>>): Flow<String>
}

/**
 * Returns a new engine that uses the HTTP client of the platform.
 *
 * @param keepsConnections `false` gives each request a connection of its own. A server can close an old
 *   connection at the moment when the client uses it again, and then nobody knows whether the server got the
 *   request.
 */
@InternalSolidApi
public expect fun createHttpEngine(keepsConnections: Boolean = true): HttpEngine

/** The engine that all clients share, because it holds the open connections. */
@InternalSolidApi
public val sharedHttpEngine: HttpEngine by lazy { createHttpEngine() }

/**
 * One request.
 *
 * @property url the address, as [addressOf] writes it. The class refuses each scheme that is not `http` or
 *   `https`, because the HTTP client of a platform can also open a file of the device. It also refuses a
 *   user name, because the client can use it for an `Authorization` header.
 * @property headers the headers in their order, with `Content-Type` when there is a [body].
 */
@InternalSolidApi
public class HttpRequest(
    public val method: String,
    public val url: String,
    public val headers: List<Pair<String, String>> = emptyList(),
    public val body: HttpBody? = null,
) {
    /** Says whether the cancellation of the caller stops this request. */
    public val stopsOnCancellation: Boolean get() = method in SAFE_METHODS || body is HttpBody.Stream

    init {
        require(isWebAddress(url)) { "The address of a request is not a plain http or https address." }
    }

    private companion object {
        val SAFE_METHODS = setOf("GET", "HEAD")
    }
}

/** The content of a request. */
@InternalSolidApi
public sealed interface HttpBody {

    /** A content that is in memory. */
    public class Bytes(public val bytes: ByteArray) : HttpBody

    /**
     * A content that the engine reads while it sends.
     *
     * @property length the number of bytes, or `null` when nobody knows it.
     * @property onProgress gets the number of bytes that are sent, and [length].
     * @property open returns the content from its start, at each call.
     */
    public class Stream(
        public val length: Long?,
        public val onProgress: ((bytesWritten: Long, total: Long?) -> Unit)?,
        public val open: () -> InputStream,
    ) : HttpBody
}

/**
 * An answer whose content is still on its way.
 *
 * @property contentLength the number of bytes, or `-1` when the server did not say it.
 */
@InternalSolidApi
public class HttpStream(
    override val statusCode: Int,
    override val headers: SolidHeaders,
    public val contentLength: Long,
    public val content: InputStream,
    private val onClose: () -> Unit = {},
) : HttpAnswer {

    override fun close() {
        try {
            content.close()
        } finally {
            onClose()
        }
    }
}
