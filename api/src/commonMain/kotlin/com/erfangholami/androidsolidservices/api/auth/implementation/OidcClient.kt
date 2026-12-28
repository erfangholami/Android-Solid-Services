package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.CLIENT_AUTHENTICATION_CLIENT_ID
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.GRANT_TYPE_AUTHORIZATION_CODE
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.GRANT_TYPE_REFRESH_TOKEN
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.REGISTRATION_REQUEST_CLIENT_NAME
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.REGISTRATION_REQUEST_ID_TOKEN_SIGNED_RESPONSE_ALG
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.REGISTRATION_REQUEST_SUBJECT_TYPE_PUBLIC
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC
import com.erfangholami.androidsolidservices.api.transport.HttpExchange
import com.erfangholami.androidsolidservices.api.transport.SolidHttpClient
import com.erfangholami.androidsolidservices.api.transport.SolidRawResponse
import com.erfangholami.androidsolidservices.api.transport.addressOf
import com.erfangholami.androidsolidservices.api.transport.createHttpEngine
import com.erfangholami.androidsolidservices.rdf.Iri
import com.erfangholami.androidsolidservices.shared.http.HTTPAcceptType
import com.erfangholami.androidsolidservices.shared.http.HTTPHeaderName
import com.erfangholami.androidsolidservices.shared.telemetry.Telemetry
import com.erfangholami.androidsolidservices.shared.util.PlatformLog
import com.erfangholami.androidsolidservices.shared.util.encodeQueryValue
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.io.encoding.Base64

/**
 * Speaks with an OpenID provider: its document, the registration of the app, and the tokens.
 *
 * Each function throws an [OidcException] when the provider refuses, when its answer makes no sense, or when
 * there is no answer.
 *
 * @param tokenHttp the client for the token endpoint. It sends each request at most one time on a connection
 *   of its own, because a code and a refresh token work only one time.
 */
internal class OidcClient(
    private val signers: ProofSigners,
    private val now: () -> Long,
    private val http: SolidHttpClient = SolidHttpClient(),
    private val tokenHttp: SolidHttpClient = SolidHttpClient(engine = createHttpEngine(keepsConnections = false)),
) {

    /** Reads what the provider at the address [issuer] publishes about itself. */
    suspend fun discover(issuer: String): OidcConfiguration =
        OidcConfiguration.of(document("${issuer.trimEnd('/')}/.well-known/openid-configuration"))

    /** Reads a public JSON document of a provider. */
    suspend fun document(address: String): JsonObject {
        val response = answerOf("provider document") {
            HttpExchange(auth = null).anonymous("GET", secureAddressOf(address)) { attempt ->
                http.send(attempt.method, secureAddressOf(attempt.uri), accept = HTTPAcceptType.JSON)
            }
        }
        val json = if (response.isSuccessful()) response.json() else null
        return json ?: throw OidcException(description = "The provider gives no document (HTTP ${response.statusCode}).")
    }

    /** Gets an identity for the app at the provider. */
    suspend fun register(configuration: OidcConfiguration, appName: String, redirectUri: String): RegistrationResponse {
        val endpoint = configuration.registrationEndpoint
            ?: throw OidcException(description = "The provider does not register apps.")
        val request = RegistrationRequest(
            configuration = configuration,
            redirectUris = listOf(redirectUri),
            grantTypes = listOf(GRANT_TYPE_AUTHORIZATION_CODE, GRANT_TYPE_REFRESH_TOKEN),
            subjectType = REGISTRATION_REQUEST_SUBJECT_TYPE_PUBLIC,
            tokenEndpointAuthMethod = configuration.tokenEndpointAuthMethod,
            additionalParameters = mapOf(
                REGISTRATION_REQUEST_CLIENT_NAME to appName,
                REGISTRATION_REQUEST_ID_TOKEN_SIGNED_RESPONSE_ALG to configuration.idTokenAlgorithm,
            ),
        )
        val response = answerOf("registration endpoint") {
            http.send(
                method = "POST",
                uri = secureAddressOf(endpoint),
                contentType = HTTPAcceptType.JSON,
                accept = HTTPAcceptType.JSON,
                body = request.toJson().toString().encodeToByteArray(),
            )
        }
        return RegistrationResponse.of(request, response.jsonOrRefusal())
            ?: throw OidcException(description = "The answer to the registration has no client id.")
    }

    /**
     * Gets tokens for [request], in the name of the app that [session] belongs to.
     *
     * The function sends the request a second time only when the provider asked for a nonce, because then the
     * provider did not use the code or the refresh token (RFC 9449, section 8).
     *
     * @param keyId the id of the key for the DPoP proofs.
     */
    suspend fun tokens(session: OidcSession, request: TokenRequest, keyId: String?): TokenResponse {
        val signer = if (request.configuration.supportsDPoP) signers.of(request.configuration, keyId) else null
        var response = sendTokenRequest(session, request, signer, attempt = 1)
        if (signer != null && response.asksForNonce()) response = sendTokenRequest(session, request, signer, attempt = 2)
        return TokenResponse.of(request, response.jsonOrRefusal(), now())
            ?: throw OidcException(INVALID_TOKEN_RESPONSE, "The answer of the token endpoint has no token type.")
    }

    private suspend fun sendTokenRequest(
        session: OidcSession,
        request: TokenRequest,
        signer: ProofSigner?,
        attempt: Int,
    ): SolidRawResponse {
        val endpoint = secureAddressOf(request.configuration.tokenEndpoint)
        val secret = session.registration?.clientSecret
            ?.takeIf { request.configuration.tokenEndpointAuthMethod == TOKEN_ENDPOINT_AUTH_METHOD_CLIENT_SECRET_BASIC }
        val hasBareId = secret == null || signer != null
        val form = request.parameters() +
            if (hasBareId) listOf(CLIENT_AUTHENTICATION_CLIENT_ID to request.clientId) else emptyList()
        val headers = buildMap {
            secret?.let { put(HTTPHeaderName.AUTHORIZATION, basicCredentials(request.clientId, it)) }
            signer?.let { put(HTTPHeaderName.DPOP, it.proof("POST", endpoint)) }
        }
        val response = answerOf("token endpoint") {
            tokenHttp.send(
                method = "POST",
                uri = endpoint,
                contentType = HTTPAcceptType.FORM_URL_ENCODED,
                accept = HTTPAcceptType.JSON,
                body = formOf(form).encodeToByteArray(),
                headers = headers,
            )
        }
        response.headers[HTTPHeaderName.DPOP_NONCE]?.let { signer?.updateNonce(endpoint, it) }
        if (!response.isSuccessful()) {
            val error = response.json()?.text("error")
            Telemetry.log("solid.auth token endpoint status=${response.statusCode} error=$error attempt=$attempt")
        }
        return response
    }

    private suspend fun answerOf(source: String, send: suspend () -> SolidRawResponse): SolidRawResponse = try {
        send()
    } catch (e: CancellationException) {
        throw e
    } catch (e: OidcException) {
        throw e
    } catch (e: Exception) {
        val type = e::class.simpleName
        PlatformLog.warning(TAG, "There is no answer of the $source. The request can still have reached it.", e)
        Telemetry.log("solid.auth $source transport failure ($type)")
        throw OidcException(description = "There is no answer of the provider ($type).", cause = e)
    }

    private fun SolidRawResponse.asksForNonce(): Boolean =
        statusCode == HTTP_BAD_REQUEST && json()?.text("error") == "use_dpop_nonce" && headers[HTTPHeaderName.DPOP_NONCE] != null

    private fun SolidRawResponse.jsonOrRefusal(): JsonObject {
        val json = json()
        val error = if (statusCode == HTTP_TOO_MANY_REQUESTS) SessionErrors.RATE_LIMITED else json?.text("error")
        if (isSuccessful() && json != null && error == null) return json
        throw OidcException(
            error = error,
            description = json?.text("error_description") ?: "The provider gives no usable answer (HTTP $statusCode).",
            retryAfterSeconds = headers["Retry-After"]?.trim()?.toLongOrNull(),
        )
    }

    private fun SolidRawResponse.json(): JsonObject? = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject

    private fun basicCredentials(clientId: String, secret: String): String =
        "Basic " + Base64.encode("${encodeQueryValue(clientId)}:${encodeQueryValue(secret)}".encodeToByteArray())

    private fun formOf(parameters: List<Pair<String, String>>): String =
        parameters.joinToString("&") { (name, value) -> "${encodeQueryValue(name)}=${encodeQueryValue(value)}" }

    private companion object {
        const val TAG = "OidcClient"
        const val HTTP_BAD_REQUEST = 400
        const val HTTP_TOO_MANY_REQUESTS = 429
        const val INVALID_TOKEN_RESPONSE = "invalid_token_response"
    }
}

/**
 * Returns [address] in the form for a request.
 *
 * @throws OidcException when the connection is not secure. Only a server on this device can use `http`.
 */
internal fun secureAddressOf(address: String): String =
    addressOf(address).getOrNull()?.takeIf(::isSecure)
        ?: throw OidcException(description = "The provider names an address that is not a secure web address.")

private val NAMES_OF_THIS_DEVICE = setOf("localhost", "127.0.0.1", "[::1]")

private fun isSecure(address: String): Boolean {
    val iri = Iri.parse(address)
    return iri.scheme == "https" || iri.host in NAMES_OF_THIS_DEVICE
}

/**
 * Returns the address of the provider that a person typed, or `null` when it is not a secure web address.
 *
 * A name without a scheme gets `https`.
 */
internal fun issuerAddressOf(typed: String): String? {
    val text = typed.trim()
    if (text.isEmpty()) return null
    val address = if ("://" in text) text.substringBefore("://").lowercase() + "://" + text.substringAfter("://") else "https://$text"
    return address.takeIf { runCatching { secureAddressOf(it) }.isSuccess && ' ' !in it }
}
