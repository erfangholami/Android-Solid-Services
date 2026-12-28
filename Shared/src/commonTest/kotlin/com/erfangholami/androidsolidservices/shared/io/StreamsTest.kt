package com.erfangholami.androidsolidservices.shared.io

import com.erfangholami.androidsolidservices.shared.util.toPlainString
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StreamsTest {

    private val bytes = ByteArray(20_000) { it.toByte() }

    private class CountingStream(private val bytes: ByteArray, private val chunk: Int) : InputStream() {
        private var position = 0
        var isClosed = false

        override fun read(): Int = if (position == bytes.size) -1 else bytes[position++].toInt() and 0xFF

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            val size = minOf(chunk, len, bytes.size - position)
            if (size == 0) return -1
            bytes.copyInto(b, off, position, position + size)
            position += size
            return size
        }

        override fun close() {
            isClosed = true
        }
    }

    @Test
    fun `a stream gives the bytes that it was made from`() {
        assertContentEquals(bytes, bytes.asInputStream().use { it.readBytes() })
        assertContentEquals(ByteArray(0), ByteArray(0).asInputStream().readBytes())
    }

    @Test
    fun `single bytes are unsigned and the end is -1`() {
        val stream = byteArrayOf(0, -1).asInputStream()
        assertEquals(listOf(0, 255, -1, -1), List(4) { stream.read() })
    }

    @Test
    fun `a stream that gives small parts is read to its end`() {
        assertContentEquals(bytes, CountingStream(bytes, chunk = 7).readBytes())
    }

    @Test
    fun `text is read as UTF-8 and the stream is closed`() {
        val stream = CountingStream("café 😀".encodeToByteArray(), chunk = 3)
        assertEquals("café 😀", stream.toPlainString())
        assertTrue(stream.isClosed)
    }
}
