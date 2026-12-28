package com.erfangholami.androidsolidservices.api.transport

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.time.Duration

internal actual fun engineWithTimeout(timeout: Duration): HttpEngine =
    OkHttpEngine(OkHttpClient.Builder().readTimeout(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS).build())
