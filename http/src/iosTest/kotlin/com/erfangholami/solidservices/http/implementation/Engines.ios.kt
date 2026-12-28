package com.erfangholami.solidservices.http.implementation

import kotlin.time.Duration

internal actual fun engineWithTimeout(timeout: Duration): HttpEngine = UrlSessionEngine(timeout)
