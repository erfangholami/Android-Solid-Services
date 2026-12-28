package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlinx.serialization.json.add
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.putJsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ProofSignerTest {

    private val key = softwareKey(JwsAlgorithm.ES256)
    private val signer = ProofSigner(key) { 1_562_262_616_999L }

    private fun proof(uri: String, method: String = "GET", token: String? = null): JsonWebToken =
        assertNotNull(JsonWebToken.parse(signer.proof(method, uri, token)))

    @Test
    fun `a proof names the request and shows its key`() {
        val proof = proof("https://pod.example/notes/", method = "PUT")

        assertEquals("dpop+jwt", proof.header.text("typ"))
        assertEquals("ES256", proof.header.text("alg"))
        assertEquals("PUT", proof.claims.text("htm"))
        assertEquals("https://pod.example/notes/", proof.claims.text("htu"))
        assertEquals(1_562_262_616L, proof.claims.number("iat"))
        assertEquals(setOf("jti", "htm", "htu", "iat"), proof.claims.keys)
        assertTrue(proof.isSignedWith(assertNotNull(PublicJwk.of(proof.header.getValue("jwk").jsonObject))))
        assertEquals(setOf("kty", "crv", "x", "y"), proof.header.getValue("jwk").jsonObject.keys, "no private part")
    }

    @Test
    fun `an RSA key in a proof names its algorithm`() {
        val proof = assertNotNull(JsonWebToken.parse(ProofSigner(softwareKey(JwsAlgorithm.PS256)) { 0 }.proof("GET", "https://pod.example/")))

        val key = proof.header.getValue("jwk").jsonObject
        assertEquals(setOf("kty", "n", "e", "alg"), key.keys)
        assertEquals("PS256", key.text("alg"))
        assertTrue(proof.isSignedWith(assertNotNull(PublicJwk.of(key))))
    }

    @Test
    fun `each proof has its own id`() {
        assertNotEquals(proof("https://pod.example/").claims.text("jti"), proof("https://pod.example/").claims.text("jti"))
    }

    @Test
    fun `the address in a proof is the text of the request without its query and its fragment`() {
        mapOf(
            "https://pod.example/a?b=c" to "https://pod.example/a",
            "https://pod.example/a#b" to "https://pod.example/a",
            "https://pod.example/a#b?c" to "https://pod.example/a",
            "https://pod.example/caf%C3%A9%20one" to "https://pod.example/caf%C3%A9%20one",
            "https://pod.example/a%2Fb" to "https://pod.example/a%2Fb",
            "https://pod.example:8443" to "https://pod.example:8443",
        ).forEach { (request, named) -> assertEquals(named, proof(request).claims.text("htu")) }
    }

    @Test
    fun `the proof belongs to the access token of RFC 9449`() {
        val proof = proof("https://resource.example.org/protectedresource", token = "Kz~8mXK1EalYznwH-LC-1fBAo.4Ljp~zsPE_NeO.gxU")

        assertEquals("fUHyO2r2Z3DZ53EsNrWBb0xWXoaNy59IiKCAqksmQEo", proof.claims.text("ath"))
    }

    @Test
    fun `each server has its own nonce`() {
        signer.updateNonce("https://pod.example/a", "nonce-1")

        assertEquals("nonce-1", proof("https://POD.example/other?x").claims.text("nonce"))
        assertNull(proof("https://pod.example:8443/a").claims.text("nonce"))
        assertNull(proof("http://pod.example/a").claims.text("nonce"))
        signer.updateNonce("https://pod.example/b", "nonce-2")
        assertEquals("nonce-2", proof("https://pod.example/a").claims.text("nonce"))
    }

    @Test
    fun `the first algorithm that both sides know signs`() {
        fun algorithmFor(vararg names: String) = configurationOf {
            putJsonArray("dpop_signing_alg_values_supported") { names.forEach { add(it) } }
        }.proofAlgorithm

        assertEquals(JwsAlgorithm.ES256, algorithmFor("RS256", "ES256"))
        assertEquals(JwsAlgorithm.RS256, algorithmFor("PS256", "RS256"))
        assertEquals(JwsAlgorithm.PS256, algorithmFor("PS512", "PS256"))
        assertEquals(JwsAlgorithm.RS256, algorithmFor("RS256", "EdDSA"))
        assertNull(algorithmFor("EdDSA"))
    }

    @Test
    fun `a session keeps its signer until its key goes`() {
        val keys = FakeKeyStore()
        val signers = ProofSigners(keys) { 0L }
        val configuration = configurationOf()

        val signer = signers.of(configuration, "key-1")
        assertSame(signer, signers.of(configuration, "key-1"))
        assertNotEquals(signer, signers.of(configuration, "key-2"))
        assertNotEquals(signer, signers.of(configuration, null))
        signers.delete("key-1")

        assertEquals(setOf("key-2", null), keys.keys.keys)
        assertNotEquals(signer, signers.of(configuration, "key-1"))
        assertFailsWith<OidcException> {
            signers.of(configurationOf { putJsonArray("dpop_signing_alg_values_supported") { add("EdDSA") } }, "key-3")
        }
    }
}
