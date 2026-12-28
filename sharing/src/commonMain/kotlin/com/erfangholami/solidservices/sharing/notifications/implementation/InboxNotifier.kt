package com.erfangholami.solidservices.sharing.notifications.implementation

import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.http.HTTPAcceptType
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.isFinalAnswer
import com.erfangholami.solidservices.core.util.IriUtils
import com.erfangholami.solidservices.core.util.PlatformLog
import com.erfangholami.solidservices.core.vocab.ACL
import com.erfangholami.solidservices.core.vocab.AS
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.core.vocab.SAI
import com.erfangholami.solidservices.core.vocab.Schema
import com.erfangholami.solidservices.core.vocab.XSD
import com.erfangholami.solidservices.notifications.NotificationTransport
import com.erfangholami.solidservices.notifications.implementation.InboxDiscovery
import com.erfangholami.solidservices.sharing.notifications.ShareNotificationProfile
import kotlin.time.Clock
import kotlin.uuid.Uuid

private const val INBOX_NOTIFIER_LOG_TAG = "InboxNotifier"

internal class InboxNotifier(
    private val transport: NotificationTransport,
    private val discovery: InboxDiscovery,
    private val profile: ShareNotificationProfile,
) {

    suspend fun postOffer(
        ownerWebId: String,
        receiverWebId: String,
        resourceUri: String,
        mode: ShareMode,
        resourceType: String? = null,
        resourceName: String? = null,
    ): InboxPostResult = postFromSenderToReceiver(
        senderWebId = ownerWebId,
        receiverWebId = receiverWebId,
        slugPrefix = profile.slugs.offer,
        body = buildOfferTurtle(ownerWebId, receiverWebId, resourceUri, mode) +
                objectDescriptionTurtle(resourceUri, resourceType, resourceName),
    )

    suspend fun postUpdate(
        ownerWebId: String,
        receiverWebId: String,
        resourceUri: String,
        mode: ShareMode,
        resourceType: String? = null,
        resourceName: String? = null,
    ): InboxPostResult = postFromSenderToReceiver(
        senderWebId = ownerWebId,
        receiverWebId = receiverWebId,
        slugPrefix = profile.slugs.update,
        body = buildUpdateTurtle(ownerWebId, receiverWebId, resourceUri, mode) +
                objectDescriptionTurtle(resourceUri, resourceType, resourceName),
    )

    suspend fun postUndo(
        ownerWebId: String,
        receiverWebId: String,
        resourceUri: String,
        mode: ShareMode? = null,
    ): InboxPostResult = postFromSenderToReceiver(
        senderWebId = ownerWebId,
        receiverWebId = receiverWebId,
        slugPrefix = profile.slugs.undo,
        body = buildUndoTurtle(ownerWebId, receiverWebId, resourceUri, mode),
    )

    suspend fun postRequest(
        requesterWebId: String,
        ownerWebId: String,
        resourceUri: String,
        requestedMode: ShareMode,
        summary: String?,
    ): InboxPostResult = postFromSenderToReceiver(
        senderWebId = requesterWebId,
        receiverWebId = ownerWebId,
        slugPrefix = profile.slugs.request,
        body = buildRequestTurtle(requesterWebId, ownerWebId, resourceUri, requestedMode, summary),
    )

    suspend fun postReject(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        reason: String?,
    ): InboxPostResult = postFromSenderToReceiver(
        senderWebId = ownerWebId,
        receiverWebId = requesterWebId,
        slugPrefix = profile.slugs.reject,
        body = buildRejectTurtle(ownerWebId, requesterWebId, resourceUri, reason),
    )

    suspend fun postAccept(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        mode: ShareMode,
        requestUri: String?,
    ): InboxPostResult = postFromSenderToReceiver(
        senderWebId = ownerWebId,
        receiverWebId = requesterWebId,
        slugPrefix = profile.slugs.accept,
        body = buildAcceptTurtle(ownerWebId, requesterWebId, resourceUri, mode, requestUri),
    )

    suspend fun postDecisionGranted(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        mode: ShareMode,
        requestUri: String?,
    ): InboxPostResult = postFromSenderToReceiver(
        senderWebId = ownerWebId,
        receiverWebId = ownerWebId,
        slugPrefix = profile.slugs.decisionAccept,
        body = buildAcceptTurtle(ownerWebId, requesterWebId, resourceUri, mode, requestUri),
    )

    suspend fun postDecisionRejected(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        mode: ShareMode?,
        reason: String?,
    ): InboxPostResult = postFromSenderToReceiver(
        senderWebId = ownerWebId,
        receiverWebId = ownerWebId,
        slugPrefix = profile.slugs.decisionReject,
        body = buildRejectTurtle(ownerWebId, requesterWebId, resourceUri, reason, mode),
    )

    private suspend fun postFromSenderToReceiver(
        senderWebId: String,
        receiverWebId: String,
        slugPrefix: String,
        body: String,
    ): InboxPostResult {
        val advertised = discovery.resolveInboxOf(receiverWebId, senderWebId)
        val inbox = advertised
            ?: discovery.guessInboxOf(receiverWebId)
            ?: return InboxPostResult.NoInbox(receiverWebId)
        val slug = "$slugPrefix-${Uuid.random()}"
        return when (
            val r = transport.post(
                webId = senderWebId,
                inbox = inbox,
                contentType = HTTPAcceptType.TURTLE,
                body = body.encodeToByteArray(),
                slug = slug,
            )
        ) {
            is SolidResult.Success -> InboxPostResult.Success(r.value)

            is SolidResult.Failure -> {
                val error = r.error
                val status = error.httpStatus
                if (advertised == null && error.isFinalAnswer) {
                    PlatformLog.info(
                        INBOX_NOTIFIER_LOG_TAG,
                        "$receiverWebId advertises no inbox and the conventional $inbox did not " +
                                "accept the notification (${status ?: error.code}); reporting no inbox.",
                    )
                    return InboxPostResult.NoInbox(receiverWebId)
                }
                when {
                    error.code == SolidErrorCode.UNAUTHORIZED -> InboxPostResult.Unauthorized(inbox)
                    error.code == SolidErrorCode.FORBIDDEN -> InboxPostResult.Forbidden(inbox)
                    status != null -> InboxPostResult.HttpError(inbox, status)
                    else -> InboxPostResult.NetworkError(inbox, error.asException())
                }
            }
        }
    }

    private fun buildOfferTurtle(
        ownerWebId: String,
        receiverWebId: String,
        resourceUri: String,
        mode: ShareMode,
    ): String = buildString {
        appendLine("@prefix as:  <${AS.NAMESPACE}> .")
        appendLine("@prefix rdf: <${RDF.NAMESPACE}> .")
        appendLine("@prefix xsd: <${XSD.NAMESPACE}> .")
        appendLine()
        appendLine("<#offer>")
        appendLine("    rdf:type           <${AS.OFFER}> ;")
        appendLine("    <${AS.ACTOR}>      ${iri(ownerWebId)} ;")
        appendLine("    <${AS.OBJECT}>     ${iri(resourceUri)} ;")
        appendLine("    <${AS.TARGET}>     ${iri(receiverWebId)} ;")
        appendLine("    <${ACL.MODE}>      <${mode.toAclPredicate()}> ;")
        appendLine("    <${AS.PUBLISHED}>  \"${Clock.System.now()}\"^^xsd:dateTime .")
    }

    private fun buildUpdateTurtle(
        ownerWebId: String,
        receiverWebId: String,
        resourceUri: String,
        mode: ShareMode,
    ): String = buildString {
        appendLine("@prefix as:  <${AS.NAMESPACE}> .")
        appendLine("@prefix rdf: <${RDF.NAMESPACE}> .")
        appendLine("@prefix xsd: <${XSD.NAMESPACE}> .")
        appendLine()
        appendLine("<#update>")
        appendLine("    rdf:type           <${AS.UPDATE}> ;")
        appendLine("    <${AS.ACTOR}>      ${iri(ownerWebId)} ;")
        appendLine("    <${AS.OBJECT}>     ${iri(resourceUri)} ;")
        appendLine("    <${AS.TARGET}>     ${iri(receiverWebId)} ;")
        appendLine("    <${ACL.MODE}>      <${mode.toAclPredicate()}> ;")
        appendLine("    <${AS.PUBLISHED}>  \"${Clock.System.now()}\"^^xsd:dateTime .")
    }

    private fun buildUndoTurtle(
        ownerWebId: String,
        receiverWebId: String,
        resourceUri: String,
        mode: ShareMode?,
    ): String = buildString {
        appendLine("@prefix as:  <${AS.NAMESPACE}> .")
        appendLine("@prefix rdf: <${RDF.NAMESPACE}> .")
        appendLine("@prefix xsd: <${XSD.NAMESPACE}> .")
        appendLine()
        appendLine("<#undo>")
        appendLine("    rdf:type           <${AS.UNDO}> ;")
        appendLine("    <${AS.ACTOR}>      ${iri(ownerWebId)} ;")
        appendLine("    <${AS.OBJECT}>     ${iri(resourceUri)} ;")
        appendLine("    <${AS.TARGET}>     ${iri(receiverWebId)} ;")
        if (mode != null) {
            appendLine("    <${ACL.MODE}>      <${mode.toAclPredicate()}> ;")
        }
        appendLine("    <${AS.PUBLISHED}>  \"${Clock.System.now()}\"^^xsd:dateTime .")
    }

    private fun buildRequestTurtle(
        requesterWebId: String,
        ownerWebId: String,
        resourceUri: String,
        requestedMode: ShareMode,
        summary: String?,
    ): String = buildString {
        appendLine("@prefix as:  <${AS.NAMESPACE}> .")
        appendLine("@prefix rdf: <${RDF.NAMESPACE}> .")
        appendLine("@prefix xsd: <${XSD.NAMESPACE}> .")
        appendLine()
        appendLine("<#req>")
        appendLine("    rdf:type                <${SAI.ACCESS_REQUEST}> ;")
        appendLine("    <${AS.ACTOR}>           ${iri(requesterWebId)} ;")
        appendLine("    <${AS.OBJECT}>          ${iri(resourceUri)} ;")
        appendLine("    <${AS.TARGET}>          ${iri(ownerWebId)} ;")
        appendLine("    <${ACL.MODE}>           <${requestedMode.toAclPredicate()}> ;")
        if (summary != null) {
            appendLine("    <${AS.SUMMARY}>         ${escapeLiteral(summary)} ;")
        }
        appendLine("    <${AS.PUBLISHED}>       \"${Clock.System.now()}\"^^xsd:dateTime .")
    }

    private fun buildAcceptTurtle(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        mode: ShareMode,
        requestUri: String?,
    ): String = buildString {
        appendLine("@prefix as:  <${AS.NAMESPACE}> .")
        appendLine("@prefix rdf: <${RDF.NAMESPACE}> .")
        appendLine("@prefix xsd: <${XSD.NAMESPACE}> .")
        appendLine()
        appendLine("<#accept>")
        appendLine("    rdf:type           <${AS.ACCEPT}> ;")
        appendLine("    <${AS.ACTOR}>      ${iri(ownerWebId)} ;")
        appendLine("    <${AS.OBJECT}>     ${iri(resourceUri)} ;")
        appendLine("    <${AS.TARGET}>     ${iri(requesterWebId)} ;")
        appendLine("    <${ACL.MODE}>      <${mode.toAclPredicate()}> ;")
        if (requestUri != null) {
            appendLine("    <${AS.IN_REPLY_TO}> ${iri(requestUri)} ;")
        }
        appendLine("    <${AS.PUBLISHED}>  \"${Clock.System.now()}\"^^xsd:dateTime .")
    }

    private fun buildRejectTurtle(
        ownerWebId: String,
        requesterWebId: String,
        resourceUri: String,
        reason: String?,
        mode: ShareMode? = null,
    ): String = buildString {
        appendLine("@prefix as:  <${AS.NAMESPACE}> .")
        appendLine("@prefix rdf: <${RDF.NAMESPACE}> .")
        appendLine("@prefix xsd: <${XSD.NAMESPACE}> .")
        appendLine()
        appendLine("<#reject>")
        appendLine("    rdf:type           <${AS.REJECT}> ;")
        appendLine("    <${AS.ACTOR}>      ${iri(ownerWebId)} ;")
        appendLine("    <${AS.OBJECT}>     ${iri(resourceUri)} ;")
        appendLine("    <${AS.TARGET}>     ${iri(requesterWebId)} ;")
        if (mode != null) {
            appendLine("    <${ACL.MODE}>      <${mode.toAclPredicate()}> ;")
        }
        if (reason != null) {
            appendLine("    <${AS.SUMMARY}>    ${escapeLiteral(reason)} ;")
        }
        appendLine("    <${AS.PUBLISHED}>  \"${Clock.System.now()}\"^^xsd:dateTime .")
    }

    private fun objectDescriptionTurtle(
        resourceUri: String,
        resourceType: String?,
        resourceName: String?,
    ): String {
        if (resourceType == null && resourceName == null) return ""
        return buildString {
            appendLine()
            appendLine(iri(resourceUri))
            if (resourceType != null) {
                append("    rdf:type           ${iri(resourceType)} ")
                appendLine(if (resourceName != null) ";" else ".")
            }
            if (resourceName != null) {
                appendLine("    <${Schema.NAME}>  ${escapeLiteral(resourceName)} .")
            }
        }
    }

    private fun iri(address: String): String = "<${IriUtils.escapeIri(address)}>"

    private fun escapeLiteral(value: String): String {
        val escaped = value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
        return "\"$escaped\""
    }
}

internal sealed class InboxPostResult {
    data class Success(val locationUri: String?) : InboxPostResult()
    data class NoInbox(val targetWebId: String) : InboxPostResult()
    data class Unauthorized(val inboxUri: String) : InboxPostResult()
    data class Forbidden(val inboxUri: String) : InboxPostResult()
    data class HttpError(val inboxUri: String, val statusCode: Int) : InboxPostResult()
    data class NetworkError(val inboxUri: String, val cause: Throwable) : InboxPostResult()
}
