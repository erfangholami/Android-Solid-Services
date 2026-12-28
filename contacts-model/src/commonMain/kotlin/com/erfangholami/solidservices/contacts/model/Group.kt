package com.erfangholami.solidservices.contacts.model

import com.erfangholami.solidservices.contacts.model.rdf.GroupRDF
import com.erfangholami.solidservices.core.parcel.CommonParcelable
import com.erfangholami.solidservices.core.parcel.CommonParcelize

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
