package com.erfangholami.solidservices.contacts.model

import com.erfangholami.solidservices.contacts.model.rdf.AddressBookRDF
import com.erfangholami.solidservices.contacts.model.rdf.GroupsIndexRDF
import com.erfangholami.solidservices.contacts.model.rdf.NameEmailIndexRDF
import com.erfangholami.solidservices.core.parcel.CommonParcelable
import com.erfangholami.solidservices.core.parcel.CommonParcelize

@CommonParcelize
public data class AddressBook(
    val uri: String,
    var title: String,
    var contacts: List<Contact>,
    var groups: List<Group>,
) : CommonParcelable {
    public companion object {
        public fun createFromRdf(
            addressBookRdf: AddressBookRDF,
            nameEmailIndexRdf: NameEmailIndexRDF,
            groupsIndexRdf: GroupsIndexRDF
        ): AddressBook {
            return AddressBook(
                uri = addressBookRdf.getIdentifier(),
                title = addressBookRdf.getTitle().orEmpty(),
                contacts = nameEmailIndexRdf.getContacts(
                    addressBookRdf.getIdentifier()
                ),
                groups = groupsIndexRdf.getGroups(
                    addressBookRdf.getIdentifier()
                )
            )
        }
    }
}

@CommonParcelize
public data class AddressBookList(
    val publicAddressBookUris: List<String>,
    val privateAddressBookUris: List<String>,
) : CommonParcelable
