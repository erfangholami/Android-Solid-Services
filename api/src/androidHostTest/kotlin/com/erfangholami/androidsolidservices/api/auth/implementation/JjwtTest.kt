package com.erfangholami.androidsolidservices.api.auth.implementation

import io.jsonwebtoken.Claims
import io.jsonwebtoken.Jws
import io.jsonwebtoken.JwsHeader
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Jwks
import io.jsonwebtoken.security.SignatureAlgorithm
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.PrivateKey
import java.security.PublicKey
import io.jsonwebtoken.security.PublicJwk as JjwtKey

/**
 * JJWT signed and checked the tokens of the versions before this one. It gives a second opinion about the code
 * that took its place.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class JjwtTest {

    private val now = System.currentTimeMillis()

    private fun checked(proof: String): Jws<Claims> = Jwts.parser()
        .keyLocator { header -> (header as JwsHeader).jwk.toKey() }
        .build()
        .parseSignedClaims(proof)

    @Test
    fun `JJWT accepts the proofs of the library`() {
        JwsAlgorithm.entries.forEach { algorithm ->
            val key = softwareKey(algorithm)
            val signer = ProofSigner(key) { now }

            val proof = checked(signer.proof("PUT", "https://pod.example/caf%C3%A9?a=b", "token"))

            assertEquals(algorithm.name, proof.header.algorithm)
            assertEquals("dpop+jwt", proof.header.type)
            assertEquals("PUT", proof.payload["htm"])
            assertEquals("https://pod.example/caf%C3%A9", proof.payload["htu"])
            assertEquals(now / 1000, proof.payload.issuedAt.time / 1000)
        }
    }

    @Test
    fun `the library accepts the tokens of JJWT`() {
        JwsAlgorithm.entries.forEach { algorithm ->
            val signature = Jwts.SIG.get().forKey(algorithm.name) as SignatureAlgorithm
            val pair = signature.keyPair().build()
            val published = Jwks.json(Jwks.builder().key<PublicKey, PrivateKey>(pair.public).id("k1").build())
            val token = Jwts.builder().header().keyId("k1").and()
                .issuer(ISSUER).subject("opaque").claim("webid", ALICE).signWith(pair.private, signature).compact()

            val idToken = requireNotNull(IdToken.parse(token))
            val key = requireNotNull(PublicJwk.of(Json.parseToJsonElement(published).jsonObject))

            assertEquals("k1", idToken.keyId)
            assertEquals(ALICE, idToken.webId)
            assertTrue(algorithm.name, idToken.isSignedWith(key))
            assertFalse(algorithm.name, idToken.isSignedWith(softwareKey(algorithm).publicKey))
        }
    }

    @Test
    fun `both sides write a key in the same way`() {
        listOf(JwsAlgorithm.ES256, JwsAlgorithm.ES384, JwsAlgorithm.ES512, JwsAlgorithm.RS256).forEach { algorithm ->
            val key = softwareKey(algorithm).publicKey.toJson()

            val read = Jwks.parser().build().parse(key.toString())

            assertEquals(key, Json.parseToJsonElement(Jwks.json(read as JjwtKey<*>)))
        }
    }

    @Test
    fun `the numbers of a key always have the length of the curve`() {
        repeat(300) {
            val key = softwareKey(JwsAlgorithm.ES256).publicKey as PublicJwk.Ec

            assertArrayEquals(intArrayOf(32, 32), intArrayOf(key.x.size, key.y.size))
        }
    }
}
