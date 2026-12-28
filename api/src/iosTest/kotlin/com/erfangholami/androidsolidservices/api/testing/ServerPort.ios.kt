@file:OptIn(ExperimentalForeignApi::class)

package com.erfangholami.androidsolidservices.api.testing

import com.erfangholami.androidsolidservices.shared.concurrent.Lock
import com.erfangholami.androidsolidservices.shared.concurrent.withLock
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.AF_INET
import platform.posix.POLLIN
import platform.posix.SHUT_RDWR
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_NOSIGPIPE
import platform.posix.accept
import platform.posix.bind
import platform.posix.close
import platform.posix.getsockname
import platform.posix.listen
import platform.posix.memset
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.recv
import platform.posix.send
import platform.posix.setsockopt
import platform.posix.shutdown
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar
import kotlin.concurrent.Volatile

private const val LOOPBACK = 0x0100007Fu
private const val POLL_MILLISECONDS = 50

internal actual class ServerPort {

    private val descriptor = socket(AF_INET, SOCK_STREAM, 0)

    @Volatile
    private var isClosed = false

    actual val number: Int = memScoped {
        val address = alloc<sockaddr_in>()
        val size = sizeOf<sockaddr_in>()
        memset(address.ptr, 0, size.convert())
        address.sin_family = AF_INET.convert()
        address.sin_addr.s_addr = LOOPBACK
        check(bind(descriptor, address.ptr.reinterpret(), size.convert()) == 0) { "Cannot bind the port." }
        check(listen(descriptor, 50) == 0) { "Cannot listen on the port." }
        val length = alloc<socklen_tVar>().apply { value = size.convert() }
        getsockname(descriptor, address.ptr.reinterpret(), length.ptr)
        val port = address.sin_port.toInt()
        (port and 0xFF shl 8) or (port shr 8)
    }

    actual fun accept(): Connection? = memScoped {
        val waiting = alloc<pollfd>().apply {
            fd = descriptor
            events = POLLIN.convert()
        }
        while (!isClosed) {
            if (poll(waiting.ptr, 1u, POLL_MILLISECONDS) <= 0 || isClosed) continue
            val connection = accept(descriptor, null, null)
            if (connection >= 0) return SocketConnection(connection)
        }
        null
    }

    actual fun close() {
        if (isClosed) return
        isClosed = true
        close(descriptor)
    }
}

private class SocketConnection(private val descriptor: Int) : Connection {

    private val lock = Lock()
    private var isOpen = true
    private val buffer = ByteArray(16 * 1024)
    private var position = 0
    private var size = 0

    init {
        memScoped {
            val yes = alloc<IntVar>().apply { value = 1 }
            setsockopt(descriptor, SOL_SOCKET, SO_NOSIGPIPE, yes.ptr, sizeOf<IntVar>().convert())
        }
    }

    override fun read(): Int {
        if (position == size) {
            size = buffer.usePinned { recv(descriptor, it.addressOf(0), buffer.size.convert(), 0) }.toInt()
            position = 0
            if (size <= 0) {
                size = 0
                return -1
            }
        }
        return buffer[position++].toInt() and 0xFF
    }

    override fun write(bytes: ByteArray) {
        var sent = 0
        while (sent < bytes.size) {
            val count = bytes.usePinned { send(descriptor, it.addressOf(sent), (bytes.size - sent).convert(), 0) }.toInt()
            if (count <= 0) return
            sent += count
        }
    }

    override fun close(): Unit = lock.withLock {
        if (isOpen) shutdown(descriptor, SHUT_RDWR)
        isOpen = false
    }
}
