package com.erfangholami.solidservices.core.resource

import com.erfangholami.solidservices.testing.assertEachResourceTypeIsInTable
import org.junit.Test

class BuiltInResourceTypesTest {

    @Test
    fun `each resource type of the module is in the table`() {
        assertEachResourceTypeIsInTable(RDFResource::class)
    }
}
