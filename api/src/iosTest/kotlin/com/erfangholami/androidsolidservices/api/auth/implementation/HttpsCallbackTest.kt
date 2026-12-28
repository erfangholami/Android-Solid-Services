package com.erfangholami.androidsolidservices.api.auth.implementation

import platform.Foundation.NSURL
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HttpsCallbackTest {

    @Test
    fun `the page closes only at the address of the app`() {
        val rule = assertNotNull(httpsCallback("app.example", "/oauth2redirect"), "the tests run on iOS 17.4 or later")

        assertTrue(rule.matchesURL(NSURL(string = "https://app.example/oauth2redirect?code=1&state=2")))
        assertFalse(rule.matchesURL(NSURL(string = "https://app.example/other")))
        assertFalse(rule.matchesURL(NSURL(string = "https://op.example/oauth2redirect")))
    }
}
