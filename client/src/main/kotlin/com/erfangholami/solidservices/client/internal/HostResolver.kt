package com.erfangholami.solidservices.client.internal

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.erfangholami.solidservices.client.SolidException
import com.erfangholami.solidservices.ipc.SolidHostContract

/** The one app the SDK talks to, and the Intents that reach its services and its consent screen. */
internal class HostTarget(val packageName: String) {

    fun serviceIntent(action: String): Intent = Intent(action).setPackage(packageName)

    fun authorizeIntent(): Intent = Intent(SolidHostContract.ACTION_AUTHORIZE).setPackage(packageName)
}

/**
 * Finds the host app on the device.
 *
 * Only Solid Share is a host, and only when it carries one of the signing keys
 * [HostSignatures] accepts: the package name says which app to look for, the key says whether
 * it is the right one. The retired Android Solid Services app is looked for as well, but only
 * so a device that still carries it gets a message naming it rather than a bare "not
 * installed". The two hooks exist for the instrumented suite, which hosts fakes in its own APK,
 * and for the one test that needs the host to be absent whatever the device has.
 */
internal object HostResolver {

    @Volatile
    var overrideHostPackage: String? = null

    @Volatile
    var forceAbsent: Boolean = false

    /** The host that this version of the SDK can talk to, or `null` when the device has none. */
    fun installedHost(context: Context): HostTarget? {
        if (forceAbsent) return null
        overrideHostPackage?.let { return HostTarget(it) }
        val host = HostTarget(SolidHostContract.HOST_PACKAGE_NAME)
        if (!isInstalled(context, host.packageName)) return null
        return host.takeIf { HostSignatures.isTrusted(context, it.packageName) && hasThisContract(context, it) }
    }

    /** An app holds the host's package name but not its signing key. */
    fun impostorPresent(context: Context): Boolean =
        !forceAbsent &&
            overrideHostPackage == null &&
            isInstalled(context, SolidHostContract.HOST_PACKAGE_NAME) &&
            !HostSignatures.isTrusted(context, SolidHostContract.HOST_PACKAGE_NAME)

    /** The genuine host is installed, but it is too old: it answers only to the actions of an earlier contract. */
    fun outdatedHostPresent(context: Context): Boolean =
        !forceAbsent &&
            overrideHostPackage == null &&
            isInstalled(context, SolidHostContract.HOST_PACKAGE_NAME) &&
            HostSignatures.isTrusted(context, SolidHostContract.HOST_PACKAGE_NAME) &&
            !hasThisContract(context, HostTarget(SolidHostContract.HOST_PACKAGE_NAME))

    fun retiredHostPresent(context: Context): Boolean =
        !forceAbsent && isInstalled(context, LEGACY_HOST_PACKAGE_NAME)

    fun requireHost(
        context: Context,
        resolve: (Context) -> HostTarget? = ::installedHost,
    ): HostTarget = resolve(context) ?: throw missingHost(context)

    /** Says why [installedHost] finds nothing. */
    fun missingHost(context: Context): SolidException = when {
        impostorPresent(context) -> SolidException.SolidAppNotFoundException(MESSAGE_UNTRUSTED_HOST)
        outdatedHostPresent(context) -> SolidException.SolidAppOutdatedException()
        retiredHostPresent(context) -> SolidException.SolidAppNotFoundException(MESSAGE_RETIRED_HOST)
        else -> SolidException.SolidAppNotFoundException(MESSAGE_NO_HOST)
    }

    private fun hasThisContract(context: Context, host: HostTarget): Boolean =
        context.packageManager.resolveActivity(host.authorizeIntent(), PackageManager.MATCH_DEFAULT_ONLY) != null

    private fun isInstalled(context: Context, packageName: String): Boolean = try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    const val MESSAGE_NO_HOST: String =
        "Solid Share is not installed. Install it to sign in to Solid on this device."

    const val MESSAGE_RETIRED_HOST: String =
        "The app Android Solid Services is retired. " +
            "Install Solid Share, which gives other apps access to Solid on this device."

    const val MESSAGE_UNTRUSTED_HOST: String =
        "An app on this device uses Solid Share's name but not its signing key, so it was " +
            "not trusted with your pod. Install Solid Share from Google Play or F-Droid."
}
