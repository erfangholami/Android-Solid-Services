package com.erfangholami.solidservices.sharing

import com.erfangholami.solidservices.core.resource.Resource
import com.erfangholami.solidservices.core.resource.ResourceClass
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.sharing.implementation.SharingManagerImplementation
import com.erfangholami.solidservices.sharing.model.CatalogEntry
import com.erfangholami.solidservices.testing.inMemoryPod
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** The catalog is public, thus "the entry is removed" must be true when the library says it. */
class CatalogTest {

    private val alice = "https://alice.pod/profile/card#me"
    private val bob = "https://bob.pod/profile/card#me"
    private val catalog = "https://alice.pod/solidshare/catalog.ttl"
    private val trip = CatalogEntry("https://alice.pod/trip.ttl", "Trip", "Photos from Crete", "https://alice.pod/trip.jpg")
    private val notes = CatalogEntry("https://alice.pod/notes.ttl", "Notes", null, null)

    private val pod = inMemoryPod(
        alice,
        privateTypeIndexUri = "https://alice.pod/settings/privateTypeIndex",
        publicTypeIndexUri = "https://alice.pod/settings/publicTypeIndex",
        storage = "https://alice.pod/",
    )
    private val sharing = SharingManagerImplementation.getInstance(pod)

    private suspend fun titles(): List<String> = sharing.getOwnerCatalog(bob, alice).getOrThrow().map { it.title }

    @Test
    fun `an entry is replaced and removed and the others stay`() = runBlocking<Unit> {
        sharing.publishCatalogEntry(alice, trip).getOrThrow()
        sharing.publishCatalogEntry(alice, notes).getOrThrow()
        assertEquals(setOf(trip, notes), sharing.getOwnerCatalog(bob, alice).getOrThrow().toSet())

        sharing.publishCatalogEntry(alice, trip.copy(title = "Trip 2026", description = null)).getOrThrow()
        assertEquals(setOf(trip.copy(title = "Trip 2026", description = null), notes), sharing.getOwnerCatalog(bob, alice).getOrThrow().toSet())

        sharing.removeCatalogEntry(alice, trip.resourceUri).getOrThrow()
        assertEquals(listOf("Notes"), titles())
    }

    @Test
    fun `an entry that the server did not remove is not reported as removed`() = runBlocking<Unit> {
        sharing.publishCatalogEntry(alice, trip).getOrThrow()

        for (error in listOf(SolidError.Network(), SolidError.fromHttp(503), SolidError.fromHttp(403))) {
            pod.failures[catalog] = error
            assertEquals(error.code, sharing.removeCatalogEntry(alice, trip.resourceUri).errorOrNull()?.code)
        }
    }

    @Test
    fun `an owner without a catalog has nothing to remove and nothing to show`() = runBlocking<Unit> {
        sharing.removeCatalogEntry(alice, trip.resourceUri).getOrThrow()
        assertEquals(emptyList(), titles())

        pod.failures[catalog] = SolidError.fromHttp(403)
        assertEquals(emptyList(), titles())

        pod.failures[catalog] = SolidError.Network()
        assertEquals(SolidErrorCode.NETWORK, sharing.getOwnerCatalog(bob, alice).errorOrNull()?.code)
    }

    @Test
    fun `the viewer needs no session of the owner`() = runBlocking<Unit> {
        sharing.publishCatalogEntry(alice, trip).getOrThrow()
        val devicesOfBob = object : SolidResourceManager by pod {
            override suspend fun <T : Resource> read(webId: String, resource: String, clazz: ResourceClass<T>): SolidResult<T> =
                if (webId == bob) pod.read(webId, resource, clazz) else SolidResult.Failure(SolidError.NotAuthenticated())
        }

        val entries = SharingManagerImplementation.getInstance(devicesOfBob).getOwnerCatalog(bob, alice).getOrThrow()

        assertEquals(listOf(trip), entries)
    }
}
