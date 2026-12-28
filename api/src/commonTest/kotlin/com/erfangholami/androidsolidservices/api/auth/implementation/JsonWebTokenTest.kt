package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The examples of RFC 7515 (appendix A) and RFC 7520 (section 4), and tokens with new keys. */
class JsonWebTokenTest {

    private fun keyOf(json: String): PublicJwk = assertNotNull(PublicJwk.of(Json.parseToJsonElement(json).jsonObject))

    private fun verifies(key: PublicJwk, algorithm: String, signedText: String, signature: String): Boolean = isSignatureOf(
        key = key,
        algorithm = assertNotNull(JwsAlgorithm.of(algorithm)),
        content = signedText.encodeToByteArray(),
        signature = nativeSignature(key, assertNotNull(signature.fromBase64Url())),
    )

    private fun nativeSignature(key: PublicJwk, signature: ByteArray): ByteArray {
        if (key is PublicJwk.Rsa) return signature
        val half = signature.size / 2
        return Der.encode(listOf(signature.copyOfRange(0, half), signature.copyOfRange(half, signature.size)))
    }

    @Test
    fun `RFC 7515 A 2 has a signature with RS256`() {
        val token = assertNotNull(JsonWebToken.parse("eyJhbGciOiJSUzI1NiJ9.$CLAIMS_OF_JOE.$RS256_SIGNATURE"))

        assertEquals("joe", token.claims.text("iss"))
        assertEquals(1_300_819_380L, token.claims.number("exp"))
        assertTrue(token.isSignedWith(keyOf(RS256_KEY)))
        assertFalse(token.isSignedWith(keyOf(ES256_KEY)))
    }

    @Test
    fun `RFC 7515 A 3 has a signature with ES256`() {
        val token = assertNotNull(JsonWebToken.parse("eyJhbGciOiJFUzI1NiJ9.$CLAIMS_OF_JOE.$ES256_SIGNATURE"))

        assertTrue(token.isSignedWith(keyOf(ES256_KEY)))
        assertFalse(token.isSignedWith(keyOf(RS256_KEY)))
        assertFalse(token.isSignedWith(softwareKey(JwsAlgorithm.ES256).publicKey))
    }

    @Test
    fun `RFC 7520 has signatures with RS256 and ES512`() {
        assertTrue(verifies(keyOf(FRODO_RSA_KEY), "RS256", "$FRODO_RS256_HEADER.$FRODO_TEXT", FRODO_RS256_SIGNATURE))
        assertTrue(verifies(keyOf(BILBO_EC_KEY), "ES512", "$FRODO_ES512_HEADER.$FRODO_TEXT", FRODO_ES512_SIGNATURE))
        assertFalse(verifies(keyOf(BILBO_EC_KEY), "ES512", "$FRODO_ES512_HEADER.$FRODO_TEXT.", FRODO_ES512_SIGNATURE))
    }

    @Test
    fun `a new token has the signature of its key`() {
        val claims = buildJsonObject { put("sub", "Zoë") }
        listOf(JwsAlgorithm.ES256, JwsAlgorithm.ES384, JwsAlgorithm.ES512, JwsAlgorithm.RS256, JwsAlgorithm.RS512).forEach {
            val key = softwareKey(it)

            val text = JsonWebToken.signed(buildJsonObject { put("alg", it.name) }, claims, key)

            val token = assertNotNull(JsonWebToken.parse(text), it.name)
            assertEquals("Zoë", token.claims.text("sub"), it.name)
            assertTrue(token.isSignedWith(key.publicKey), it.name)
            val copy = keyOf(key.publicKey.toJson().toString())
            assertTrue(token.isSignedWith(copy), it.name)
            assertFalse(token.isSignedWith(softwareKey(it).publicKey), it.name)
            key.algorithm.curve?.let { curve ->
                assertEquals(2 * curve.coordinateSize, text.substringAfterLast('.').fromBase64Url()?.size, it.name)
            }
        }
    }

    @Test
    fun `a changed token has no signature`() {
        val key = softwareKey(JwsAlgorithm.ES256)
        val text = JsonWebToken.signed(buildJsonObject { put("alg", "ES256") }, buildJsonObject { put("sub", "alice") }, key)
        val (header, _, signature) = text.split('.')
        val other = buildJsonObject { put("sub", "bob") }.toString().encodeToByteArray().toBase64Url()

        assertFalse(assertNotNull(JsonWebToken.parse("$header.$other.$signature")).isSignedWith(key.publicKey))
        val half = signature.fromBase64Url()!!.copyOf(32).toBase64Url()
        assertFalse(assertNotNull(JsonWebToken.parse(text.substringBeforeLast('.') + ".$half")).isSignedWith(key.publicKey))
        val zeros = ByteArray(64).toBase64Url()
        assertFalse(assertNotNull(JsonWebToken.parse(text.substringBeforeLast('.') + ".$zeros")).isSignedWith(key.publicKey))
    }

    @Test
    fun `the token cannot select a weak check`() {
        val key = softwareKey(JwsAlgorithm.RS256)
        fun tokenWith(algorithm: String) = assertNotNull(
            JsonWebToken.parse(JsonWebToken.signed(buildJsonObject { put("alg", algorithm) }, buildJsonObject {}, key)),
        )

        assertTrue(tokenWith("RS256").isSignedWith(key.publicKey))
        listOf("none", "HS256", "ES256", "rs256", "").forEach { assertFalse(tokenWith(it).isSignedWith(key.publicKey), it) }
    }

    @Test
    fun `a text that is no token has no claims`() {
        val header = "eyJhbGciOiJSUzI1NiJ9"
        listOf("", "a.b", "a.b.c", "$header.$CLAIMS_OF_JOE", "$header.W10.AA", "$header.$CLAIMS_OF_JOE.*", "$header.a.b.c.d").forEach {
            assertNull(JsonWebToken.parse(it), it)
        }
    }

    @Test
    fun `a key that the library cannot use is no key`() {
        fun parse(json: String) = PublicJwk.of(Json.parseToJsonElement(json).jsonObject)

        assertNull(parse("{}"))
        assertNull(parse("""{"kty":"oct","k":"AAAA"}"""))
        assertNull(parse("""{"kty":"EC","crv":"secp256k1","x":"AAAA","y":"AAAA"}"""))
        assertNull(parse("""{"kty":"EC","crv":"P-256","x":"AAAA"}"""))
        assertNull(parse("""{"kty":"EC","crv":"P-256","x":"${ByteArray(33) { 1 }.toBase64Url()}","y":"AAAA"}"""))
        assertNull(parse("""{"kty":"RSA","n":"${ByteArray(128) { 1 }.toBase64Url()}","e":"AQAB"}"""), "1024 bits are too few")
        assertFalse(isSignatureOf(assertNotNull(parse(OFF_CURVE_KEY)), JwsAlgorithm.ES256, ByteArray(1), Der.encode(listOf(ONE, ONE))))
    }

    @Test
    fun `numbers have the form of DER`() {
        val long = ByteArray(256) { -1 }

        assertContentEquals(byteArrayOf(0x30, 6, 2, 1, 1, 2, 1, 0x7F), Der.encode(listOf(ONE, byteArrayOf(0, 0x7F))))
        assertContentEquals(byteArrayOf(0x30, 4, 2, 2, 0, -128), Der.encode(listOf(byteArrayOf(-128))))
        assertContentEquals(byteArrayOf(0x30, -126, 1, 5, 2, -126, 1, 1, 0, -1), Der.encode(listOf(long)).copyOf(10))
        listOf(listOf(ONE), listOf(ONE, long), listOf(long, ByteArray(66) { 3 }, ONE)).forEach { numbers ->
            val decoded = Der.decode(Der.encode(numbers))
            assertEquals(numbers.map { it.toList() }, decoded.map { it.toList() })
        }
    }

    @Test
    fun `bytes that are not DER give an error`() {
        listOf(
            byteArrayOf(),
            byteArrayOf(0x31, 0),
            byteArrayOf(0x30, 3, 2, 1),
            byteArrayOf(0x30, 3, 2, 1, 1, 0),
            byteArrayOf(0x30, 3, 4, 1, 1),
            byteArrayOf(0x30, -128, 0, 0),
            byteArrayOf(0x30, -124, -1, -1, -1, -1),
        ).forEach { bytes ->
            assertNotNull(runCatching { Der.decode(bytes) }.exceptionOrNull() as? IllegalArgumentException, "${bytes.toList()}")
        }
    }

    private companion object {
        val ONE = byteArrayOf(1)

        const val CLAIMS_OF_JOE =
            "eyJpc3MiOiJqb2UiLA0KICJleHAiOjEzMDA4MTkzODAsDQogImh0dHA6Ly9leGFtcGxlLmNvbS9pc19yb290Ijp0cnVlfQ"

        const val RS256_MODULUS =
            "ofgWCuLjybRlzo0tZWJjNiuSfb4p4fAkd_wWJcyQoTbji9k0l8W26mPddxHmfHQp-Vaw-4qPCJrcS2mJPMEzP1Pt0Bm4d4QlL-yR" +
            "T-SFd2lZS-pCgNMsD1W_YpRPEwOWvG6b32690r2jZ47soMZo9wGzjb_7OMg0LOL-bSf63kpaSHSXndS5z5rexMdbBYUsLA9e-KXB" +
            "dQOS-UTo7WTBEMa2R2CapHg665xsmtdVMTBQY4uDZlxvb3qCo5ZwKh9kG4LT6_I5IhlJH7aGhyxXFvUK-DWNmoudF8NAco9_h9ia" +
            "GNj8q2ethFkMLs91kzk2PAcDTW9gb54h4FRWyuXpoQ"

        const val RS256_KEY = """{"kty":"RSA","e":"AQAB","n":"$RS256_MODULUS"}"""

        const val RS256_SIGNATURE =
            "cC4hiUPoj9Eetdgtv3hF80EGrhuB__dzERat0XF9g2VtQgr9PJbu3XOiZj5RZmh7AAuHIm4Bh-0Qc_lF5YKt_O8W2F" +
                "p5jujGbds9uJdbF9CUAr7t1dnZcAcQjbKBYNX4BAynRFdiuB--f_nZLgrnbyTyWzO75vRK5h6xBArLIARNPvkSjtQB" +
                "MHlb1L07Qe7K0GarZRmB_eSN9383LcOLn6_dO--xi12jzDwusC-eOkHWEsqtFZESc6BfI7noOPqvhJ1phCnvWh6IeY" +
                "I2w9QOYEUipUTI8np6LbgGY9Fs98rqVt5AXLIhWkWywlVmtVrBp0igcN_IoypGlUPQGe77Rw"

        const val ES256_KEY = """
            {"kty":"EC","crv":"P-256","x":"f83OJ3D2xF1Bg8vub9tLe1gHMzV76e8Tus9uPHvRVEU","y":"x_FEzRu9m36HLN_tue659LNpXW6pCyStikYjKIWI5a0"}
        """

        const val OFF_CURVE_KEY = """
            {"kty":"EC","crv":"P-256","x":"f83OJ3D2xF1Bg8vub9tLe1gHMzV76e8Tus9uPHvRVEU","y":"y_FEzRu9m36HLN_tue659LNpXW6pCyStikYjKIWI5a0"}
        """

        const val ES256_SIGNATURE =
            "DtEhU3ljbEg8L38VWAfUAqOyKAM6-Xx-F4GawxaepmXFCgfTjDxw5djxLa8ISlSApmWQxfKTUJqPP3-Kg6NU1Q"

        const val FRODO_TEXT =
            "SXTigJlzIGEgZGFuZ2Vyb3VzIGJ1c2luZXNzLCBGcm9kbywgZ29pbmcgb3V0IHlvdXIgZG9vci4gWW91IHN0ZXAgb2" +
                "50byB0aGUgcm9hZCwgYW5kIGlmIHlvdSBkb24ndCBrZWVwIHlvdXIgZmVldCwgdGhlcmXigJlzIG5vIGtub3dpbmcg" +
                "d2hlcmUgeW91IG1pZ2h0IGJlIHN3ZXB0IG9mZiB0by4"

        const val FRODO_MODULUS =
            "n4EPtAOCc9AlkeQHPzHStgAbgs7bTZLwUBZdR8_KuKPEHLd4rHVTeT-O-XV2jRojdNhxJWTDvNd7nqQ0VEiZQHz_AJmSCpMaJMRB" +
            "SFKrKb2wqVwGU_NsYOYL-QtiWN2lbzcEe6XC0dApr5ydQLrHqkHHig3RBordaZ6Aj-oBHqFEHYpPe7Tpe-OfVfHd1E6cS6M1FZcD" +
            "1NNLYD5lFHpPI9bTwJlsde3uhGqC0ZCuEHg8lhzwOHrtIQbS0FVbb9k3-tVTU4fg_3L_vniUFAKwuCLqKnS2BYwdq_mzSnbLY7h_" +
            "qixoR7jig3__kRhuaxwUkRz5iaiQkqgc5gHdrNP5zw"

        const val FRODO_RSA_KEY = """{"kty":"RSA","e":"AQAB","n":"$FRODO_MODULUS"}"""

        const val FRODO_RS256_HEADER = "eyJhbGciOiJSUzI1NiIsImtpZCI6ImJpbGJvLmJhZ2dpbnNAaG9iYml0b24uZXhhbXBsZSJ9"

        const val FRODO_RS256_SIGNATURE =
            "MRjdkly7_-oTPTS3AXP41iQIGKa80A0ZmTuV5MEaHoxnW2e5CZ5NlKtainoFmKZopdHM1O2U4mwzJdQx996ivp83xu" +
                "glII7PNDi84wnB-BDkoBwA78185hX-Es4JIwmDLJK3lfWRa-XtL0RnltuYv746iYTh_qHRD68BNt1uSNCrUCTJDt5a" +
                "AE6x8wW1Kt9eRo4QPocSadnHXFxnt8Is9UzpERV0ePPQdLuW3IS_de3xyIrDaLGdjluPxUAhb6L2aXic1U12podGU0" +
                "KLUQSE_oI-ZnmKJ3F4uOZDnd6QZWJushZ41Axf_fcIe8u9ipH84ogoree7vjbU5y18kDquDg"

        const val BILBO_X = "AHKZLLOsCOzz5cY97ewNUajB957y-C-U88c3v13nmGZx6sYl_oJXu9A5RkTKqjqvjyekWF-7ytDyRXYgCF5cj0Kt"

        const val BILBO_Y = "AdymlHvOiLxXkEhayXQnNCvDX4h9htZaCJN34kfmC6pV5OhQHiraVySsUdaQkAgDPrwQrJmbnX9cwlGfP-HqHZR1"

        const val BILBO_EC_KEY = """{"kty":"EC","crv":"P-521","x":"$BILBO_X","y":"$BILBO_Y"}"""

        const val FRODO_ES512_HEADER = "eyJhbGciOiJFUzUxMiIsImtpZCI6ImJpbGJvLmJhZ2dpbnNAaG9iYml0b24uZXhhbXBsZSJ9"

        const val FRODO_ES512_SIGNATURE =
            "AE_R_YZCChjn4791jSQCrdPZCNYqHXCTZH0-JZGYNlaAjP2kqaluUIIUnC9qvbu9Plon7KRTzoNEuT4Va2cmL1eJAQ" +
                "y3mtPBu_u_sDDyYjnAMDxXPn7XrT0lw-kvAD890jl8e2puQens_IEKBpHABlsbEPX6sFY8OcGDqoRuBomu9xQ2"
    }
}
