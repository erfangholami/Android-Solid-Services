package com.erfangholami.androidsolidservices.api.auth.implementation

/** Shows the pages of a provider to the user. */
internal fun interface SignInBrowser {

    /**
     * Opens [address], and waits until the page sends the user to [redirectUri].
     *
     * @return the complete address of the redirect, or `null` when the user closes the page.
     * @throws OidcException when the device cannot show the page. Its message says why.
     */
    suspend fun open(address: String, redirectUri: String): String?
}
