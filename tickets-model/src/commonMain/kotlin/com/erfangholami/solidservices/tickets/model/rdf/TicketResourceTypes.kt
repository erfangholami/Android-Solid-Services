package com.erfangholami.solidservices.tickets.model.rdf

import com.erfangholami.solidservices.core.resource.SolidResourceTypes

/**
 * Adds the RDF types of the tickets to the table of resource types.
 *
 * The tickets data module calls this function on its own. An app on iOS calls it only when it reads one of these types
 * with a resource manager and does not use the tickets data module.
 */
public fun SolidResourceTypes.registerTickets() {
    registerRdf(TicketRDF::class, ::TicketRDF)
    registerRdf(TicketsIndexRDF::class, ::TicketsIndexRDF)
}
