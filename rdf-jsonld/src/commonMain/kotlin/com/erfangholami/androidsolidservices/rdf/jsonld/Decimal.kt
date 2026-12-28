package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.RdfSyntaxException

internal class Decimal private constructor(private val negative: Boolean, private val digits: String, private val point: Int) {

    val isShortInteger: Boolean get() = point >= digits.length && point <= MAX_INTEGER_DIGITS

    private val sign: String get() = if (negative) "-" else ""

    fun toIntegerText(): String = if (digits.isEmpty()) "0" else sign + digits.padEnd(point, '0')

    fun toDoubleText(): String {
        val rounded = rounded(MAX_DOUBLE_DIGITS)
        if (rounded.digits.isEmpty()) return "0.0E0"
        return "$sign${rounded.digits[0]}.${rounded.digits.drop(1).ifEmpty { "0" }}E${rounded.point - 1}"
    }

    fun toJavaScriptText(): String {
        val double = "${sign}0.${digits}E$point".toDouble()
        val shortest = if (digits.length <= EXACT_DOUBLE_DIGITS || double.isInfinite()) this else parse(double.toString())
        return shortest.javaScriptText()
    }

    private fun javaScriptText(): String = when {
        digits.isEmpty() || isShortInteger -> toIntegerText()
        point in 1..MAX_INTEGER_DIGITS -> sign + digits.take(point) + "." + digits.drop(point)
        point in MIN_PLAIN_POINT..0 -> sign + "0." + "0".repeat(-point) + digits
        else -> buildString {
            append(sign).append(digits[0])
            if (digits.length > 1) append('.').append(digits.drop(1))
            append(if (point > 0) "e+" else "e").append(point - 1)
        }
    }

    private fun rounded(length: Int): Decimal {
        if (digits.length <= length) return this
        val kept = (digits.take(length).toLong() + if (digits[length] >= '5') 1 else 0).toString()
        return Decimal(negative, kept.trimEnd('0'), point + kept.length - length)
    }

    companion object {
        private const val EXACT_DOUBLE_DIGITS = 15
        private const val MAX_DOUBLE_DIGITS = 16
        private const val MAX_INTEGER_DIGITS = 21
        private const val MIN_PLAIN_POINT = -5
        private val EXPONENTS = -9999..9999

        fun parse(text: String): Decimal {
            val number = text.lowercase()
            val mantissa = number.substringBefore('e').removePrefix("-")
            val exponent = number.substringAfter('e', missingDelimiterValue = "0").toIntOrNull()?.takeIf { it in EXPONENTS }
                ?: throw RdfSyntaxException("The number $text is too large or too small")
            val whole = mantissa.substringBefore('.')
            val all = whole + mantissa.substringAfter('.', missingDelimiterValue = "")
            val significant = all.trimStart('0')
            val digits = significant.trimEnd('0')
            if (digits.isEmpty()) return Decimal(negative = false, digits = "", point = 0)
            return Decimal(number.startsWith('-'), digits, whole.length + exponent - (all.length - significant.length))
        }
    }
}
