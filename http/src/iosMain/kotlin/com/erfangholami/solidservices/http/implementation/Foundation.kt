package com.erfangholami.solidservices.http.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.io.IOException
import com.erfangholami.solidservices.core.io.InputStream
import com.erfangholami.solidservices.core.io.TimeoutException
import com.erfangholami.solidservices.core.io.TlsException
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorClientCertificateRequired
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLErrorSecureConnectionFailed
import platform.Foundation.NSURLErrorTimedOut
import platform.Foundation.dataWithBytes
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fwrite
import platform.posix.memcpy
import platform.posix.remove
import kotlin.uuid.Uuid

private const val BUFFER_SIZE = 64 * 1024

@OptIn(ExperimentalForeignApi::class)
internal fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.dataWithBytes(it.addressOf(0), size.convert()) }

@OptIn(ExperimentalForeignApi::class)
@InternalSolidApi
public fun NSData.toByteArray(): ByteArray {
    val bytes = ByteArray(length.toInt())
    if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
    return bytes
}

/** Returns the failure of a task as the exception that the library knows. */
internal fun NSError?.asIOException(): IOException {
    if (this == null) return IOException("The server gave no answer.")
    val message = "$localizedDescription ($domain $code)"
    return when {
        domain != NSURLErrorDomain -> IOException(message)
        code == NSURLErrorTimedOut -> TimeoutException(message)
        code in NSURLErrorClientCertificateRequired..NSURLErrorSecureConnectionFailed -> TlsException(message)
        else -> IOException(message)
    }
}

/** The content of one upload. The session needs a content whose length it knows. */
internal class TemporaryFile {

    private val path = "${NSTemporaryDirectory()}solid-upload-${Uuid.random()}"

    val url: NSURL = NSURL.fileURLWithPath(path)

    @OptIn(ExperimentalForeignApi::class)
    fun write(source: InputStream) {
        val file = fopen(path, "wb") ?: throw IOException("Cannot make the temporary file of an upload.")
        var isWritten = true
        try {
            val buffer = ByteArray(BUFFER_SIZE)
            buffer.usePinned { pinned ->
                while (isWritten) {
                    val count = source.read(buffer)
                    if (count == -1) break
                    if (count > 0) isWritten = fwrite(pinned.addressOf(0), 1.convert(), count.convert(), file).toInt() == count
                }
            }
        } finally {
            isWritten = fclose(file) == 0 && isWritten
        }
        if (!isWritten) throw IOException("Cannot write the temporary file of an upload.")
    }

    fun delete() {
        remove(path)
    }
}
