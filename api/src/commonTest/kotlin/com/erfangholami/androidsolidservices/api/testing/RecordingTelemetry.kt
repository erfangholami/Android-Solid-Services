package com.erfangholami.androidsolidservices.api.testing

import com.erfangholami.androidsolidservices.shared.telemetry.Telemetry
import com.erfangholami.androidsolidservices.shared.telemetry.TelemetryNetworkSpan
import com.erfangholami.androidsolidservices.shared.telemetry.TelemetrySink
import com.erfangholami.androidsolidservices.shared.telemetry.TelemetrySpan

/** Keeps the reports of the library, from its creation until [close]. */
internal class RecordingTelemetry : TelemetrySink, AutoCloseable {

    class Span(val name: String) : TelemetrySpan {
        val attributes = mutableMapOf<String, String>()
        var isStopped = false

        override fun putAttribute(name: String, value: String) {
            attributes[name] = value
        }

        override fun putMetric(name: String, value: Long): Unit = Unit

        override fun stop() {
            isStopped = true
        }
    }

    val spans = mutableListOf<Span>()
    val logs = mutableListOf<String>()
    val failures = mutableListOf<Pair<Throwable, Map<String, String>>>()

    init {
        Telemetry.install(this)
    }

    override fun startSpan(name: String): TelemetrySpan = Span(name).also { spans += it }

    override fun startNetworkSpan(url: String, method: String): TelemetryNetworkSpan = NoSpan

    override fun recordException(throwable: Throwable, attributes: Map<String, String>) {
        failures += throwable to attributes
    }

    override fun log(message: String) {
        logs += message
    }

    override fun setKey(key: String, value: String): Unit = Unit

    override fun close(): Unit = Telemetry.uninstall()

    private object NoSpan : TelemetryNetworkSpan {
        override fun setResponseCode(code: Int): Unit = Unit
        override fun setRequestPayloadSize(bytes: Long): Unit = Unit
        override fun setResponsePayloadSize(bytes: Long): Unit = Unit
        override fun setResponseContentType(contentType: String?): Unit = Unit
        override fun putAttribute(name: String, value: String): Unit = Unit
        override fun stop(): Unit = Unit
    }
}
