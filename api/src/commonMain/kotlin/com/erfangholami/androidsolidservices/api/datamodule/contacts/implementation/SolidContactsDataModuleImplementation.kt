package com.erfangholami.androidsolidservices.api.datamodule.contacts.implementation

import com.erfangholami.androidsolidservices.api.auth.SolidSession
import com.erfangholami.androidsolidservices.api.datamodule.contacts.AddressBookStore
import com.erfangholami.androidsolidservices.api.datamodule.contacts.ContactStore
import com.erfangholami.androidsolidservices.api.datamodule.contacts.GroupStore
import com.erfangholami.androidsolidservices.api.datamodule.contacts.SolidContactsDataModule
import com.erfangholami.androidsolidservices.api.datamodule.core.moduleContainers
import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import com.erfangholami.androidsolidservices.shared.concurrent.SingleInstance
import com.erfangholami.androidsolidservices.shared.model.contacts.CONTACTS_DIRECTORY_SUFFIX
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import com.erfangholami.androidsolidservices.shared.result.solidCatching
import com.erfangholami.androidsolidservices.shared.vocab.VCARD

internal class SolidContactsDataModuleImplementation private constructor(
    resourceManager: SolidResourceManager,
) : SolidContactsDataModule {

    companion object {
        private val shared = SingleInstance<SolidContactsDataModule>()

        fun getInstance(session: SolidSession): SolidContactsDataModule =
            shared.getOrCreate { SolidContactsDataModuleImplementation(SolidResourceManager.getInstance(session)) }

        fun getInstance(resourceManager: SolidResourceManager): SolidContactsDataModule =
            shared.getOrCreate { SolidContactsDataModuleImplementation(resourceManager) }
    }

    private val pod = ContactsPodAccess(resourceManager)
    private val groupEngine = GroupEngine(pod)

    override val books: AddressBookStore = AddressBookEngine(pod)
    override val contacts: ContactStore = ContactEngine(pod, groupEngine)
    override val groups: GroupStore = groupEngine

    override suspend fun rootContainers(ownerWebId: String): SolidResult<List<String>> = solidCatching {
        moduleContainers(pod.solidResourceManager, ownerWebId, VCARD.ADDRESS_BOOK, CONTACTS_DIRECTORY_SUFFIX)
    }
}
