package com.erfangholami.androidsolidservices.api.sharing.implementation

import com.erfangholami.androidsolidservices.api.notifications.FakeSolidResourceManager
import com.erfangholami.androidsolidservices.api.sharing.SolidShareProfile
import com.erfangholami.androidsolidservices.shared.model.access.SolidACLResource
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import com.erfangholami.androidsolidservices.shared.model.resource.SolidContainer
import com.erfangholami.androidsolidservices.shared.model.resource.SolidMetadata
import com.erfangholami.androidsolidservices.shared.result.SolidError
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import com.erfangholami.androidsolidservices.shared.vocab.LDP
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class PodShareScannerTest {

    private val webId = "https://alice.pod/profile/card#me"
    private val containers = mutableMapOf<String, List<String>>()
    private val resourceManager = FakeSolidResourceManager(
        onHead = { SolidResult.Success(SolidMetadata.EMPTY.copy(aclUri = "$it.acl")) },
        onRead = { uri ->
            val members = containers[uri]
            when {
                uri.endsWith(".acl") -> SolidResult.Success(SolidACLResource(uri, emptyList(), null))
                members != null -> SolidResult.Success(SolidContainer(uri, members.map { RdfQuad(uri, LDP.CONTAINS, it) }))
                else -> SolidResult.Failure(SolidError.NotFound())
            }
        },
    )

    @BeforeTest
    fun setUp() = SharingManagerHelper.resetForTest()

    @AfterTest
    fun tearDown() = SharingManagerHelper.resetForTest()

    private fun scan(root: String) = runBlocking {
        val helper = SharingManagerHelper.getInstance(resourceManager, SolidShareProfile)
        withTimeout(10.seconds) { PodShareScanner(resourceManager, helper, SolidShareProfile).scanPod(webId, root) }
    }

    @Test
    fun `a scan goes through all containers`() {
        containers["https://alice.pod/"] = listOf("https://alice.pod/a.txt", "https://alice.pod/b/")
        containers["https://alice.pod/b/"] = listOf("https://alice.pod/b/c.txt")

        val scan = scan("https://alice.pod/")

        assertTrue(scan.complete)
        assertEquals(
            setOf("https://alice.pod/", "https://alice.pod/a.txt", "https://alice.pod/b/", "https://alice.pod/b/c.txt"),
            scan.observedResources,
        )
    }

    @Test
    fun `a scan stays inside the pod and comes to an end`() {
        containers["https://alice.pod/"] = listOf("https://alice.pod/a.txt", "https://alice.pod/b/", "https://bob.pod/")
        containers["https://alice.pod/b/"] = listOf("https://alice.pod/b/", "https://alice.pod/")
        containers["https://bob.pod/"] = listOf("https://bob.pod/secret.txt")

        val scan = scan("https://alice.pod/")

        assertFalse(scan.complete, "a scan that did not follow each member is not complete")
        assertEquals(setOf("https://alice.pod/", "https://alice.pod/a.txt", "https://alice.pod/b/"), scan.observedResources)
    }
}
