package com.erfangholami.androidsolidservices.api.auth.implementation

/**
 * The sequence of whole numbers in the encoding DER (ITU-T X.690).
 *
 * The key stores of the platforms use this form for the signature of an `ES` algorithm (RFC 3279, section
 * 2.2.3) and for a public RSA key (RFC 8017, appendix A.1.1).
 */
internal object Der {

    private const val SEQUENCE = 0x30
    private const val INTEGER = 0x02
    private const val LONG_FORM = 0x80
    private const val BYTE = 0xFF

    fun encode(numbers: List<ByteArray>): ByteArray {
        val content = numbers.fold(ByteArray(0)) { all, number -> all + element(INTEGER, number.toSigned()) }
        return element(SEQUENCE, content)
    }

    /**
     * Returns the numbers in [bytes], without zeros at their start.
     *
     * @throws IllegalArgumentException when [bytes] is something else.
     */
    fun decode(bytes: ByteArray): List<ByteArray> {
        val reader = Reader(bytes)
        val content = Reader(reader.element(SEQUENCE))
        require(reader.isAtEnd) { "There are bytes after the sequence." }
        return buildList {
            while (!content.isAtEnd) add(content.element(INTEGER).toUnsigned())
        }
    }

    private fun ByteArray.toSigned(): ByteArray {
        val digits = toUnsigned()
        return if (digits.isEmpty() || digits.first() < 0) byteArrayOf(0) + digits else digits
    }

    private fun element(tag: Int, content: ByteArray): ByteArray =
        byteArrayOf(tag.toByte()) + lengthOf(content.size) + content

    private fun lengthOf(size: Int): ByteArray {
        if (size < LONG_FORM) return byteArrayOf(size.toByte())
        val digits = ByteArray(Int.SIZE_BYTES) { (size shr Byte.SIZE_BITS * (Int.SIZE_BYTES - 1 - it)).toByte() }.toUnsigned()
        return byteArrayOf((LONG_FORM or digits.size).toByte()) + digits
    }

    private class Reader(private val bytes: ByteArray) {

        private var position = 0

        val isAtEnd: Boolean get() = position == bytes.size

        fun element(tag: Int): ByteArray {
            require(next() == tag) { "The element has a different type." }
            val size = size()
            require(size in 0..bytes.size - position) { "The element is longer than its content." }
            position += size
            return bytes.copyOfRange(position - size, position)
        }

        private fun size(): Int {
            val first = next()
            if (first < LONG_FORM) return first
            val digits = first - LONG_FORM
            require(digits in 1..<Int.SIZE_BYTES) { "The size of the element is not valid." }
            return (1..digits).fold(0) { size, _ -> (size shl Byte.SIZE_BITS) or next() }
        }

        private fun next(): Int {
            require(!isAtEnd) { "The content ends too early." }
            return bytes[position++].toInt() and BYTE
        }
    }
}
