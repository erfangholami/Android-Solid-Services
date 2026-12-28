package com.erfangholami.solidservices.sharing.model.rdf

import com.erfangholami.solidservices.core.resource.SolidResourceTypes
import com.erfangholami.solidservices.testing.assertEachResourceTypeIsInTable
import org.junit.Test

class SharingResourceTypesJvmTest {

    @Test
    fun `each resource type of the module is in the table`() {
        SolidResourceTypes.registerSharing()

        assertEachResourceTypeIsInTable(CatalogRDF::class)
    }
}
