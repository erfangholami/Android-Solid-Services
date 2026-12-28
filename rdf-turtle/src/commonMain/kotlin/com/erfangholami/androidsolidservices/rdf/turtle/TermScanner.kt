package com.erfangholami.androidsolidservices.rdf.turtle

import com.erfangholami.androidsolidservices.rdf.RdfSyntaxException

internal class TermScanner(private val text: String, private val strict: Boolean) {

    enum class NumberKind { INTEGER, DECIMAL, DOUBLE }

    var position: Int = if (text.startsWith(BYTE_ORDER_MARK)) 1 else 0
        private set

    val atEnd: Boolean get() = position >= text.length

    val atEndOfLine: Boolean get() = atEnd || text[position] == '\n' || text[position] == '\r'

    fun peek(offset: Int = 0): Char = if (position + offset < text.length) text[position + offset] else END

    fun advance(count: Int = 1) {
        position += count
    }

    fun fail(message: String, at: Int = position): Nothing {
        val before = text.take(at)
        throw RdfSyntaxException(message, before.count { it == '\n' } + 1, before.length - before.lastIndexOf('\n'))
    }

    fun failAtUnexpected(expected: String): Nothing =
        fail("Expected $expected but found ${if (atEnd) "the end of the document" else "'${text[position]}'"}")

    fun expect(c: Char) {
        if (atEnd || peek() != c) failAtUnexpected("'$c'")
        position++
    }

    fun skipBlanks() {
        while (!atEnd) {
            when (text[position]) {
                ' ', '\t', '\r', '\n' -> position++
                '#' -> skipComment()
                else -> return
            }
        }
    }

    fun skipSpaces() {
        while (peek() == ' ' || peek() == '\t') position++
    }

    fun skipComment() {
        while (!atEndOfLine) position++
    }

    fun iriReference(): String {
        val start = position
        if (peek() != '<') failAtUnexpected("an IRI")
        position++
        val value = Collector()
        while (true) {
            if (atEndOfLine) fail("The IRI has no closing '>'", start)
            when {
                text[position] == '>' -> return value.finish(closing = 1)
                text[position] == '\\' && (strict || unicodeEscape() != null) -> value.replace(::readUnicodeEscape)
                else -> value.keep()
            }
            if (strict && value.last().isIllegalInIri()) fail("The IRI has an illegal character", position - 1)
        }
    }

    fun string(longQuotes: Boolean): String {
        val start = position
        val quote = peek()
        val closing = if (longQuotes && peek(1) == quote && peek(2) == quote) LONG_QUOTE else 1
        position += closing
        val value = Collector()
        while (true) {
            if (atEnd) fail("The string has no closing quote", start)
            val c = text[position]
            when {
                c == quote && (closing == 1 || (peek(1) == quote && peek(2) == quote)) -> return value.finish(closing)
                c == '\\' -> value.replace(::readEscape)
                closing == 1 && (c == '\n' || c == '\r') -> fail("The string has no closing quote", start)
                else -> value.keep()
            }
        }
    }

    fun languageTag(): String {
        position++
        val start = position
        while (peek().isLetterCharacter()) position++
        if (position == start) failAtUnexpected("a language tag")
        while (peek() == '-') {
            val part = ++position
            while (peek().isLetterCharacter() || peek().isDigitCharacter()) position++
            if (position == part) failAtUnexpected("the next part of the language tag")
        }
        return text.substring(start, position)
    }

    fun blankNodeLabel(): String {
        position += 2
        val start = position
        if (atEnd || !(isNameStart(text.codePointFrom(start)) || peek().isDigitCharacter())) failAtUnexpected("a blank node label")
        skipName()
        return text.substring(start, position)
    }

    fun word(): String {
        val start = position
        if (!atEnd && isLetter(text.codePointFrom(start))) skipName()
        return text.substring(start, position)
    }

    fun localName(): String {
        val value = StringBuilder()
        var dots = 0
        while (startsLocalNamePart(position + dots, first = value.isEmpty())) {
            value.append(text, position, position + dots)
            position += dots
            readLocalNamePart(value)
            dots = 0
            while (peek(dots) == '.') dots++
        }
        return value.toString()
    }

    private fun startsLocalNamePart(index: Int, first: Boolean): Boolean {
        if (index >= text.length) return false
        val code = text.codePointFrom(index)
        return text[index] in LOCAL_MARKS || if (first) isNameStart(code) || text[index].isDigitCharacter() else isNamePart(code)
    }

    private fun readLocalNamePart(into: StringBuilder) {
        when (text[position]) {
            '\\' -> {
                if (peek(1) !in LOCAL_ESCAPES) fail("The name has an illegal escape")
                into.append(peek(1))
                position += 2
            }

            '%' -> {
                if (peek(1).hexValue() < 0 || peek(2).hexValue() < 0) fail("The name has an illegal '%'")
                into.append(text, position, position + PERCENT_WIDTH)
                position += PERCENT_WIDTH
            }

            else -> {
                val width = charactersIn(text.codePointFrom(position))
                into.append(text, position, position + width)
                position += width
            }
        }
    }

    fun number(): Pair<String, NumberKind> {
        val start = position
        var kind = NumberKind.INTEGER
        if (peek() == '+' || peek() == '-') position++
        val whole = skipDigits()
        val hasFraction = peek(1).isDigitCharacter() || (whole > 0 && exponentWidth(offset = 1) > 0)
        if (peek() == '.' && hasFraction) {
            position++
            skipDigits()
            kind = NumberKind.DECIMAL
        }
        if (whole == 0 && kind == NumberKind.INTEGER) failAtUnexpected("a number")
        val exponent = exponentWidth(offset = 0)
        if (exponent > 0) {
            position += exponent
            kind = NumberKind.DOUBLE
        }
        return text.substring(start, position) to kind
    }

    private fun skipDigits(): Int {
        val start = position
        while (peek().isDigitCharacter()) position++
        return position - start
    }

    private fun exponentWidth(offset: Int): Int {
        if (peek(offset) != 'e' && peek(offset) != 'E') return 0
        val digits = if (peek(offset + 1) == '+' || peek(offset + 1) == '-') offset + 2 else offset + 1
        var end = digits
        while (peek(end).isDigitCharacter()) end++
        return if (end == digits) 0 else end - offset
    }

    private fun skipName() {
        var end = position
        while (end < text.length && (text[end] == '.' || isNamePart(text.codePointFrom(end)))) {
            end += charactersIn(text.codePointFrom(end))
        }
        while (end > position && text[end - 1] == '.') end--
        position = end
    }

    private fun readEscape(into: StringBuilder) {
        if (peek(1) == 'u' || peek(1) == 'U') return readUnicodeEscape(into)
        into.append(ESCAPES[peek(1)] ?: fail("The string has an illegal escape"))
        position += 2
    }

    private fun readUnicodeEscape(into: StringBuilder) {
        val code = unicodeEscape()
        if (code == null || (strict && code in SURROGATES)) fail("The text has an illegal unicode escape")
        into.appendCodePointValue(code)
        position += if (peek(1) == 'u') SHORT_ESCAPE else LONG_ESCAPE
    }

    private fun unicodeEscape(): Int? = when (peek(1)) {
        'u' -> text.hexCodePoint(position + 2, SHORT_ESCAPE - 2)
        'U' -> text.hexCodePoint(position + 2, LONG_ESCAPE - 2)
        else -> null
    }

    private inner class Collector {
        private val start = position
        private var changed: StringBuilder? = null

        fun keep() {
            changed?.append(text[position])
            position++
        }

        fun replace(read: (StringBuilder) -> Unit) {
            read(changed ?: StringBuilder(text.substring(start, position)).also { changed = it })
        }

        fun last(): Char = changed?.last() ?: text[position - 1]

        fun finish(closing: Int): String {
            val value = changed?.toString() ?: text.substring(start, position)
            position += closing
            return value
        }
    }

    private companion object {
        const val BYTE_ORDER_MARK = "\uFEFF"
        const val END = '\u0000'
        const val LONG_QUOTE = 3
        const val PERCENT_WIDTH = 3
        const val SHORT_ESCAPE = 6
        const val LONG_ESCAPE = 10
        const val LOCAL_MARKS = ":%\\"
        const val LOCAL_ESCAPES = "_~.-!$&'()*+,;=/?#@%"
        val ESCAPES = mapOf(
            't' to '\t', 'b' to '\b', 'n' to '\n', 'r' to '\r', 'f' to '\u000C', '"' to '"', '\'' to '\'', '\\' to '\\',
        )
    }
}
