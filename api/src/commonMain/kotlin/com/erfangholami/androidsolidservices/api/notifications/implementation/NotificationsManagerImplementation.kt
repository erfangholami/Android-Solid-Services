package com.erfangholami.androidsolidservices.api.notifications.implementation

import com.erfangholami.androidsolidservices.api.auth.SolidSession
import com.erfangholami.androidsolidservices.api.exceptions.SharingException
import com.erfangholami.androidsolidservices.api.notifications.NotificationsManager
import com.erfangholami.androidsolidservices.api.notifications.ShareNotificationProfile
import com.erfangholami.androidsolidservices.api.notifications.SolidShareNotificationProfile
import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import com.erfangholami.androidsolidservices.api.resource.read
import com.erfangholami.androidsolidservices.shared.concurrent.SingleInstance
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareMode
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareNotification
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareNotificationType
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareRequest
import com.erfangholami.androidsolidservices.shared.rdf.patch.N3Patch
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import com.erfangholami.androidsolidservices.shared.result.solidCatching
import com.erfangholami.androidsolidservices.shared.util.PlatformLog
import com.erfangholami.androidsolidservices.shared.util.encodeIri
import com.erfangholami.androidsolidservices.shared.util.getETag
import com.erfangholami.androidsolidservices.shared.vocab.LDP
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

        internal fun resetForTest() {
            shared.reset()
        }

        fun getInstance(
            session: SolidSession,
            profile: ShareNotificationProfile = SolidShareNotificationProfile,
        ): NotificationsManager =
            getInstance(SolidResourceManager.getInstance(session), profile)

        fun getInstance(
            resourceManager: SolidResourceManager,
            profile: ShareNotificationProfile = SolidShareNotificationProfile,
        ): NotificationsManager =
            shared.getOrCreate { NotificationsManagerImplementation(resourceManager, profile) }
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
            .filter { items ->
                items.any { it.type == ShareNotificationType.UNDO } && items.any { it.type == ShareNotificationType.OFFER }
            }
            .flatten()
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
        when (val r = rm.delete(webId, encodeIri(notificationUri))) {
            is SolidResult.Success -> r.value
            is SolidResult.Failure -> {
                val status = r.error.httpStatus
                if (status != null) {
                    throw SharingException.NotificationDelivery(notificationUri, status)
                }
                throw r.error.asException()
            }
        }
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
        when (this) {
            is InboxPostResult.Success -> Unit
            is InboxPostResult.NoInbox -> throw SharingException.NoInbox(targetWebId)
            is InboxPostResult.Unauthorized ->
                throw SharingException.InboxUnauthorized(inboxUri)

            is InboxPostResult.Forbidden ->
                throw SharingException.InboxForbidden(inboxUri)

            is InboxPostResult.HttpError ->
                throw SharingException.NotificationDelivery(inboxUri, statusCode)

            is InboxPostResult.NetworkError ->
                throw SharingException.NotificationDelivery(inboxUri, statusCode = null)
        }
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
