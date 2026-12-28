package com.erfangholami.androidsolidservices.api.live

import org.junit.Assume.assumeTrue

internal actual fun liveServers(): List<String> =
    System.getProperty("solidServers").orEmpty().split(',').filter { it.isNotEmpty() }

internal actual fun skipTest(reason: String): Unit = assumeTrue(reason, false)
