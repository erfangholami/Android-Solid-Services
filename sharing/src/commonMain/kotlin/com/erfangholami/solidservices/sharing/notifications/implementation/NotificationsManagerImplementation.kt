package com.erfangholami.solidservices.sharing.notifications.implementation

import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.concurrent.SingleInstance
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.rdf.N3Patch
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.solidCatching
import com.erfangholami.solidservices.core.util.PlatformLog
import com.erfangholami.solidservices.core.util.encodeIri
import com.erfangholami.solidservices.core.util.getETag
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.http.SolidSession
import com.erfangholami.solidservices.notifications.implementation.InboxDiscovery
import com.erfangholami.solidservices.notifications.implementation.NotificationTransportImplementation
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.resources.read
import com.erfangholami.solidservices.sharing.model.ShareNotification
import com.erfangholami.solidservices.sharing.model.ShareNotificationType
import com.erfangholami.solidservices.sharing.model.ShareRequest
import com.erfangholami.solidservices.sharing.notifications.NotificationsManager
import com.erfangholami.solidservices.sharing.notifications.ShareNotificationProfile
import com.erfangholami.solidservices.sharing.notifications.SolidShareNotificationProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlin.time.Instant

internal class NotificationsManagerImplementation internal constructor(
    private val rm: SolidResourceManager,
    profile: ShareNotificationProfile,
    private val provisioner: InboxProvisioner = InboxProvisioner(rm),
) : NotificationsManager {

    private val discovery = InboxDiscovery(rm)
    private val transport = NotificationTransportImplementation.create(rm, discovery)
    internal val inboxReader = InboxReader(rm, discovery, profile)
    internal val inboxNotifier = InboxNotifier(transport, discovery, profile)

    companion object {
        private const val NOTIFS_LOG_TAG = "NotificationsManager"

        private val shared = SingleInstance<NotificationsManager>()

        fun getInstance(
            session: SolidSession,
            profile: ShareNotificationProfile = SolidShareNotificationProfile,
        ): NotificationsManager =
            getInstance(SolidResourceManager.getInstance(session), profile)

        fun getInstance(
            resourceManager: SolidResourceManager,
            profile: ShareNotificationProfile = SolidShareNotificationProfile,
        ): NotificationsManager =
            shared.getOrCreate(resourceManager, profile) { NotificationsManagerImplementation(resourceManager, profile) }
    }

    override suspend fun listNotifications(
        webId: String,
    ): SolidResult<List<ShareNotification>> = wrap {
        inboxReader.listNotifications(webId)
    }

    override suspend fun listRequests(
        webId: String,
    ): SolidResult<List<ShareRequest>> = wrap {
        inboxReader.listRequests(webId)
    }

    override suspend fun compactInbox(
        webId: String,
        olderThanIso: String?,
    ): SolidResult<Int> = wrap {
        val notifications = inboxReader.listNotifications(webId)
        val requests = inboxReader.listRequests(webId)

        val revoked = notifications
            .groupBy { it.ownerWebId to it.resourceUri }.values
            .flatMap { takenBack(it) }
            .map { it.notificationUri }

        val cutoff = olderThanIso?.let { instantOrNull(it) }
        val old = if (cutoff == null) {
            emptyList()
        } else {
            notifications.filter { isBefore(it.publishedAt, cutoff) }.map { it.notificationUri } +
                requests.filter { isBefore(it.publishedAt, cutoff) }.map { it.requestUri }
        }

        (revoked + old).distinct().count { deleteItem(webId, it) }
    }

    private fun takenBack(items: List<ShareNotification>): List<ShareNotification> {
        val undos = items.filter { it.type == ShareNotificationType.UNDO }
        if (undos.isEmpty()) return emptyList()
        val lastUndo = undos.mapNotNull { undo -> undo.publishedAt?.let { instantOrNull(it) } }.maxOrNull()
        val ended = items.filter { it in undos || lastUndo == null || it.publishedAt == null || isBefore(it.publishedAt, lastUndo) }
        return if (ended.any { it.type == ShareNotificationType.OFFER }) ended else emptyList()
    }

    private fun isBefore(published: String?, cutoff: Instant): Boolean {
        val instant = published?.let { instantOrNull(it) } ?: return false
        return instant < cutoff
    }

    private fun instantOrNull(text: String): Instant? = Instant.parseOrNull(text).also {
        if (it == null) PlatformLog.warning(NOTIFS_LOG_TAG, "compactInbox: '$text' is not an instant; not used as a cutoff.")
    }

    private suspend fun deleteItem(webId: String, uri: String): Boolean =
        when (val r = rm.delete(webId, uri)) {
            is SolidResult.Success -> r.value

            is SolidResult.Failure -> {
                PlatformLog.warning(
                    NOTIFS_LOG_TAG,
                    "compactInbox: delete failed for $uri (${r.error.code}: ${r.error.message}).",
                    r.error.cause,
                )
                false
            }
        }

    override suspend fun deleteNotification(
        webId: String,
        notificationUri: String,
    ): SolidResult<Boolean> = wrap {
        rm.delete(webId, encodeIri(notificationUri)).getOrThrow()
    }

    override suspend fun ensureInbox(webId: String): SolidResult<String> = wrap {
        discovery.resolveOwnInboxDetailed(webId)?.let { existing ->
            ensurePublicAppend(webId, existing.uri)
            existing.advertisedIn?.let { ensureAdvertisementReadable(webId, it) }
            return@wrap existing.uri
        }

        val podRoot = provisioner.podRoot(webId)
        val inboxUri = "${podRoot}inbox/"
        provisioner.ensureContainer(webId, inboxUri)
        provisioner.grantPublicAppend(webId, inboxUri)
        advertiseInbox(webId, inboxUri)
            ?.takeIf { it.substringBefore('#') != webId.substringBefore('#') }
            ?.let { ensureAdvertisementReadable(webId, it) }
        inboxUri
    }

    private suspend fun ensureAdvertisementReadable(webId: String, docUri: String) {
        runCatching { provisioner.ensurePublicRead(webId, docUri) }
            .onSuccess { granted ->
                if (granted) {
                    PlatformLog.info(
                        NOTIFS_LOG_TAG,
                        "ensureInbox: made $docUri publicly readable so the ldp:inbox it " +
                                "advertises can be discovered by senders.",
                    )
                }
            }
            .onFailure { t ->
                PlatformLog.warning(
                    NOTIFS_LOG_TAG,
                    "ensureInbox: $docUri advertises the inbox but could not be made publicly " +
                            "readable; senders cannot discover it and will fall back to " +
                            "{storage}inbox/.",
                    t,
                )
            }
    }

    private suspend fun ensurePublicAppend(webId: String, inboxUri: String) {
        runCatching {
            provisioner.grantPublicAppend(webId, inboxUri)
        }.onFailure { t ->
            PlatformLog.warning(
                NOTIFS_LOG_TAG,
                "ensureInbox: existing inbox $inboxUri could not be granted public acl:Append; " +
                        "other users may be unable to deliver share notifications to this account.",
                t,
            )
        }
    }

    override suspend fun sendOffer(
        ownerWebId: String,
        receiverWebId: String,
        resourceUri: String,
        mode: ShareMode,
        resourceType: String?,
        resourceName: String?,
    ): SolidResult<Unit> = wrap {
        inboxNotifier.postOffer(
            ownerWebId, receiverWebId, encodeIri(resourceUri), mode,
            resourceType = resourceType, resourceName = resourceName,
        ).requireSuccess()
    }

    override suspend fun sendUndo(
        ownerWebId: String,
        receiverWebId: String,
        resourceUri: String,
    ): SolidResult<Unit> = wrap {
        inboxNotifier.postUndo(
            ownerWebId, receiverWebId, encodeIri(resourceUri),
        ).requireSuccess()
    }

    override suspend fun sendUpdate(
        ownerWebId: String,
        receiverWebId: String,
        resourceUri: String,
        mode: ShareMode,
        resourceType: String?,
        resourceName: String?,
    ): SolidResult<Unit> = wrap {
        inboxNotifier.postUpdate(
            ownerWebId, receiverWebId, encodeIri(resourceUri), mode,
            resourceType = resourceType, resourceName = resourceName,
        ).requireSuccess()
    }

    override suspend fun sendRequest(
        requesterWebId: String,
        ownerWebId: String,
        resourceUri: String,
        requestedMode: ShareMode,
        summary: String?,
    ): SolidResult<Unit> = wrap {
        inboxNotifier.postRequest(
            requesterWebId, ownerWebId, encodeIri(resourceUri), requestedMode, summary,
        ).requireSuccess()
    }

    override suspend fun sendReject(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        reason: String?,
    ): SolidResult<Unit> = wrap {
        inboxNotifier.postReject(
            ownerWebId, requesterWebId, encodeIri(resourceUri), reason,
        ).requireSuccess()
    }

    override suspend fun sendAccept(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        mode: ShareMode,
        requestUri: String?,
    ): SolidResult<Unit> = wrap {
        inboxNotifier.postAccept(
            ownerWebId, requesterWebId, encodeIri(resourceUri), mode, requestUri,
        ).requireSuccess()
    }

    override suspend fun recordDecisionGranted(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        mode: ShareMode,
        requestUri: String?,
    ): SolidResult<Unit> = wrap {
        inboxNotifier.postDecisionGranted(
            ownerWebId, requesterWebId, encodeIri(resourceUri), mode, requestUri,
        ).requireSuccess()
    }

    override suspend fun recordDecisionRejected(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        mode: ShareMode?,
        reason: String?,
    ): SolidResult<Unit> = wrap {
        inboxNotifier.postDecisionRejected(
            ownerWebId, requesterWebId, encodeIri(resourceUri), mode, reason,
        ).requireSuccess()
    }

    private fun InboxPostResult.requireSuccess() {
        val error = when (this) {
            is InboxPostResult.Success -> return
            is InboxPostResult.NoInbox -> SolidError.NoInbox(targetWebId)
            is InboxPostResult.Unauthorized -> SolidError.InboxUnauthorized(inboxUri)
            is InboxPostResult.Forbidden -> SolidError.InboxForbidden(inboxUri)
            is InboxPostResult.HttpError -> SolidError.NotificationDelivery(inboxUri, statusCode)
            is InboxPostResult.NetworkError -> SolidError.NotificationDelivery(inboxUri)
        }
        throw error.asException()
    }

    private suspend fun advertiseInbox(webId: String, inboxUri: String): String? {
        val profile = rm.read<WebId>(webId, webId).getOrThrow()
        val targets = (
                profile.getPrimaryTopicDocuments() +
                        profile.getRelatedResources() +
                        webId
                ).distinct()
        for (doc in targets) {
            val advertised = runCatching { patchInboxInto(webId, doc, inboxUri) }
                .onFailure { t ->
                    PlatformLog.warning(
                        NOTIFS_LOG_TAG,
                        "ensureInbox: could not advertise ldp:inbox in $doc; trying next profile document.",
                        t,
                    )
                }
                .getOrDefault(false)
            if (advertised) return doc
        }
        PlatformLog.warning(
            NOTIFS_LOG_TAG,
            "ensureInbox: inbox created at $inboxUri but no writable profile document accepted " +
                    "the ldp:inbox triple. Other apps reading only the bare WebID won't discover it.",
        )
        return null
    }

    private suspend fun patchInboxInto(webId: String, doc: String, inboxUri: String): Boolean {
        val existing = rm.read<WebId>(webId, doc).getOrThrow()
        if (existing.getInbox() != null) return true
        val patch = N3Patch.build { insert(webId, LDP.INBOX, inboxUri) }
        return rm.patch(webId, doc, patch, ifMatch = existing.getHeaders().getETag()) is
                SolidResult.Success
    }

    private suspend fun <T> wrap(block: suspend () -> T): SolidResult<T> =
        withContext(Dispatchers.IO) { solidCatching { block() } }
}
