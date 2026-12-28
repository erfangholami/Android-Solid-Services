package com.erfangholami.solidservices.compose

import android.content.ComponentName
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * The one composable the SDK publishes. Third-party apps put it on their sign-in screen, so a
 * regression here is visible in every app that uses it.
 */
@RunWith(RobolectricTestRunner::class)
class SignInButtonTest {

    private val compose = createComposeRule()

    private val declaredActivity = object : ExternalResource() {
        override fun before() {
            val context = ApplicationProvider.getApplicationContext<Context>()
            shadowOf(context.packageManager)
                .addActivityIfNotPresent(ComponentName(context, ComponentActivity::class.java))
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(declaredActivity).around(compose)

    @Test
    fun `the button has the default text and a click action`() {
        compose.setContent { SignInButton(onClick = {}) }

        compose.onNodeWithText("Sign in with Solid").assertHasClickAction()
    }

    @Test
    fun `a tap reaches the caller`() {
        var clicks = 0
        compose.setContent { SignInButton(onClick = { clicks++ }) }

        compose.onNodeWithText("Sign in with Solid").performClick()

        assertEquals(1, clicks)
    }

    @Test
    fun `a disabled button does not report a tap`() {
        var clicks = 0
        compose.setContent { SignInButton(onClick = { clicks++ }, enabled = false) }

        compose.onNodeWithText("Sign in with Solid").performClick()

        assertEquals(0, clicks)
    }

    @Test
    fun `a text of the app replaces the default text`() {
        compose.setContent { SignInButton(onClick = {}, text = "Continue with your pod") }

        compose.onNodeWithText("Continue with your pod").assertHasClickAction()
    }
}
