package com.erfangholami.androidsolidservices.api.auth

import com.erfangholami.androidsolidservices.api.auth.implementation.AuthenticatorImplementation
import com.erfangholami.androidsolidservices.shared.result.SolidResult

/**
 * The accounts of this device, and the sign-in with the browser of iOS.
 *
 * ```kotlin
 * val authenticator = Authenticator.getInstance()
 * val result = authenticator.signIn(
 *     oidcIssuer = "https://login.inrupt.com",
 *     appName = "My app",
 *     redirectUri = "org.example.app:/callback",
 * )
 * ```
 *
 * The sessions and the keys are in the Keychain. They stay on this device, and iOS does not put them in a
 * backup for a different device. The app can use them after the first unlock of the device. Before it, the
 * functions of this interface wait.
 */
public interface Authenticator : SolidAccounts {

    public companion object {
        /** Returns the authenticator of this app. */
        public fun getInstance(): Authenticator = AuthenticatorImplementation.getInstance()
    }

    /**
     * Signs in a user. Opens the page of the provider in a sheet over the app, waits for the user, and stores the
     * account. The new account is the active one.
     *
     * Give a [webId] or an [oidcIssuer]. With only a [webId], the function asks the provider that the document of
     * the WebID names.
     *
     * @param webId the WebID of the user, when the app knows it.
     * @param oidcIssuer the address of the OpenID provider.
     * @param appName the name of the app that the provider shows to the user.
     * @param redirectUri the address that ends the sign-in. It has a scheme of the app, for example
     *   `org.example.app:/callback`. An `https` address needs iOS 17.4 and a `webcredentials` domain of the app.
     * @param clientId the address of the Client ID Document of the app. Without it, the app registers itself at
     *   the provider.
     * @return the WebID of the user, or `null` when the user closed the page. A failure has the code
     *   `NOT_AUTHENTICATED` when the provider refused, or the code of a network problem.
     */
    public suspend fun signIn(
        webId: String? = null,
        oidcIssuer: String? = null,
        appName: String,
        redirectUri: String,
        clientId: String? = null,
    ): SolidResult<String?>

    /**
     * Ends the session of [webId] at the provider. Opens the page of the provider in a sheet over the app, and
     * waits for the user.
     *
     * The account stays on this device. Use [removeProfile] to remove it.
     *
     * @param logoutRedirectUrl the address that closes the page. The provider must know it: use the redirect address
     *   of [signIn], or an address of `post_logout_redirect_uris` in the Client ID Document.
     * @return `true` when the provider ended the session, or `false` when the user closed the page.
     */
    public suspend fun terminateSession(webId: String, logoutRedirectUrl: String): SolidResult<Boolean>
}
