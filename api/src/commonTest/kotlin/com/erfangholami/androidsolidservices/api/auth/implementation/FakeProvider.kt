package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.testing.LocalServer
import com.erfangholami.androidsolidservices.shared.vocab.Solid
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * An OpenID provider and the pod of Alice, on this device.
 *
 * It checks each request like a real provider: a code and a refresh token work one time, a code needs the
 * verifier of PKCE, and each token request needs a DPoP proof.
 */
internal class FakeProvider(private val now: () -> Long) : AutoCloseable {

    private val server = LocalServer(::answer)
    private val key = softwareKey(JwsAlgorithm.ES256)
    private val codes = mutableMapOf<String, Map<String, String>>()
    private val answered = mutableListOf<LocalServer.Request>()

    val issuer: String = server.address
    val webId: String = server.url("/alice/card#me")
    val document: String = server.url("/alice/card")
    val requests: List<LocalServer.Request> get() = answered.toList()

    /** The changes to the document of the provider. */
    var published: JsonObjectBuilder.() -> Unit = {}

    /** The changes to the claims of each ID token. */
    var claims: JsonObjectBuilder.() -> Unit = {}

    /** The key that signs the ID tokens. The provider always publishes its own key. */
    var signingKey: ProofKey = key

    /** The nonce that a proof must have, or `null` when the provider asks for none. */
    var nonce: String? = null

    /** The refusal of the token endpoint, or `null` when it gives tokens. */
    var refusal: String? = null

    /** The document of Alice, in Turtle. */
    var profile: String = "<#me> <${Solid.OIDC_ISSUER}> <$issuer> ."

    var hasRefreshTokens: Boolean = true
    var refreshToken: String? = null
        private set
    private var count = 0

    /** Agrees to the request at [address] like a user in a browser, and returns the address of the redirect. */
    fun agree(address: String): String {
        val request = address.queryParameters()
        check(address.startsWith("$issuer/authorize?") && request["response_type"] == "code") { address }
        val code = "code-${++count}"
        codes[code] = request
        return requireNotNull(request["redirect_uri"]).withQuery("code" to code, "state" to request["state"], "iss" to issuer)
    }

    fun requestsTo(path: String): List<LocalServer.Request> = requests.filter { it.path == path }

    override fun close(): Unit = server.close()

    private fun answer(request: LocalServer.Request): LocalServer.Reply {
        answered += request
        return when (request.path) {
            "/.well-known/openid-configuration" -> json(200, providerDocument(issuer, published))
            "/jwks" -> json(200, buildJsonObject { put("keys", JsonArray(listOf(JsonObject(key.publicKey.toJson() + keyName())))) })
            "/register" -> register(request)
            "/token" -> token(request)
            "/alice/card" -> LocalServer.Reply(200, listOf("Content-Type" to "text/turtle"), profile.encodeToByteArray())
            else -> LocalServer.Reply(404)
        }
    }

    private fun register(request: LocalServer.Request): LocalServer.Reply {
        val wanted = Json.parseToJsonElement(request.text).jsonObject
        return json(
            201,
            JsonObject(
                wanted + buildJsonObject {
                    put("client_id", "registered-client")
                    put("client_secret", "registered secret")
                    put("client_secret_expires_at", 0)
                },
            ),
        )
    }

    private fun token(request: LocalServer.Request): LocalServer.Reply {
        val form = "?${request.text}".queryParameters()
        val error = refusal ?: proofProblem(request) ?: grantProblem(form)
        if (error != null) {
            return json(400, buildJsonObject { put("error", error) }, listOfNotNull(nonce?.let { "DPoP-Nonce" to it }))
        }
        val clientId = codes.values.last().getValue("client_id")
        if (hasRefreshTokens) refreshToken = "refresh-${++count}"
        val tokens = buildJsonObject {
            put("access_token", "access-${++count}")
            put("token_type", "DPoP")
            put("expires_in", 600)
            put("id_token", idToken(clientId, codes[form["code"]]?.get("nonce")))
            if (hasRefreshTokens) put("refresh_token", refreshToken)
        }
        return json(200, tokens)
    }

    private fun proofProblem(request: LocalServer.Request): String? {
        val proof = request.header("DPoP")?.let { JsonWebToken.parse(it) } ?: return "invalid_dpop_proof"
        val key = PublicJwk.of(proof.header.getValue("jwk").jsonObject)
        val isGood = key != null && proof.isSignedWith(key) && proof.claims.text("htu") == "$issuer/token"
        return if (!isGood) "invalid_dpop_proof" else "use_dpop_nonce".takeIf { proof.claims.text("nonce") != nonce }
    }

    private fun grantProblem(form: Map<String, String>): String? {
        val isGood = if (form["grant_type"] == "refresh_token") {
            form["refresh_token"] == refreshToken
        } else {
            val request = codes[form["code"]].orEmpty()
            val challenge = sha256(form["code_verifier"].orEmpty().encodeToByteArray()).toBase64Url()
            challenge == request["code_challenge"] && form["redirect_uri"] == request["redirect_uri"]
        }
        return "invalid_grant".takeUnless { isGood }
    }

    private fun idToken(clientId: String, nonce: String?): String {
        val seconds = now() / 1000
        val claims = buildJsonObject {
            put("iss", issuer)
            put("sub", "alice")
            put("webid", webId)
            putJsonArray("aud") {
                add("solid")
                add(clientId)
            }
            put("azp", clientId)
            put("iat", seconds)
            put("exp", seconds + 600)
            nonce?.let { put("nonce", it) }
            claims()
        }
        return JsonWebToken.signed(JsonObject(keyName() + buildJsonObject { put("alg", "ES256") }), claims, signingKey)
    }

    private fun keyName() = buildJsonObject { put("kid", "key-of-provider") }

    private fun json(status: Int, content: JsonObject, headers: List<Pair<String, String>> = emptyList()) =
        LocalServer.Reply(status, headers + ("Content-Type" to "application/json"), content.toString().encodeToByteArray())
}
