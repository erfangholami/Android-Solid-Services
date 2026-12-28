package com.erfangholami.solidservices.client.internal

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.Signature
import com.erfangholami.solidservices.ipc.SolidHostContract
import org.robolectric.Shadows.shadowOf

/** Installs an app without a screen: the retired host, or a version of Solid Share from before this contract. */
@Suppress("DEPRECATION")
internal fun Context.installApp(packageName: String, certificate: ByteArray? = null) {
    shadowOf(packageManager).installPackage(
        PackageInfo().apply {
            this.packageName = packageName
            certificate?.let { signatures = arrayOf(Signature(it)) }
        },
    )
}

/** Installs an app that has the consent screen of this version of the contract. */
internal fun Context.installHost(
    packageName: String = SolidHostContract.HOST_PACKAGE_NAME,
    certificate: ByteArray? = null,
) {
    installApp(packageName, certificate)
    val screen = ComponentName(packageName, "$packageName.Consent")
    shadowOf(packageManager).addActivityIfNotPresent(screen)
    shadowOf(packageManager).addIntentFilterForActivity(
        screen,
        IntentFilter(SolidHostContract.ACTION_AUTHORIZE).apply { addCategory(Intent.CATEGORY_DEFAULT) },
    )
}
