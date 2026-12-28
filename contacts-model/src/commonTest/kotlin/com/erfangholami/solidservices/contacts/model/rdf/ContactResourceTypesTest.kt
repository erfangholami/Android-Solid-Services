package com.erfangholami.solidservices.contacts.model.rdf

import com.erfangholami.solidservices.core.resource.SolidResourceTypes
import com.erfangholami.solidservices.testing.assertRdfType
import kotlin.test.Test

class ContactResourceTypesTest {

    @Test
    fun `each type of this module is in the table`() {
        SolidResourceTypes.registerContacts()

        assertRdfType<AddressBookRDF>()
        assertRdfType<ContactRDF>()
        assertRdfType<GroupRDF>()
        assertRdfType<GroupsIndexRDF>()
        assertRdfType<NameEmailIndexRDF>()
    }
}
