package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.shared.util.decodeEscapesOrNull
import com.erfangholami.androidsolidservices.shared.util.encodeQueryValue
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** The request that the user answers in the browser (RFC 6749, section 4.1.1), with PKCE (RFC 7636). */
@Serializable
internal class AuthorizationRequest(
    val configuration: OidcConfiguration,
    val clientId: String,
    val responseType: String,
    val redirectUri: String,
    val scope: String? = null,
    val prompt: String? = null,
    val state: String? = null,
    val nonce: String? = null,
    val codeVerifier: String? = null,
    @SerialName("codeVerifierChallenge") val codeChallenge: String? = null,
    @SerialName("codeVerifierChallengeMethod") val codeChallengeMethod: String? = null,
    val responseMode: String? = null,
    val additionalParameters: Map<String, String> = emptyMap(),
) {
    /** The address of this request for the browser. */
    fun address(): String = configuration.authorizationEndpoint.withQuery(
        "redirect_uri" to redirectUri,
        "client_id" to clientId,
        "response_type" to responseType,
        "prompt" to prompt,
        "state" to state,
        "nonce" to nonce,
        "scope" to scope,
        "response_mode" to responseMode,
        "code_challenge" to codeChallenge,
        "code_challenge_method" to codeChallengeMethod,
    )
}

/** The answer that comes back with the redirect (RFC 6749, section 4.1.2). */
@Serializable
internal class AuthorizationResponse(
    val request: AuthorizationRequest,
    val state: String? = null,
    val code: String? = null,
    val scope: String? = null,
    @SerialName("additional_parameters") val additionalParameters: Map<String, String> = emptyMap(),
) {
    companion object {
        private val KNOWN = setOf("state", "code", "scope")

        fun of(request: AuthorizationRequest, parameters: Map<String, String>): AuthorizationResponse =
            AuthorizationResponse(
                request = request,
                state = parameters["state"],
                code = parameters["code"],
                scope = parameters["scope"],
                additionalParameters = parameters - KNOWN,
            )
    }
}

/** The request for an access token, with a code or with a refresh token (RFC 6749, sections 4.1.3 and 6). */
@Serializable
internal class TokenRequest(
    val configuration: OidcConfiguration,
    val clientId: String,
    val nonce: String? = null,
    val grantType: String,
    val redirectUri: String? = null,
    val scope: String? = null,
    val authorizationCode: String? = null,
    val refreshToken: String? = null,
    val codeVerifier: String? = null,
    val additionalParameters: Map<String, String> = emptyMap(),
) {
    /** The parameters of the form that goes to the provider. */
    fun parameters(): List<Pair<String, String>> = listOf(
        "grant_type" to grantType,
        "redirect_uri" to redirectUri,
        "code" to authorizationCode,
        "refresh_token" to refreshToken,
        "code_verifier" to codeVerifier,
        "scope" to scope,
    ).mapNotNull { (name, value) -> value?.let { name to it } } + additionalParameters.toList()
}

/**
 * The tokens that a provider gives (RFC 6749, section 5.1).
 *
 * @property accessTokenExpirationTime the end of the access token, in milliseconds since 1970.
 */
@Serializable
internal class TokenResponse(
    val request: TokenRequest,
    @SerialName("token_type") val tokenType: String? = null,
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("expires_at") val accessTokenExpirationTime: Long? = null,
    @SerialName("id_token") val idToken: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    val scope: String? = null,
    val additionalParameters: Map<String, String> = emptyMap(),
) {
    companion object {
        private const val MILLIS = 1000L
        private val KNOWN = setOf(
            "token_type",
            "access_token",
            "expires_at",
            "expires_in",
            "id_token",
            "refresh_token",
            "scope",
        )

        /** Reads the answer [json], which the client got at the time [now]. Returns `null` when it has no token type. */
        fun of(request: TokenRequest, json: JsonObject, now: Long): TokenResponse? = TokenResponse(
            request = request,
            tokenType = json.text("token_type") ?: return null,
            accessToken = json.text("access_token"),
            accessTokenExpirationTime = json.number("expires_in")?.let { now + it * MILLIS } ?: json.number("expires_at"),
            idToken = json.text("id_token"),
            refreshToken = json.text("refresh_token"),
            scope = json.text("scope"),
            additionalParameters = json.textsExcept(KNOWN),
        )
    }
}

/** The request for an identity of the app at a provider (RFC 7591, section 3.1). */
@Serializable
internal class RegistrationRequest(
    val configuration: OidcConfiguration,
    @SerialName("redirect_uris") val redirectUris: List<String>,
    @SerialName("application_type") val applicationType: String = "native",
    @SerialName("grant_types") val grantTypes: List<String>? = null,
    @SerialName("subject_type") val subjectType: String? = null,
    @SerialName("token_endpoint_auth_method") val tokenEndpointAuthMethod: String? = null,
    val additionalParameters: Map<String, String> = emptyMap(),
) {
    /** The document that goes to the provider. Each address is for the end of a sign-in and of a sign-out. */
    fun toJson(): JsonObject = buildJsonObject {
        listOf("redirect_uris", "post_logout_redirect_uris").forEach { name ->
            putJsonArray(name) { redirectUris.forEach { add(JsonPrimitive(it)) } }
        }
        put("application_type", applicationType)
        grantTypes?.let { types -> putJsonArray("grant_types") { types.forEach { add(JsonPrimitive(it)) } } }
        subjectType?.let { put("subject_type", it) }
        tokenEndpointAuthMethod?.let { put("token_endpoint_auth_method", it) }
        additionalParameters.forEach { (name, value) -> put(name, value) }
    }
}

/**
 * The identity of the app at a provider (RFC 7591, section 3.2.1).
 *
 * @property clientSecretExpiresAt the end of the secret in seconds since 1970. `0` means that it has no end.
 */
@Serializable
internal class RegistrationResponse(
    val request: RegistrationRequest,
    @SerialName("client_id") val clientId: String,
    @SerialName("client_id_issued_at") val clientIdIssuedAt: Long? = null,
    @SerialName("client_secret") val clientSecret: String? = null,
    @SerialName("client_secret_expires_at") val clientSecretExpiresAt: Long? = null,
    @SerialName("registration_access_token") val registrationAccessToken: String? = null,
    @SerialName("registration_client_uri") val registrationClientUri: String? = null,
    @SerialName("token_endpoint_auth_method") val tokenEndpointAuthMethod: String? = null,
    val additionalParameters: Map<String, String> = emptyMap(),
) {
    /** Says whether a sign-in at the time [now] with [redirectUri] can use this identity again. */
    fun fits(redirectUri: String, now: Long): Boolean {
        val end = clientSecretExpiresAt ?: 0L
        return redirectUri in request.redirectUris && (end == 0L || now < end * MILLIS)
    }

    companion object {
        private const val MILLIS = 1000L
        private val KNOWN = setOf(
            "client_id",
            "client_id_issued_at",
            "client_secret",
            "client_secret_expires_at",
            "registration_access_token",
            "registration_client_uri",
            "token_endpoint_auth_method",
        )

        /** Reads the answer [json]. Returns `null` when it has no client id. */
        fun of(request: RegistrationRequest, json: JsonObject): RegistrationResponse? = RegistrationResponse(
            request = request,
            clientId = json.text("client_id") ?: return null,
            clientIdIssuedAt = json.number("client_id_issued_at"),
            clientSecret = json.text("client_secret"),
            clientSecretExpiresAt = json.number("client_secret_expires_at"),
            registrationAccessToken = json.text("registration_access_token"),
            registrationClientUri = json.text("registration_client_uri"),
            tokenEndpointAuthMethod = json.text("token_endpoint_auth_method"),
            additionalParameters = json.textsExcept(KNOWN),
        )
    }
}

/**
 * The request that ends the session of a user at the provider (OpenID Connect RP-Initiated Logout 1.0).
 *
 * @property idTokenHint the ID token of the session, or `null` when there is none.
 */
internal class SignOutRequest(
    val configuration: OidcConfiguration,
    val idTokenHint: String?,
    val redirectUri: String,
    val state: String = secureRandomBytes(STATE_BYTES).toBase64Url(),
) {
    /** The address of this request for the browser. */
    fun address(): String = configuration.endSessionEndpoint.orEmpty().withQuery(
        "id_token_hint" to idTokenHint,
        "state" to state,
        "post_logout_redirect_uri" to redirectUri,
    )

    private companion object {
        const val STATE_BYTES = 16
    }
}

/** Returns this address with each of [parameters] that has a value. */
internal fun String.withQuery(vararg parameters: Pair<String, String?>): String {
    val query = parameters.mapNotNull { (name, value) -> value?.let { "$name=${encodeQueryValue(it)}" } }.joinToString("&")
    return if ('?' in this) "$this&$query" else "$this?$query"
}

/** Returns the parameters in the query of this address. */
internal fun String.queryParameters(): Map<String, String> =
    substringBefore('#').substringAfter('?', missingDelimiterValue = "").split('&').filter { it.isNotEmpty() }.associate {
        decodeQueryText(it.substringBefore('=')) to decodeQueryText(it.substringAfter('=', missingDelimiterValue = ""))
    }

private fun decodeQueryText(text: String): String = decodeEscapesOrNull(text.replace('+', ' ')) ?: text
