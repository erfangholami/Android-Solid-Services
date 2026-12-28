package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.shared.http.HTTPHeaderName

internal class AuthHeaderFactory(private val signers: ProofSigners) {

    /** Returns the headers that put the token of [profile] on one request, or `null` when it has no token. */
    fun headersFor(profile: Profile, httpMethod: String, uri: String): Map<String, String>? {
        val tokens = profile.session.tokens ?: return null
        val accessToken = tokens.accessToken ?: return null
        val headers = mutableMapOf(HTTPHeaderName.AUTHORIZATION to "${tokens.tokenType} $accessToken")
        if (tokens.tokenType.equals(HTTPHeaderName.DPOP, ignoreCase = true)) {
            val configuration = checkNotNull(profile.session.configuration) { "The session has no provider." }
            headers[HTTPHeaderName.DPOP] = signers.of(configuration, profile.dpopKeyId).proof(httpMethod, uri, accessToken)
        }
        return headers
    }

    fun updateNonce(profile: Profile, uri: String, nonce: String) {
        val configuration = profile.session.configuration?.takeIf { it.supportsDPoP } ?: return
        signers.of(configuration, profile.dpopKeyId).updateNonce(uri, nonce)
    }
}
