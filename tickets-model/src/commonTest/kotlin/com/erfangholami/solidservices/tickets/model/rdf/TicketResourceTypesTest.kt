package com.erfangholami.solidservices.tickets.model.rdf

import com.erfangholami.solidservices.core.resource.SolidResourceTypes
import com.erfangholami.solidservices.testing.assertRdfType
import kotlin.test.Test

class TicketResourceTypesTest {

    @Test
    fun `each type of this module is in the table`() {
        SolidResourceTypes.registerTickets()

        assertRdfType<TicketRDF>()
        assertRdfType<TicketsIndexRDF>()
    }
}
