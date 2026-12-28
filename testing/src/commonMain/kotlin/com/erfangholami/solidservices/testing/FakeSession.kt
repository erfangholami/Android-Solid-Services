package com.erfangholami.solidservices.testing

import com.erfangholami.solidservices.core.concurrent.Lock
import com.erfangholami.solidservices.core.concurrent.withLock
import com.erfangholami.solidservices.http.SolidSession

/** A session that is signed in, with a proof that changes with each nonce. */
class FakeSession(
    var hasSession: Boolean = true,
    var refreshSucceeds: Boolean = true,
) : SolidSession {

    private val lock = Lock()
    private var proof = "proof-initial"

    val nonces = mutableListOf<String>()

    /** The addresses of the proofs, in order. */
    val signedAddresses = mutableListOf<String>()
    var forcedRefreshes = 0

    override suspend fun hasValidToken(webId: String, forceRefresh: Boolean): Boolean = lock.withLock {
        if (forceRefresh) {
            forcedRefreshes++
            if (!refreshSucceeds) hasSession = false
        }
        hasSession
    }

    override suspend fun authHeaders(webId: String, httpMethod: String, uri: String): Map<String, String> =
        lock.withLock {
            signedAddresses += uri
            mapOf("Authorization" to "DPoP token-123", "DPoP" to proof)
        }

    override fun updateDPoPNonce(webId: String, resourceUri: String, nonce: String): Unit = lock.withLock {
        nonces += nonce
        proof = "proof-with-nonce-$nonce"
    }
}
