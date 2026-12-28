package com.erfangholami.solidservices.http.implementation

import kotlin.time.Duration

internal expect fun engineWithTimeout(timeout: Duration): HttpEngine
