package com.erfangholami.solidservices.notifications

import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.http.SolidSession
import com.erfangholami.solidservices.notifications.implementation.NotificationTransportImplementation
import com.erfangholami.solidservices.resources.SolidResourceManager
import kotlinx.coroutines.flow.Flow

/**
 * Pure Linked Data Notifications transport — the protocol layer for delivering
 * and reading notifications through a Solid LDN inbox, with no knowledge of what
 * any notification *means*.
 *
 * This is the generic foundation other notification features build on: a sharing
 * "offer", a chat message, a comment, or a follow request are all just Activity
 * Streams 2.0 activities posted to and read from an inbox. Use this interface
 * directly to put notifications in your own domain. The module `sharing` has the
 * higher-level `NotificationsManager`, which puts the sharing semantics of Solid Share
 * on top of it.
 *
 * Pull-based: [list] enumerates an inbox on demand. Push delivery via the Solid
 * Notifications Protocol channels can later layer on top of this same transport.
 *
 * Obtain an instance via [NotificationTransport.getInstance].
 *
 * Spec anchors:
 *  - LDN: https://www.w3.org/TR/ldn/
 *  - Solid Notifications: https://solidproject.org/TR/notifications-protocol
 */
public interface NotificationTransport {

    public companion object {
        /**
         * Returns a transport that works in the name of the signed-in user.
         *
         * @param session The session of the user, usually the `Authenticator` of the app.
         */
        public fun getInstance(session: SolidSession): NotificationTransport =
            NotificationTransportImplementation.getInstance(session)

        /** Returns a transport backed by an existing [resourceManager]. */
        public fun getInstance(resourceManager: SolidResourceManager): NotificationTransport =
            NotificationTransportImplementation.getInstance(resourceManager)
    }

    /**
     * Resolves the LDN inbox advertised by [webId] — via `ldp:inbox` in the
     * WebID profile, a `Link: rel="…ldp#inbox"` HEAD header, or an extended
     * profile document — returning its URI string, or `null` if the person
     * has none. The result is a failure when the profile does not answer.
     */
    public suspend fun discoverInbox(webId: String): SolidResult<String?>

    /**
     * POSTs an opaque notification [body] to [inbox] as [webId], optionally
     * tagging it with a [slug] hint for the server-allocated name. Returns the
     * created notification's `Location` URI when the server provides one.
     */
    public suspend fun post(
        webId: String,
        inbox: String,
        contentType: String,
        body: ByteArray,
        slug: String? = null,
    ): SolidResult<String?>

    /**
     * Reads every item currently in [inbox] and decodes each into a generic
     * [RawNotification]. An item that the server refuses, or that is not RDF, is
     * skipped, so a single malformed notification never fails the whole listing.
     * The result is a failure when the connection breaks before the last item.
     */
    public suspend fun list(
        webId: String,
        inbox: String,
    ): SolidResult<List<RawNotification>>

    /** Reads and decodes a single notification by [notificationUri]. */
    public suspend fun read(
        webId: String,
        notificationUri: String,
    ): SolidResult<RawNotification>

    /** Deletes a single notification by [notificationUri]; `true` when confirmed. */
    public suspend fun delete(
        webId: String,
        notificationUri: String,
    ): SolidResult<Boolean>

    /**
     * Subscribes to real-time change notifications for [resourceUri] over a Solid
     * `WebSocketChannel2023` channel, returning a cold [Flow] of [RawNotification]s.
     *
     * Negotiation is done up front (this suspends until the channel is created): the resource's
     * storage description is read for a WebSocket subscription service, a channel is requested for
     * [resourceUri] as the topic, and the server's `notify:receiveFrom` WebSocket URL is opened.
     * Each frame the pod pushes is decoded like an inbox notification.
     *
     * The WebSocket lives only while the returned Flow is collected — cancelling the collection
     * closes the socket. **On Android, collect it only while a screen is active** (e.g. under
     * `repeatOnLifecycle(STARTED)`): a persistent socket doesn't survive Doze and drains battery,
     * so this complements — it does not replace — background inbox polling.
     *
     * Requires a transport built from a [SolidSession]. The result is a failure with the HTTP status
     * `501` when the pod advertises no WebSocket subscription service, or when the transport has no
     * session. Another error, for example no network, can pass: try again later.
     */
    public suspend fun subscribe(
        webId: String,
        resourceUri: String,
    ): SolidResult<Flow<RawNotification>>
}
