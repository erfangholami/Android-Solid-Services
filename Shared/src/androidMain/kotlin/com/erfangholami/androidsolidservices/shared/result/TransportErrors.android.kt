package com.erfangholami.androidsolidservices.shared.result

import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException

internal actual fun transportErrorOf(throwable: Throwable): SolidError? = when (throwable) {
    is SocketTimeoutException, is TimeoutException -> SolidError.Timeout(throwable, throwable.message ?: "Timed out.")
    is SSLException -> SolidError.Tls(throwable, throwable.message ?: "TLS failure.")
    is IOException -> SolidError.Network(throwable, throwable.message ?: "Network error.")
    else -> null
}
