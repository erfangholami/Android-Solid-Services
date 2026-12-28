package com.erfangholami.solidservices.core.result

import com.erfangholami.solidservices.core.io.IOException
import com.erfangholami.solidservices.core.io.TimeoutException
import com.erfangholami.solidservices.core.io.TlsException

internal actual fun transportErrorOf(throwable: Throwable): SolidError? = when (throwable) {
    is TimeoutException -> SolidError.Timeout(throwable, throwable.message ?: "Timed out.")
    is TlsException -> SolidError.Tls(throwable, throwable.message ?: "TLS failure.")
    is IOException -> SolidError.Network(throwable, throwable.message ?: "Network error.")
    else -> null
}
