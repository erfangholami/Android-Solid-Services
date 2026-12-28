package com.erfangholami.solidservices.sharing.notifications

import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.http.SolidSession
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.sharing.model.ShareNotification
import com.erfangholami.solidservices.sharing.model.ShareRequest
import com.erfangholami.solidservices.sharing.notifications.implementation.NotificationsManagerImplementation

/**
 * Single entry point for the LDN (Linked Data Notifications) inbox layer
 * used by the sharing feature.
 *
 * This layer is **pull-only**: callers refresh on demand
 * ([listNotifications] / [listRequests]) and either schedule a periodic
 * pull (e.g. WorkManager — Android's effective minimum is 15 minutes) or
 * pull when the user explicitly refreshes. Push delivery via the Solid
 * Notifications Protocol (https://solidproject.org/TR/notifications-protocol)
 * is not used here: sharing notifications are infrequent enough that a
 * periodic pull costs less battery and complexity than a persistent push
 * connection.
 *
 * Outgoing notifications go through this manager too:
 *  - [sendOffer] / [sendUpdate] / [sendUndo] — used internally by
 *    `SharingManager.createShare`, `updateShare`, and `revokeShare` so callers
 *    don't need to touch the notifier directly.
 *  - [sendRequest] / [sendReject] — request-to-share flow.
 */
public interface NotificationsManager {

    public companion object {
        /**
         * Returns the manager that all callers share.
         *
         * @param session The session of the signed-in user, usually the `Authenticator` of the app.
         * @param profile The vocabulary and the names of the notifications.
         */
        public fun getInstance(
            session: SolidSession,
            profile: ShareNotificationProfile = SolidShareNotificationProfile,
        ): NotificationsManager =
            NotificationsManagerImplementation.getInstance(session, profile)

        public fun getInstance(
            resourceManager: SolidResourceManager,
            profile: ShareNotificationProfile = SolidShareNotificationProfile,
        ): NotificationsManager =
            NotificationsManagerImplementation.getInstance(resourceManager, profile)
    }

    /**
     * Lists every `as:Offer` / `as:Update` / `as:Accept` / `as:Undo` / `as:Reject`
     * notification currently in [webId]'s LDN inbox.
     *
     * This function writes nothing. Give the result to
     * [SharingManager.syncReceivedShares][com.erfangholami.solidservices.sharing.SharingManager.syncReceivedShares]
     * to change the list of the received shares, and use [deleteNotification] to
     * remove a handled or dismissed item.
     *
     * An item that the library cannot read, or whose sender does not own the resource,
     * is left out. The list is empty when the user has no inbox. The result is a failure
     * when the pod does not answer.
     */
    public suspend fun listNotifications(
        webId: String,
    ): SolidResult<List<ShareNotification>>

    /**
     * Lists every `interop:AccessRequest` (or `solidshare:AccessRequest`, the older form)
     * currently in [webId]'s inbox — requests *from others* asking for access
     * to my resources.
     *
     * An item that the library cannot read, or that names a resource of another person, is
     * left out. The list is empty when the user has no inbox. The result is a failure when
     * the pod does not answer.
     */
    public suspend fun listRequests(
        webId: String,
    ): SolidResult<List<ShareRequest>>

    /**
     * Deletes the messages in the inbox of [webId] that have no more use:
     *
     *  - **A share that ended.** When the inbox has an `as:Undo` and an older `as:Offer` of the same
     *    sender for the same resource, both go away, together with the other messages about this share
     *    up to the `as:Undo`. An offer that came after the `as:Undo` stays: it is a new share.
     *  - **Old messages.** With [olderThanIso], an instant such as `2026-01-01T00:00:00Z`, each message
     *    with an older `as:published` goes away.
     *
     * Read the messages with [SharingManager.syncReceivedShares][com.erfangholami.solidservices.sharing.SharingManager.syncReceivedShares]
     * first: the list of the received shares changes only there.
     *
     * Messages of a type that this library does not know stay. A message without `as:published` never
     * goes away because of its age.
     *
     * Returns the number of the messages that were deleted.
     */
    public suspend fun compactInbox(
        webId: String,
        olderThanIso: String? = null,
    ): SolidResult<Int>

    /**
     * Deletes a single inbox item by URI. Used to dismiss a notification
     * (mark-as-read) or to clear a handled `AccessRequest` after accept/reject.
     * The pod ACLs and the local share indexes remain the source of truth, so
     * removing the inbox message loses only the message itself, not the access
     * relationship. Returns `true` when the server confirmed deletion.
     */
    public suspend fun deleteNotification(
        webId: String,
        notificationUri: String,
    ): SolidResult<Boolean>

    /**
     * Ensures [webId] has a discoverable, append-enabled LDN inbox so it can
     * send-to and receive share notifications across servers, and returns the
     * inbox URI.
     *
     * If an inbox is already advertised — in the WebID document, via a `HEAD`
     * `Link: rel="…ldp#inbox"`, or in an extended profile linked through
     * `rdfs:seeAlso` / `foaf:isPrimaryTopicOf` — that URI is returned after
     * (best-effort) re-asserting public `acl:Append` on it, so an inbox created
     * before this grant existed (or by another client) is still repaired.
     * Otherwise a `{podRoot}inbox/` container is created and advertised by
     * writing `ldp:inbox` into a writable profile document — preferring the
     * storage-side extended profile, since the Inrupt-managed WebID document
     * itself is not writable.
     *
     * An extended profile that carries the advertisement is made publicly
     * readable (best-effort, only when it is not already), because a link nobody
     * else can read advertises nothing: Inrupt's extended profile is private by
     * default, which left every PodSpaces inbox undiscoverable. The WebID
     * document itself is never touched. Senders that still find no inbox fall
     * back to posting to `{storage}inbox/`, the container this method provisions.
     *
     * The public grant is **write-only `acl:Append`** on every backend (WAC and
     * ACP alike): per Web Access Control, creating a member of a container
     * requires `acl:Append` (a subclass of `acl:Write`, not entailing
     * `acl:Read`), and Linked Data Notifications gates *writing* to the inbox,
     * not reading — so anyone may POST a notification but no one but the owner
     * can read the inbox. (The grant skips the sharing UI's implied `acl:Read`
     * via `AccessBackend.grant(includeImpliedModes = false)`.)
     * Specs: https://solidproject.org/TR/wac and https://www.w3.org/TR/ldn/
     *
     * Idempotent and best-effort: safe to call on every account activation.
     */
    public suspend fun ensureInbox(webId: String): SolidResult<String>

    /**
     * Posts an `as:Offer` to [receiverWebId]'s inbox. Used by
     * `SharingManager.createShare(notifyReceiver = true)`. Returns
     * `Success(Unit)` on 2xx, an error variant otherwise. Best-effort:
     * `SharingManager` ignores the result and the share succeeds regardless.
     *
     * [resourceType] / [resourceName] announce a typed (entity) share: when
     * given, the notification body additionally describes its `as:object` with
     * `rdf:type` [resourceType] and `schema:name` [resourceName], so the
     * receiver can render "shared a ticket" instead of a bare resource. Both
     * `null` for plain resource shares.
     */
    public suspend fun sendOffer(
        ownerWebId: String,
        receiverWebId: String,
        resourceUri: String,
        mode: ShareMode,
        resourceType: String? = null,
        resourceName: String? = null,
    ): SolidResult<Unit>

    /**
     * Posts an `as:Undo` to [receiverWebId]'s inbox indicating that access
     * to [resourceUri] has been withdrawn. Note this deviates from strict
     * Activity Streams 2.0: `as:object` carries the resource URI rather
     * than the URI of the prior offer notification.
     */
    public suspend fun sendUndo(
        ownerWebId: String,
        receiverWebId: String,
        resourceUri: String,
    ): SolidResult<Unit>

    /**
     * Posts an `as:Update` to [receiverWebId]'s inbox indicating that the access
     * level [ownerWebId] grants them on [resourceUri] has changed to [mode]
     * (widened or narrowed). Used by `SharingManager.updateShare(notifyReceiver =
     * true)`. Distinct from [sendOffer] so the receiver sees "your access was
     * updated" rather than a fresh share. Surfaces on the receiver side as
     * [com.erfangholami.solidservices.sharing.model.ShareNotificationType.UPDATED]
     * and is treated like an `as:Offer` for received-share syncing. Best-effort.
     *
     * [resourceType] / [resourceName] behave as on [sendOffer].
     */
    public suspend fun sendUpdate(
        ownerWebId: String,
        receiverWebId: String,
        resourceUri: String,
        mode: ShareMode,
        resourceType: String? = null,
        resourceName: String? = null,
    ): SolidResult<Unit>

    /**
     * Posts a `solidshare:AccessRequest` to [ownerWebId]'s inbox asking
     * for [requestedMode] access on [resourceUri]. When [ownerWebId]
     * advertises no discoverable inbox but declares a `pim:storage`, the
     * request is posted to `{storage}inbox/` — the inbox [ensureInbox]
     * provisions — and a refusal there is reported as `NoInbox`, never as an
     * inbox that turned the request away. The owner sees it via
     * [listRequests] and may
     * [com.erfangholami.solidservices.sharing.SharingManager.acceptShareRequest]
     * or
     * [com.erfangholami.solidservices.sharing.SharingManager.rejectShareRequest].
     */
    public suspend fun sendRequest(
        requesterWebId: String,
        ownerWebId: String,
        resourceUri: String,
        requestedMode: ShareMode,
        summary: String? = null,
    ): SolidResult<Unit>

    /**
     * Posts an `as:Reject` to [requesterWebId]'s inbox declining their
     * AccessRequest on [resourceUri]. The optional [reason] is carried in
     * `as:summary`.
     */
    public suspend fun sendReject(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        reason: String? = null,
    ): SolidResult<Unit>

    /**
     * Posts an `as:Accept` to [requesterWebId]'s inbox confirming their
     * AccessRequest on [resourceUri] was granted [mode] access, linking back to
     * the originating request via `as:inReplyTo` ([requestUri]). Surfaces on the
     * requester side as
     * [com.erfangholami.solidservices.sharing.model.ShareNotificationType.ACCEPTED]
     * and is treated like an `as:Offer` for received-share syncing. Used by
     * `SharingManager.acceptShareRequest`; best-effort like the other sends.
     */
    public suspend fun sendAccept(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        mode: ShareMode,
        requestUri: String? = null,
    ): SolidResult<Unit>

    /**
     * Posts a read-only record into **[ownerWebId]'s own** inbox noting that
     * they granted [requesterWebId]'s AccessRequest on [resourceUri] with
     * [mode]. This is the owner-side counterpart of [sendAccept] (which notifies
     * the requester): a local memo so the owner's notifications screen can show
     * "you approved …" after the request is cleared. Surfaces back via
     * [listNotifications] as
     * [com.erfangholami.solidservices.sharing.model.ShareNotificationType.DECISION_GRANTED]
     * with no received-share side effect. Used by `SharingManager.acceptShareRequest`;
     * best-effort like the other sends.
     */
    public suspend fun recordDecisionGranted(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        mode: ShareMode,
        requestUri: String? = null,
    ): SolidResult<Unit>

    /**
     * Posts a read-only record into **[ownerWebId]'s own** inbox noting that
     * they declined [requesterWebId]'s AccessRequest on [resourceUri] (which had
     * asked for [mode]), with an optional [reason]. Owner-side counterpart of
     * [sendReject]. Surfaces back via [listNotifications] as
     * [com.erfangholami.solidservices.sharing.model.ShareNotificationType.DECISION_REJECTED].
     * Used by `SharingManager.rejectShareRequest`; best-effort.
     */
    public suspend fun recordDecisionRejected(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        mode: ShareMode? = null,
        reason: String? = null,
    ): SolidResult<Unit>
}
