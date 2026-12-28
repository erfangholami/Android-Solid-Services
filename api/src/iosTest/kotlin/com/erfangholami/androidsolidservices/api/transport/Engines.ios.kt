package com.erfangholami.androidsolidservices.api.transport

import kotlin.time.Duration

internal actual fun engineWithTimeout(timeout: Duration): HttpEngine = UrlSessionEngine(timeout)
