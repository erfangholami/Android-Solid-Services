package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.interpretObjCPointer
import kotlinx.cinterop.objcPtr
import platform.AuthenticationServices.ASWebAuthenticationSessionCallback
import platform.Foundation.NSClassFromString
import platform.Foundation.NSSelectorFromString
import platform.darwin.NSObject

/**
 * Returns the rule that closes a browser sheet at an `https` address, or `null` when this version of iOS has
 * no such rule. It came with iOS 17.4.
 *
 * The function asks for the class by its name. Kotlin links a class that the code names directly, and an app
 * with a missing class does not start.
 */
@OptIn(BetaInteropApi::class, ExperimentalForeignApi::class)
internal fun httpsCallback(host: String, path: String): ASWebAuthenticationSessionCallback? {
    val type = NSClassFromString("ASWebAuthenticationSessionCallback") as? NSObject
    val rule = type?.performSelector(NSSelectorFromString("callbackWithHTTPSHost:path:"), host, path)
    return rule?.let { interpretObjCPointer<ASWebAuthenticationSessionCallback>(it.objcPtr()) }
}
