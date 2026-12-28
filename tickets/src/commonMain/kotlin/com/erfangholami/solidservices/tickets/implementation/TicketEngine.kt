package com.erfangholami.solidservices.tickets.implementation

import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.solidCatching
import com.erfangholami.solidservices.tickets.TicketStore
import com.erfangholami.solidservices.tickets.model.NewTicket
import com.erfangholami.solidservices.tickets.model.NewTicketImages
import com.erfangholami.solidservices.tickets.model.Ticket
import com.erfangholami.solidservices.tickets.model.TicketArtifact
import com.erfangholami.solidservices.tickets.model.TicketList

internal class TicketEngine(
    private val helper: SolidTicketsDataModuleHelper,
) : TicketStore {

    override suspend fun list(ownerWebId: String): SolidResult<TicketList> = solidCatching {
        TicketList(helper.getTicketSummaries(ownerWebId))
    }

    override suspend fun get(ownerWebId: String, ticketUri: String): SolidResult<Ticket> = solidCatching {
        Ticket.createFromRdf(helper.getTicket(ownerWebId, ticketUri))
    }

    override suspend fun findInContainer(
        ownerWebId: String,
        containerUri: String,
    ): SolidResult<Ticket> = solidCatching {
        Ticket.createFromRdf(helper.findTicketInContainer(ownerWebId, containerUri))
    }

    override suspend fun create(
        ownerWebId: String,
        newTicket: NewTicket,
        storage: String?,
        artifact: ByteArray?,
        artifactContentType: String?,
        images: NewTicketImages?,
        isPrivate: Boolean,
        container: String?,
    ): SolidResult<Ticket> = solidCatching {
        val ticketRdf = helper.createTicket(
            ownerWebId,
            storage,
            newTicket,
            artifact,
            artifactContentType,
            images,
            isPrivate,
            container,
        )
        Ticket.createFromRdf(ticketRdf)
    }

    override suspend fun update(
        ownerWebId: String,
        ticketUri: String,
        updated: NewTicket,
    ): SolidResult<Ticket> = solidCatching {
        Ticket.createFromRdf(helper.updateTicket(ownerWebId, ticketUri, updated))
    }

    override suspend fun putArtifact(
        ownerWebId: String,
        ticketUri: String,
        artifact: ByteArray,
        artifactContentType: String,
        images: NewTicketImages?,
    ): SolidResult<Ticket> = solidCatching {
        Ticket.createFromRdf(
            helper.putTicketArtifact(
                ownerWebId,
                ticketUri,
                artifact,
                artifactContentType,
                images,
            ),
        )
    }

    override suspend fun delete(ownerWebId: String, ticketUri: String): SolidResult<Ticket> = solidCatching {
        Ticket.createFromRdf(helper.deleteTicket(ownerWebId, ticketUri))
    }

    override suspend fun getArtifact(
        ownerWebId: String,
        artifactUri: String,
    ): SolidResult<TicketArtifact> = solidCatching {
        helper.getTicketArtifact(ownerWebId, artifactUri)
    }
}
