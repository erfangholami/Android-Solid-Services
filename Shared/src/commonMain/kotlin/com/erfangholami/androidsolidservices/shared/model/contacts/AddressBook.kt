package com.erfangholami.androidsolidservices.shared.model.contacts

import com.erfangholami.androidsolidservices.shared.parcel.CommonParcelable
import com.erfangholami.androidsolidservices.shared.parcel.CommonParcelize
import com.erfangholami.androidsolidservices.shared.rdf.contacts.AddressBookRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.GroupsIndexRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.NameEmailIndexRDF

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
