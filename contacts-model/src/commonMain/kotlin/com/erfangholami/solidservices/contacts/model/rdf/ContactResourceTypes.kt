package com.erfangholami.solidservices.contacts.model.rdf

import com.erfangholami.solidservices.core.resource.SolidResourceTypes

/**
 * Adds the RDF types of the contacts to the table of resource types.
 *
 * The contacts data module calls this function on its own. An app on iOS calls it only when it reads one of these types
 * with a resource manager and does not use the contacts data module.
 */
public fun SolidResourceTypes.registerContacts() {
    registerRdf(AddressBookRDF::class, ::AddressBookRDF)
    registerRdf(NameEmailIndexRDF::class, ::NameEmailIndexRDF)
    registerRdf(GroupsIndexRDF::class, ::GroupsIndexRDF)
    registerRdf(ContactRDF::class, ::ContactRDF)
    registerRdf(GroupRDF::class, ::GroupRDF)
}
