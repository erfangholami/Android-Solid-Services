package com.erfangholami.androidsolidservices.api.testing

internal expect class ServerPort() {

    val number: Int

    fun accept(): Connection?

    fun close()
}

internal interface Connection {

    fun read(): Int

    fun write(bytes: ByteArray)

    fun close()
}
