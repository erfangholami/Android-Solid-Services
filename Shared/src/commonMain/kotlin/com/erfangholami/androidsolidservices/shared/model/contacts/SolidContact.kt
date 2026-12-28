package com.erfangholami.androidsolidservices.shared.model.contacts

import com.erfangholami.androidsolidservices.shared.parcel.CommonParcelable
import com.erfangholami.androidsolidservices.shared.parcel.CommonParcelize
import com.erfangholami.androidsolidservices.shared.rdf.contacts.ContactRDF

@CommonParcelize
public data class SolidContact(
    val uri: String,
    val etag: String? = null,
    val modified: Long? = null,
    val photoUri: String? = null,
    val data: ContactData,
) : CommonParcelable {

    public val fullName: String get() = data.fullName ?: data.effectiveFullName()

    public companion object {
        public fun createFromRdf(contactRdf: ContactRDF): SolidContact = SolidContact(
            uri = contactRdf.getIdentifier(),
            etag = contactRdf.getMetadata().etag,
            modified = contactRdf.getLastModified(),
            photoUri = contactRdf.getPhotoUrl(),
            data = contactRdf.toContactData(),
        )
    }
}

@CommonParcelize
public data class SolidContactList(
    val contacts: List<SolidContact>,
) : CommonParcelable

@CommonParcelize
public data class ContactMatch(
    val contact: SolidContact? = null,
    val addressBookUri: String? = null,
) : CommonParcelable {
    public fun exists(): Boolean = contact != null
}
