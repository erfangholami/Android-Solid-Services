package com.erfangholami.solidservices.datamodule.example

import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.resource.SolidResourceTypes
import com.erfangholami.solidservices.core.resource.resourceClass
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.solidCatching
import com.erfangholami.solidservices.core.vocab.DC
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.datamodule.DATA_MODULE_ROOT
import com.erfangholami.solidservices.datamodule.ShareableEntityStore
import com.erfangholami.solidservices.datamodule.implementation.CollectionSpec
import com.erfangholami.solidservices.datamodule.implementation.EntityCollection
import com.erfangholami.solidservices.datamodule.implementation.deleteTolerant
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.resources.read

// The page docs/project/adding-a-data-module.md shows the parts of this file.

// --8<-- [start:model]
data class Bookmark(val uri: String, val title: String, val address: String)
// --8<-- [end:model]

// --8<-- [start:entity]
class BookmarkRDF(
    identifier: String,
    contentType: String = "application/ld+json",
    quads: List<RdfQuad>? = null,
    headers: SolidHeaders? = null,
) : SolidRDFResource(identifier, contentType, quads, headers) {

    init {
        ensureType(getIdentifier(), TYPE)
    }

    fun set(title: String, address: String) {
        addQuadLiteral(getIdentifier(), DC.TITLE, title)
        addQuad(getIdentifier(), RECALLS, address)
    }

    fun toBookmark() = Bookmark(
        uri = getIdentifier(),
        title = findPropertyForSubject(getIdentifier(), DC.TITLE).orEmpty(),
        address = findPropertyForSubject(getIdentifier(), RECALLS).orEmpty(),
    )

    companion object {
        const val TYPE = "http://www.w3.org/2002/01/bookmark#Bookmark"
        const val RECALLS = "http://www.w3.org/2002/01/bookmark#recalls"
    }
}
// --8<-- [end:entity]

// --8<-- [start:index]
class BookmarksIndexRDF(
    identifier: String,
    contentType: String = "application/ld+json",
    quads: List<RdfQuad>? = null,
    headers: SolidHeaders? = null,
) : SolidRDFResource(identifier, contentType, quads, headers) {

    init {
        ensureType(getIdentifier(), "https://example.com/ns#BookmarksIndex")
    }

    fun list(): List<Bookmark> = quads
        .filter { it.predicate == RDF.TYPE && it.`object` == BookmarkRDF.TYPE }
        .map { row ->
            Bookmark(
                uri = row.subject,
                title = findPropertyForSubject(row.subject, DC.TITLE).orEmpty(),
                address = findPropertyForSubject(row.subject, BookmarkRDF.RECALLS).orEmpty(),
            )
        }

    fun put(bookmark: Bookmark) {
        addQuad(bookmark.uri, RDF.TYPE, BookmarkRDF.TYPE)
        addQuadLiteral(bookmark.uri, DC.TITLE, bookmark.title)
        addQuad(bookmark.uri, BookmarkRDF.RECALLS, bookmark.address)
    }

    fun remove(uri: String): Boolean = quads.removeAll { it.subject == uri }
}
// --8<-- [end:index]

// --8<-- [start:spec]
private val SPEC = CollectionSpec(
    registeredTypeIri = BookmarkRDF.TYPE,
    entityTypeIri = BookmarkRDF.TYPE,
    rootSuffix = "${DATA_MODULE_ROOT}bookmarks/",
    entityDocumentName = "bookmark",
    entityFragment = "#this",
    indexDocumentName = "index",
    indexCodec = resourceClass<BookmarksIndexRDF>(),
    newIndex = { BookmarksIndexRDF(it) },
)
// --8<-- [end:spec]

// --8<-- [start:store]
class BookmarkStore(private val resources: SolidResourceManager) : ShareableEntityStore<Bookmark> {

    private val collection = EntityCollection(resources, SPEC)

    init {
        SolidResourceTypes.registerRdf(BookmarkRDF::class, ::BookmarkRDF)
        SolidResourceTypes.registerRdf(BookmarksIndexRDF::class, ::BookmarksIndexRDF)
    }

    suspend fun list(webId: String): SolidResult<List<Bookmark>> = solidCatching {
        collection.readIndexes(webId).flatMap { it.list() }
    }

    suspend fun add(webId: String, title: String, address: String): SolidResult<Bookmark> = solidCatching {
        val index = collection.ensureIndex(webId, storage = null, isPrivate = true, container = null)
        val place = collection.allocateEntity(webId, index)
        val document = BookmarkRDF(place.subjectUri).apply { set(title, address) }
        val bookmark = resources.create(webId, document).getOrThrow().toBookmark()
        collection.updateIndex(webId, index) {
            it.put(bookmark)
            true
        }
        bookmark
    }

    suspend fun delete(webId: String, uri: String): SolidResult<Unit> = solidCatching {
        deleteTolerant(resources, webId, shareTarget(uri))
        val index = collection.indexFor(webId, uri)
        if (index != null) collection.updateIndex(webId, index) { it.remove(uri) }
    }

    // --8<-- [start:sharing]
    override val entityTypeIri = BookmarkRDF.TYPE

    override fun shareTarget(entityUri: String) = "${entityUri.substringBeforeLast('/')}/"

    override fun publicShareTarget(entity: Bookmark): String? = null

    override fun displayName(entity: Bookmark) = entity.title

    override suspend fun findInContainer(ownerWebId: String, containerUri: String) = solidCatching {
        val place = collection.findEntity(ownerWebId, containerUri)
        resources.read<BookmarkRDF>(ownerWebId, place.subjectUri).getOrThrow().toBookmark()
    }
    // --8<-- [end:sharing]
}
// --8<-- [end:store]
