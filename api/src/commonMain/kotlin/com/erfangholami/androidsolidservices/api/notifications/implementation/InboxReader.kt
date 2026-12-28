package com.erfangholami.androidsolidservices.api.notifications.implementation

import com.erfangholami.androidsolidservices.api.exceptions.SharingException
import com.erfangholami.androidsolidservices.api.notifications.ShareNotificationProfile
import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import com.erfangholami.androidsolidservices.api.resource.read
import com.erfangholami.androidsolidservices.api.resource.readPublic
import com.erfangholami.androidsolidservices.api.transport.addressOf
import com.erfangholami.androidsolidservices.rdf.Iri
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.model.resource.SolidContainer
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareMode
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareNotification
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareNotificationType
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareRequest
import com.erfangholami.androidsolidservices.shared.rdf.sharing.ShareNotificationRDF
import com.erfangholami.androidsolidservices.shared.rdf.sharing.ShareRequestRDF
import com.erfangholami.androidsolidservices.shared.result.SolidErrorCode
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import com.erfangholami.androidsolidservices.shared.result.SolidResultException
import com.erfangholami.androidsolidservices.shared.util.IriUtils
import com.erfangholami.androidsolidservices.shared.util.PlatformLog
import com.erfangholami.androidsolidservices.shared.vocab.AS
import kotlinx.coroutines.CancellationException

internal class InboxReader(
    private val rm: SolidResourceManager,
    private val discovery: InboxDiscovery,
    private val profile: ShareNotificationProfile,
) {

    private companion object {
        private const val INBOX_LOG_TAG = "InboxReader"
    }

    suspend fun listNotifications(webId: String): List<ShareNotification> {
        val items = listInboxItems(webId)
        val profileCache = HashMap<String, WebId?>()
        return items.mapNotNull { itemUri ->
            runCatching { parseAsNotification(webId, itemUri, profileCache) }
                .onFailure { t -> reportSkippedItem("listNotifications", itemUri, t) }
                .getOrNull()
        }
    }

    suspend fun listRequests(webId: String): List<ShareRequest> {
        val items = listInboxItems(webId)
        val profileCache = HashMap<String, WebId?>()
        return items.mapNotNull { itemUri ->
            runCatching { parseAsRequest(webId, itemUri, profileCache) }
                .onFailure { t -> reportSkippedItem("listRequests", itemUri, t) }
                .getOrNull()
        }
    }

    suspend fun parseInboxItem(webId: String, itemUri: String): InboxItem? {
        val profileCache = HashMap<String, WebId?>()
        val asNotification = runCatching { parseAsNotification(webId, itemUri, profileCache) }
            .onFailure { t ->
                PlatformLog.warning(
                    INBOX_LOG_TAG,
                    "parseInboxItem: notification parse failed for $itemUri; trying request shape.",
                    t,
                )
            }
            .getOrNull()
        if (asNotification != null) return InboxItem.Notification(asNotification)
        val asRequest = runCatching { parseAsRequest(webId, itemUri, profileCache) }
            .onFailure { t ->
                PlatformLog.warning(
                    INBOX_LOG_TAG,
                    "parseInboxItem: request parse failed for $itemUri; returning null.",
                    t,
                )
            }
            .getOrNull()
        if (asRequest != null) return InboxItem.Request(asRequest)
        return null
    }

    private suspend fun listInboxItems(webId: String): List<String> {
        val inboxUri = discovery.resolveOwnInbox(webId) ?: return emptyList()
        val container = when (
            val r = rm.read<SolidContainer>(webId, inboxUri)
        ) {
            is SolidResult.Success -> r.value
            is SolidResult.Failure -> when (r.error.code) {
                SolidErrorCode.UNAUTHORIZED ->
                    throw SharingException.InboxUnauthorized(inboxUri)

                SolidErrorCode.FORBIDDEN ->
                    throw SharingException.InboxForbidden(inboxUri)

                else -> return emptyList()
            }
        }
        return container.getContained().map { it.identifier }
    }

    private fun reportSkippedItem(
        operation: String,
        itemUri: String,
        failure: Throwable,
    ) {
        if (failure is CancellationException) throw failure
        if (failure is SolidResultException) {
            PlatformLog.info(
                INBOX_LOG_TAG,
                "$operation: $itemUri is not a readable notification (${failure.message}); skipping.",
            )
            return
        }
        PlatformLog.warning(INBOX_LOG_TAG, "$operation: parse failed for $itemUri; skipping.", failure)
    }

    private suspend fun parseAsNotification(
        webId: String,
        itemUri: String,
        profileCache: MutableMap<String, WebId?>,
    ): ShareNotification? {
        val rdf = rm.read<ShareNotificationRDF>(webId, itemUri).getOrThrow()
        val rawType = rdf.activityType()
        val actor = rdf.actor() ?: return null
        val obj = rdf.activityObject() ?: return null

        val isOwnDecision = (rawType == AS.ACCEPT || rawType == AS.REJECT) &&
                IriUtils.sameIri(actor, webId)
        val type = when {
            isOwnDecision && rawType == AS.ACCEPT -> ShareNotificationType.DECISION_GRANTED
            isOwnDecision && rawType == AS.REJECT -> ShareNotificationType.DECISION_REJECTED
            rawType == AS.OFFER -> ShareNotificationType.OFFER
            rawType == AS.UPDATE -> ShareNotificationType.UPDATED
            rawType == AS.ACCEPT -> ShareNotificationType.ACCEPTED
            rawType == AS.UNDO -> ShareNotificationType.UNDO
            rawType == AS.REJECT -> ShareNotificationType.REJECT
            else -> return null
        }
        val mode = ShareMode.strongest(rdf.aclModes())
            ?: rdf.mode(profile.vocabulary)?.let { name ->
                ShareMode.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
            }

        val skipOwnershipGate = isOwnDecision || type == ShareNotificationType.REJECT
        if (!skipOwnershipGate &&
            !actorMatchesOwner(
                webId,
                claimedActor = actor,
                resourceUri = obj,
                profileCache = profileCache
            )
        ) {
            return null
        }

        return ShareNotification(
            notificationUri = itemUri,
            type = type,
            ownerWebId = actor,
            resourceUri = obj,
            mode = mode,
            summary = rdf.summary(),
            publishedAt = rdf.published(),
            targetWebId = rdf.target(),
            resourceType = rdf.objectType(),
            resourceName = rdf.objectName(),
        )
    }

    private suspend fun parseAsRequest(
        webId: String,
        itemUri: String,
        profileCache: MutableMap<String, WebId?>,
    ): ShareRequest? {
        val rdf = rm.read<ShareRequestRDF>(webId, itemUri).getOrThrow()
        if (rdf.requestSubject() == null) return null
        val actor = rdf.actor() ?: return null
        val obj = rdf.activityObject() ?: return null
        val mode = (
                ShareMode.strongest(rdf.aclModes())
                    ?: rdf.requestedMode(profile.vocabulary)?.let { name ->
                        ShareMode.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    }
                ) ?: return null

        if (!resourceBelongsToReader(
                webId,
                resourceUri = obj,
                profileCache = profileCache
            )
        ) return null

        return ShareRequest(
            requestUri = itemUri,
            requesterWebId = actor,
            resourceUri = obj,
            requestedMode = mode,
            summary = rdf.summary(),
            publishedAt = rdf.published(),
        )
    }

    private suspend fun actorMatchesOwner(
        readerWebId: String,
        claimedActor: String,
        resourceUri: String,
        profileCache: MutableMap<String, WebId?>,
    ): Boolean {
        val resource = addressOrNull(resourceUri, "actorMatchesOwner") ?: return false

        val ownerFromHeaders = runCatching {
            (rm.head(readerWebId, resource) as? SolidResult.Success)?.value?.ownerUri
        }.onFailure { t ->
            PlatformLog.warning(
                INBOX_LOG_TAG,
                "actorMatchesOwner: HEAD failed for $resource; trying declared-storage check.",
                t,
            )
        }.getOrNull()
        if (ownerFromHeaders != null) {
            return IriUtils.sameIri(ownerFromHeaders, claimedActor)
        }

        return resourceUnderOwnedStorage(
            readerWebId,
            ownerWebId = claimedActor,
            resource = resource,
            profileCache = profileCache,
        )
    }

    private suspend fun resourceBelongsToReader(
        readerWebId: String,
        resourceUri: String,
        profileCache: MutableMap<String, WebId?>,
    ): Boolean {
        val resource = addressOrNull(resourceUri, "resourceBelongsToReader") ?: return false

        if (resourceUnderOwnedStorage(
                readerWebId,
                ownerWebId = readerWebId,
                resource = resource,
                profileCache = profileCache,
            )
        ) {
            return true
        }

        val reader = addressOrNull(readerWebId, "resourceBelongsToReader") ?: return false
        return sameHost(Iri.parse(resource).host, Iri.parse(reader).host)
    }

    private suspend fun resourceUnderOwnedStorage(
        viaWebId: String,
        ownerWebId: String,
        resource: String,
        profileCache: MutableMap<String, WebId?>,
    ): Boolean {
        val owner = addressOrNull(ownerWebId, "resourceUnderOwnedStorage") ?: return false
        val profile = readProfileCached(viaWebId, ownerWebId, profileCache) ?: return false

        val canonicalResource = IriUtils.canonical(resource)
        return profile.getStorages().any { storage ->
            val root = addressOrNull(storage, "resourceUnderOwnedStorage")?.let(Iri::parse) ?: return@any false
            val container = IriUtils.canonical(IriUtils.toContainerIri("${root.origin}${root.path}"))
            canonicalResource.startsWith(container) &&
                    sameHost(Iri.parse(resource).host, root.host) &&
                    sameSite(Iri.parse(owner).host, root.host)
        }
    }

    private fun addressOrNull(uri: String, operation: String): String? = addressOf(uri)
        .onFailure { PlatformLog.warning(INBOX_LOG_TAG, "$operation: malformed address '$uri'.", it.cause) }
        .getOrNull()

    private fun sameHost(hostA: String?, hostB: String?): Boolean =
        !hostA.isNullOrBlank() && !hostB.isNullOrBlank() &&
                hostA.equals(hostB, ignoreCase = true)

    private suspend fun readProfileCached(
        viaWebId: String,
        webId: String,
        cache: MutableMap<String, WebId?>,
    ): WebId? {
        val key = IriUtils.canonical(webId)
        if (cache.containsKey(key)) return cache[key]
        val profile =
            (rm.readPublic<WebId>(webId) as? SolidResult.Success)?.value
                ?: runCatching {
                    rm.read<WebId>(viaWebId, webId).getOrThrow()
                }.onFailure { t ->
                    PlatformLog.warning(
                        INBOX_LOG_TAG,
                        "readProfileCached: could not read WebID profile $webId anonymously or " +
                                "authenticated; skipping storage check.",
                        t,
                    )
                }.getOrNull()
        cache[key] = profile
        return profile
    }

    private fun sameSite(hostA: String?, hostB: String?): Boolean {
        if (hostA.isNullOrBlank() || hostB.isNullOrBlank()) return false
        val a = hostA.lowercase()
        val b = hostB.lowercase()
        return a == b || registrableSuffix(a) == registrableSuffix(b)
    }

    private fun registrableSuffix(host: String): String {
        val labels = host.split('.').filter { it.isNotEmpty() }
        return if (labels.size <= 2) labels.joinToString(".") else labels.takeLast(2)
            .joinToString(".")
    }

    sealed class InboxItem {
        data class Notification(val value: ShareNotification) : InboxItem()
        data class Request(val value: ShareRequest) : InboxItem()
    }
}
