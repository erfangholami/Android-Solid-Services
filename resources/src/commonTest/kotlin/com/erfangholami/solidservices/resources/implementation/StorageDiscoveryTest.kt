package com.erfangholami.solidservices.resources.implementation

import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.solidCatching
import com.erfangholami.solidservices.core.vocab.PIM
import com.erfangholami.solidservices.core.vocab.RDFS
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.testing.FakeSolidResourceManager
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StorageDiscoveryTest {

    private val webId = "https://alice.pod/profile/card#me"
    private val root = "https://alice.pod/"

    private fun profile(vararg quads: RdfQuad): WebId = WebId(webId, quads.toList())

    @Test
    fun `discovers storage from the pim storage triple`() {
        val profile = profile(RdfQuad(webId, PIM.STORAGE, root.toString(), null, null))
        val rm = FakeSolidResourceManager(onRead = { SolidResult.Success(profile) })

        assertEquals(root, runBlocking { StorageDiscovery.discover(rm, webId) })
    }

    @Test
    fun `discovers each storage that the profile names`() {
        val second = "https://alice.pod/second/"
        val profile = profile(RdfQuad(webId, PIM.STORAGE, root), RdfQuad(webId, PIM.STORAGE, second))
        val rm = FakeSolidResourceManager(onRead = { SolidResult.Success(profile) })

        assertEquals(listOf(root, second), runBlocking { StorageDiscovery.discoverAll(rm, webId) })
    }

    @Test
    fun `walks up to the container advertising pim Storage when the profile has no triple`() {
        val profile = profile()
        val rm = FakeSolidResourceManager(
            onRead = { SolidResult.Success(profile) },
            onHead = { uri ->
                SolidResult.Success(SolidMetadata.EMPTY.copy(isStorage = uri == root))
            },
        )

        assertEquals(root, runBlocking { StorageDiscovery.discover(rm, webId) })
    }

    @Test
    fun `returns null when neither the profile nor the hierarchy reveals a storage`() {
        val profile = profile()
        val rm = FakeSolidResourceManager(
            onRead = { SolidResult.Success(profile) },
            onHead = { SolidResult.Success(SolidMetadata.EMPTY) },
        )

        assertNull(runBlocking { StorageDiscovery.discover(rm, webId) })
    }

    @Test
    fun `a server that does not answer is not a user without a storage`() {
        val profile = profile()
        val noNetwork = FakeSolidResourceManager(onRead = { SolidResult.Failure(SolidError.Network()) })
        val busy = FakeSolidResourceManager(
            onRead = { SolidResult.Success(profile) },
            onHead = { uri -> if (uri == root) SolidResult.Failure(SolidError.fromHttp(503)) else SolidResult.Success(SolidMetadata.EMPTY) },
        )

        assertEquals(SolidErrorCode.NETWORK, failureOf(noNetwork))
        assertEquals(SolidErrorCode.SERVER_ERROR, failureOf(busy))
    }

    @Test
    fun `a closed container below the storage and a dead link do not stop the discovery`() {
        val dead = "https://gone.example/more"
        val profile = profile(RdfQuad(webId, RDFS.SEE_ALSO, dead))
        val rm = FakeSolidResourceManager(
            onRead = { uri -> if (uri == dead) SolidResult.Failure(SolidError.Network()) else SolidResult.Success(profile) },
            onHead = { uri ->
                if (uri == root) SolidResult.Success(SolidMetadata.EMPTY.copy(isStorage = true)) else SolidResult.Failure(SolidError.fromHttp(403))
            },
        )

        assertEquals(root, runBlocking { StorageDiscovery.discover(rm, webId) })
    }

    @Test
    fun `the storage of another person needs no session of this person`() {
        val bob = "https://bob.pod/profile/card#me"
        val named = FakeSolidResourceManager(onReadPublic = { SolidResult.Success(profile(RdfQuad(webId, PIM.STORAGE, "https://alice.pod"))) })
        val notNamed = FakeSolidResourceManager(
            onReadPublic = { SolidResult.Success(profile()) },
            onHead = { uri -> SolidResult.Success(SolidMetadata.EMPTY.copy(isStorage = uri == root)) },
        )
        val closed = FakeSolidResourceManager(
            onReadPublic = { SolidResult.Success(profile()) },
            onHead = { SolidResult.Failure(SolidError.fromHttp(403)) },
        )

        assertEquals(listOf(root, root, null), listOf(named, notNamed, closed).map { runBlocking { StorageDiscovery.discoverOf(it, webId, bob) } })
    }

    private fun failureOf(rm: FakeSolidResourceManager): SolidErrorCode? =
        runBlocking { solidCatching { StorageDiscovery.discover(rm, webId) } }.errorOrNull()?.code
}
