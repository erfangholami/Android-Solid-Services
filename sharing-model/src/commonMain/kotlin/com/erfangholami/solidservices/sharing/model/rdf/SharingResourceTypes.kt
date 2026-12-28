package com.erfangholami.solidservices.sharing.model.rdf

import com.erfangholami.solidservices.core.resource.SolidResourceTypes

/**
 * Adds the RDF types of the shares and their notifications to the table of resource types.
 *
 * The sharing module calls this function on its own. An app on iOS calls it only when it reads one of these types
 * with a resource manager and does not use the sharing module.
 */
public fun SolidResourceTypes.registerSharing() {
    registerRdf(GivenSharesIndexRDF::class, ::GivenSharesIndexRDF)
    registerRdf(ReceivedSharesIndexRDF::class, ::ReceivedSharesIndexRDF)
    registerRdf(CatalogRDF::class, ::CatalogRDF)
    registerRdf(ShareNotificationRDF::class, ::ShareNotificationRDF)
    registerRdf(ShareRequestRDF::class, ::ShareRequestRDF)
}
