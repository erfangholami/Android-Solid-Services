package com.erfangholami.solidservices.auth

import android.content.Context
import android.content.Intent
import com.erfangholami.solidservices.auth.implementation.AuthenticatorImplementation
import com.erfangholami.solidservices.http.SolidSession

/**
 * Manages OpenID Connect authentication with Solid pods on behalf of one or more users.
 *
 * Each user is identified by their WebID. Multiple users can be signed in simultaneously;
 * the "active" user is the one whose session is currently selected.
 *
 * Obtain an instance via [Authenticator.getInstance]. Every instance is also the [SolidAccounts] that
 * shared code uses, and the [SolidSession] the transport layer authenticates with.
 */
public interface Authenticator : SolidAccounts {

    public companion object {
        /**
         * Returns the application-scoped singleton [Authenticator].
         * @param context Any [Context]; the application context is used internally.
         */
        public fun getInstance(context: Context): Authenticator =
            AuthenticatorImplementation.getInstance(context)
    }

    /**
     * Builds an [Intent] that launches the Solid OIDC login flow.
     *
     * @param webId Optional WebID to pre-fill; pass `null` to let the user enter it.
     * @param oidcIssuer Optional OIDC issuer URL to pre-fill; pass `null` to discover from [webId].
     * @param appName The display name shown to the user on the authorization page. Ignored when
     *   [clientId] is supplied (the hosted Client ID Document provides the name instead).
     * @param redirectUri The URI the OIDC provider redirects to after authorization. When [clientId]
     *   is supplied it must appear in that document's `redirect_uris`.
     * @param clientId Optional Solid-OIDC Client Identifier: the HTTPS URL of a hosted
     *   [Client ID Document](https://solidproject.org/TR/oidc#clientids). When provided, that stable
     *   public-client identity is used directly and dynamic client registration is skipped; when
     *   `null`, a client is registered dynamically with the OpenID provider.
     * @return A pair of (intent, error): if successful, the intent is non-null; otherwise
     *   the error string describes what went wrong.
     * @throws com.erfangholami.solidservices.core.result.SolidResultException when the
     *   document of [webId] cannot be read.
     */
    public suspend fun createAuthenticationIntent(
        webId: String? = null,
        oidcIssuer: String? = null,
        appName: String,
        redirectUri: String,
        clientId: String? = null,
    ): Pair<Intent?, String?>

    /**
     * Completes the authorization flow after the OIDC provider redirects back to the app.
     *
     * @param responseData The result [Intent] delivered to the redirect Activity (the `data` from
     *   its Activity Result / `onActivityResult` callback) — that is, the result of launching the
     *   [Intent] returned by [createAuthenticationIntent]. Pass `null` if the flow was cancelled.
     * @return The authorized WebID on success, or `null` if authorization was denied, cancelled, or
     *   could not be completed.
     * @throws com.erfangholami.solidservices.core.result.SolidResultException when the
     *   document of the WebID cannot be read.
     */
    public suspend fun submitAuthorizationResponse(responseData: Intent?): String?

    /**
     * Returns an [Intent] that launches the Solid OIDC logout / session termination flow.
     *
     * @param webId The WebID of the user to sign out.
     * @param logoutRedirectUrl The URI the OIDC provider redirects to after logout. The provider must know it: use
     *   the redirect URI of the sign-in, or an address of `post_logout_redirect_uris` in the Client ID Document.
     * @return A pair of (intent, error).
     */
    public suspend fun getTerminationSessionIntent(
        webId: String,
        logoutRedirectUrl: String,
    ): Pair<Intent?, String?>
}
