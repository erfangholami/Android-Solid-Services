package com.erfangholami.androidsolidservices.api.datamodule.tickets.implementation

import com.erfangholami.androidsolidservices.api.auth.SolidSession
import com.erfangholami.androidsolidservices.api.datamodule.core.moduleContainers
import com.erfangholami.androidsolidservices.api.datamodule.tickets.SolidTicketsDataModule
import com.erfangholami.androidsolidservices.api.datamodule.tickets.TicketStore
import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import com.erfangholami.androidsolidservices.shared.concurrent.SingleInstance
import com.erfangholami.androidsolidservices.shared.model.tickets.TICKETS_DIRECTORY_SUFFIX
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import com.erfangholami.androidsolidservices.shared.result.solidCatching
import com.erfangholami.androidsolidservices.shared.vocab.Schema

internal class SolidTicketsDataModuleImplementation private constructor(
    resourceManager: SolidResourceManager,
) : SolidTicketsDataModule {

    companion object {
        private val shared = SingleInstance<SolidTicketsDataModule>()

        fun getInstance(session: SolidSession): SolidTicketsDataModule =
            shared.getOrCreate { SolidTicketsDataModuleImplementation(SolidResourceManager.getInstance(session)) }

        fun getInstance(resourceManager: SolidResourceManager): SolidTicketsDataModule =
            shared.getOrCreate { SolidTicketsDataModuleImplementation(resourceManager) }
    }

    private val helper = SolidTicketsDataModuleHelper.getInstance(resourceManager)

    override val tickets: TicketStore = TicketEngine(helper)

    override suspend fun rootContainers(ownerWebId: String): SolidResult<List<String>> = solidCatching {
        moduleContainers(helper.solidResourceManager, ownerWebId, Schema.TICKET, TICKETS_DIRECTORY_SUFFIX)
    }
}
