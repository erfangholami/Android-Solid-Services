package com.erfangholami.solidservices.contacts.model.rdf

import com.erfangholami.solidservices.contacts.model.Contact
import com.erfangholami.solidservices.contacts.model.FullGroup
import com.erfangholami.solidservices.core.vocab.VCARD
import com.erfangholami.solidservices.core.vocab.XSD
import com.erfangholami.solidservices.rdf.RdfQuad
import kotlin.test.Test
import kotlin.test.assertEquals

class GroupRDFTest {

    private val group = "https://alice.pod/contacts/Group/friends.ttl"
    private val bob = "https://alice.pod/contacts/Person/bob/index.ttl#this"
    private val carol = "https://carol.pod/profile/card#me"

    @Test
    fun `a group and a member without a name can be read`() {
        val document = GroupRDF(
            group,
            quads = listOf(
                RdfQuad(group, VCARD.HAS_MEMBER, bob),
                RdfQuad(bob, VCARD.FN, "Bob", XSD.STRING),
                RdfQuad(group, VCARD.HAS_MEMBER, carol),
            ),
        )

        assertEquals(FullGroup(group, "", listOf(Contact(bob, "Bob"), Contact(carol, ""))), FullGroup.createFromRdf(document))
    }
}
