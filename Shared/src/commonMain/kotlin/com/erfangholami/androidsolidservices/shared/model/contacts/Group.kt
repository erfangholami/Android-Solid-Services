package com.erfangholami.androidsolidservices.shared.model.contacts

import com.erfangholami.androidsolidservices.shared.parcel.CommonParcelable
import com.erfangholami.androidsolidservices.shared.parcel.CommonParcelize
import com.erfangholami.androidsolidservices.shared.rdf.contacts.GroupRDF

@CommonParcelize
public data class Group(
    val uri: String,
    val name: String,
) : CommonParcelable

@CommonParcelize
public data class FullGroup(
    val uri: String,
    val name: String,
    val contacts: List<Contact>,
) : CommonParcelable {
    public companion object {
        public fun createFromRdf(groupRdf: GroupRDF): FullGroup {
            return FullGroup(
                uri = groupRdf.getIdentifier(),
                name = groupRdf.getTitle(),
                contacts = groupRdf.getContacts()
            )
        }
    }
}
