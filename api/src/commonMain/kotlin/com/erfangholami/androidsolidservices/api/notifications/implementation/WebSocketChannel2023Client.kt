package com.erfangholami.androidsolidservices.api.notifications.implementation

import com.erfangholami.androidsolidservices.api.auth.SolidSession
import com.erfangholami.androidsolidservices.api.notifications.RawNotification
import com.erfangholami.androidsolidservices.api.transport.HttpEngine
import com.erfangholami.androidsolidservices.api.transport.HttpExchange
import com.erfangholami.androidsolidservices.api.transport.SolidHttpClient
import com.erfangholami.androidsolidservices.api.transport.addressOf
import com.erfangholami.androidsolidservices.api.transport.sharedHttpEngine
import com.erfangholami.androidsolidservices.rdf.Iri
import com.erfangholami.androidsolidservices.rdf.RdfReadOptions
import com.erfangholami.androidsolidservices.shared.http.HTTPAcceptType
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import com.erfangholami.androidsolidservices.shared.rdf.SolidRdf
import com.erfangholami.androidsolidservices.shared.result.SolidError
import com.erfangholami.androidsolidservices.shared.result.solidCatching
import com.erfangholami.androidsolidservices.shared.vocab.Notify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * A channel that a subscription service opened.
 *
 * @property service the address of the subscription service.
 * @property receiveFrom the address of the WebSocket.
 */
internal data class WebSocketChannel(val service: String, val receiveFrom: String)

/** Spec: https://solid.github.io/notifications/websocket-channel-2023 */
internal class WebSocketChannel2023Client(
    private val auth: SolidSession,
    private val ioDispatcher: CoroutineDispatcher,
    private val engine: HttpEngine = sharedHttpEngine,
) {

    private val http = SolidHttpClient(auth, engine)

    suspend fun negotiate(webId: String, subscriptionService: String, topic: String): WebSocketChannel {
        val service = addressOf(subscriptionService).getOrThrow()
        val response = http.sendAuthenticated(
            method = "POST",
            webId = webId,
            uri = service,
            contentType = HTTPAcceptType.JSON_LD,
            body = channelRequest(topic).encodeToByteArray(),
        )
        if (!response.isSuccessful()) {
            throw SolidError.fromHttp(response.statusCode, response.body.take(BODY_EXCERPT)).asException()
        }
        val receiveFrom = receiveFromOf(response.body)
            ?: throw SolidError.fromHttp(response.statusCode, "channel response has no notify:receiveFrom").asException()
        return WebSocketChannel(service, receiveFrom)
    }

    fun connect(webId: String, channel: WebSocketChannel): Flow<RawNotification> =
        flow { emitAll(engine.webSocket(channel.receiveFrom, credentialsFor(webId, channel))) }
            .mapNotNull { decodeFrame(it, channel.receiveFrom) }
            .flowOn(ioDispatcher)

    private suspend fun credentialsFor(webId: String, channel: WebSocketChannel): List<Pair<String, String>> {
        if (!HttpExchange.sameOrigin(channel.service, channel.receiveFrom.replaceFirst(WEB_SOCKET, "http"))) return emptyList()
        return solidCatching { auth.authHeaders(webId, "GET", channel.receiveFrom) }.getOrDefault(emptyMap()).toList()
    }

    private fun channelRequest(topic: String): String = buildJsonObject {
        putJsonArray("@context") { add(NOTIFICATIONS_CONTEXT) }
        put("type", "WebSocketChannel2023")
        put("topic", topic)
    }.toString()

    private suspend fun receiveFromOf(body: String): String? {
        val json = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject
        val address = json?.get("receiveFrom").textOrNull()
            ?: ((json?.get(Notify.RECEIVE_FROM) as? JsonArray)?.firstOrNull() as? JsonObject)?.get("@id").textOrNull()
            ?: solidCatching { readJsonLd(body, base = null) }.getOrNull()
                ?.firstOrNull { it.predicate == Notify.RECEIVE_FROM }?.`object`
        return address?.let(::webSocketAddressOf)
    }

    private fun webSocketAddressOf(address: String): String? {
        if (Iri.parse(address).scheme?.lowercase() !in WEB_SOCKET_SCHEMES) return null
        return addressOf("http" + address.drop(WEB_SOCKET.length)).getOrNull()?.replaceFirst("http", WEB_SOCKET)
    }

    private fun JsonElement?.textOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull

    private suspend fun readJsonLd(text: String, base: String?): List<RdfQuad> = http.documents.read {
        SolidRdf.formats.read(text, HTTPAcceptType.JSON_LD, RdfReadOptions(base, it))
    }

    private suspend fun decodeFrame(text: String, base: String): RawNotification? =
        solidCatching { readJsonLd(text, base) }.getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?.let { RawNotificationParser.parse(base, it) }

    private companion object {
        const val BODY_EXCERPT = 512
        const val NOTIFICATIONS_CONTEXT = "https://www.w3.org/ns/solid/notifications-context/v1"
        const val WEB_SOCKET = "ws"
        val WEB_SOCKET_SCHEMES = setOf("ws", "wss")
    }
}
