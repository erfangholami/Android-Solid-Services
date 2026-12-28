package com.erfangholami.androidsolidservices.api.live

import platform.Foundation.NSProcessInfo

internal actual fun liveServers(): List<String> =
    (NSProcessInfo.processInfo.environment["SOLID_SERVERS"] as? String).orEmpty().split(',').filter { it.isNotEmpty() }

internal actual fun skipTest(reason: String): Unit = println("Skipped: $reason")
