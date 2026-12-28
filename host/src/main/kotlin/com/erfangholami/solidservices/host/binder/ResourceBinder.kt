package com.erfangholami.solidservices.host.binder

import android.os.Bundle
import android.os.ParcelFileDescriptor
import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.resource.SolidNonRDFResource
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.util.IriUtils
import com.erfangholami.solidservices.host.HostSession
import com.erfangholami.solidservices.host.access.AccessCheck
import com.erfangholami.solidservices.host.access.AccessGuard
import com.erfangholami.solidservices.host.access.Requirement
import com.erfangholami.solidservices.host.access.VerbAccess
import com.erfangholami.solidservices.host.access.VerbTarget
import com.erfangholami.solidservices.host.dispatch.asJsonLd
import com.erfangholami.solidservices.host.dispatch.deliverError
import com.erfangholami.solidservices.host.dispatch.deliverResult
import com.erfangholami.solidservices.host.dispatch.dispatchAcknowledged
import com.erfangholami.solidservices.host.dispatch.dispatchAnswering
import com.erfangholami.solidservices.host.dispatch.dispatchBoolean
import com.erfangholami.solidservices.host.dispatch.dispatchParcelable
import com.erfangholami.solidservices.host.dispatch.dispatchParcelableList
import com.erfangholami.solidservices.host.dispatch.dispatchString
import com.erfangholami.solidservices.host.dispatch.handle
import com.erfangholami.solidservices.ipc.ExceptionsErrorCode
import com.erfangholami.solidservices.ipc.ISolidParcelableCallback
import com.erfangholami.solidservices.ipc.ISolidParcelableListCallback
import com.erfangholami.solidservices.ipc.ISolidResourceService
import com.erfangholami.solidservices.ipc.IpcEnvelope
import com.erfangholami.solidservices.resources.SolidResourceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/**
 * The `ISolidResourceService` binder: the full resource surface, each verb guarded on the
 * resource it names at the level [VerbAccess] gives it.
 *
 * The derived verbs `copy`, `move` and `rename` carry two requirements, one per end. The copy of a
 * container is a container, thus the check of its destination has a `/` at the end. The three public
 * reads carry none: they send no credentials and fetch what any app could fetch itself. Streaming never
 * parcels a body: a read pipes the bytes across, and a write spools them into [spoolDirectory] first
 * because the HTTP request may legitimately be re-sent.
 */
public class ResourceBinder(
    private val resourceManager: SolidResourceManager,
    private val session: HostSession,
    private val guard: AccessGuard,
    private val scope: CoroutineScope,
    private val spoolDirectory: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ISolidResourceService.Stub() {

    private fun read(webId: String, uri: String) = guard.gate(webId, VerbTarget.Resource(uri), VerbAccess.READ)

    private fun append(webId: String, uri: String) = guard.gate(webId, VerbTarget.Resource(uri), VerbAccess.APPEND)

    private fun write(webId: String, uri: String) = guard.gate(webId, VerbTarget.Resource(uri), VerbAccess.WRITE)

    override fun getWebId(webId: String, callback: ISolidParcelableCallback) {
        val gate = guard.gate(webId, VerbTarget.AnyEntry, VerbAccess.READ)
        scope.launch(dispatcher) {
            when (val check = gate()) {
                is AccessCheck.Denied -> callback.deliverError(check.code, check.message)
                AccessCheck.Allowed -> {
                    val document = session.profileDocument(webId)
                    if (document != null) {
                        callback.deliverResult(IpcEnvelope.of(document.asJsonLd()))
                    } else {
                        callback.deliverError(ExceptionsErrorCode.NULL_WEBID, "WebID is null.")
                    }
                }
            }
        }
    }

    override fun head(webId: String, resourceUrl: String, callback: ISolidParcelableCallback) {
        scope.dispatchParcelable(dispatcher, callback, read(webId, resourceUrl)) {
            resourceManager.head(webId, resourceUrl)
        }
    }

    override fun readContainer(webId: String, containerUrl: String, callback: ISolidParcelableCallback) {
        scope.dispatchParcelable(dispatcher, callback, read(webId, containerUrl)) {
            resourceManager.read(webId, containerUrl, SolidContainer::class.java).map { it.asJsonLd() }
        }
    }

    override fun create(webId: String, resource: SolidNonRDFResource, callback: ISolidParcelableCallback) {
        scope.dispatchAnswering(dispatcher, callback, resource, write(webId, resource.getIdentifier())) {
            resourceManager.create(webId, resource)
        }
    }

    override fun createRdf(webId: String, resource: SolidRDFResource, callback: ISolidParcelableCallback) {
        scope.dispatchAnswering(dispatcher, callback, resource, write(webId, resource.getIdentifier())) {
            resourceManager.create(webId, resource)
        }
    }

    override fun read(webId: String, resourceUrl: String, callback: ISolidParcelableCallback) {
        scope.dispatchParcelable(dispatcher, callback, read(webId, resourceUrl)) {
            resourceManager.read(webId, resourceUrl, SolidNonRDFResource::class.java)
        }
    }

    override fun readRdf(webId: String, resourceUrl: String, callback: ISolidParcelableCallback) {
        scope.dispatchParcelable(dispatcher, callback, read(webId, resourceUrl)) {
            resourceManager.read(webId, resourceUrl, SolidRDFResource::class.java).map { it.asJsonLd() }
        }
    }

    override fun update(
        webId: String,
        resource: SolidNonRDFResource,
        ifMatch: String?,
        callback: ISolidParcelableCallback,
    ) {
        scope.dispatchAnswering(dispatcher, callback, resource, write(webId, resource.getIdentifier())) {
            resourceManager.update(webId, resource, ifMatch)
        }
    }

    override fun updateRdf(
        webId: String,
        resource: SolidRDFResource,
        ifMatch: String?,
        callback: ISolidParcelableCallback,
    ) {
        scope.dispatchAnswering(dispatcher, callback, resource, write(webId, resource.getIdentifier())) {
            resourceManager.update(webId, resource, ifMatch)
        }
    }

    override fun patch(webId: String, resourceUrl: String, patchBody: String, callback: ISolidParcelableCallback) {
        scope.dispatchAcknowledged(dispatcher, callback, write(webId, resourceUrl)) {
            resourceManager.patchRaw(webId, resourceUrl, patchBody)
        }
    }

    override fun delete(webId: String, resource: SolidNonRDFResource, callback: ISolidParcelableCallback) {
        scope.dispatchAnswering(dispatcher, callback, resource, write(webId, resource.getIdentifier())) {
            resourceManager.delete(webId, resource)
        }
    }

    override fun deleteRdf(webId: String, resource: SolidRDFResource, callback: ISolidParcelableCallback) {
        scope.dispatchAnswering(dispatcher, callback, resource, write(webId, resource.getIdentifier())) {
            resourceManager.delete(webId, resource)
        }
    }

    override fun deleteContainer(webId: String, containerUrl: String, callback: ISolidParcelableCallback) {
        scope.dispatchAcknowledged(dispatcher, callback, write(webId, containerUrl)) {
            resourceManager.delete(webId, containerUrl)
        }
    }

    override fun exists(webId: String, uri: String, callback: ISolidParcelableCallback) {
        scope.dispatchBoolean(dispatcher, callback, read(webId, uri)) {
            resourceManager.exists(webId, uri)
        }
    }

    override fun ensureContainer(webId: String, containerUri: String, callback: ISolidParcelableCallback) {
        scope.dispatchAcknowledged(dispatcher, callback, write(webId, containerUri)) {
            resourceManager.ensureContainer(webId, containerUri)
        }
    }

    override fun probeAccess(webId: String, uri: String, callback: ISolidParcelableCallback) {
        scope.dispatchParcelable(dispatcher, callback, read(webId, uri)) {
            resourceManager.probeAccess(webId, uri)
        }
    }

    override fun listContainer(
        webId: String,
        containerUri: String,
        enrichWithHead: Boolean,
        callback: ISolidParcelableListCallback,
    ) {
        scope.dispatchParcelableList(dispatcher, callback, read(webId, containerUri)) {
            resourceManager.listContainer(webId, containerUri, enrichWithHead)
        }
    }

    override fun copy(webId: String, sourceUri: String, destinationUri: String, callback: ISolidParcelableCallback) {
        val destination = sameKind(sourceUri, destinationUri)
        val gate = guard.gate(
            webId,
            Requirement(VerbTarget.Resource(sourceUri), VerbAccess.READ),
            Requirement(VerbTarget.Resource(destination), VerbAccess.WRITE),
        )
        scope.dispatchString(dispatcher, callback, gate) {
            resourceManager.copy(webId, sourceUri, destination)
        }
    }

    override fun move(webId: String, sourceUri: String, destinationUri: String, callback: ISolidParcelableCallback) {
        val destination = sameKind(sourceUri, destinationUri)
        val gate = guard.gate(
            webId,
            Requirement(VerbTarget.Resource(sourceUri), VerbAccess.WRITE),
            Requirement(VerbTarget.Resource(destination), VerbAccess.WRITE),
        )
        scope.dispatchString(dispatcher, callback, gate) {
            resourceManager.move(webId, sourceUri, destination)
        }
    }

    private fun sameKind(sourceUri: String, destinationUri: String): String =
        if (IriUtils.isContainer(sourceUri)) IriUtils.toContainerIri(destinationUri) else destinationUri

    override fun rename(webId: String, sourceUri: String, newName: String, callback: ISolidParcelableCallback) {
        val ends = listOfNotNull(sourceUri, IriUtils.sibling(sourceUri, newName))
        val gate = guard.gate(webId, *ends.map { Requirement(VerbTarget.Resource(it), VerbAccess.WRITE) }.toTypedArray())
        scope.dispatchString(dispatcher, callback, gate) {
            resourceManager.rename(webId, sourceUri, newName)
        }
    }

    override fun readPublicRdf(uri: String, callback: ISolidParcelableCallback) {
        scope.dispatchParcelable(dispatcher, callback) {
            resourceManager.readPublic(uri, SolidRDFResource::class.java).map { it.asJsonLd() }
        }
    }

    override fun readPublic(uri: String, callback: ISolidParcelableCallback) {
        scope.dispatchParcelable(dispatcher, callback) {
            resourceManager.readPublic(uri, SolidNonRDFResource::class.java)
        }
    }

    override fun headPublic(uri: String, callback: ISolidParcelableCallback) {
        scope.dispatchParcelable(dispatcher, callback) {
            resourceManager.headPublic(uri)
        }
    }

    override fun putRaw(
        webId: String,
        uri: String,
        contentType: String,
        body: ByteArray,
        ifMatch: String?,
        linkHeader: String?,
        callback: ISolidParcelableCallback,
    ) {
        scope.dispatchAcknowledged(dispatcher, callback, write(webId, uri)) {
            resourceManager.putRaw(webId, uri, contentType, body, ifMatch, linkHeader)
        }
    }

    override fun post(
        webId: String,
        uri: String,
        contentType: String,
        body: ByteArray,
        additionalHeaders: Bundle?,
        callback: ISolidParcelableCallback,
    ) {
        val headers = additionalHeaders
            ?.let { bundle -> bundle.keySet().associateWith { key -> bundle.getString(key).orEmpty() } }
            ?: emptyMap()
        scope.dispatchString(dispatcher, callback, append(webId, uri)) {
            resourceManager.post(webId, uri, contentType, body, headers)
        }
    }

    override fun createInContainer(
        webId: String,
        containerUri: String,
        resource: SolidNonRDFResource,
        callback: ISolidParcelableCallback,
    ) {
        scope.dispatchString(dispatcher, callback, append(webId, containerUri)) {
            resourceManager.createInContainer(webId, containerUri, resource)
        }
    }

    override fun createInContainerRdf(
        webId: String,
        containerUri: String,
        resource: SolidRDFResource,
        callback: ISolidParcelableCallback,
    ) {
        scope.dispatchString(dispatcher, callback, append(webId, containerUri)) {
            resourceManager.createInContainer(webId, containerUri, resource)
        }
    }

    override fun readStream(webId: String, uri: String, callback: ISolidParcelableCallback) {
        val gate = read(webId, uri)
        scope.launch(dispatcher) {
            when (val check = gate()) {
                is AccessCheck.Denied -> callback.deliverError(check.code, check.message)
                AccessCheck.Allowed -> pipeStream(webId, uri, callback)
            }
        }
    }

    private suspend fun pipeStream(webId: String, uri: String, callback: ISolidParcelableCallback) {
        when (val opened = resourceManager.readStream(webId, uri)) {
            is SolidResult.Failure -> opened.handle({}, callback::deliverError)

            is SolidResult.Success -> {
                val body = opened.value
                val pipe = ParcelFileDescriptor.createPipe()
                val readEnd = pipe[0]
                val writeEnd = pipe[1]

                readEnd.use {
                    callback.deliverResult(IpcEnvelope.ofStream(it, body.contentType, body.contentLength))
                }

                scope.launch(dispatcher) {
                    runCatching {
                        ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { sink ->
                            body.use { it.stream().copyTo(sink) }
                        }
                    }.onFailure { t ->
                        runCatching { writeEnd.closeWithError(t.message ?: "stream failed") }
                    }
                }
            }
        }
    }

    override fun writeStream(
        webId: String,
        uri: String,
        contentType: String,
        contentLength: Long,
        source: ParcelFileDescriptor,
        ifMatch: String?,
        callback: ISolidParcelableCallback,
    ) {
        val gate = write(webId, uri)
        scope.launch(dispatcher) {
            when (val check = gate()) {
                is AccessCheck.Denied -> {
                    runCatching { source.close() }
                    callback.deliverError(check.code, check.message)
                }

                AccessCheck.Allowed -> spoolAndUpload(webId, uri, contentType, contentLength, source, ifMatch, callback)
            }
        }
    }

    private suspend fun spoolAndUpload(
        webId: String,
        uri: String,
        contentType: String,
        contentLength: Long,
        source: ParcelFileDescriptor,
        ifMatch: String?,
        callback: ISolidParcelableCallback,
    ) {
        val spool = File.createTempFile("host-upload-", null, spoolDirectory)
        try {
            ParcelFileDescriptor.AutoCloseInputStream(source).use { incoming ->
                spool.outputStream().use { out -> incoming.copyTo(out) }
            }
            val length = if (contentLength >= 0) contentLength else spool.length()
            resourceManager.writeStream(
                webId = webId,
                uri = uri,
                contentType = contentType,
                contentLength = length,
                ifMatch = ifMatch,
                openSource = { spool.inputStream() },
            ).handle({ callback.deliverResult(IpcEnvelope.empty()) }, callback::deliverError)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            callback.deliverError(ExceptionsErrorCode.UNKNOWN, t.message ?: t.toString())
        } finally {
            spool.delete()
        }
    }
}
