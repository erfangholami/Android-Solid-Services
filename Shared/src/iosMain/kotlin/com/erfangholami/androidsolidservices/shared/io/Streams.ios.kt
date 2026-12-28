package com.erfangholami.androidsolidservices.shared.io

private const val CHUNK_SIZE = 8 * 1024
private const val BYTE_MASK = 0xFF
private const val END = -1

public actual open class IOException : Exception {
    public actual constructor() : super()
    public actual constructor(message: String?) : super(message)
    public actual constructor(message: String?, cause: Throwable?) : super(message, cause)
}

public actual abstract class InputStream actual constructor() : AutoCloseable {

    public actual abstract fun read(): Int

    public actual open fun read(b: ByteArray): Int = read(b, 0, b.size)

    public actual open fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var count = 0
        while (count < len) {
            val byte = read()
            if (byte == END) break
            b[off + count] = byte.toByte()
            count++
        }
        return if (count == 0) END else count
    }

    actual override fun close(): Unit = Unit
}

private class ByteArrayStream(private val bytes: ByteArray) : InputStream() {

    private var position = 0

    override fun read(): Int = if (position < bytes.size) bytes[position++].toInt() and BYTE_MASK else END

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val count = minOf(len, bytes.size - position)
        if (count == 0) return END
        bytes.copyInto(b, off, position, position + count)
        position += count
        return count
    }
}

public actual fun ByteArray.asInputStream(): InputStream = ByteArrayStream(this)

public actual fun InputStream.readBytes(): ByteArray {
    var buffer = ByteArray(CHUNK_SIZE)
    var size = 0
    while (true) {
        if (size == buffer.size) buffer = buffer.copyOf(size * 2)
        val count = read(buffer, size, buffer.size - size)
        if (count == END) return buffer.copyOf(size)
        size += count
    }
}
