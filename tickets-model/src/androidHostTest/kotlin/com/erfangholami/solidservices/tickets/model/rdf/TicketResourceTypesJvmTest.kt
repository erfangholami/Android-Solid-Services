package com.erfangholami.solidservices.tickets.model.rdf

import com.erfangholami.solidservices.core.resource.SolidResourceTypes
import com.erfangholami.solidservices.testing.assertEachResourceTypeIsInTable
import org.junit.Test

class TicketResourceTypesJvmTest {

    @Test
    fun `each resource type of the module is in the table`() {
        SolidResourceTypes.registerTickets()

        assertEachResourceTypeIsInTable(TicketRDF::class)
    }
}
