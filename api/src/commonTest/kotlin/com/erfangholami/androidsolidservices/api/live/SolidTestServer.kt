package com.erfangholami.androidsolidservices.api.live

import com.erfangholami.androidsolidservices.api.auth.implementation.FakeKeyStore
import com.erfangholami.androidsolidservices.api.auth.implementation.FakeSessionStore
import com.erfangholami.androidsolidservices.api.auth.implementation.JwsAlgorithm
import com.erfangholami.androidsolidservices.api.auth.implementation.SolidAccountsImplementation
import com.erfangholami.androidsolidservices.api.auth.implementation.text
import com.erfangholami.androidsolidservices.api.transport.SolidHttpClient
import com.erfangholami.androidsolidservices.api.transport.SolidRawResponse
import com.erfangholami.androidsolidservices.shared.http.HTTPAcceptType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.uuid.Uuid

/** The addresses of the servers for the live tests. A normal test run has none. */
internal expect fun liveServers(): List<String>

/** Stops the running test because of [reason], and says so in the report when the platform can do that. */
internal expect fun skipTest(reason: String)

/** Somebody who has an account and a pod on a [SolidTestServer]. */
internal class Person(val webId: String, val storage: String, val browser: ScriptedBrowser)

/**
 * A running Community Solid Server at [url]. It makes people with pods, and signs them in.
 *
 * The sign-in is the real one: the library speaks with the OpenID provider of the server, and the server checks
 * each token, each proof and each access rule. Only the browser is a script.
 */
internal class SolidTestServer(private val url: String, keyType: JwsAlgorithm? = null) {

    val accounts = SolidAccountsImplementation(FakeSessionStore(), FakeKeyStore(keyType))

    /** Makes an account with a pod, and signs its owner in. */
    suspend fun person(name: String): Person {
        val unique = "$name-${Uuid.random().toString().take(8)}"
        val browser = ScriptedBrowser("$url.account/")
        browser.submit("$url.account/account/")
        browser.submit(browser.form("password", "create")) {
            put("email", "$unique@example.org")
            put("password", Uuid.random().toString())
        }
        val pod = browser.submit(browser.form("account", "pod")) { put("name", unique) }
        val person = Person(requireNotNull(pod.text("webId")), requireNotNull(pod.text("pod")), browser)
        val request = accounts.signIn.begin(null, url, "Live test", REDIRECT, null)
        check(accounts.signIn.finish(browser.agree(request.address(), person.webId)) == person.webId)
        return person
    }

    /** Ends the session of [person] at the provider. Returns `true` when the browser then opens the app again. */
    suspend fun signOut(person: Person): Boolean {
        val request = accounts.signOutRequest(person.webId, REDIRECT)
        return person.browser.signOut(request.address()) == "$REDIRECT?state=${request.state}"
    }

    private companion object {
        const val REDIRECT = "org.example.app:/callback"
    }
}

/** Opens the pages of one account at a Community Solid Server, like a browser that keeps its cookies. */
internal class ScriptedBrowser(private val home: String) {

    private val http = SolidHttpClient()
    private val cookies = mutableMapOf<String, String>()

    /** Returns the address of the form with the name [path] on the page of the account. */
    suspend fun form(vararg path: String): String {
        val controls: JsonElement = open("GET", home).json().getValue("controls")
        return path.fold(controls) { part, name -> part.jsonObject.getValue(name) }.jsonPrimitive.content
    }

    suspend fun submit(form: String, fields: JsonObjectBuilder.() -> Unit = {}): JsonObject =
        open("POST", form, HTTPAcceptType.JSON, buildJsonObject(fields).toString()).json()

    /** Selects [webId] and agrees to the request of an app at [address]. Returns the address of the redirect. */
    suspend fun agree(address: String, webId: String): String {
        follow(address)
        follow(submit(form("oidc", "webId")) { put("webId", webId) }.location)
        return follow(submit(form("oidc", "consent")) { put("remember", true) }.location)
    }

    /** Selects "yes" on the page for the sign-out at [address]. Returns the address of the redirect. */
    suspend fun signOut(address: String): String? {
        val page = open("GET", address)
        check(page.isSuccessful()) { "HTTP ${page.statusCode}" }
        val (action, token) = requireNotNull(SIGN_OUT_FORM.find(page.body)).destructured
        return open("POST", action, HTTPAcceptType.FORM_URL_ENCODED, "xsrf=$token&logout=yes").headers["Location"]
    }

    private val JsonObject.location: String get() = requireNotNull(text("location"))

    private suspend fun follow(address: String): String = requireNotNull(open("GET", address).headers["Location"])

    private suspend fun open(
        method: String,
        address: String,
        contentType: String? = null,
        body: String? = null,
    ): SolidRawResponse {
        val response = http.send(
            method = method,
            uri = address,
            contentType = contentType,
            accept = HTTPAcceptType.JSON,
            body = body?.encodeToByteArray(),
            headers = if (cookies.isEmpty()) emptyMap() else mapOf("Cookie" to cookies.toList().joinToString("; ") { (name, value) -> "$name=$value" }),
        )
        COOKIE.findAll(response.headers.values("Set-Cookie").joinToString()).forEach { cookies[it.groupValues[1]] = it.groupValues[2] }
        return response
    }

    private fun SolidRawResponse.json(): JsonObject {
        check(isSuccessful()) { "HTTP $statusCode: $body" }
        return Json.parseToJsonElement(body).jsonObject
    }

    private companion object {
        val COOKIE = Regex("""(?:^|, *)([\w.-]+)=([^;,]*)""")
        val SIGN_OUT_FORM = Regex("""action="([^"]+)"><input type="hidden" name="xsrf" value="(\w+)"/>""")
    }
}
