package com.erfangholami.solidservices.sharing.model.rdf

import com.erfangholami.solidservices.core.resource.SolidResourceTypes
import com.erfangholami.solidservices.testing.assertRdfType
import kotlin.test.Test

class SharingResourceTypesTest {

    @Test
    fun `each type of this module is in the table`() {
        SolidResourceTypes.registerSharing()

        assertRdfType<CatalogRDF>()
        assertRdfType<GivenSharesIndexRDF>()
        assertRdfType<ReceivedSharesIndexRDF>()
        assertRdfType<ShareNotificationRDF>()
        assertRdfType<ShareRequestRDF>()
    }
}
