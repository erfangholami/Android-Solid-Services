package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.DPOP_SIGNING_ALG_VALUES_SUPPORTED
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.ID_TOKEN_SIGNING_ALG_VALUES_SUPPORTED
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.TOKEN_ENDPOINT_AUTH_METHODS_SUPPORTED
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.TOKEN_ENDPOINT_AUTH_METHOD_NONE
import com.erfangholami.androidsolidservices.rdf.Iri
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * The addresses of an OpenID provider.
 *
 * @property discoveryDoc what the provider publishes about itself, as OpenID Connect Discovery defines it.
 */
@Serializable
internal data class OidcConfiguration(
    val authorizationEndpoint: String,
    val tokenEndpoint: String,
    val registrationEndpoint: String? = null,
    val endSessionEndpoint: String? = null,
    val discoveryDoc: JsonObject? = null,
) {

    val issuer: String? get() = discoveryDoc?.text(ISSUER)

    val issuerHost: String get() = issuer?.let { Iri.parse(it).host }.orEmpty().ifEmpty { "unknown" }

    val jwksUri: String? get() = discoveryDoc?.text(JWKS_URI)

    val supportsDPoP: Boolean get() = discoveryDoc?.containsKey(DPOP_SIGNING_ALG_VALUES_SUPPORTED) == true

    /** The algorithm for the DPoP proofs, or `null` when the library has none that the provider accepts. */
    val proofAlgorithm: JwsAlgorithm?
        get() {
            val supported = discoveryDoc?.texts(DPOP_SIGNING_ALG_VALUES_SUPPORTED).orEmpty()
            return JwsAlgorithm.entries.firstOrNull { it.name in supported }
        }

    val idTokenAlgorithm: String
        get() {
            val supported = discoveryDoc?.texts(ID_TOKEN_SIGNING_ALG_VALUES_SUPPORTED).orEmpty()
            return ID_TOKEN_ALGORITHMS.map { it.name }.firstOrNull { it in supported }
                ?: supported.firstOrNull()
                ?: JwsAlgorithm.RS256.name
        }

    val tokenEndpointAuthMethod: String
        get() {
            val supported = discoveryDoc?.texts(TOKEN_ENDPOINT_AUTH_METHODS_SUPPORTED).orEmpty()
            return CLIENT_AUTH_METHODS.firstOrNull { it in supported }
                ?: supported.firstOrNull()
                ?: TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC
        }

    companion object {
        private const val ISSUER = "issuer"
        private const val JWKS_URI = "jwks_uri"
        private const val AUTHORIZATION_ENDPOINT = "authorization_endpoint"
        private const val TOKEN_ENDPOINT = "token_endpoint"

        private val CLIENT_AUTH_METHODS =
            listOf(TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC, TOKEN_ENDPOINT_AUTH_METHOD_NONE)

        private val ID_TOKEN_ALGORITHMS = listOf(
            JwsAlgorithm.RS256,
            JwsAlgorithm.ES256,
            JwsAlgorithm.RS384,
            JwsAlgorithm.ES384,
            JwsAlgorithm.RS512,
            JwsAlgorithm.ES512,
            JwsAlgorithm.PS256,
            JwsAlgorithm.PS384,
            JwsAlgorithm.PS512,
        )

        /**
         * Reads the document that a provider publishes.
         *
         * @throws OidcException when a field that a sign-in needs is absent.
         */
        fun of(document: JsonObject): OidcConfiguration {
            listOf(ISSUER, JWKS_URI).forEach { document.required(it) }
            return OidcConfiguration(
                authorizationEndpoint = document.required(AUTHORIZATION_ENDPOINT),
                tokenEndpoint = document.required(TOKEN_ENDPOINT),
                registrationEndpoint = document.text("registration_endpoint"),
                endSessionEndpoint = document.text("end_session_endpoint"),
                discoveryDoc = document,
            )
        }

        private fun JsonObject.required(name: String): String =
            text(name) ?: throw OidcException(description = "The document of the provider has no '$name'.")
    }
}

/** Returns `true` when both texts name the same provider. A `/` at the end makes no difference. */
internal fun isSameIssuer(a: String?, b: String?): Boolean = a != null && b != null && a.trimEnd('/') == b.trimEnd('/')
