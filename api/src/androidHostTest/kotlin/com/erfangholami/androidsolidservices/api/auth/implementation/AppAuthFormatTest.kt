package com.erfangholami.androidsolidservices.api.auth.implementation

import android.net.Uri
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.AuthorizationServiceDiscovery
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import net.openid.appauth.AuthorizationRequest as AppAuthRequest
import net.openid.appauth.AuthorizationResponse as AppAuthResponse
import net.openid.appauth.RegistrationRequest as AppAuthRegistration
import net.openid.appauth.RegistrationResponse as AppAuthRegistered
import net.openid.appauth.TokenResponse as AppAuthTokens

/**
 * AppAuth wrote the sessions on the phones, and the versions before this one read them with AppAuth. Thus
 * both sides must understand each other: the update of an app, and the return to the version before.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class AppAuthFormatTest {

    private val document = providerDocument {
        put("authorization_response_iss_parameter_supported", true)
        put("backchannel_logout_supported", false)
        putJsonObject("mtls_endpoint_aliases") { put("token_endpoint", "https://mtls.op.example/token") }
    }
    private val published = AuthorizationServiceConfiguration(AuthorizationServiceDiscovery(JSONObject(document.toString())))
    private val bare = AuthorizationServiceConfiguration(
        Uri.parse("$ISSUER/authorize"),
        Uri.parse("$ISSUER/token"),
        Uri.parse("$ISSUER/register"),
    )

    private fun registered(configuration: AuthorizationServiceConfiguration) = AppAuthRegistered.Builder(
        AppAuthRegistration.Builder(configuration, listOf(Uri.parse(REDIRECT)))
            .setAdditionalParameters(mapOf("client_name" to "App", "id_token_signed_response_alg" to "ES256"))
            .setSubjectType("public")
            .setTokenEndpointAuthenticationMethod("client_secret_basic")
            .setGrantTypeValues("authorization_code", "refresh_token")
            .build(),
    ).fromResponseJsonString(
        """
        {"client_id":"client-1","client_secret":"s","client_secret_expires_at":0,"client_id_issued_at":1790000000,
         "registration_access_token":"t","registration_client_uri":"$ISSUER/reg/1","redirect_uris":["$REDIRECT"],
         "token_endpoint_auth_method":"client_secret_basic","require_auth_time":false,"client_name":"App"}
        """,
    ).build()

    private fun agreed(configuration: AuthorizationServiceConfiguration): AppAuthResponse {
        val request = AppAuthRequest.Builder(configuration, "client-1", "code", Uri.parse(REDIRECT))
            .setScopes("webid", "openid", "offline_access")
            .setPrompt("consent")
            .setResponseMode("query")
            .build()
        return AppAuthResponse.Builder(request)
            .fromUri(Uri.parse(REDIRECT.withQuery("code" to "code-1", "state" to request.state, "iss" to ISSUER)))
            .build()
    }

    private fun tokensFor(response: AppAuthResponse, json: String) =
        AppAuthTokens.Builder(response.createTokenExchangeRequest()).fromResponseJsonString(json).build()

    private fun sessions(): Map<String, AuthState> {
        val all = """{"token_type":"DPoP","access_token":"a","expires_in":600,"id_token":"h.c.s","refresh_token":"r",
            "scope":"webid openid offline_access","session_state":"x","not_before":0}"""
        val few = """{"token_type":"Bearer","access_token":"a"}"""
        return listOf("published" to published, "bare" to bare).flatMap { (name, configuration) ->
            val response = agreed(configuration)
            fun state() = AuthState(registered(configuration)).apply { update(response, null) }
            fun signedIn(json: String) = state().apply { update(tokensFor(response, json), null) }
            listOf(
                "$name before the user agreed" to AuthState(configuration),
                "$name before the first tokens" to state(),
                "$name with all tokens" to signedIn(all),
                "$name with few tokens" to signedIn(few),
                "$name after a refresh" to signedIn(all).apply {
                    val refreshed = AppAuthTokens.Builder(createTokenRefreshRequest()).fromResponseJsonString(few).build()
                    update(refreshed, null)
                },
                "$name after its end" to signedIn(all).apply {
                    update(null as AppAuthTokens?, AuthorizationException.TokenRequestErrors.INVALID_GRANT)
                },
                "$name after an error with a text" to signedIn(all).apply {
                    val template = AuthorizationException.TokenRequestErrors.OTHER
                    val error = AuthorizationException.fromOAuthTemplate(template, "session_expired", "Too old.", null)
                    update(null as AppAuthTokens?, error)
                },
            )
        }.toMap() + ("empty" to AuthState())
    }

    @Test
    fun `a session of AppAuth comes back as it was`() {
        sessions().forEach { (name, state) ->
            val text = state.jsonSerializeString()

            assertEquals(name, Json.parseToJsonElement(text), Json.parseToJsonElement(OidcSession.fromJson(text).toJson()))
        }
    }

    @Test
    fun `both sides see the same session`() {
        sessions().forEach { (name, state) ->
            val session = OidcSession.fromJson(state.jsonSerializeString())

            assertEquals(name, state.isAuthorized, session.isAuthorized)
            assertEquals(name, state.accessToken, session.accessToken)
            assertEquals(name, state.accessTokenExpirationTime, session.tokens?.accessTokenExpirationTime.takeIf { session.error == null })
            assertEquals(name, state.idToken, session.idToken)
            assertEquals(name, state.refreshToken, session.refreshToken)
            assertEquals(name, state.scope, session.scope)
            assertEquals(name, state.authorizationException?.error, session.error?.error)
            assertEquals(name, state.lastRegistrationResponse?.clientId, session.registration?.clientId)
            val configuration = state.authorizationServiceConfiguration
            assertEquals(name, configuration?.tokenEndpoint?.toString(), session.configuration?.tokenEndpoint)
            assertEquals(name, configuration?.discoveryDoc?.issuer, session.configuration?.issuer)
            assertEquals(name, configuration?.discoveryDoc?.jwksUri?.toString(), session.configuration?.jwksUri)
        }
    }

    @Test
    fun `the version before this one can work with a new session`() {
        val configuration = OidcConfiguration.of(document)
        val registration = registrationAt(configuration)
        val session = sessionWith(1_800_000_000_000L, "refresh-1", configuration, registration, idToken = "h.c.s")

        val state = AuthState.jsonDeserialize(session.toJson())

        assertTrue(state.isAuthorized)
        assertEquals("access-1", state.accessToken)
        assertEquals("h.c.s", state.idToken)
        assertEquals("secret-1", state.lastRegistrationResponse?.clientSecret)
        assertEquals(ISSUER, state.authorizationServiceConfiguration?.discoveryDoc?.issuer)
        assertEquals(REDIRECT, state.lastAuthorizationResponse?.request?.redirectUri.toString())
        val refresh = state.createTokenRefreshRequest()
        assertEquals("refresh-1", refresh.refreshToken)
        assertEquals("client-1", refresh.clientId)

        val refreshed = session.withTokens(tokensOf("refresh-2", 1_800_000_000_000L))
        assertEquals("refresh-2", AuthState.jsonDeserialize(refreshed.toJson()).refreshToken)

        val ended = AuthState.jsonDeserialize(session.ended(OidcError.of("invalid_grant", "Revoked.")).toJson())
        assertFalse(ended.isAuthorized)
        assertEquals(AuthorizationException.TokenRequestErrors.INVALID_GRANT, ended.authorizationException)
        assertEquals("Revoked.", ended.authorizationException?.errorDescription)
        listOf("invalid_client", "session_expired").forEach { error ->
            val code = AuthorizationException.TokenRequestErrors.byString(error).code
            assertEquals(error, code, OidcError.of(error).code)
        }
    }

    @Test
    fun `the forms for the provider are the same`() {
        val state = sessions().getValue("published with all tokens")
        val session = OidcSession.fromJson(state.jsonSerializeString())

        assertEquals(
            state.lastAuthorizationResponse?.createTokenExchangeRequest()?.requestParameters,
            session.codeRequest()?.parameters()?.toMap(),
        )
        assertEquals(state.createTokenRefreshRequest().requestParameters, session.refreshRequest()?.parameters()?.toMap())
    }

    @Test
    fun `the browser gets the address of the request`() {
        val configuration = configurationOf {
            put("authorization_endpoint", "$ISSUER/authorize?tenant=1")
            put("end_session_endpoint", "$ISSUER/logout?tenant=1")
        }
        val session = sessionBeforeTokens(configuration)
        val request = AuthorizationRequest(
            configuration = configuration,
            clientId = "https://app.example/clientid.jsonld",
            responseType = "code",
            redirectUri = REDIRECT,
            scope = "webid openid offline_access",
            prompt = "consent",
            state = "state-1",
            nonce = "nonce-1",
            codeVerifier = "v".repeat(43),
            codeChallenge = sha256("v".repeat(43).encodeToByteArray()).toBase64Url(),
            codeChallengeMethod = "S256",
            responseMode = "query",
        )
        val signOut = SignOutRequest(assertedConfiguration(session), "h.c.s", REDIRECT)

        val signInAddress = request.forBrowser().toUri().toString()
        val signOutAddress = signOut.forBrowser().toUri().toString()

        assertEquals(request.address().queryParameters(), signInAddress.queryParameters())
        assertTrue(signInAddress.startsWith("$ISSUER/authorize?tenant=1&"))
        assertEquals(signOut.address().queryParameters(), signOutAddress.queryParameters())
        assertTrue(signOutAddress.startsWith("$ISSUER/logout?tenant=1&"))
        assertNull(SignOutRequest(configuration, null, REDIRECT).forBrowser().idTokenHint)
    }

    private fun assertedConfiguration(session: OidcSession): OidcConfiguration = requireNotNull(session.configuration)

    @Test
    fun `an unknown field in a stored session does no harm`() {
        val text = sessions().getValue("published with all tokens").jsonSerializeString()
        val changed = JsonObject((Json.parseToJsonElement(text) as JsonObject) + buildJsonObject { put("later", "x") })

        assertEquals("a", OidcSession.fromJson(changed.toString()).accessToken)
    }
}
