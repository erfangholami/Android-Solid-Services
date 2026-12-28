package com.erfangholami.androidsolidservices.api.transport

import com.erfangholami.androidsolidservices.shared.io.IOException
import com.erfangholami.androidsolidservices.shared.io.InputStream
import kotlinx.coroutines.CompletableDeferred
import platform.Foundation.NSCondition
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSURLSessionTask

private const val BYTE_MASK = 0xFF
private const val END = -1

/**
 * The content of an answer, on its way from the thread of the session to the thread of the reader.
 *
 * The session stops while the reader is slow, thus a large file does not fill the memory.
 */
internal class Download(private val task: NSURLSessionTask) : InputStream() {

    val response = CompletableDeferred<NSHTTPURLResponse>()

    private val condition = NSCondition()
    private val chunks = ArrayDeque<ByteArray>()
    private var position = 0
    private var available = 0
    private var isPaused = false
    private var isComplete = false
    private var isClosed = false
    private var failure: IOException? = null

    fun append(bytes: ByteArray): Unit = locked {
        if (isClosed || bytes.isEmpty()) return@locked
        chunks += bytes
        available += bytes.size
        if (available > MOST_BYTES && !isPaused) {
            isPaused = true
            task.suspend()
        }
        condition.broadcast()
    }

    fun finish(error: IOException?) {
        locked {
            isComplete = true
            failure = error
            condition.broadcast()
        }
        response.completeExceptionally(error ?: IOException("The server gave no answer."))
    }

    override fun read(): Int {
        val single = ByteArray(1)
        return if (read(single, 0, 1) == END) END else single[0].toInt() and BYTE_MASK
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int = if (len == 0) 0 else locked {
        while (chunks.isEmpty() && !isComplete && !isClosed) condition.wait()
        if (isClosed) throw IOException("The stream is closed.")
        val chunk = chunks.firstOrNull()
        if (chunk != null) return@locked take(chunk, b, off, len)
        failure?.let { throw it }
        END
    }

    override fun close() {
        locked {
            isClosed = true
            chunks.clear()
            condition.broadcast()
        }
        task.cancel()
    }

    private fun take(chunk: ByteArray, b: ByteArray, off: Int, len: Int): Int {
        val count = minOf(len, chunk.size - position)
        chunk.copyInto(b, off, position, position + count)
        position += count
        available -= count
        if (position == chunk.size) {
            chunks.removeFirst()
            position = 0
        }
        if (isPaused && available < FEWEST_BYTES) {
            isPaused = false
            task.resume()
        }
        return count
    }

    private inline fun <T> locked(block: () -> T): T {
        condition.lock()
        try {
            return block()
        } finally {
            condition.unlock()
        }
    }

    private companion object {
        const val MOST_BYTES = 1024 * 1024
        const val FEWEST_BYTES = 256 * 1024
    }
}
