package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.rdf.Iri
import com.erfangholami.androidsolidservices.shared.concurrent.SharedMap
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.uuid.Uuid

/** Makes the DPoP proofs of one session (RFC 9449, section 4), and knows the last nonce of each server. */
internal class ProofSigner(private val key: ProofKey, private val now: () -> Long) {

    private val nonces = SharedMap<String, String>()

    private val header = buildJsonObject {
        put("typ", "dpop+jwt")
        put("alg", key.algorithm.name)
        put("jwk", publicKeyOf(key))
    }

    /**
     * Returns the proof for one request.
     *
     * @param uri the address, exactly as it is in the request. A server compares the texts.
     * @param accessToken the token that the request carries.
     */
    fun proof(httpMethod: String, uri: String, accessToken: String? = null): String {
        val claims = buildJsonObject {
            put("jti", Uuid.random().toString())
            put("htm", httpMethod)
            put("htu", uri.substringBefore('#').substringBefore('?'))
            put("iat", now() / MILLIS)
            nonces[originOf(uri)]?.let { put("nonce", it) }
            accessToken?.let { put("ath", sha256(it.encodeToByteArray()).toBase64Url()) }
        }
        return JsonWebToken.signed(header, claims, key)
    }

    /** Uses [nonce] in the next proofs for the server of [uri]. */
    fun updateNonce(uri: String, nonce: String) {
        nonces[originOf(uri)] = nonce
    }

    private fun originOf(uri: String): String = Iri.parse(uri).origin.orEmpty().lowercase()

    private companion object {
        const val MILLIS = 1000L

        /**
         * Returns the public part of [key] for the header of a proof.
         *
         * An RSA key names its algorithm too. This is optional (RFC 7517, section 4.4), but the Community Solid
         * Server refuses a proof without it.
         */
        fun publicKeyOf(key: ProofKey): JsonObject {
            val json = key.publicKey.toJson()
            return if (key.publicKey is PublicJwk.Rsa) JsonObject(json + ("alg" to JsonPrimitive(key.algorithm.name))) else json
        }
    }
}

/** Gives each session its [ProofSigner]. */
internal class ProofSigners(private val keyStore: ProofKeyStore, private val now: () -> Long) {

    private val signers = SharedMap<String, ProofSigner>()

    /** @param keyId the id of the key of the session, or `null` for a session from before these ids. */
    fun of(configuration: OidcConfiguration, keyId: String?): ProofSigner =
        signers.getOrPut(keyId ?: "issuer:${configuration.issuer}") {
            val algorithm = configuration.proofAlgorithm
                ?: throw OidcException(description = "The provider accepts no DPoP algorithm of the library.")
            ProofSigner(keyStore.key(keyId, algorithm), now)
        }

    fun delete(keyId: String) {
        keyStore.delete(keyId)
        signers.remove(keyId)
    }
}
