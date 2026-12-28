package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.rdf.Iri
import com.erfangholami.androidsolidservices.shared.concurrent.SharedMap
import com.erfangholami.androidsolidservices.shared.telemetry.Telemetry
import com.erfangholami.androidsolidservices.shared.util.PlatformLog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Checks the ID tokens of a provider: the signature with the keys that the provider publishes, and the
 * claims (OpenID Connect Core, sections 3.1.3.7 and 12.2).
 */
internal class IdTokenVerifier(private val client: OidcClient, private val now: () -> Long) {

    private enum class Signature { VALID, WRONG, UNKNOWN }

    private class KeySet(val keys: List<JsonObject>, val readAt: Long)

    private val keySets = SharedMap<String, KeySet>()

    /** Says whether [token] proves the identity of the user who answered the request that led to [request]. */
    suspend fun isValidSignIn(token: IdToken, request: TokenRequest): Boolean =
        isSameIssuer(token.issuer, request.configuration.issuer) &&
            token.isFor(request.clientId) &&
            token.nonce == request.nonce &&
            token.isIssuedNear(now(), LEEWAY_SECONDS) &&
            token.isValidAt(now(), LEEWAY_SECONDS) &&
            signatureOf(token, request.configuration) == Signature.VALID

    /**
     * Says whether [token] can take the place of the ID token of [profile].
     *
     * The token came directly from the provider. Thus it is good when nobody can read the keys of the
     * provider at this moment. The refresh token that came with it is the only one that works from now on,
     * and a refusal loses it.
     */
    suspend fun isValidRefresh(token: IdToken, profile: Profile): Boolean {
        val configuration = profile.session.configuration ?: return false
        val webId = profile.userInfo?.webId
        return isSameIssuer(token.issuer, configuration.issuer) &&
            (webId == null || token.webId == webId) &&
            token.isValidAt(now(), LEEWAY_SECONDS) &&
            signatureOf(token, configuration) != Signature.WRONG
    }

    private suspend fun signatureOf(token: IdToken, configuration: OidcConfiguration): Signature {
        val address = configuration.jwksUri ?: return Signature.UNKNOWN
        val known = keySets[address]
        if (known != null && now() - known.readAt < TIME_TO_LIVE_MS && known.signed(token)) return Signature.VALID
        val current = readKeySet(address, known)
        return when {
            (current ?: known)?.signed(token) == true -> Signature.VALID
            current == null -> Signature.UNKNOWN
            else -> Signature.WRONG
        }
    }

    private suspend fun readKeySet(address: String, known: KeySet?): KeySet? = try {
        val keys = client.document(address)["keys"] as? JsonArray
        KeySet(keys.orEmpty().filterIsInstance<JsonObject>(), now()).also { keySets[address] = it }
    } catch (e: OidcException) {
        PlatformLog.warning(TAG, "The keys of the provider at $address are not available.", e)
        val host = Iri.parse(address).host
        Telemetry.log(
            when (known) {
                null -> "solid.auth jwks unavailable for $host and nothing cached"
                else -> "solid.auth jwks refetch failed for $host; using keys cached ${(now() - known.readAt) / 1000}s ago"
            },
        )
        null
    }

    private fun KeySet.signed(token: IdToken): Boolean = keys
        .filter { it.text("use") != "enc" && (token.keyId == null || it.text("kid") == token.keyId) }
        .mapNotNull { PublicJwk.of(it) }
        .any { token.isSignedWith(it) }

    private companion object {
        const val TAG = "IdTokenVerifier"
        const val TIME_TO_LIVE_MS = 6 * 60 * 60 * 1000L
        const val LEEWAY_SECONDS = 600L
    }
}
