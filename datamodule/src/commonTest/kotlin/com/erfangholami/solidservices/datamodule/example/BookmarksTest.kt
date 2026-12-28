package com.erfangholami.solidservices.datamodule.example

import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.testing.inMemoryPod
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Makes sure that the example of the documentation works. */
class BookmarksTest {

    private val webId = "https://alice.pod/profile/card#me"
    private val pod = inMemoryPod(
        webId,
        privateTypeIndexUri = "https://alice.pod/settings/privateTypeIndex",
        publicTypeIndexUri = "https://alice.pod/settings/publicTypeIndex",
        storage = "https://alice.pod/",
    )
    private val bookmarks = BookmarkStore(pod)

    @Test
    fun `a new bookmark has a container and a row in the index`() = runBlocking<Unit> {
        val created = bookmarks.add(webId, "Solid", "https://solidproject.org/").getOrThrow()

        assertTrue(Regex("https://alice.pod/datamodule/bookmarks/[^/]+/bookmark#this").matches(created.uri))
        assertEquals("Solid", created.title)
        assertEquals("https://solidproject.org/", created.address)
        assertEquals(listOf(created), bookmarks.list(webId).getOrThrow())
    }

    @Test
    fun `a delete keeps the other bookmarks`() = runBlocking<Unit> {
        val kept = bookmarks.add(webId, "Solid", "https://solidproject.org/").getOrThrow()
        val removed = bookmarks.add(webId, "Kotlin", "https://kotlinlang.org/").getOrThrow()

        bookmarks.delete(webId, removed.uri).getOrThrow()

        assertEquals(listOf(bookmarks.shareTarget(removed.uri)), pod.deletedUris)
        assertEquals(listOf(kept), bookmarks.list(webId).getOrThrow())
    }

    @Test
    fun `a receiver finds the bookmark in a shared container`() = runBlocking<Unit> {
        val created = bookmarks.add(webId, "Solid", "https://solidproject.org/").getOrThrow()
        val container = bookmarks.shareTarget(created.uri)
        pod.put(
            SolidContainer(
                container,
                listOf(
                    RdfQuad(container, RDF.TYPE, LDP.BASIC_CONTAINER),
                    RdfQuad(container, LDP.CONTAINS, created.uri.substringBefore('#')),
                ),
            ),
        )

        assertEquals(created, bookmarks.findInContainer(webId, container).getOrThrow())
    }
}
