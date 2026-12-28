package com.erfangholami.androidsolidservices.api.notifications.implementation

import com.erfangholami.androidsolidservices.api.auth.SolidSession
import com.erfangholami.androidsolidservices.api.notifications.NotificationTransport
import com.erfangholami.androidsolidservices.api.notifications.RawNotification
import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import com.erfangholami.androidsolidservices.api.resource.read
import com.erfangholami.androidsolidservices.api.transport.addressOf
import com.erfangholami.androidsolidservices.shared.concurrent.SingleInstance
import com.erfangholami.androidsolidservices.shared.model.resource.SolidContainer
import com.erfangholami.androidsolidservices.shared.model.resource.SolidRDFResource
import com.erfangholami.androidsolidservices.shared.result.SolidError
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import com.erfangholami.androidsolidservices.shared.result.solidCatching
import com.erfangholami.androidsolidservices.shared.vocab.Notify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

internal class NotificationTransportImplementation private constructor(
    private val rm: SolidResourceManager,
    private val discovery: InboxDiscovery,
    private val ioDispatcher: CoroutineDispatcher,
    auth: SolidSession?,
) : NotificationTransport {

    private val wsClient: WebSocketChannel2023Client? =
        auth?.let { WebSocketChannel2023Client(it, ioDispatcher) }

    companion object {
        private const val SLUG_HEADER = "Slug"

        private val shared = SingleInstance<NotificationTransportImplementation>()

        fun getInstance(session: SolidSession): NotificationTransport =
            shared.getOrCreate(isUsable = { it.wsClient != null }) {
                create(SolidResourceManager.getInstance(session), auth = session)
            }

        fun getInstance(resourceManager: SolidResourceManager): NotificationTransport =
            shared.getOrCreate { create(resourceManager) }

        internal fun resetForTest() {
            shared.reset()
        }

        fun create(
            resourceManager: SolidResourceManager,
            discovery: InboxDiscovery = InboxDiscovery(resourceManager),
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
            auth: SolidSession? = null,
        ): NotificationTransportImplementation =
            NotificationTransportImplementation(resourceManager, discovery, ioDispatcher, auth)
    }

    override suspend fun discoverInbox(webId: String): SolidResult<String?> = onIo {
        SolidResult.Success(discovery.resolveOwnInbox(webId))
    }

    override suspend fun post(
        webId: String,
        inbox: String,
        contentType: String,
        body: ByteArray,
        slug: String?,
    ): SolidResult<String?> = onIo {
        rm.post(webId, inbox, contentType, body, if (slug != null) mapOf(SLUG_HEADER to slug) else emptyMap())
    }

    override suspend fun list(
        webId: String,
        inbox: String,
    ): SolidResult<List<RawNotification>> = onIo {
        rm.read<SolidContainer>(webId, inbox).map { container ->
            container.getContained().mapNotNull { readRaw(webId, it.identifier).getOrNull() }
        }
    }

    override suspend fun read(
        webId: String,
        notificationUri: String,
    ): SolidResult<RawNotification> = onIo {
        addressOf(notificationUri).flatMap { readRaw(webId, it) }
    }

    override suspend fun delete(
        webId: String,
        notificationUri: String,
    ): SolidResult<Boolean> = onIo { rm.delete(webId, notificationUri) }

    override suspend fun subscribe(
        webId: String,
        resourceUri: String,
    ): SolidResult<Flow<RawNotification>> = onIo {
        val client = wsClient ?: throw SolidError.fromHttp(
            501,
            "subscribe requires a NotificationTransport built from a SolidSession",
        ).asException()
        addressOf(resourceUri).map { topic ->
            val service = discoverWebSocketSubscription(webId, topic) ?: throw SolidError.fromHttp(
                501,
                "pod advertises no WebSocketChannel2023 subscription service",
            ).asException()
            client.connect(webId, client.negotiate(webId, service, topic))
        }
    }

    private suspend fun readRaw(webId: String, uri: String): SolidResult<RawNotification> =
        rm.read<SolidRDFResource>(webId, uri).map { RawNotificationParser.parse(uri, it.getAllQuads()) }

    private suspend fun discoverWebSocketSubscription(webId: String, topic: String): String? {
        val storageDescription = rm.head(webId, topic).getOrNull()?.storageDescriptionUri ?: return null
        val quads = rm.read<SolidRDFResource>(webId, storageDescription).getOrNull()?.getAllQuads() ?: return null
        val services = quads.filter { it.predicate == Notify.SUBSCRIPTION }.map { it.`object` }
        val service = services.firstOrNull { service ->
            quads.any {
                it.subject == service && it.predicate == Notify.CHANNEL_TYPE &&
                    it.`object` == Notify.WEB_SOCKET_CHANNEL_2023
            }
        }
        return service?.let { addressOf(it).getOrNull() }
    }

    private suspend fun <T> onIo(block: suspend () -> SolidResult<T>): SolidResult<T> =
        withContext(ioDispatcher) { solidCatching { block() }.flatMap { it } }
}
