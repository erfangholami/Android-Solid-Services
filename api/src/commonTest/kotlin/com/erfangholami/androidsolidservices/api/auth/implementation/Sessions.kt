package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.shared.model.profile.UserInfo
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import com.erfangholami.androidsolidservices.shared.vocab.Solid
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

internal const val ALICE = "https://alice.example/profile/card#me"
internal const val BOB = "https://bob.example/profile/card#me"
internal const val ISSUER = "https://op.example"
internal const val REDIRECT = "https://app.example/oauth2redirect"

/** What a provider with DPoP publishes about itself. [change] can replace each field. */
internal fun providerDocument(issuer: String = ISSUER, change: JsonObjectBuilder.() -> Unit = {}): JsonObject =
    buildJsonObject {
        put("issuer", issuer)
        put("authorization_endpoint", "$issuer/authorize")
        put("token_endpoint", "$issuer/token")
        put("registration_endpoint", "$issuer/register")
        put("end_session_endpoint", "$issuer/logout")
        put("jwks_uri", "$issuer/jwks")
        putJsonArray("response_types_supported") { add("code") }
        putJsonArray("subject_types_supported") { add("public") }
        putJsonArray("dpop_signing_alg_values_supported") { add("ES256") }
        putJsonArray("id_token_signing_alg_values_supported") { add("ES256") }
        putJsonArray("token_endpoint_auth_methods_supported") { add("client_secret_basic") }
        change()
    }

internal fun configurationOf(issuer: String = ISSUER, change: JsonObjectBuilder.() -> Unit = {}): OidcConfiguration =
    OidcConfiguration.of(providerDocument(issuer, change))

internal fun authorizationRequestAt(configuration: OidcConfiguration): AuthorizationRequest = AuthorizationRequest(
    configuration = configuration,
    clientId = "client-1",
    responseType = "code",
    redirectUri = REDIRECT,
    scope = "webid openid offline_access",
    state = "state-1",
    nonce = "nonce-1",
    codeVerifier = "verifier-1",
)

/** A session of a user who agreed, before the first tokens. */
internal fun sessionBeforeTokens(
    configuration: OidcConfiguration = configurationOf(),
    registration: RegistrationResponse? = null,
): OidcSession = OidcSession.at(configuration, registration)
    .authorized(AuthorizationResponse(authorizationRequestAt(configuration), state = "state-1", code = "code-1"))

internal fun sessionWith(
    expiresAt: Long,
    refreshToken: String? = null,
    configuration: OidcConfiguration = configurationOf(),
    registration: RegistrationResponse? = null,
    tokenType: String = "DPoP",
    accessToken: String = "access-1",
    idToken: String? = null,
): OidcSession {
    val session = sessionBeforeTokens(configuration, registration)
    val request = requireNotNull(session.codeRequest())
    return session.withTokens(TokenResponse(request, tokenType, accessToken, expiresAt, idToken, refreshToken))
}

internal fun tokensOf(refreshToken: String?, expiresAt: Long, accessToken: String = "access-new"): TokenResponse =
    TokenResponse(
        request = requireNotNull(sessionBeforeTokens().codeRequest()),
        tokenType = "DPoP",
        accessToken = accessToken,
        accessTokenExpirationTime = expiresAt,
        refreshToken = refreshToken,
    )

internal fun registrationAt(
    configuration: OidcConfiguration,
    redirectUri: String = REDIRECT,
    clientSecretExpiresAt: Long? = null,
): RegistrationResponse = RegistrationResponse(
    request = RegistrationRequest(configuration, listOf(redirectUri)),
    clientId = "client-1",
    clientSecret = "secret-1",
    clientSecretExpiresAt = clientSecretExpiresAt,
)

/** An account whose sign-in came to its end. */
internal fun accountOf(webId: String, session: OidcSession, dpopKeyId: String? = "key-1"): Profile = Profile(
    session = session,
    userInfo = UserInfo(webId),
    webId = WebId(webId, listOf(RdfQuad(webId, Solid.OIDC_ISSUER, session.configuration?.issuer.orEmpty()))),
    dpopKeyId = dpopKeyId,
)
