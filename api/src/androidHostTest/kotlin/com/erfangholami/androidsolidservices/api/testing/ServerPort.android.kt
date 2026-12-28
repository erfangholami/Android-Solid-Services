package com.erfangholami.androidsolidservices.api.testing

import java.io.BufferedInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

internal actual class ServerPort {

    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))

    actual val number: Int = socket.localPort

    actual fun accept(): Connection? = try {
        SocketConnection(socket.accept())
    } catch (_: IOException) {
        null
    }

    actual fun close(): Unit = socket.close()
}

private class SocketConnection(private val socket: Socket) : Connection {

    private val input = BufferedInputStream(socket.getInputStream())

    override fun read(): Int = try {
        input.read()
    } catch (_: IOException) {
        -1
    }

    override fun write(bytes: ByteArray) {
        try {
            socket.getOutputStream().apply { write(bytes) }.flush()
        } catch (_: IOException) {
            socket.close()
        }
    }

    override fun close(): Unit = socket.close()
}
