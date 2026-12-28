package com.erfangholami.solidservices.contacts

import com.erfangholami.solidservices.core.vocab.VCARD
import com.erfangholami.solidservices.testing.inMemoryPod
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** A host decides from these containers whether a resource belongs to the contacts. */
class ContactContainersTest {

    private val webId = "https://alice.pod/profile/card#me"

    @Test
    fun `the containers are those of each registered book and the one for a new book`() = runBlocking<Unit> {
        val pod = inMemoryPod(
            webId,
            privateTypeIndexUri = "https://alice.pod/settings/privateTypeIndex",
            publicTypeIndexUri = "https://alice.pod/settings/publicTypeIndex",
            storage = "https://alice.pod/",
            seedPrivateIndex = { addInstance(VCARD.ADDRESS_BOOK, "https://alice.pod/datamodule/contacts/b1/index.ttl#this") },
            seedPublicIndex = { addInstance(VCARD.ADDRESS_BOOK, "https://alice.pod/shared/friends/index.ttl#this") },
        )

        val containers = SolidContactsDataModule.getInstance(pod).rootContainers(webId).getOrThrow()

        assertEquals(
            listOf(
                "https://alice.pod/datamodule/contacts/b1/",
                "https://alice.pod/shared/friends/",
                "https://alice.pod/$CONTACTS_DIRECTORY_SUFFIX",
            ),
            containers,
        )
    }
}
