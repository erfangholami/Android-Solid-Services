package com.erfangholami.solidservices.tickets

import com.erfangholami.solidservices.core.vocab.Schema
import com.erfangholami.solidservices.testing.inMemoryPod
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** A host decides from these containers whether a resource belongs to the tickets. */
class TicketContainersTest {

    private val webId = "https://alice.pod/profile/card#me"

    @Test
    fun `the containers are the one of the registered index and the one for a new index`() = runBlocking<Unit> {
        val pod = inMemoryPod(
            webId,
            privateTypeIndexUri = "https://alice.pod/settings/privateTypeIndex",
            publicTypeIndexUri = "https://alice.pod/settings/publicTypeIndex",
            storage = "https://alice.pod/",
            seedPrivateIndex = { addInstance(Schema.TICKET, "https://alice.pod/wallet/$TICKETS_INDEX_NAME") },
        )

        val containers = SolidTicketsDataModule.getInstance(pod).rootContainers(webId).getOrThrow()

        assertEquals(listOf("https://alice.pod/wallet/", "https://alice.pod/$TICKETS_DIRECTORY_SUFFIX"), containers)
    }
}
