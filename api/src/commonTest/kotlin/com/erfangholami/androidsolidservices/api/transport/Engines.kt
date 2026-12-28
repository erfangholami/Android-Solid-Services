package com.erfangholami.androidsolidservices.api.transport

import kotlin.time.Duration

internal expect fun engineWithTimeout(timeout: Duration): HttpEngine
