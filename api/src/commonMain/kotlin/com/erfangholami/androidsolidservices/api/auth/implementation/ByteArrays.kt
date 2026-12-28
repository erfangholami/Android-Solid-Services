package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlin.io.encoding.Base64

private val base64Url = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

/** Returns these bytes in the form that JSON Web Signature uses (RFC 7515, section 2). */
internal fun ByteArray.toBase64Url(): String = base64Url.encode(this)

/** Returns the bytes of this text, or `null` when it is not in the form that [toBase64Url] writes. */
internal fun String.fromBase64Url(): ByteArray? = try {
    base64Url.decode(this)
} catch (_: IllegalArgumentException) {
    null
}

/**
 * Returns this whole number without zeros at its start.
 *
 * @param size the size of the result. The function puts zeros in front of a shorter number.
 */
internal fun ByteArray.toUnsigned(size: Int = 0): ByteArray {
    val start = indexOfFirst { it != 0.toByte() }.let { if (it == -1) this.size else it }
    val digits = copyOfRange(start, this.size)
    require(size == 0 || digits.size <= size) { "The number has more than $size bytes." }
    return ByteArray((size - digits.size).coerceAtLeast(0)) + digits
}
