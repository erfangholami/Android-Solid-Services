package com.erfangholami.androidsolidservices.shared.util

private const val HEX_DIGITS = "0123456789ABCDEF"
private const val HEX = 16
private const val ESCAPE_LENGTH = 3
private const val HIGH_BITS = 4
private const val LOW_MASK = 0x0F
private const val BYTE_MASK = 0xFF

/** Percent-encoding, as RFC 3986, section 2.1, describes. All text is UTF-8. */
internal object PercentEncoding {

    /** Letters, digits and `-._~`, which never need an escape. */
    const val UNRESERVED_PUNCTUATION: String = "-._~"

    /** The delimiters that a path, a query and a fragment can have as they are. */
    const val SUB_DELIMITERS: String = "!$&'()*+,;="

    fun isAsciiLetterOrDigit(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

    fun isEscapeAt(text: String, index: Int): Boolean =
        text[index] == '%' && index + 2 < text.length && isHexDigit(text[index + 1]) && isHexDigit(text[index + 2])

    /**
     * Escapes each character that is not an ASCII letter or digit, and that [isAllowed] refuses.
     *
     * With [keepEscapes], a valid escape in [text] stays as it is. Without it, its `%` becomes `%25`.
     */
    inline fun encode(text: String, keepEscapes: Boolean, isAllowed: (Char) -> Boolean): String {
        if (text.all { isAsciiLetterOrDigit(it) || isAllowed(it) }) return text
        return buildString(text.length + HEX) {
            var index = 0
            while (index < text.length) {
                val c = text[index]
                val length = when {
                    keepEscapes && isEscapeAt(text, index) -> ESCAPE_LENGTH
                    c.isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate() -> 2
                    else -> 1
                }
                if (length == ESCAPE_LENGTH || isAsciiLetterOrDigit(c) || isAllowed(c)) {
                    append(text, index, index + length)
                } else {
                    appendEscaped(text.substring(index, index + length))
                }
                index += length
            }
        }
    }

    /**
     * Replaces each escape with its character.
     *
     * Returns `null` when [text] has a `%` without two hex digits, or escapes that are not UTF-8.
     */
    fun decodeOrNull(text: String): String? {
        if ('%' !in text) return text
        val bytes = ByteArray(text.length)
        return buildString(text.length) {
            var index = 0
            while (index < text.length) {
                if (text[index] != '%') {
                    append(text[index++])
                    continue
                }
                var size = 0
                while (index < text.length && text[index] == '%') {
                    if (!isEscapeAt(text, index)) return null
                    bytes[size++] = text.substring(index + 1, index + ESCAPE_LENGTH).toInt(HEX).toByte()
                    index += ESCAPE_LENGTH
                }
                append(bytes.decodeUtf8OrNull(size) ?: return null)
            }
        }
    }

    private fun ByteArray.decodeUtf8OrNull(size: Int): String? =
        runCatching { decodeToString(0, size, throwOnInvalidSequence = true) }.getOrNull()

    private fun StringBuilder.appendEscaped(text: String) {
        text.encodeToByteArray().forEach { byte ->
            val code = byte.toInt() and BYTE_MASK
            append('%').append(HEX_DIGITS[code shr HIGH_BITS]).append(HEX_DIGITS[code and LOW_MASK])
        }
    }

    private fun isHexDigit(c: Char): Boolean = c in '0'..'9' || c in 'A'..'F' || c in 'a'..'f'
}
