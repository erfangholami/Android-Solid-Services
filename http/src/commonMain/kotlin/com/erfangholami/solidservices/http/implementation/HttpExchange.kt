package com.erfangholami.solidservices.http.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.concurrent.SharedMap
import com.erfangholami.solidservices.core.http.HTTPHeaderName
import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.telemetry.Telemetry
import com.erfangholami.solidservices.core.util.IriUtils
import com.erfangholami.solidservices.http.SolidSession
import com.erfangholami.solidservices.rdf.Iri

/** The part of an answer that decides what comes next. */
@InternalSolidApi
public interface HttpAnswer : AutoCloseable {
    public val statusCode: Int
    public val headers: SolidHeaders
}

/**
 * One HTTP request of an exchange.
 *
 * @property credentials the headers that authenticate the user for this method and this address, or no
 *   header at all.
 */
@InternalSolidApi
public class HttpAttempt(
    public val method: String,
    public val uri: String,
    public val credentials: Map<String, String>,
)

/**
 * Turns one request of the library into the HTTP requests that it needs: along redirects, and one more
 * time after a `401` that a new nonce or a new token repairs.
 *
 * The credentials of the user go only to the origin of the first address.
 */
@InternalSolidApi
public class HttpExchange(private val auth: SolidSession?) {

    /** The origins that compare a proof with [escapedNamesOf] the address, and not with the address itself. */
    private val wantsEscapedNames = SharedMap<String, Boolean>()

    /** Sends a request that carries no credentials. */
    public suspend fun <A : HttpAnswer> anonymous(method: String, uri: String, send: suspend (HttpAttempt) -> A): A =
        alongRedirects(method, uri) { currentMethod, currentUri ->
            send(HttpAttempt(currentMethod, currentUri, emptyMap()))
        }

    /** Sends a request in the name of [webId]. */
    public suspend fun <A : HttpAnswer> authenticated(
        webId: String,
        method: String,
        uri: String,
        send: suspend (HttpAttempt) -> A,
    ): A = alongRedirects(method, uri) { currentMethod, currentUri ->
        if (sameOrigin(uri, currentUri)) {
            withCredentials(webId, currentMethod, currentUri, send)
        } else {
            send(HttpAttempt(currentMethod, currentUri, emptyMap()))
        }
    }

    private suspend fun <A : HttpAnswer> alongRedirects(
        method: String,
        uri: String,
        send: suspend (method: String, uri: String) -> A,
    ): A {
        var currentMethod = method
        var currentUri = uri
        var hops = 0
        while (true) {
            val answer = send(currentMethod, currentUri)
            val target = redirectTarget(answer, currentUri)
            if (target == null || hops++ >= MAX_REDIRECTS) return answer
            answer.close()
            if (answer.statusCode == HTTP_SEE_OTHER && currentMethod != "HEAD") currentMethod = "GET"
            currentUri = target
        }
    }

    private suspend fun <A : HttpAnswer> withCredentials(
        webId: String,
        method: String,
        uri: String,
        send: suspend (HttpAttempt) -> A,
    ): A {
        val session = auth ?: throw IllegalStateException(
            "An authenticated session is required for CRUD operations. " +
                "Construct SolidHttpClient with a SolidSession instance.",
        )
        var attempts = 0
        var didRefresh = false
        while (true) {
            if (!session.hasValidToken(webId)) throw SolidError.NotAuthenticated().asException()
            val answer = sendSigned(session, webId, method, uri, send)
            if (answer.statusCode != HTTP_UNAUTHORIZED || ++attempts >= MAX_AUTH_ATTEMPTS) return answer
            if (!answer.asksForNonce()) {
                val header = answer.headers.values(HTTPHeaderName.WWW_AUTHENTICATE).joinToString()
                if (didRefresh || !refresh(session, webId, uri, header)) return answer
                didRefresh = true
            }
            answer.close()
        }
    }

    /**
     * Sends the request with a proof for its address.
     *
     * A server must compare the text of the address (RFC 9449, section 4.3). But the Community Solid Server
     * compares its own form of it, and refuses `a,b.txt` because it names this file `a%2Cb.txt`. Thus the
     * function tries both forms, and remembers for each origin which one works.
     */
    private suspend fun <A : HttpAnswer> sendSigned(
        session: SolidSession,
        webId: String,
        method: String,
        uri: String,
        send: suspend (HttpAttempt) -> A,
    ): A {
        val origin = Iri.parse(uri).origin.orEmpty()
        val escaped = escapedNamesOf(uri)

        suspend fun sendWithProofFor(address: String): A =
            send(HttpAttempt(method, uri, session.authHeaders(webId, method, address))).also { answer ->
                answer.headers[HTTPHeaderName.DPOP_NONCE]?.let { session.updateDPoPNonce(webId, uri, it) }
                if (answer.headers[POWERED_BY] == COMMUNITY_SOLID_SERVER) wantsEscapedNames.putIfAbsent(origin, true)
            }

        val isEscapedFirst = wantsEscapedNames[origin] == true
        val answer = sendWithProofFor(if (isEscapedFirst) escaped else uri)
        val hasOneForm = uri.substringBefore('#').substringBefore('?') == escaped
        if (answer.statusCode != HTTP_UNAUTHORIZED || hasOneForm || answer.asksForNonce()) return answer
        answer.close()
        return sendWithProofFor(if (isEscapedFirst) uri else escaped).also { second ->
            if (second.statusCode != HTTP_UNAUTHORIZED) wantsEscapedNames[origin] = !isEscapedFirst
        }
    }

    private fun HttpAnswer.asksForNonce(): Boolean =
        AuthChallenge.parse(headers.values(HTTPHeaderName.WWW_AUTHENTICATE).joinToString()) == AuthChallenge.NonceStale

    private suspend fun refresh(session: SolidSession, webId: String, uri: String, header: String): Boolean {
        val details = "(origin=${Iri.parse(uri).origin}, wwwAuth=${header.take(HEADER_EXCERPT)})"
        if (!AuthChallenge.parse(header).warrantsTokenRefresh(isOwnOrigin(webId, uri))) {
            Telemetry.log("solid.auth 401 kept as authorization outcome $details")
            return false
        }
        Telemetry.log("solid.auth 401 -> forced refresh $details")
        return session.hasValidToken(webId, forceRefresh = true).also { isValid ->
            if (!isValid) Telemetry.log("solid.auth forced refresh failed; keeping the 401")
        }
    }

    public companion object {
        private const val MAX_AUTH_ATTEMPTS = 3
        internal const val MAX_REDIRECTS = 5
        private const val HTTP_SEE_OTHER = 303
        private const val HTTP_UNAUTHORIZED = 401
        private const val HEADER_EXCERPT = 60
        private const val POWERED_BY = "X-Powered-By"
        private const val COMMUNITY_SOLID_SERVER = "Community Solid Server"
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        /** Returns the address that [answer] sends the client to, or `null` when it is not a redirect that works. */
        internal fun redirectTarget(answer: HttpAnswer, from: String): String? {
            if (answer.statusCode !in REDIRECT_CODES) return null
            val location = answer.headers[HTTPHeaderName.LOCATION]?.takeIf { it.isNotBlank() } ?: return null
            return addressOf(IriUtils.resolve(from, location)).getOrNull()
        }

        /** Says whether [a] and [b] have the same scheme, host and port. */
        public fun sameOrigin(a: String, b: String): Boolean =
            Iri.parse(a).origin.equals(Iri.parse(b).origin, ignoreCase = true)
    }
}
