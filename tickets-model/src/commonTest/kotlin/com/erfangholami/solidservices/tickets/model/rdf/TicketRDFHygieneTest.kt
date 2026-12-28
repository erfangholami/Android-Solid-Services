package com.erfangholami.solidservices.tickets.model.rdf

import com.erfangholami.solidservices.core.resource.RDFResource
import com.erfangholami.solidservices.core.util.toPlainString
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.core.vocab.Schema
import com.erfangholami.solidservices.core.vocab.XSD
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.tickets.model.NewTicket
import com.erfangholami.solidservices.tickets.model.TicketCategory
import com.erfangholami.solidservices.tickets.model.TicketEvent
import com.erfangholami.solidservices.tickets.model.TicketSeat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TicketRDFHygieneTest {

    private val ticketUri = "https://alice.pod/tickets/abc.ttl#this"

    private fun ticket(data: NewTicket): TicketRDF =
        TicketRDF(ticketUri).apply { setTicketData(data) }

    private fun quadsOf(ticket: TicketRDF): List<RdfQuad> {
        val json = ticket.getEntity().toPlainString()
        return RDFResource.parseJsonLd(json, ticketUri.substringBefore('#'))
    }

    @Test
    fun `a type that is not from this library stays on the ticket`() {
        val ticket = TicketRDF(
            ticketUri,
            quads = listOf(
                RdfQuad(ticketUri, RDF.TYPE, "https://schema.org/Event"),
                RdfQuad(ticketUri, Schema.NAME, "Show", datatype = XSD.STRING),
            ),
        )

        val types = ticket.findAllPropertiesForSubject(ticketUri, RDF.TYPE)

        assertTrue(types.contains(Schema.TICKET))
        assertTrue(types.contains("https://schema.org/Event"))
    }

    @Test
    fun `date-only validFrom is typed xsd date`() {
        val quad = quadsOf(ticket(NewTicket(title = "Show", validFrom = "2026-07-14")))
            .single { it.predicate == Schema.VALID_FROM }
        assertEquals(XSD.DATE, quad.datatype)
    }

    @Test
    fun `validThrough with a time keeps xsd dateTime`() {
        val quad = quadsOf(ticket(NewTicket(title = "Show", validThrough = "2026-07-14T23:59:00Z")))
            .single { it.predicate == Schema.VALID_THROUGH }
        assertEquals(XSD.DATE_TIME, quad.datatype)
    }

    @Test
    fun `date-only event start is typed xsd date after round trip`() {
        val data = NewTicket(
            title = "Show",
            category = TicketCategory.EVENT,
            event = TicketEvent(name = "Concert", startDate = "2026-07-14"),
        )
        val quad = quadsOf(ticket(data)).single { it.predicate == Schema.START_DATE }
        assertEquals(XSD.DATE, quad.datatype)
    }

    @Test
    fun `blank seat parts are dropped and produce no seat node`() {
        val data = NewTicket(
            title = "Show",
            seats = listOf(TicketSeat(seatNumber = "  ", seatRow = "", seatSection = null)),
        )
        val rdf = ticket(data)
        assertTrue(rdf.toNewTicket().seats.isEmpty(), "all-blank seat must not be persisted")
        assertEquals(
            0,
            quadsOf(rdf).count { it.predicate == Schema.TICKETED_SEAT },
            "no schema:ticketedSeat link should be written",
        )
    }

    @Test
    fun `a seat with one real part keeps only that part`() {
        val data = NewTicket(
            title = "Show",
            seats = listOf(TicketSeat(seatNumber = "27", seatRow = "   ", seatSection = "")),
        )
        val seat = ticket(data).toNewTicket().seats.single()
        assertEquals("27", seat.seatNumber)
        assertNull(seat.seatRow)
        assertNull(seat.seatSection)
    }
}
