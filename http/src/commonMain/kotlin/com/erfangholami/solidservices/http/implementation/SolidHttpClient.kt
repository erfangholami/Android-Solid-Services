package com.erfangholami.solidservices.http.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.http.HTTPAcceptType
import com.erfangholami.solidservices.core.http.HTTPHeaderName
import com.erfangholami.solidservices.core.io.IOException
import com.erfangholami.solidservices.core.io.InputStream
import com.erfangholami.solidservices.core.io.readBytes
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.rdf.N3Patch
import com.erfangholami.solidservices.core.rdf.SolidRdf
import com.erfangholami.solidservices.core.resource.RDFResource
import com.erfangholami.solidservices.core.resource.Resource
import com.erfangholami.solidservices.core.resource.ResourceClass
import com.erfangholami.solidservices.core.resource.ResourceFactory
import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.resource.SolidResourceTypes
import com.erfangholami.solidservices.core.resource.type
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.telemetry.Telemetry
import com.erfangholami.solidservices.core.telemetry.TelemetryAttribute
import com.erfangholami.solidservices.core.util.IriUtils
import com.erfangholami.solidservices.core.util.PlatformLog
import com.erfangholami.solidservices.core.util.decodeEscapesOrNull
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.http.SolidSession
import com.erfangholami.solidservices.http.StreamingResource
import com.erfangholami.solidservices.rdf.Iri
import com.erfangholami.solidservices.rdf.RdfDocumentSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

/**
 * The HTTP verbs of the Solid protocol, with authentication, redirects, a cache for reads, and the
 * reader for resources.
 *
 * A verb takes an address with or without escapes. It throws nothing except the cancellation of its
 * coroutine: each failure is a [SolidResult.Failure].
 */
@InternalSolidApi
public class SolidHttpClient(
    auth: SolidSession? = null,
    private val engine: HttpEngine = sharedHttpEngine,
) {
    private val exchange = HttpExchange(auth)

    private val cache = SolidResponseCache()

    private val documents = RdfDocumentLoader { uri, accept -> sendAnonymous("GET", uri, accept) }

    /** Calls [read] with the documents that an RDF text names, for example a context of JSON-LD. */
    public suspend fun <T> withDocuments(read: (RdfDocumentSource) -> T): T = documents.read(read)

    public suspend fun <T : Any> parse(response: SolidRawResponse, clazz: ResourceClass<T>): T =
        withDocuments { SolidResourceParser.parse(response, clazz, it) }

    public suspend fun <T : Resource> get(webId: String, uri: String, clazz: ResourceClass<T>): SolidResult<T> =
        at(uri) { address ->
            val accept = acceptFor(clazz)
            val response = readCached(webId, "GET", address, accept, ttlFor(address, clazz)) { conditions ->
                sendAuthenticated("GET", webId, address, accept = accept, headers = conditions)
            }
            if (response.isSuccessful()) SolidResult.Success(parse(response, clazz)) else response.failure()
        }

    public suspend fun <T : Resource> getPublic(uri: String, clazz: ResourceClass<T>): SolidResult<T> =
        at(uri) { address ->
            val accept = acceptFor(clazz)
            val principal = SolidResponseCache.PUBLIC_PRINCIPAL
            val response = readCached(principal, "GET", address, accept, ttlFor(address, clazz)) { conditions ->
                sendAnonymous("GET", address, accept, conditions)
            }
            if (response.isSuccessful()) SolidResult.Success(parse(response, clazz)) else response.failure()
        }

    public suspend fun head(webId: String, uri: String): SolidResult<SolidMetadata> = at(uri) { address ->
        val response = readCached(webId, "HEAD", address, accept = null, ttlFor(address)) { conditions ->
            sendAuthenticated("HEAD", webId, address, headers = conditions)
        }
        response.metadata()
    }

    public suspend fun headPublic(uri: String): SolidResult<SolidMetadata> = at(uri) { address ->
        val principal = SolidResponseCache.PUBLIC_PRINCIPAL
        val response = readCached(principal, "HEAD", address, accept = null, ttlFor(address)) { conditions ->
            sendAnonymous("HEAD", address, accept = null, conditions)
        }
        response.metadata()
    }

    public suspend fun <T : Resource> put(
        webId: String,
        resource: T,
        ifMatch: String? = null,
        ifUnmodifiedSince: String? = null,
        ifNoneMatchStar: Boolean = false,
    ): SolidResult<T> = at(resource.getIdentifier()) { address ->
        val conditions = when {
            ifMatch != null -> ifMatchHeader(ifMatch)
            ifUnmodifiedSince != null -> mapOf(HTTPHeaderName.IF_UNMODIFIED_SINCE to ifUnmodifiedSince)
            else -> emptyMap()
        }
        sendAuthenticated(
            method = "PUT",
            webId = webId,
            uri = address,
            contentType = resource.getContentType(),
            accept = resource.getContentType(),
            linkHeader = linkTypeOf(resource),
            body = resource.getEntity().readBytes(),
            headers = if (ifNoneMatchStar) conditions + (HTTPHeaderName.IF_NONE_MATCH to "*") else conditions,
        ).written(address) { resource }
    }

    public suspend fun putRaw(
        webId: String,
        uri: String,
        contentType: String,
        body: ByteArray,
        ifMatch: String? = null,
        linkHeader: String? = null,
    ): SolidResult<Unit> = at(uri) { address ->
        sendAuthenticated(
            method = "PUT",
            webId = webId,
            uri = address,
            contentType = contentType,
            accept = contentType,
            linkHeader = linkHeader,
            body = body,
            headers = ifMatchHeader(ifMatch),
        ).written(address) { }
    }

    public suspend fun patch(webId: String, uri: String, patch: N3Patch, ifMatch: String? = null): SolidResult<Unit> =
        at(uri) { address ->
            var response = sendPatch(webId, address, HTTPAcceptType.SPARQL_UPDATE, patch.toSparqlUpdate(), ifMatch)
            if (response.statusCode == HTTP_UNSUPPORTED_MEDIA_TYPE) {
                response = sendPatch(webId, address, HTTPAcceptType.N3, patch.toN3String(), ifMatch)
            }
            response.written(address) { }
        }

    public suspend fun patchRaw(webId: String, uri: String, n3Body: String, ifMatch: String? = null): SolidResult<Unit> =
        at(uri) { address ->
            var response = sendPatch(webId, address, HTTPAcceptType.N3, n3Body, ifMatch)
            if (response.statusCode == HTTP_UNSUPPORTED_MEDIA_TYPE) {
                N3PatchConverter.toSparqlUpdate(n3Body)?.let {
                    response = sendPatch(webId, address, HTTPAcceptType.SPARQL_UPDATE, it, ifMatch)
                }
            }
            response.written(address) { }
        }

    /** Returns the address that the server gave to the new resource, or `null` when it said none. */
    public suspend fun post(
        webId: String,
        uri: String,
        contentType: String,
        body: ByteArray,
        additionalHeaders: Map<String, String> = emptyMap(),
    ): SolidResult<String?> = at(uri) { address ->
        val response = sendAuthenticated(
            method = "POST",
            webId = webId,
            uri = address,
            contentType = contentType,
            body = body,
            headers = additionalHeaders,
        )
        response.written(address) { response.location() }
    }

    public suspend fun <T : Resource> postResource(
        webId: String,
        containerUri: String,
        resource: T,
    ): SolidResult<String?> = post(
        webId = webId,
        uri = containerUri,
        contentType = resource.getContentType(),
        body = resource.getEntity().readBytes(),
        additionalHeaders = buildMap {
            put(HTTPHeaderName.LINK, linkTypeOf(resource))
            addressOf(resource.getIdentifier()).getOrNull()?.let(::slugFrom)?.let { put("Slug", it) }
        },
    )

    public suspend fun delete(webId: String, uri: String, ifMatch: String? = null): SolidResult<Boolean> =
        at(uri) { address ->
            sendAuthenticated("DELETE", webId, address, headers = ifMatchHeader(ifMatch)).written(address) { true }
        }

    public suspend fun getStream(webId: String, uri: String): SolidResult<StreamingResource> = at(uri) { address ->
        var source = address
        val stream = exchange.authenticated(webId, "GET", address) { attempt ->
            source = attempt.uri
            engine.open(HttpRequest(attempt.method, attempt.uri, attempt.credentials.toList()))
        }
        if (stream.statusCode in SUCCESS) {
            val contentType = stream.headers[HTTPHeaderName.CONTENT_TYPE] ?: HTTPAcceptType.OCTET_STREAM
            SolidResult.Success(StreamingResource(source, contentType, stream.contentLength, stream.content, stream::close))
        } else {
            val detail = stream.use { withContext(Dispatchers.IO) { it.content.readExcerpt() } }
            SolidResult.Failure(SolidError.fromHttp(stream.statusCode, detail))
        }
    }

    public suspend fun putStream(
        webId: String,
        uri: String,
        contentType: String,
        contentLength: Long?,
        ifMatch: String?,
        onProgress: ((Long, Long?) -> Unit)?,
        openSource: () -> InputStream,
    ): SolidResult<Unit> = at(uri) { address ->
        val body = HttpBody.Stream(contentLength?.takeIf { it >= 0 }, onProgress, openSource)
        val headers = mapOf(HTTPHeaderName.CONTENT_TYPE to contentType) + ifMatchHeader(ifMatch)
        val response = exchange.authenticated(webId, "PUT", address) { attempt ->
            val isPut = attempt.method == "PUT"
            val all = attempt.credentials + if (isPut) headers else emptyMap()
            engine.execute(HttpRequest(attempt.method, attempt.uri, all.toList(), body.takeIf { isPut }))
        }
        response.written(address) { }
    }

    /**
     * Sends one HTTP request as it is: without credentials of its own and not along a redirect.
     *
     * @param uri the address, as [addressOf] writes it.
     */
    public suspend fun send(
        method: String,
        uri: String,
        contentType: String? = null,
        accept: String? = null,
        linkHeader: String? = null,
        body: ByteArray? = null,
        headers: Map<String, String> = emptyMap(),
    ): SolidRawResponse {
        if (debugTrace) PlatformLog.debug(TAG, "→ $method $uri")
        val content = body ?: if (method in METHODS_WITH_CONTENT) ByteArray(0) else null
        val request = HttpRequest(
            method = method,
            url = uri,
            headers = buildList {
                accept?.let { add(HTTPHeaderName.ACCEPT to it) }
                contentType?.let { add(HTTPHeaderName.CONTENT_TYPE to it) }
                linkHeader?.let { add(HTTPHeaderName.LINK to it) }
                addAll(headers.toList())
            },
            body = content?.let { HttpBody.Bytes(it) },
        )
        val span = Telemetry.startNetworkSpan(telemetryOrigin(uri), method)
        content?.let { span.setRequestPayloadSize(it.size.toLong()) }
        try {
            val response = engine.execute(request)
            span.setResponseCode(response.statusCode)
            span.setResponsePayloadSize(response.bodyBytes.size.toLong())
            span.setResponseContentType(response.headers[HTTPHeaderName.CONTENT_TYPE])
            if (debugTrace) {
                val excerpt = if (response.isSuccessful()) "" else " — ${response.body.take(BODY_EXCERPT)}"
                PlatformLog.debug(TAG, "← ${response.statusCode} $method $uri$excerpt")
            }
            return response
        } finally {
            span.stop()
        }
    }

    /**
     * Sends a request in the name of [webId], along redirects and with a second attempt after a `401`.
     *
     * @param uri the address, as [addressOf] writes it.
     */
    public suspend fun sendAuthenticated(
        method: String,
        webId: String,
        uri: String,
        contentType: String? = null,
        accept: String? = null,
        linkHeader: String? = null,
        body: ByteArray? = null,
        headers: Map<String, String> = emptyMap(),
    ): SolidRawResponse = exchange.authenticated(webId, method, uri) { attempt ->
        send(
            method = attempt.method,
            uri = attempt.uri,
            contentType = contentType,
            accept = accept,
            linkHeader = linkHeader,
            body = body.takeIf { attempt.method == method },
            headers = attempt.credentials + headers,
        )
    }

    private suspend fun sendAnonymous(
        method: String,
        uri: String,
        accept: String?,
        headers: Map<String, String> = emptyMap(),
    ): SolidRawResponse = exchange.anonymous(method, uri) { attempt ->
        send(attempt.method, attempt.uri, accept = accept, headers = headers)
    }

    private suspend fun sendPatch(
        webId: String,
        uri: String,
        contentType: String,
        body: String,
        ifMatch: String?,
    ): SolidRawResponse = sendAuthenticated(
        method = "PATCH",
        webId = webId,
        uri = uri,
        contentType = contentType,
        body = body.encodeToByteArray(),
        headers = ifMatchHeader(ifMatch),
    )

    private inline fun <T> at(uri: String, block: (address: String) -> SolidResult<T>): SolidResult<T> =
        when (val address = addressOf(uri)) {
            is SolidResult.Success -> try {
                block(address.value)
            } catch (e: Exception) {
                solidFailure(e)
            }

            is SolidResult.Failure -> address
        }

    private fun solidFailure(e: Exception): SolidResult.Failure {
        if (e is CancellationException) throw e
        val error = SolidError.fromThrowable(e)
        val type = e::class.simpleName.orEmpty()
        when {
            e is IOException -> Telemetry.log("solid.http failed: $type: ${e.message}")
            error is SolidError.NotAuthenticated -> Telemetry.log("solid.http refused: no authorized session")
            else -> Telemetry.recordException(
                e,
                TelemetryAttribute.OPERATION to "solid.http",
                TelemetryAttribute.ERROR_TYPE to type,
            )
        }
        return SolidResult.Failure(error)
    }

    private suspend fun readCached(
        principal: String,
        method: String,
        uri: String,
        accept: String?,
        ttlMillis: Long,
        fetch: suspend (conditionalHeaders: Map<String, String>) -> SolidRawResponse,
    ): SolidRawResponse {
        if (!cacheEnabled) return fetch(emptyMap())
        return cache.cachedRead(SolidResponseCache.Key(principal, method, uri, accept.orEmpty()), ttlMillis, uri, fetch)
    }

    private fun ttlFor(uri: String, clazz: ResourceClass<*>? = null): Long {
        val path = Iri.parse(uri).path
        val isStable = clazz?.type == WebId::class || path.endsWith(".acl") || path.endsWith(".acr")
        return if (isStable) TTL_STABLE_MS else TTL_DATA_MS
    }

    private inline fun <T> SolidRawResponse.written(uri: String, value: () -> T): SolidResult<T> {
        val changesTheCache = isSuccessful() || statusCode == HTTP_PRECONDITION_FAILED
        if (changesTheCache && cacheEnabled) cache.invalidateWithParent(uri)
        return if (isSuccessful()) SolidResult.Success(value()) else failure()
    }

    private fun SolidRawResponse.failure(): SolidResult.Failure =
        SolidResult.Failure(SolidError.fromHttp(statusCode, errorDetail()))

    private fun SolidRawResponse.metadata(): SolidResult<SolidMetadata> =
        if (isSuccessful()) SolidResult.Success(SolidMetadata.from(headers)) else failure()

    private fun SolidRawResponse.location(): String? =
        headers[HTTPHeaderName.LOCATION]?.let { addressOf(IriUtils.resolve(uri, it)).getOrNull() }

    private fun <T : Any> acceptFor(clazz: ResourceClass<T>): String =
        if (SolidResourceTypes.factoryFor(clazz) is ResourceFactory.Rdf) SolidRdf.formats.acceptHeader else HTTPAcceptType.ANY

    private fun linkTypeOf(resource: Resource): String {
        val type = when (resource) {
            is SolidContainer -> LDP.BASIC_CONTAINER
            is RDFResource -> LDP.RDF_SOURCE
            else -> LDP.NON_RDF_SOURCE
        }
        return "<$type>; rel=\"type\""
    }

    private fun ifMatchHeader(ifMatch: String?): Map<String, String> = when (ifMatch) {
        null -> emptyMap()
        "*" -> mapOf(HTTPHeaderName.IF_MATCH to "*")
        else -> mapOf(HTTPHeaderName.IF_MATCH to "\"$ifMatch\"")
    }

    private fun slugFrom(identifier: String): String? {
        val segment = Iri.parse(identifier).path.trimEnd('/').substringAfterLast('/').ifBlank { return null }
        return decodeEscapesOrNull(segment)?.takeIf { name -> name.all { it in PRINTABLE_ASCII } } ?: segment
    }

    private fun InputStream.readExcerpt(): String {
        val buffer = ByteArray(BODY_EXCERPT)
        var size = 0
        while (size < buffer.size) {
            val count = read(buffer, size, buffer.size - size)
            if (count == -1) break
            size += count
        }
        return buffer.decodeToString(0, size)
    }

    public companion object {
        private const val HTTP_UNSUPPORTED_MEDIA_TYPE = 415

        private const val HTTP_PRECONDITION_FAILED = 412

        private val SUCCESS = 200..299

        private val METHODS_WITH_CONTENT = setOf("POST", "PUT", "PATCH")

        private val PRINTABLE_ASCII = ' '..'~'

        private const val TTL_DATA_MS = 5_000L

        private const val TTL_STABLE_MS = 60_000L

        private const val TAG = "SolidHttp"

        private const val BODY_EXCERPT = 512

        /** Says whether a read can use an answer that the client already has. */
        @Volatile
        public var cacheEnabled: Boolean = true

        /** Says whether the client writes each request to the log of the platform. */
        @Volatile
        public var debugTrace: Boolean = false
    }
}
