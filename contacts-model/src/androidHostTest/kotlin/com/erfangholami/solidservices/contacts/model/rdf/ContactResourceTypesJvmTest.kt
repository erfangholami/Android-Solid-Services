package com.erfangholami.solidservices.contacts.model.rdf

import com.erfangholami.solidservices.core.resource.SolidResourceTypes
import com.erfangholami.solidservices.testing.assertEachResourceTypeIsInTable
import org.junit.Test

class ContactResourceTypesJvmTest {

    @Test
    fun `each resource type of the module is in the table`() {
        SolidResourceTypes.registerContacts()

        assertEachResourceTypeIsInTable(ContactRDF::class)
    }
}
