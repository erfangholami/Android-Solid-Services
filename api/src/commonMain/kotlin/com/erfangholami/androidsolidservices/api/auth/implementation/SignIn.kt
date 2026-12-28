package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.api.auth.SolidSession
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.AUTHORIZATION_REQUEST_CODE_CHALLENGE_METHOD_S256
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.AUTHORIZATION_REQUEST_PROMPT_CONSENT
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.AUTHORIZATION_REQUEST_PROMPT_LOGIN
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.AUTHORIZATION_REQUEST_RESPONSE_MODE_QUERY
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.AUTHORIZATION_REQUEST_RESPONSE_TYPE_CODE
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.AUTHORIZATION_REQUEST_SCOPE_OFFLINE_ACCESS
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.AUTHORIZATION_REQUEST_SCOPE_OPENID
import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.AUTHORIZATION_REQUEST_SCOPE_WEBID
import com.erfangholami.androidsolidservices.shared.model.profile.UserInfo
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.telemetry.Telemetry
import com.erfangholami.androidsolidservices.shared.telemetry.TelemetryAttribute
import com.erfangholami.androidsolidservices.shared.telemetry.TelemetrySpan
import com.erfangholami.androidsolidservices.shared.util.PlatformLog
import com.erfangholami.androidsolidservices.shared.vocab.Solid
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlin.uuid.Uuid

/**
 * The sign-in of a user with a browser: the request for the browser, and the steps after the answer
 * (OpenID Connect Core, section 3.1, with PKCE and DPoP).
 *
 * It knows one attempt at a time. A new attempt replaces the one before it.
 */
internal class SignIn(
    private val profiles: ProfileManager,
    private val refreshes: TokenRefreshCoordinator,
    private val client: OidcClient,
    private val verifier: IdTokenVerifier,
    private val signers: ProofSigners,
    private val now: () -> Long,
) {
    private class Attempt(val request: AuthorizationRequest, val session: OidcSession, val keyId: String)

    private val webIds = WebIdResolver()

    private val headers = AuthHeaderFactory(signers)

    private val current = MutableStateFlow<Attempt?>(null)

    /**
     * Starts an attempt, and returns the request that the user must answer in the browser.
     *
     * @throws OidcException when the provider cannot sign in the user. Its message says why.
     */
    suspend fun begin(
        webId: String?,
        oidcIssuer: String?,
        appName: String,
        redirectUri: String,
        clientId: String?,
    ): AuthorizationRequest {
        profiles.awaitInit()
        val configuration = configurationOf(oidcIssuer ?: declaredIssuer(webId))
        val registration = if (clientId == null) registrationAt(configuration, appName, redirectUri) else null
        val verifierText = secureRandomBytes(VERIFIER_BYTES).toBase64Url()
        val request = AuthorizationRequest(
            configuration = configuration,
            clientId = clientId ?: requireNotNull(registration).clientId,
            responseType = AUTHORIZATION_REQUEST_RESPONSE_TYPE_CODE,
            redirectUri = redirectUri,
            scope = SCOPES,
            prompt = promptFor(webId, configuration),
            state = secureRandomBytes(STATE_BYTES).toBase64Url(),
            nonce = secureRandomBytes(STATE_BYTES).toBase64Url(),
            codeVerifier = verifierText,
            codeChallenge = sha256(verifierText.encodeToByteArray()).toBase64Url(),
            codeChallengeMethod = AUTHORIZATION_REQUEST_CODE_CHALLENGE_METHOD_S256,
            responseMode = AUTHORIZATION_REQUEST_RESPONSE_MODE_QUERY,
        )
        current.value = Attempt(request, OidcSession.at(configuration, registration), Uuid.random().toHexString())
        return request
    }

    /**
     * Ends the attempt with the answer of the provider, and stores the account.
     *
     * An answer that does not belong to the attempt changes nothing. Thus another app cannot end a sign-in.
     *
     * @param redirect the address that the provider sent the browser to.
     * @return the WebID of the user.
     * @throws OidcException when the user or the provider refused, or when the identity has no proof.
     * @throws com.erfangholami.androidsolidservices.shared.result.SolidResultException when nobody can read
     *   the document of the WebID.
     */
    suspend fun finish(redirect: String): String {
        profiles.awaitInit()
        val parameters = redirect.queryParameters()
        val attempt = current.value?.takeIf { it.request.state == parameters["state"] }
        if (attempt == null || !current.compareAndSet(attempt, null)) {
            throw OidcException(description = "No sign-in waits for this answer.")
        }
        val answer = answerOf(attempt, parameters)
        val span = Telemetry.startSpan("solid_auth_login")
        try {
            return Steps(attempt, span).run(answer)
        } finally {
            span.stop()
        }
    }

    private suspend fun configurationOf(issuer: String): OidcConfiguration {
        val address = issuerAddressOf(issuer)
            ?: throw OidcException(description = "'$issuer' is not a valid provider address. It must be an https URL.")
        return orExplain("Cannot get access to web-id issuer configurations") { client.discover(address) }
    }

    private suspend fun declaredIssuer(webId: String?): String {
        if (webId == null) throw OidcException(description = "Either webId or oidcIssuer must be provided.")
        return issuersOf(webIds.read(webId), webId).firstOrNull()
            ?: throw OidcException(description = "No OIDC issuers found in WebID profile.")
    }

    private suspend fun registrationAt(
        configuration: OidcConfiguration,
        appName: String,
        redirectUri: String,
    ): RegistrationResponse = profiles.getAllLoggedInProfiles()
        .filter { isSameIssuer(it.session.configuration?.issuer, configuration.issuer) }
        .firstNotNullOfOrNull { profile -> profile.session.registration?.takeIf { it.fits(redirectUri, now()) } }
        ?: orExplain("Cannot register to OpenId") { client.register(configuration, appName, redirectUri) }

    private inline fun <T> orExplain(problem: String, step: () -> T): T = try {
        step()
    } catch (e: OidcException) {
        throw OidcException(e.error, "$problem: ${e.message}", cause = e)
    }

    private fun promptFor(webId: String?, configuration: OidcConfiguration): String {
        val known = webId?.let { profiles.getProfileOrNull(it) }?.session
        val isKnownHere = known?.isAuthorized == true && isSameIssuer(known.configuration?.issuer, configuration.issuer)
        return if (isKnownHere) AUTHORIZATION_REQUEST_PROMPT_LOGIN else AUTHORIZATION_REQUEST_PROMPT_CONSENT
    }

    private fun answerOf(attempt: Attempt, parameters: Map<String, String>): AuthorizationResponse {
        val answer = AuthorizationResponse.of(attempt.request, parameters)
        val issuer = parameters["iss"]
        val problem = when {
            parameters["error"] != null -> parameters["error"]
            issuer != null && !isSameIssuer(issuer, attempt.request.configuration.issuer) -> "wrong_issuer"
            answer.code == null -> "missing_response"
            else -> return answer
        }
        Telemetry.log("solid.auth login authorization response error=$problem")
        throw OidcException(problem, parameters["error_description"])
    }

    private suspend fun store(webId: String, profile: Profile): Unit = withContext(NonCancellable) {
        val previousKeyId = refreshes.replaceSession(webId) {
            profiles.getProfileOrNull(webId)?.dpopKeyId.also { profiles.writeProfile(webId, profile) }
        }
        previousKeyId?.let { signers.delete(it) }
        profiles.setActiveWebId(webId)
    }

    private fun issuersOf(document: WebId, webId: String): List<String> =
        document.findAllPropertiesForSubject(webId, Solid.OIDC_ISSUER).ifEmpty { document.getOidcIssuers() }

    /** The steps from the answer of the provider to an account. A failure leaves nothing behind. */
    private inner class Steps(private val attempt: Attempt, private val span: TelemetrySpan) {

        private var stage = "token_exchange"

        /** Returns the WebID of the account. */
        suspend fun run(answer: AuthorizationResponse): String = try {
            val session = withTokens(attempt.session.authorized(answer))
            val token = provenIdentity(session)
            val webId = token.webId ?: throw OidcException(description = "The ID token names no user.")
            val document = documentOf(webId, token.issuer, session)
            stage = "storage"
            store(webId, Profile(session, UserInfo(webId), document, attempt.keyId))
            reportSuccess(webId, session)
            webId
        } catch (e: Exception) {
            if (profiles.getAllProfiles().none { it.dpopKeyId == attempt.keyId }) signers.delete(attempt.keyId)
            span.putAttribute(TelemetryAttribute.OUTCOME, TelemetryAttribute.OUTCOME_ERROR)
            span.putAttribute("stage", stage)
            (e as? OidcException)?.error?.let { span.putAttribute("auth_error", it) }
            throw e
        }

        private suspend fun withTokens(session: OidcSession): OidcSession {
            val request = requireNotNull(session.codeRequest())
            return session.withTokens(client.tokens(session, request, attempt.keyId))
        }

        private suspend fun provenIdentity(session: OidcSession): IdToken {
            stage = "no_id_token"
            val text = session.idToken ?: throw OidcException(description = "The provider gave no ID token.")
            stage = "id_token_validation"
            return IdToken.parse(text)?.takeIf { verifier.isValidSignIn(it, requireNotNull(session.tokens).request) }
                ?: throw OidcException(description = "The ID token is not valid.")
        }

        /** Returns the document of [webId], when it says that [issuer] can confirm the identity of this user. */
        private suspend fun documentOf(webId: String, issuer: String?, session: OidcSession): WebId {
            stage = "webid_profile"
            val credentials = NewSession(Profile(session, dpopKeyId = attempt.keyId), headers)
            val document = webIds.readWithExtendedProfiles(webId, credentials)
            stage = "issuer_mismatch"
            val issuers = issuersOf(document.primary, webId)
            if (issuers.any { isSameIssuer(it, issuer) }) return document.merged
            PlatformLog.warning(
                TAG,
                "Rejecting login for $webId: token issuer '$issuer' is not listed as a solid:oidcIssuer in the WebID " +
                    "profile (declared: $issuers).",
            )
            throw OidcException(description = "The WebID does not name this provider.")
        }

        private fun reportSuccess(webId: String, session: OidcSession) {
            span.putAttribute(TelemetryAttribute.OUTCOME, TelemetryAttribute.OUTCOME_SUCCESS)
            span.putAttribute("issuer", attempt.request.configuration.issuerHost)
            span.putAttribute("refresh_token", if (session.refreshToken == null) "absent" else "present")
            if (session.refreshToken != null) return
            PlatformLog.warning(
                TAG,
                "Login for $webId returned no refresh token; the session will last only until the access token " +
                    "expires. Some providers withhold offline_access unless the user opts to stay logged in on the " +
                    "consent screen.",
            )
        }
    }

    /** The credentials of a user before the account is in the store. */
    private class NewSession(private val profile: Profile, private val headers: AuthHeaderFactory) : SolidSession {

        override suspend fun hasValidToken(webId: String, forceRefresh: Boolean): Boolean =
            !forceRefresh && profile.session.accessToken != null

        override suspend fun authHeaders(webId: String, httpMethod: String, uri: String): Map<String, String> =
            headers.headersFor(profile, httpMethod, uri).orEmpty()

        override fun updateDPoPNonce(webId: String, resourceUri: String, nonce: String): Unit =
            headers.updateNonce(profile, resourceUri, nonce)
    }

    private companion object {
        const val TAG = "Authenticator"
        const val STATE_BYTES = 16
        const val VERIFIER_BYTES = 64
        const val SCOPES =
            "$AUTHORIZATION_REQUEST_SCOPE_WEBID $AUTHORIZATION_REQUEST_SCOPE_OPENID $AUTHORIZATION_REQUEST_SCOPE_OFFLINE_ACCESS"
    }
}
