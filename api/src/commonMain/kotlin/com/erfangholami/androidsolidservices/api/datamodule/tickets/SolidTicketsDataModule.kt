package com.erfangholami.androidsolidservices.api.datamodule.tickets

import com.erfangholami.androidsolidservices.api.auth.SolidSession
import com.erfangholami.androidsolidservices.api.datamodule.tickets.implementation.SolidTicketsDataModuleImplementation
import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import com.erfangholami.androidsolidservices.shared.result.SolidResult

/**
 * Wallet tickets (`schema:Ticket` resources) on a user's Solid pod.
 *
 * A facade over the pod's ticket storage, mirroring the contacts module: reach the operations
 * through the [tickets] store (`module.tickets.list()`, `.get(uri)`, `.create(…)`, …). Tickets
 * live as one RDF document each inside a tickets container (`{storage}tickets/` by default),
 * registered in the user's type index as a `solid:instanceContainer` for `schema:Ticket` so
 * other Solid apps can discover it; the container and registration are bootstrapped on first use.
 *
 * Obtain an instance via [SolidTicketsDataModule.getInstance].
 */
public interface SolidTicketsDataModule {

    public companion object {
        /**
         * Returns the application-scoped singleton [SolidTicketsDataModule]
         * built on the resource manager of [session], usually the `Authenticator` of the app.
         */
        public fun getInstance(session: SolidSession): SolidTicketsDataModule =
            SolidTicketsDataModuleImplementation.getInstance(session)

        /**
         * Returns the application-scoped singleton [SolidTicketsDataModule]
         * built on [resourceManager].
         */
        public fun getInstance(resourceManager: SolidResourceManager): SolidTicketsDataModule =
            SolidTicketsDataModuleImplementation.getInstance(resourceManager)
    }

    /** The user's wallet-ticket store. */
    public val tickets: TicketStore

    /**
     * The containers this module occupies on [ownerWebId]'s pod: one per registered ticket
     * index, plus the root a new collection is allocated in, for each storage of the user. A host
     * uses them to decide whether an address that a call names belongs to the module.
     *
     * A type index that is missing or closed counts as empty. When the pod does not answer, the
     * result is a failure.
     */
    public suspend fun rootContainers(ownerWebId: String): SolidResult<List<String>>
}
