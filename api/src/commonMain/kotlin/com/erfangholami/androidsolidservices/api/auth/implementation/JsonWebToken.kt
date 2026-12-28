package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** A JSON Web Token (RFC 7519) with a signature (RFC 7515). */
internal class JsonWebToken private constructor(
    val header: JsonObject,
    val claims: JsonObject,
    private val signedText: String,
    private val signature: ByteArray,
) {

    /** Says whether the owner of [key] signed this token. */
    fun isSignedWith(key: PublicJwk): Boolean {
        val algorithm = JwsAlgorithm.of(header.text("alg")) ?: return false
        val native = when (key) {
            is PublicJwk.Rsa -> signature.takeIf { algorithm.curve == null }
            is PublicJwk.Ec -> signature.takeIf { algorithm.curve == key.curve }?.let { ecdsaDerOf(it, key.curve) }
        }
        return native != null && isSignatureOf(key, algorithm, signedText.encodeToByteArray(), native)
    }

    companion object {
        private const val PARTS = 3

        /** Reads [text]. Returns `null` when it is not a token with a signature. */
        fun parse(text: String): JsonWebToken? {
            val parts = text.split('.')
            if (parts.size != PARTS) return null
            return JsonWebToken(
                header = parts[0].toJsonObject() ?: return null,
                claims = parts[1].toJsonObject() ?: return null,
                signedText = text.substringBeforeLast('.'),
                signature = parts[2].fromBase64Url() ?: return null,
            )
        }

        /** Returns the text of a new token that [key] signs. */
        fun signed(header: JsonObject, claims: JsonObject, key: ProofKey): String {
            val signedText = listOf(header, claims).joinToString(".") { it.toString().encodeToByteArray().toBase64Url() }
            val native = key.sign(signedText.encodeToByteArray())
            val signature = key.algorithm.curve?.let { ecdsaPairOf(native, it) } ?: native
            return "$signedText.${signature.toBase64Url()}"
        }

        private fun String.toJsonObject(): JsonObject? = try {
            fromBase64Url()?.let { Json.parseToJsonElement(it.decodeToString()) } as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }

        private fun ecdsaPairOf(der: ByteArray, curve: EcCurve): ByteArray =
            Der.decode(der).map { it.toUnsigned(curve.coordinateSize) }.reduce(ByteArray::plus)

        private fun ecdsaDerOf(pair: ByteArray, curve: EcCurve): ByteArray? {
            val size = curve.coordinateSize
            if (pair.size != 2 * size) return null
            val numbers = listOf(pair.copyOfRange(0, size), pair.copyOfRange(size, 2 * size)).map { it.toUnsigned() }
            return if (numbers.any { it.isEmpty() }) null else Der.encode(numbers)
        }
    }
}
