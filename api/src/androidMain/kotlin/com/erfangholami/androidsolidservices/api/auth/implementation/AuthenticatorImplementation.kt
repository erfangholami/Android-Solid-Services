package com.erfangholami.androidsolidservices.api.auth.implementation

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import com.erfangholami.androidsolidservices.api.auth.Authenticator
import com.erfangholami.androidsolidservices.api.auth.SolidAccounts
import com.erfangholami.androidsolidservices.api.auth.store.DataStoreSessionStore
import com.erfangholami.androidsolidservices.shared.concurrent.SingleInstance
import com.erfangholami.androidsolidservices.shared.util.PlatformLog
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.EndSessionRequest
import net.openid.appauth.AuthorizationRequest as BrowserRequest

/** The accounts with the browser of Android. AppAuth opens it, and gives back the address of the redirect. */
internal class AuthenticatorImplementation(
    context: Context,
    private val accounts: SolidAccountsImplementation,
) : Authenticator, SolidAccounts by accounts {

    private val browser by lazy { AuthorizationService(context.applicationContext) }

    override suspend fun createAuthenticationIntent(
        webId: String?,
        oidcIssuer: String?,
        appName: String,
        redirectUri: String,
        clientId: String?,
    ): Pair<Intent?, String?> = orReason {
        val request = accounts.signIn.begin(webId, oidcIssuer, appName, redirectUri, clientId)
        browser.getAuthorizationRequestIntent(request.forBrowser())
    }

    override suspend fun submitAuthorizationResponse(responseData: Intent?): String? {
        val redirect = responseData?.data ?: return null
        return try {
            accounts.signIn.finish(redirect.toString())
        } catch (e: OidcException) {
            PlatformLog.warning(TAG, "The sign-in did not come to its end.", e)
            null
        }
    }

    override suspend fun getTerminationSessionIntent(
        webId: String,
        logoutRedirectUrl: String,
    ): Pair<Intent?, String?> = orReason {
        val request = accounts.signOutRequest(webId, logoutRedirectUrl)
        browser.getEndSessionRequestIntent(request.forBrowser())
    }

    private inline fun orReason(intent: () -> Intent): Pair<Intent?, String?> = try {
        Pair(intent(), null)
    } catch (e: OidcException) {
        PlatformLog.warning(TAG, "There is no page for the browser.", e)
        Pair(null, e.message)
    } catch (e: ActivityNotFoundException) {
        PlatformLog.warning(TAG, "There is no browser.", e)
        Pair(null, "This device has no browser.")
    }

    companion object {
        private const val TAG = "Authenticator"

        private val instance = SingleInstance<Authenticator>()

        fun getInstance(context: Context): Authenticator = instance.getOrCreate {
            val application = context.applicationContext
            AuthenticatorImplementation(
                application,
                SolidAccountsImplementation(DataStoreSessionStore(application), KeystoreProofKeys()),
            )
        }
    }
}

/** Returns this request as AppAuth knows it. Its address is that of [AuthorizationRequest.address]. */
internal fun AuthorizationRequest.forBrowser(): BrowserRequest =
    BrowserRequest.Builder(configuration.forBrowser(), clientId, responseType, redirectUri.toUri())
        .setScope(scope)
        .setPrompt(prompt)
        .setState(state)
        .setNonce(nonce)
        .setResponseMode(responseMode)
        .setCodeVerifier(codeVerifier, codeChallenge, codeChallengeMethod)
        .build()

/** Returns this request as AppAuth knows it. Its address is that of [SignOutRequest.address]. */
internal fun SignOutRequest.forBrowser(): EndSessionRequest =
    EndSessionRequest.Builder(configuration.forBrowser())
        .setIdTokenHint(idTokenHint)
        .setPostLogoutRedirectUri(redirectUri.toUri())
        .setState(state)
        .build()

private fun OidcConfiguration.forBrowser() = AuthorizationServiceConfiguration(
    authorizationEndpoint.toUri(),
    tokenEndpoint.toUri(),
    registrationEndpoint?.toUri(),
    endSessionEndpoint?.toUri(),
)
