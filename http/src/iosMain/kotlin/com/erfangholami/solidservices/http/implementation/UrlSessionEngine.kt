package com.erfangholami.solidservices.http.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.concurrent.SharedMap
import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.io.TimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPCookieAcceptPolicy
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionResponseAllow
import platform.Foundation.NSURLSessionResponseDisposition
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionWebSocketCloseCodeAbnormalClosure
import platform.Foundation.NSURLSessionWebSocketCloseCodeInvalid
import platform.Foundation.NSURLSessionWebSocketMessage
import platform.Foundation.NSURLSessionWebSocketTask
import platform.Foundation.addValue
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.uploadTaskWithRequest
import platform.darwin.NSObject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@InternalSolidApi
public actual fun createHttpEngine(keepsConnections: Boolean): HttpEngine =
    UrlSessionEngine(keepsConnections = keepsConnections)

/**
 * The engine for iOS, on `NSURLSession`.
 *
 * The session has no cookies, no cache and no credentials of its own. It gives back each redirect and each
 * `401` as an answer.
 *
 * @param timeout the longest time that the session waits for the next byte.
 * @param keepsConnections `false` gives each call of [execute] a session, and thus a connection, of its own.
 */
internal class UrlSessionEngine(
    private val timeout: Duration = 30.seconds,
    private val keepsConnections: Boolean = true,
) : HttpEngine {

    private val delegate = SessionDelegate()

    private val session = NSURLSession.sessionWithConfiguration(configuration(), delegate, delegateQueue = null)

    override suspend fun execute(request: HttpRequest): SolidRawResponse {
        if (keepsConnections) return send(request)
        val single = UrlSessionEngine(timeout)
        try {
            return single.send(request)
        } finally {
            single.session.finishTasksAndInvalidate()
        }
    }

    private suspend fun send(request: HttpRequest): SolidRawResponse {
        val body = request.body as? HttpBody.Stream
            ?: return exchange(request) { native, onEnd -> session.dataTaskWithRequest(native, onEnd) }
        val file = TemporaryFile()
        try {
            withContext(Dispatchers.IO) { body.open().use(file::write) }
            val onSent = body.onProgress?.let { report -> { sent: Long -> report(sent, body.length) } }
            return exchange(request, onSent) { native, onEnd -> session.uploadTaskWithRequest(native, file.url, onEnd) }
        } finally {
            file.delete()
        }
    }

    override suspend fun open(request: HttpRequest): HttpStream {
        val task = session.dataTaskWithRequest(request.toNative())
        val download = Download(task)
        delegate.downloads[task.taskIdentifier] = download
        task.resume()
        try {
            val response = download.response.await()
            val headers = response.solidHeaders(request.method)
            val length = headers["Content-Length"]?.toLongOrNull() ?: -1L
            return HttpStream(response.statusCode.toInt(), headers, length, download)
        } catch (e: Throwable) {
            download.close()
            throw e
        }
    }

    override fun webSocket(url: String, headers: List<Pair<String, String>>): Flow<String> = channelFlow {
        val task = session.webSocketTaskWithRequest(nativeRequest("GET", url, headers))
        task.resume()
        try {
            val pings = launch { task.keepAlive() }
            while (true) send(task.nextText() ?: break)
            pings.cancel()
        } finally {
            task.cancel()
        }
    }

    private suspend fun exchange(
        request: HttpRequest,
        onSent: ((Long) -> Unit)? = null,
        taskOf: (NSURLRequest, onEnd: (NSData?, NSURLResponse?, NSError?) -> Unit) -> NSURLSessionTask,
    ): SolidRawResponse {
        val answer = CompletableDeferred<SolidRawResponse>()
        val task = taskOf(request.toNative()) { content, response, error ->
            if (response is NSHTTPURLResponse && error == null) {
                val bytes = content?.toByteArray() ?: ByteArray(0)
                val headers = response.solidHeaders(request.method)
                answer.complete(SolidRawResponse(response.statusCode.toInt(), headers, bytes, request.url))
            } else {
                answer.completeExceptionally(error.asIOException())
            }
        }
        val listener = { sent: Long ->
            runCatching { onSent?.invoke(sent) }.onFailure { answer.completeExceptionally(it) }
            Unit
        }
        delegate.uploads[task.taskIdentifier] = listener
        task.resume()
        try {
            return answer.await()
        } finally {
            delegate.uploads.remove(task.taskIdentifier, listener)
            if (request.stopsOnCancellation) task.cancel()
        }
    }

    /** Waits for the next text message. Returns `null` when the server closed the socket. */
    private suspend fun NSURLSessionWebSocketTask.nextText(): String? {
        while (true) {
            val answer = CompletableDeferred<NSURLSessionWebSocketMessage?>()
            receiveMessageWithCompletionHandler { message, error ->
                when {
                    message != null -> answer.complete(message)
                    closeCode in CODES_WITHOUT_CLOSE -> answer.completeExceptionally(error.asIOException())
                    else -> answer.complete(null)
                }
            }
            val message = answer.await() ?: return null
            message.string?.let { return it }
        }
    }

    /** Sends a ping at each interval. Throws when the server does not answer in time. */
    private suspend fun NSURLSessionWebSocketTask.keepAlive() {
        while (true) {
            delay(PING_INTERVAL)
            val pong = CompletableDeferred<Unit>()
            sendPingWithPongReceiveHandler { pong.complete(Unit) }
            withTimeoutOrNull(PING_INTERVAL) { pong.await() }
                ?: throw TimeoutException("The server does not answer to a ping.")
        }
    }

    private fun configuration() =
        NSURLSessionConfiguration.ephemeralSessionConfiguration().apply {
            setHTTPCookieStorage(null)
            setHTTPShouldSetCookies(false)
            setHTTPCookieAcceptPolicy(NSHTTPCookieAcceptPolicy.NSHTTPCookieAcceptPolicyNever)
            setURLCache(null)
            setURLCredentialStorage(null)
            setRequestCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
            setTimeoutIntervalForRequest(timeout.inWholeMilliseconds / MILLISECONDS_PER_SECOND)
        }

    private fun HttpRequest.toNative(): NSMutableURLRequest = nativeRequest(method, url, headers).also { native ->
        (body as? HttpBody.Bytes)?.let { native.setHTTPBody(it.bytes.toNSData()) }
    }

    private fun nativeRequest(method: String, url: String, headers: List<Pair<String, String>>): NSMutableURLRequest {
        val address = requireNotNull(NSURL.URLWithString(url)) { "The address of the request is not a URL." }
        return NSMutableURLRequest.requestWithURL(address).apply {
            setHTTPMethod(method)
            headers.forEach { (name, value) -> addValue(value, forHTTPHeaderField = name) }
        }
    }

    private companion object {
        const val MILLISECONDS_PER_SECOND = 1000.0
        val PING_INTERVAL = 30.seconds
        val CODES_WITHOUT_CLOSE = setOf(NSURLSessionWebSocketCloseCodeInvalid, NSURLSessionWebSocketCloseCodeAbnormalClosure)
    }
}

/**
 * Returns the headers of an answer.
 *
 * The session decodes a compressed content, and then the headers about the compressed form are wrong.
 */
private fun NSHTTPURLResponse.solidHeaders(method: String): SolidHeaders {
    val all = allHeaderFields.entries.associate { (name, value) -> name.toString() to listOf(value.toString()) }
    val isDecoded = method != "HEAD" && all.keys.any { it.equals("Content-Encoding", ignoreCase = true) }
    return SolidHeaders(if (isDecoded) all.filterKeys { it.lowercase() !in HEADERS_OF_ENCODING } else all)
}

private val HEADERS_OF_ENCODING = setOf("content-encoding", "content-length")

/**
 * Gives the events of the session to the task that they belong to.
 *
 * It has no method for a challenge, because the session has no credentials. After a challenge with `Basic`,
 * `Digest`, `NTLM` or `Negotiate`, the session still sends the request a second time. A Solid server uses
 * `Bearer` or `DPoP`, and for these the session does not do this.
 */
private class SessionDelegate : NSObject(), NSURLSessionDataDelegateProtocol {

    val downloads = SharedMap<ULong, Download>()

    val uploads = SharedMap<ULong, (Long) -> Unit>()

    override fun URLSession(
        session: NSURLSession,
        dataTask: NSURLSessionDataTask,
        didReceiveResponse: NSURLResponse,
        completionHandler: (NSURLSessionResponseDisposition) -> Unit,
    ) {
        (didReceiveResponse as? NSHTTPURLResponse)?.let { downloads[dataTask.taskIdentifier]?.response?.complete(it) }
        completionHandler(NSURLSessionResponseAllow)
    }

    override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveData: NSData) {
        downloads[dataTask.taskIdentifier]?.append(didReceiveData.toByteArray())
    }

    override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
        val download = downloads[task.taskIdentifier] ?: return
        downloads.remove(task.taskIdentifier, download)
        download.finish(didCompleteWithError?.asIOException())
    }

    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        didSendBodyData: Long,
        totalBytesSent: Long,
        totalBytesExpectedToSend: Long,
    ) {
        uploads[task.taskIdentifier]?.invoke(totalBytesSent)
    }

    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        willPerformHTTPRedirection: NSHTTPURLResponse,
        newRequest: NSURLRequest,
        completionHandler: (NSURLRequest?) -> Unit,
    ) {
        completionHandler(null)
    }
}
