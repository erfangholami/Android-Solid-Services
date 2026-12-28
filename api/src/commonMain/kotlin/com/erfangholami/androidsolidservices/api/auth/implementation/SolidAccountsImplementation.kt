package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.api.auth.SolidAccounts
import com.erfangholami.androidsolidservices.shared.model.profile.SolidAccount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Clock

/**
 * The accounts, on each platform.
 *
 * @param store keeps the sessions of the platform.
 * @param keys keeps the keys of the platform.
 * @param now the time in milliseconds since 1970.
 * @param scope lives as long as the app.
 */
internal class SolidAccountsImplementation(
    store: SessionStore,
    keys: ProofKeyStore,
    now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : SolidAccounts {

    private val profiles = ProfileManager(store, scope)
    private val signers = ProofSigners(keys, now)
    private val headers = AuthHeaderFactory(signers)
    private val client = OidcClient(signers, now)
    private val verifier = IdTokenVerifier(client, now)
    private val refreshes = TokenRefreshCoordinator(profiles, now, scope, ::refresh)
    private val webIds = WebIdResolver()

    val signIn: SignIn = SignIn(profiles, refreshes, client, verifier, signers, now)

    override val activeProfileFlow: StateFlow<SolidAccount?> get() = profiles.activeAccountFlow
    override val loggedInProfilesFlow: StateFlow<List<SolidAccount>> get() = profiles.loggedInAccountsFlow
    override val expiredProfilesFlow: StateFlow<List<SolidAccount>> get() = profiles.expiredAccountsFlow
    override val isAuthorizedFlow: StateFlow<Boolean> get() = profiles.isAuthorizedFlow
    override val activeWebIdFlow: StateFlow<String?> get() = profiles.activeWebIdFlow

    override suspend fun hasValidToken(webId: String, forceRefresh: Boolean): Boolean =
        profileWithTokens(webId, forceRefresh) != null

    override suspend fun authHeaders(webId: String, httpMethod: String, uri: String): Map<String, String> {
        profiles.awaitInit()
        val profile = profiles.getProfile(webId)
        return checkNotNull(headers.headersFor(profile, httpMethod, uri)) {
            "No token available for $webId. Call hasValidToken first."
        }
    }

    override fun updateDPoPNonce(webId: String, resourceUri: String, nonce: String) {
        profiles.getProfileOrNull(webId)?.let { headers.updateNonce(it, resourceUri, nonce) }
    }

    /**
     * Returns the request that ends the session at the provider (OpenID Connect RP-Initiated Logout).
     *
     * @throws OidcException when the provider cannot do this. Its message says why.
     */
    suspend fun signOutRequest(webId: String, redirectUri: String): SignOutRequest {
        profiles.awaitInit()
        val stored = profiles.getProfileOrNull(webId) ?: throw OidcException(description = "No profile found for $webId")
        val configuration = stored.session.configuration
            ?: throw OidcException(description = "There is no configuration")
        if (configuration.endSessionEndpoint == null) {
            throw OidcException(description = "The provider cannot end a session. It has no 'end_session_endpoint'.")
        }
        val current = profileWithTokens(webId)
            ?: throw OidcException(description = "The session for this account has already expired; sign in again instead.")
        return SignOutRequest(configuration, current.session.idToken, redirectUri)
    }

    override fun isUserAuthorized(): Boolean = profiles.isUserAuthorized()

    override fun getAllLoggedInProfiles(): List<SolidAccount> = profiles.getAllLoggedInProfiles().map { it.toAccount() }

    override fun getProfile(webId: String): SolidAccount = profiles.getProfile(webId).toAccount()

    override fun getActiveProfile(): SolidAccount = profiles.getActiveProfile().toAccount()

    override suspend fun reloadProfile(webId: String): SolidAccount {
        profiles.awaitInit()
        profiles.getProfile(webId)
        val document = webIds.readWithExtendedProfiles(webId, this).merged
        return refreshes.withSessionLock(webId) {
            val updated = profiles.getProfile(webId).copy(webId = document)
            profiles.updateProfile(webId, updated)
            updated.toAccount()
        }
    }

    override suspend fun getActiveWebId(): String? {
        profiles.awaitInit()
        return profiles.getActiveWebId()
    }

    override suspend fun setActiveWebId(webId: String) {
        profiles.awaitInit()
        profiles.setActiveWebId(webId)
    }

    override suspend fun removeProfile(webId: String) {
        profiles.awaitInit()
        val keyId = profiles.getProfileOrNull(webId)?.dpopKeyId
        refreshes.forget(webId)
        profiles.removeProfile(webId)
        keyId?.let { signers.delete(it) }
    }

    override suspend fun removeAllProfiles() {
        profiles.awaitInit()
        val keyIds = profiles.getAllProfiles().mapNotNull { it.dpopKeyId }
        refreshes.forgetAll()
        profiles.removeAllProfiles()
        keyIds.forEach { signers.delete(it) }
    }

    private suspend fun profileWithTokens(webId: String, forceRefresh: Boolean = false): Profile? {
        profiles.awaitInit()
        val stored = profiles.getProfileOrNull(webId) ?: return null
        return refreshes.checkTokenAndRefresh(webId, stored, forceRefresh)
            .takeIf { it.session.isAuthorized && !refreshes.isAccessTokenHardExpired(it) }
    }

    private suspend fun refresh(profile: Profile): TokenResponse {
        val request = profile.session.refreshRequest()
            ?: throw OidcException(SessionErrors.NO_REFRESH_TOKEN, "No refresh token held for this session.")
        val tokens = client.tokens(profile.session, request, profile.dpopKeyId)
        val isValid = tokens.idToken?.let { text -> IdToken.parse(text)?.let { verifier.isValidRefresh(it, profile) } ?: false }
        if (isValid == false) throw OidcException("invalid_id_token", "Refreshed ID token failed validation")
        return tokens
    }
}
