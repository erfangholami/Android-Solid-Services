package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.implementation.OidcConstants.CLAIM_WEBID

/** The identity of a user, as an OpenID provider confirms it (OpenID Connect Core, section 2). */
internal class IdToken private constructor(private val token: JsonWebToken) {

    val keyId: String? get() = token.header.text("kid")

    /** The WebID of the user. An old provider puts it into the claim `sub`. */
    val webId: String? get() = token.claims.text(CLAIM_WEBID) ?: token.claims.text("sub")

    val issuer: String? get() = token.claims.text("iss")

    val nonce: String? get() = token.claims.text("nonce")

    private val audience: List<String>
        get() = token.claims.texts("aud") ?: listOfNotNull(token.claims.text("aud"))

    fun isSignedWith(key: PublicJwk): Boolean = token.isSignedWith(key)

    fun isFor(clientId: String): Boolean = clientId in audience || clientId == token.claims.text("azp")

    /**
     * Says whether the token is valid at the time [now], in milliseconds since 1970.
     *
     * @param leeway the seconds by which the clock of this device can be behind the clock of the provider.
     */
    fun isValidAt(now: Long, leeway: Long): Boolean {
        val end = token.claims.number("exp") ?: return false
        val start = token.claims.number("nbf") ?: 0L
        return now / MILLIS in start - leeway..end
    }

    /** Says whether the provider made this token less than [seconds] away from the time [now]. */
    fun isIssuedNear(now: Long, seconds: Long): Boolean {
        val issuedAt = token.claims.number("iat") ?: return false
        return now / MILLIS in issuedAt - seconds..issuedAt + seconds
    }

    companion object {
        private const val MILLIS = 1000L

        fun parse(text: String): IdToken? = JsonWebToken.parse(text)?.let(::IdToken)
    }
}
