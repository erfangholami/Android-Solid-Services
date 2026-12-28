package com.erfangholami.androidsolidservices.api.auth.implementation

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.content.pm.Signature
import android.net.Uri
import com.erfangholami.androidsolidservices.shared.result.SolidResultException
import kotlinx.coroutines.runBlocking
import net.openid.appauth.AuthorizationManagementActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The accounts together with the activity of AppAuth that opens the browser. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class AuthenticatorImplementationTest {

    private val context: Application = RuntimeEnvironment.getApplication()
    private val now = 1_790_000_000_000L
    private val provider = FakeProvider { now }
    private val store = FakeSessionStore()
    private val browserQuestion =
        Intent(Intent.ACTION_VIEW, Uri.fromParts("http", "", null)).addCategory(Intent.CATEGORY_BROWSABLE)
    private val authenticator =
        AuthenticatorImplementation(context, SolidAccountsImplementation(store, FakeKeyStore(), { now }))

    @Before
    @Suppress("DEPRECATION")
    fun installBrowser() {
        val packages = shadowOf(context.packageManager)
        packages.installPackage(
            PackageInfo().apply {
                packageName = BROWSER
                versionName = "1"
                signatures = arrayOf(Signature("00"))
            },
        )
        packages.addResolveInfoForIntent(
            browserQuestion,
            ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = BROWSER
                    name = "Browser"
                }
                filter = IntentFilter(Intent.ACTION_VIEW).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addDataScheme("http")
                    addDataScheme("https")
                }
            },
        )
    }

    @After
    fun close() = provider.close()

    private fun begin(issuer: String? = provider.issuer, webId: String? = null): Pair<Intent?, String?> = runBlocking {
        authenticator.createAuthenticationIntent(webId, issuer, "Test app", REDIRECT)
    }

    private fun submit(result: Intent?): String? = runBlocking { authenticator.submitAuthorizationResponse(result) }

    /** Runs [intent] like the system does: the browser opens an address, and [answer] gives the redirect. */
    private fun browse(intent: Intent?, answer: (String) -> String?): Intent? {
        val controller = Robolectric.buildActivity(AuthorizationManagementActivity::class.java, requireNotNull(intent))
        val activity = controller.create().start().resume().get()
        val opened = shadowOf(activity).nextStartedActivity
        assertEquals(BROWSER, opened.`package`)
        val redirect = answer(opened.data.toString())
        controller.pause()
        if (redirect != null) {
            controller.newIntent(AuthorizationManagementActivity.createResponseHandlingIntent(context, Uri.parse(redirect)))
        }
        controller.resume()
        assertTrue(activity.isFinishing)
        assertEquals(if (redirect != null) Activity.RESULT_OK else Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
        return shadowOf(activity).resultIntent
    }

    private fun signIn(): String? = submit(browse(begin().first, provider::agree))

    @Test
    fun `a user signs in with the browser`() {
        val (intent, problem) = begin()

        assertNull(problem)
        assertEquals(provider.webId, submit(browse(intent, provider::agree)))
        assertTrue(authenticator.isUserAuthorized())
        assertEquals(setOf(provider.webId), store.written.keys)
        assertEquals("access-3", store.written.getValue(provider.webId).session.accessToken)
    }

    @Test
    fun `a user who closes the browser is not signed in`() {
        assertNull(submit(browse(begin().first) { null }))
        assertNull(submit(null))
        assertNull(submit(Intent()))
        assertFalse(authenticator.isUserAuthorized())
    }

    @Test
    fun `a user who does not agree is not signed in`() {
        val result = browse(begin().first) { address ->
            REDIRECT.withQuery("error" to "access_denied", "state" to address.queryParameters()["state"])
        }

        assertNull(submit(result))
        assertFalse(authenticator.isUserAuthorized())
    }

    @Test
    fun `an answer to a different question is no sign-in`() {
        val result = browse(begin().first) { REDIRECT.withQuery("code" to "code-1", "state" to "of somebody else") }

        assertNull(submit(result))
        assertEquals(0, provider.requestsTo("/token").size)
    }

    @Test
    fun `a problem before the browser opens has a text`() {
        assertEquals(Pair(null, "Either webId or oidcIssuer must be provided."), begin(issuer = null))
        val (intent, problem) = begin(issuer = "http://provider.example")
        assertNull(intent)
        assertEquals("'http://provider.example' is not a valid provider address. It must be an https URL.", problem)
        assertThrows(SolidResultException::class.java) { begin(issuer = null, webId = "${provider.issuer}/nobody#me") }
    }

    @Test
    fun `the browser ends the session at the provider`() {
        signIn()
        var opened = ""

        val (intent, problem) = runBlocking { authenticator.getTerminationSessionIntent(provider.webId, REDIRECT) }
        val result = browse(intent) { address ->
            opened = address
            REDIRECT.withQuery("state" to address.queryParameters()["state"])
        }

        assertNull(problem)
        assertNotNull(result?.data)
        assertTrue(opened.startsWith("${provider.issuer}/logout?"))
        assertEquals(REDIRECT, opened.queryParameters()["post_logout_redirect_uri"])
        assertEquals(store.written.getValue(provider.webId).session.idToken, opened.queryParameters()["id_token_hint"])
    }

    @Test
    fun `a sign-out without a session has a text`() {
        val result = runBlocking { authenticator.getTerminationSessionIntent(ALICE, REDIRECT) }

        assertEquals(Pair(null, "No profile found for $ALICE"), result)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `a device without a browser has a text`() {
        shadowOf(context.packageManager).removeResolveInfosForIntent(browserQuestion, BROWSER)

        assertEquals(Pair(null, "This device has no browser."), begin())
    }

    @Test
    @Config(manifest = Config.NONE, sdk = [26])
    fun `the oldest Android can sign in`() {
        assertEquals(provider.webId, signIn())
    }

    private companion object {
        const val BROWSER = "org.example.browser"
    }
}
