package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A public key in the terms of JSON Web Key (RFC 7517 and RFC 7518, section 6). */
internal sealed interface PublicJwk {

    fun toJson(): JsonObject

    /** The point on [curve]. Each coordinate has the full size of the curve. */
    class Ec(val curve: EcCurve, x: ByteArray, y: ByteArray) : PublicJwk {

        val x: ByteArray = x.toUnsigned(curve.coordinateSize)

        val y: ByteArray = y.toUnsigned(curve.coordinateSize)

        override fun toJson(): JsonObject = buildJsonObject {
            put("kty", "EC")
            put("crv", curve.jwkName)
            put("x", x.toBase64Url())
            put("y", y.toBase64Url())
        }
    }

    class Rsa(modulus: ByteArray, exponent: ByteArray) : PublicJwk {

        val modulus: ByteArray = modulus.toUnsigned()

        val exponent: ByteArray = exponent.toUnsigned()

        override fun toJson(): JsonObject = buildJsonObject {
            put("kty", "RSA")
            put("n", modulus.toBase64Url())
            put("e", exponent.toBase64Url())
        }
    }

    companion object {
        private const val MIN_MODULUS_BYTES = 2048 / 8

        /** Reads [json]. Returns `null` when the library cannot use the key, or when the key is too weak. */
        fun of(json: JsonObject): PublicJwk? = when (json.text("kty")) {
            "EC" -> ecKeyOf(json)
            "RSA" -> rsaKeyOf(json)
            else -> null
        }

        private fun ecKeyOf(json: JsonObject): Ec? {
            val curve = EcCurve.entries.firstOrNull { it.jwkName == json.text("crv") } ?: return null
            val point = listOf("x", "y").mapNotNull { json.text(it)?.fromBase64Url() }
            return point.takeIf { it.size == 2 && it.all { part -> part.size <= curve.coordinateSize } }
                ?.let { (x, y) -> Ec(curve, x, y) }
        }

        private fun rsaKeyOf(json: JsonObject): Rsa? {
            val modulus = json.text("n")?.fromBase64Url() ?: return null
            val exponent = json.text("e")?.fromBase64Url() ?: return null
            return Rsa(modulus, exponent).takeIf { it.modulus.size >= MIN_MODULUS_BYTES }
        }
    }
}
