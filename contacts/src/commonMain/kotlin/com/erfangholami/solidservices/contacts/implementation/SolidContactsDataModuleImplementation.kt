package com.erfangholami.solidservices.contacts.implementation

import com.erfangholami.solidservices.contacts.AddressBookStore
import com.erfangholami.solidservices.contacts.CONTACTS_DIRECTORY_SUFFIX
import com.erfangholami.solidservices.contacts.ContactStore
import com.erfangholami.solidservices.contacts.GroupStore
import com.erfangholami.solidservices.contacts.SolidContactsDataModule
import com.erfangholami.solidservices.core.concurrent.SingleInstance
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.solidCatching
import com.erfangholami.solidservices.core.vocab.VCARD
import com.erfangholami.solidservices.datamodule.implementation.moduleContainers
import com.erfangholami.solidservices.http.SolidSession
import com.erfangholami.solidservices.resources.SolidResourceManager

internal class SolidContactsDataModuleImplementation private constructor(
    resourceManager: SolidResourceManager,
) : SolidContactsDataModule {

    companion object {
        private val shared = SingleInstance<SolidContactsDataModule>()

        fun getInstance(session: SolidSession): SolidContactsDataModule =
            getInstance(SolidResourceManager.getInstance(session))

        fun getInstance(resourceManager: SolidResourceManager): SolidContactsDataModule =
            shared.getOrCreate(resourceManager) { SolidContactsDataModuleImplementation(resourceManager) }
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
