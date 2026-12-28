package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.GRANT_TYPE_AUTHORIZATION_CODE
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.GRANT_TYPE_REFRESH_TOKEN
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * All that the library knows about the session of one account at its OpenID provider.
 *
 * The text form does not show the tokens, because it can come into a log.
 *
 * The JSON form is that of AppAuth 0.11.1, because the versions before this class wrote it to each phone.
 * It is a contract: `StoredSessionGoldenTest` and `AppAuthFormatTest` hold it.
 */
@Serializable
internal data class OidcSession(
    val refreshToken: String? = null,
    val scope: String? = null,
    @SerialName("config") private val firstConfiguration: OidcConfiguration? = null,
    @SerialName("mAuthorizationException") val error: OidcError? = null,
    @SerialName("lastAuthorizationResponse") val authorization: AuthorizationResponse? = null,
    @SerialName("mLastTokenResponse") val tokens: TokenResponse? = null,
    @SerialName("lastRegistrationResponse") val registration: RegistrationResponse? = null,
) {

    val configuration: OidcConfiguration? get() = authorization?.request?.configuration ?: firstConfiguration

    val accessToken: String? get() = tokens?.accessToken.takeIf { error == null }

    val idToken: String? get() = tokens?.idToken.takeIf { error == null }

    val isAuthorized: Boolean get() = accessToken != null || idToken != null

    /** The session after the user agreed. It has no token yet. */
    fun authorized(response: AuthorizationResponse): OidcSession = OidcSession(
        scope = response.scope ?: response.request.scope,
        authorization = response,
        registration = registration,
    )

    /** The session with new tokens. What [response] does not name stays as it is. */
    fun withTokens(response: TokenResponse): OidcSession = copy(
        refreshToken = response.refreshToken ?: refreshToken,
        scope = response.scope ?: scope,
        error = null,
        tokens = response,
    )

    /** The session after [error] ended it. It keeps its tokens, but nobody can use them. */
    fun ended(error: OidcError): OidcSession = copy(error = error)

    /** The request that changes the code of the last answer into tokens, or `null` when there is no code. */
    fun codeRequest(): TokenRequest? {
        val answer = authorization ?: return null
        return TokenRequest(
            configuration = answer.request.configuration,
            clientId = answer.request.clientId,
            nonce = answer.request.nonce,
            grantType = GRANT_TYPE_AUTHORIZATION_CODE,
            redirectUri = answer.request.redirectUri,
            authorizationCode = answer.code ?: return null,
            codeVerifier = answer.request.codeVerifier,
        )
    }

    /** The request for new tokens, or `null` when the session has no refresh token. */
    fun refreshRequest(): TokenRequest? {
        val request = authorization?.request ?: return null
        return TokenRequest(
            configuration = request.configuration,
            clientId = request.clientId,
            grantType = GRANT_TYPE_REFRESH_TOKEN,
            refreshToken = refreshToken ?: return null,
        )
    }

    fun toJson(): String = json.encodeToString(this)

    override fun toString(): String = "OidcSession(${configuration?.issuerHost}, isAuthorized=$isAuthorized)"

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
        }

        /** The session of an app that did not ask the user yet. */
        fun at(configuration: OidcConfiguration, registration: RegistrationResponse?): OidcSession =
            OidcSession(firstConfiguration = configuration, registration = registration)

        fun fromJson(text: String): OidcSession = json.decodeFromString(text)
    }
}

/** The error that ended a session, as the token endpoint names it (RFC 6749, section 5.2). */
@Serializable
internal data class OidcError(
    val type: Int,
    val code: Int,
    val error: String? = null,
    val errorDescription: String? = null,
    val errorUri: String? = null,
) {
    companion object {
        private const val TOKEN_ERROR = 2
        private const val INVALID_CLIENT = 2001
        private const val INVALID_GRANT = 2002
        private const val OTHER = 2007

        fun of(error: String, description: String? = null): OidcError {
            val code = when (error) {
                SessionErrors.INVALID_CLIENT -> INVALID_CLIENT
                SessionErrors.INVALID_GRANT -> INVALID_GRANT
                else -> OTHER
            }
            return OidcError(TOKEN_ERROR, code, error, description)
        }
    }
}

/**
 * A provider refuses a request, or its answer breaks a rule.
 *
 * @property error the code that the provider or the library gives to the problem, or `null` when the request
 *   can succeed later without a change.
 * @property retryAfterSeconds the pause that the provider asks for.
 */
internal class OidcException(
    val error: String? = null,
    description: String? = null,
    val retryAfterSeconds: Long? = null,
    cause: Throwable? = null,
) : Exception(description ?: error, cause)
