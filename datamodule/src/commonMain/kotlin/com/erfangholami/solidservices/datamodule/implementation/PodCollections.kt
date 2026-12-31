package com.erfangholami.solidservices.datamodule.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.io.readBytes
import com.erfangholami.solidservices.core.resource.SolidNonRDFResource
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.getOrNullIfMissing
import com.erfangholami.solidservices.core.result.isFinalAnswer
import com.erfangholami.solidservices.core.result.solidCatching
import com.erfangholami.solidservices.core.util.IriUtils
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.resources.implementation.StorageDiscovery
import com.erfangholami.solidservices.resources.implementation.TypeIndexResolver
import com.erfangholami.solidservices.resources.implementation.pathInside
import com.erfangholami.solidservices.resources.read

/**
 * The machinery every data module needs to keep a collection of entities on a pod, written once.
 *
 * A data module differs from its siblings in its RDF, its layout names and its attachments —
 * never in how a container gets bootstrapped, how a binary is named, or how an entity is located
 * inside a container someone shared. Those live here so module #3 inherits them instead of
 * copying them, and so a fix lands in one place.
 */

/** An entity found inside a container, plus the document it was read from. */
@InternalSolidApi
public class ContainerEntity(
    public val documentUri: String,
    public val subjectUri: String,
    public val raw: SolidRDFResource?,
)

/**
 * Locates the single entity of [entityTypeIri] inside [containerUri] — the receiving half of
 * entity sharing, where all that is known is "someone granted me this container".
 *
 * Every hop is a followed link: the container's membership is listed, the conventional document
 * name is preferred when present, and otherwise each member is read until one carries the type.
 * [ContainerEntity.raw] is null when the conventional document was found, leaving the caller to
 * do its own typed read.
 */
@InternalSolidApi
public suspend fun findEntityInContainer(
    resourceManager: SolidResourceManager,
    ownerWebId: String,
    containerUri: String,
    entityTypeIri: String,
    conventionalDocumentName: String,
    subjectFragment: String,
): ContainerEntity {
    val container = containerUri.ensureTrailingSlash()
    val members = resourceManager.listContainer(ownerWebId, container).getOrThrow()

    members.firstOrNull { it.identifier.substringBefore('#').endsWith("/$conventionalDocumentName") }
        ?.let { conventional ->
            val documentUri = conventional.identifier.substringBefore('#')
            return ContainerEntity(documentUri, "$documentUri$subjectFragment", raw = null)
        }

    var unanswered: SolidError? = null
    members.forEach { member ->
        if (member.identifier.endsWith("/")) return@forEach
        val raw = resourceManager.read<SolidRDFResource>(ownerWebId, member.identifier).getOrElse { error ->
            if (!error.isFinalAnswer) unanswered = error
            return@forEach
        }
        val subject = raw.getAllQuads()
            .firstOrNull { it.predicate == RDF.TYPE && it.`object` == entityTypeIri }
            ?.subject
        if (subject != null) return ContainerEntity(member.identifier, subject, raw)
    }

    throw (unanswered ?: SolidError.fromHttp(404, "No $entityTypeIri entity found in $container")).asException()
}

/** The URIs registered as instances of [classIri] across both type indexes. */
internal suspend fun registeredInstances(
    resourceManager: SolidResourceManager,
    ownerWebId: String,
    classIri: String,
): List<String> = BOTH_INDEXES.flatMap { isPrivate -> TypeIndexResolver.instancesOf(resourceManager, ownerWebId, classIri, isPrivate) }

/**
 * The URIs that the private or the public type index has for [classIri], for a function that only reads.
 *
 * A type index that is missing or closed counts as empty, see [getOrNullIfMissing].
 */
@InternalSolidApi
public suspend fun readableInstances(
    resourceManager: SolidResourceManager,
    ownerWebId: String,
    classIri: String,
    isPrivate: Boolean,
): List<String> =
    solidCatching { TypeIndexResolver.instancesOf(resourceManager, ownerWebId, classIri, isPrivate) }.getOrNullIfMissing().orEmpty()

/**
 * The containers that a data module occupies: the container of each registered document, and the place
 * [rootSuffix] in each storage of the user, where the module puts a new collection.
 *
 * A type index that is missing or closed counts as empty. A failure that can pass, for example no
 * network, is thrown, because a host must not read it as "the module has no containers".
 */
@InternalSolidApi
public suspend fun moduleContainers(
    resourceManager: SolidResourceManager,
    ownerWebId: String,
    classIri: String,
    rootSuffix: String,
): List<String> {
    val registered = BOTH_INDEXES.flatMap { isPrivate -> readableInstances(resourceManager, ownerWebId, classIri, isPrivate) }
    val newCollections = StorageDiscovery.discoverAll(resourceManager, ownerWebId)
        .map { storage -> storage.ensureTrailingSlash() + rootSuffix }
    return (registered.map { containerOf(it) } + newCollections).distinct()
}

internal val BOTH_INDEXES: List<Boolean> = listOf(true, false)

/**
 * Stores a binary beside an entity as `{container}{role}{ext}` and returns its URI.
 *
 * The name carries the role, not the bytes' identity, so replacing an attachment overwrites in
 * place instead of accumulating orphans; the extension comes from the one shared table.
 */
@InternalSolidApi
public suspend fun putAttachment(
    resourceManager: SolidResourceManager,
    ownerWebId: String,
    container: String,
    role: String,
    contentType: String,
    body: ByteArray,
): String {
    val uri = "$container$role${extensionForContentType(contentType)}"
    putBinary(resourceManager, ownerWebId, uri, contentType, body)
    return uri
}

/**
 * Stores a binary at an exact URI, declared as a non-RDF source.
 *
 * Used when the URI is already decided — replacing an attachment that a pod already links to,
 * where re-deriving the name would move it and orphan the link.
 */
@InternalSolidApi
public suspend fun putBinary(
    resourceManager: SolidResourceManager,
    ownerWebId: String,
    uri: String,
    contentType: String,
    body: ByteArray,
) {
    resourceManager.putRaw(
        webId = ownerWebId,
        uri = uri,
        contentType = contentType,
        body = body,
        ifMatch = null,
        linkHeader = "<${LDP.NON_RDF_SOURCE}>; rel=\"type\"",
    ).getOrThrow()
}

/** A stored binary read back whole, with the content type the pod reports for it. */
@InternalSolidApi
public class PodAttachment(
    public val uri: String,
    public val contentType: String,
    public val bytes: ByteArray,
)

/** Reads an attachment's bytes, from this pod or any other the caller may read. */
@InternalSolidApi
public suspend fun readAttachment(
    resourceManager: SolidResourceManager,
    ownerWebId: String,
    uri: String,
): PodAttachment {
    val resource = resourceManager
        .read<SolidNonRDFResource>(ownerWebId, uri)
        .getOrThrow()
    return PodAttachment(uri, resource.getContentType(), resource.getEntity().use { it.readBytes() })
}

/**
 * Says whether [uri] is a part of the entity in [container], for example its photo, its artifact or its
 * index. The library changes and deletes only such a resource together with the entity.
 *
 * A document can name each address as a part, and other people or apps can write the document. An address
 * outside the container is not a part of the entity. An address with a `.` or `..` segment is never one,
 * because a server can read it as a place outside. A document with access rules is also never one.
 */
@InternalSolidApi
public fun isPartOfEntity(container: String, uri: String): Boolean =
    pathInside(container, uri) != null && !IriUtils.hasDotSegment(uri) && !IriUtils.isAccessRules(uri)

/**
 * Deletes [attachment] when it [is a part of the entity][isPartOfEntity] in [container]. The library leaves
 * each other resource as it is.
 */
@InternalSolidApi
public suspend fun deleteOwnAttachment(
    resourceManager: SolidResourceManager,
    ownerWebId: String,
    container: String,
    attachment: String,
) {
    if (isPartOfEntity(container, attachment)) deleteTolerant(resourceManager, ownerWebId, attachment)
}

/** Deletes [uri], treating "already gone" as success — deletion is idempotent by intent. */
@InternalSolidApi
public suspend fun deleteTolerant(
    resourceManager: SolidResourceManager,
    ownerWebId: String,
    uri: String,
) {
    when (val result = resourceManager.delete(ownerWebId, uri)) {
        is SolidResult.Success -> Unit
        is SolidResult.Failure ->
            if (result.error.code != SolidErrorCode.NOT_FOUND) result.getOrThrow()
    }
}

/** The storage to allocate in: the caller's choice, else the one the profile advertises. */
@InternalSolidApi
public suspend fun requireStorage(
    resourceManager: SolidResourceManager,
    ownerWebId: String,
    storage: String?,
): String = (storage ?: StorageDiscovery.discover(resourceManager, ownerWebId))?.ensureTrailingSlash()
    ?: error("Could not discover a storage for $ownerWebId")

/**
 * The file extension to give a stored binary of [contentType].
 *
 * One table for every module: a photo and a pass artifact are the same problem, and two tables
 * meant two answers for the same bytes. An unknown type keeps [fallback] — modules that name
 * their files after a known role pass `""`, those that cannot pass `.bin`.
 */
@InternalSolidApi
public fun extensionForContentType(contentType: String, fallback: String = ".bin"): String =
    when (contentType.lowercase().substringBefore(';').trim()) {
        "application/vnd.apple.pkpass" -> ".pkpass"
        "application/zip" -> ".zip"
        "application/json" -> ".json"
        "application/pdf" -> ".pdf"
        "image/jpeg", "image/jpg" -> ".jpg"
        "image/png" -> ".png"
        "image/webp" -> ".webp"
        "image/gif" -> ".gif"
        "text/plain" -> ".txt"
        else -> fallback
    }

internal fun String.ensureTrailingSlash(): String = if (endsWith("/")) this else "$this/"

/** The container a document lives in, i.e. everything up to and including its last slash. A fragment does not count. */
@InternalSolidApi
public fun containerOf(documentUri: String): String =
    documentUri.substringBefore('#').let { it.substring(0, it.lastIndexOf('/') + 1) }
