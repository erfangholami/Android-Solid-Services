package com.erfangholami.solidservices.testing

expect class ServerPort() {

    val number: Int

    fun accept(): Connection?

    fun close()
}

interface Connection {

    fun read(): Int

    fun write(bytes: ByteArray)

    fun close()
}
