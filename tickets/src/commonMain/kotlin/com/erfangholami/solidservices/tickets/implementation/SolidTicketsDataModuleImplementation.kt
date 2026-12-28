package com.erfangholami.solidservices.tickets.implementation

import com.erfangholami.solidservices.core.concurrent.SingleInstance
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.solidCatching
import com.erfangholami.solidservices.core.vocab.Schema
import com.erfangholami.solidservices.datamodule.implementation.moduleContainers
import com.erfangholami.solidservices.http.SolidSession
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.tickets.SolidTicketsDataModule
import com.erfangholami.solidservices.tickets.TICKETS_DIRECTORY_SUFFIX
import com.erfangholami.solidservices.tickets.TicketStore

internal class SolidTicketsDataModuleImplementation private constructor(
    resourceManager: SolidResourceManager,
) : SolidTicketsDataModule {

    companion object {
        private val shared = SingleInstance<SolidTicketsDataModule>()

        fun getInstance(session: SolidSession): SolidTicketsDataModule =
            getInstance(SolidResourceManager.getInstance(session))

        fun getInstance(resourceManager: SolidResourceManager): SolidTicketsDataModule =
            shared.getOrCreate(resourceManager) { SolidTicketsDataModuleImplementation(resourceManager) }
    }

    private val helper = SolidTicketsDataModuleHelper(resourceManager)

    override val tickets: TicketStore = TicketEngine(helper)

    override suspend fun rootContainers(ownerWebId: String): SolidResult<List<String>> = solidCatching {
        moduleContainers(helper.solidResourceManager, ownerWebId, Schema.TICKET, TICKETS_DIRECTORY_SUFFIX)
    }
}
