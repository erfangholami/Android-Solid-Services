package com.erfangholami.androidsolidservices.shared.result

import com.erfangholami.androidsolidservices.shared.io.IOException
import com.erfangholami.androidsolidservices.shared.io.TimeoutException
import com.erfangholami.androidsolidservices.shared.io.TlsException

internal actual fun transportErrorOf(throwable: Throwable): SolidError? = when (throwable) {
    is TimeoutException -> SolidError.Timeout(throwable, throwable.message ?: "Timed out.")
    is TlsException -> SolidError.Tls(throwable, throwable.message ?: "TLS failure.")
    is IOException -> SolidError.Network(throwable, throwable.message ?: "Network error.")
    else -> null
}
