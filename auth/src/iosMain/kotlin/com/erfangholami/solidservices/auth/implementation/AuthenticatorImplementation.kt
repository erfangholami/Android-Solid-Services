package com.erfangholami.solidservices.auth.implementation

import com.erfangholami.solidservices.auth.Authenticator
import com.erfangholami.solidservices.auth.SolidAccounts
import com.erfangholami.solidservices.auth.store.KeychainSessionStore
import com.erfangholami.solidservices.core.concurrent.SingleInstance
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.util.PlatformLog
import kotlinx.coroutines.CancellationException

/** The accounts with the browser of iOS. */
internal class AuthenticatorImplementation(
    private val accounts: SolidAccountsImplementation,
    private val browser: SignInBrowser,
) : Authenticator, SolidAccounts by accounts {

    override suspend fun signIn(
        webId: String?,
        oidcIssuer: String?,
        appName: String,
        redirectUri: String,
        clientId: String?,
    ): SolidResult<String?> = orFailure {
        val request = accounts.signIn.begin(webId, oidcIssuer, appName, redirectUri, clientId)
        browser.open(request.address(), redirectUri)?.let { accounts.signIn.finish(it) }
    }

    override suspend fun terminateSession(webId: String, logoutRedirectUrl: String): SolidResult<Boolean> = orFailure {
        val request = accounts.signOutRequest(webId, logoutRedirectUrl)
        browser.open(request.address(), logoutRedirectUrl) != null
    }

    private inline fun <T> orFailure(steps: () -> T): SolidResult<T> = try {
        SolidResult.Success(steps())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        PlatformLog.warning(TAG, "The step in the browser did not come to its end.", e)
        SolidResult.Failure(errorOf(e))
    }

    /** Returns the network problem behind [problem], or else the reason why the user is not signed in. */
    private fun errorOf(problem: Exception): SolidError = generateSequence<Throwable>(problem) { it.cause }
        .map { SolidError.fromThrowable(it) }
        .firstOrNull { it.code in CONNECTION_PROBLEMS }
        ?: if (problem is OidcException) SolidError.NotAuthenticated(problem.message.orEmpty()) else SolidError.fromThrowable(problem)

    companion object {
        private const val TAG = "Authenticator"

        private val CONNECTION_PROBLEMS = setOf(SolidErrorCode.NETWORK, SolidErrorCode.TIMEOUT, SolidErrorCode.TLS)

        private val instance = SingleInstance<Authenticator>()

        fun getInstance(): Authenticator = instance.getOrCreate {
            val keys = KeychainProofKeys()
            AuthenticatorImplementation(
                SolidAccountsImplementation(KeychainSessionStore(keys), keys),
                WebAuthenticationBrowser(),
            )
        }
    }
}
