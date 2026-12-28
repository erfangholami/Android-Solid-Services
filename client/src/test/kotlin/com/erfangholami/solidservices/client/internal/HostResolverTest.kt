package com.erfangholami.solidservices.client.internal

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.erfangholami.solidservices.client.SolidException
import com.erfangholami.solidservices.ipc.SolidHostContract
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Every SDK entry point gates on this resolver, and it is the difference between a caller getting
 * a clear "install Solid Share" and a ten-second bind timeout. It must also tell apart a device
 * that still carries the retired host, whose owner needs a different sentence.
 */
@RunWith(RobolectricTestRunner::class)
class HostResolverTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        HostResolver.overrideHostPackage = null
        HostResolver.forceAbsent = false
    }

    @Test
    fun `no host installed resolves to nothing and names Solid Share`() {
        assertNull(HostResolver.installedHost(context))

        val thrown = runCatching { HostResolver.requireHost(context) }.exceptionOrNull()

        assertTrue(thrown is SolidException.SolidAppNotFoundException)
        assertEquals(HostResolver.MESSAGE_NO_HOST, thrown?.message)
    }

    @Test
    fun `Solid Share installed resolves to its package`() {
        context.installHost()

        assertEquals(SolidHostContract.HOST_PACKAGE_NAME, HostResolver.installedHost(context)?.packageName)
        assertEquals(SolidHostContract.HOST_PACKAGE_NAME, HostResolver.requireHost(context).packageName)
    }

    @Test
    fun `a Solid Share from before this contract is outdated, and the error says so`() {
        context.installApp(SolidHostContract.HOST_PACKAGE_NAME)

        assertNull(HostResolver.installedHost(context))
        val thrown = runCatching { HostResolver.requireHost(context) }.exceptionOrNull()

        assertTrue("$thrown", thrown is SolidException.SolidAppOutdatedException)
        assertTrue(thrown?.message.orEmpty().contains("Update Solid Share"))
    }

    @Test
    fun `an outdated Solid Share counts more than the retired host`() {
        context.installApp(SolidHostContract.HOST_PACKAGE_NAME)
        context.installApp(LEGACY_HOST_PACKAGE_NAME)

        assertTrue(HostResolver.missingHost(context) is SolidException.SolidAppOutdatedException)
    }

    @Test
    fun `the retired host alone is not a host, and the message says so`() {
        context.installApp("com.erfangholami.androidsolidservices")

        assertNull(HostResolver.installedHost(context))
        assertTrue(HostResolver.retiredHostPresent(context))
        val missing = HostResolver.missingHost(context)
        assertTrue(missing is SolidException.SolidAppNotFoundException)
        assertEquals(HostResolver.MESSAGE_RETIRED_HOST, missing.message)
        assertTrue(HostResolver.MESSAGE_RETIRED_HOST.contains("Solid Share"))
    }

    @Test
    fun `a similarly named package does not count as installed`() {
        context.installHost("${SolidHostContract.HOST_PACKAGE_NAME}.clone")

        assertNull(HostResolver.installedHost(context))
    }

    @Test
    fun `the override points every lookup at another package`() {
        HostResolver.overrideHostPackage = "com.example.fakes"

        assertEquals("com.example.fakes", HostResolver.installedHost(context)?.packageName)
    }

    @Test
    fun `forcing absence hides an installed host and the retired one`() {
        context.installHost()
        context.installApp(LEGACY_HOST_PACKAGE_NAME)
        HostResolver.forceAbsent = true

        assertNull(HostResolver.installedHost(context))
        assertEquals(HostResolver.MESSAGE_NO_HOST, HostResolver.missingHost(context).message)
    }

    @Test
    fun `a host target builds package-qualified intents`() {
        val target = HostTarget("com.example.host")

        val service = target.serviceIntent(SolidHostContract.ACTION_RESOURCE_SERVICE)
        assertEquals(SolidHostContract.ACTION_RESOURCE_SERVICE, service.action)
        assertEquals("com.example.host", service.`package`)

        val authorize = target.authorizeIntent()
        assertEquals(SolidHostContract.ACTION_AUTHORIZE, authorize.action)
        assertEquals("com.example.host", authorize.`package`)
    }
}
