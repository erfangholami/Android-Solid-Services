package com.erfangholami.androidsolidservices.rdf.turtle

private const val MAX_CODE_POINT = 0x10FFFF
private const val SUPPLEMENTARY = 0x10000
private const val HIGH_SURROGATE = 0xD800
private const val LOW_SURROGATE = 0xDC00
private const val SURROGATE_BITS = 10
private const val SURROGATE_MASK = 0x3FF
private const val HEX = 16

internal val SURROGATES: IntRange = 0xD800..0xDFFF

private val LETTERS = listOf(
    0x41..0x5A, 0x61..0x7A, 0xC0..0xD6, 0xD8..0xF6, 0xF8..0x2FF, 0x370..0x37D, 0x37F..0x1FFF, 0x200C..0x200D,
    0x2070..0x218F, 0x2C00..0x2FEF, 0x3001..0xD7FF, 0xF900..0xFDCF, 0xFDF0..0xFFFD, 0x10000..0xEFFFF,
)
private val MARKS = listOf(0xB7..0xB7, 0x300..0x36F, 0x203F..0x2040)

internal fun isLetter(code: Int): Boolean = LETTERS.any { code in it }

internal fun isNameStart(code: Int): Boolean = code == '_'.code || isLetter(code)

internal fun isNamePart(code: Int): Boolean =
    code == '-'.code || code in '0'.code..'9'.code || isNameStart(code) || MARKS.any { code in it }

internal fun Char.isDigitCharacter(): Boolean = this in '0'..'9'

internal fun Char.isLetterCharacter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

internal fun Char.hexValue(): Int = when (this) {
    in '0'..'9' -> this - '0'
    in 'a'..'f' -> this - 'a' + 10
    in 'A'..'F' -> this - 'A' + 10
    else -> -1
}

internal fun String.codePointFrom(index: Int): Int {
    val high = this[index]
    if (!high.isHighSurrogate() || index + 1 >= length || !this[index + 1].isLowSurrogate()) return high.code
    return ((high.code - HIGH_SURROGATE) shl SURROGATE_BITS) + (this[index + 1].code - LOW_SURROGATE) + SUPPLEMENTARY
}

internal fun charactersIn(code: Int): Int = if (code >= SUPPLEMENTARY) 2 else 1

internal fun StringBuilder.appendCodePointValue(code: Int) {
    if (code < SUPPLEMENTARY) {
        append(code.toChar())
    } else {
        append((HIGH_SURROGATE + ((code - SUPPLEMENTARY) shr SURROGATE_BITS)).toChar())
        append((LOW_SURROGATE + ((code - SUPPLEMENTARY) and SURROGATE_MASK)).toChar())
    }
}

internal fun String.hexCodePoint(from: Int, width: Int): Int? {
    if (from + width > length) return null
    var code = 0L
    for (index in from until from + width) {
        val digit = this[index].hexValue()
        if (digit < 0) return null
        code = code * HEX + digit
    }
    return if (code > MAX_CODE_POINT) null else code.toInt()
}
