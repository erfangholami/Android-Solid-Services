package com.erfangholami.solidservices.core.resource

import com.erfangholami.solidservices.core.access.SolidACLResource
import com.erfangholami.solidservices.core.access.SolidACR
import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.io.InputStream
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.typeindex.PrivateTypeIndex
import com.erfangholami.solidservices.core.typeindex.PublicTypeIndex
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.testing.assertFileType
import com.erfangholami.solidservices.testing.assertRdfType
import kotlin.test.Test

class SolidResourceTypesTest {

    private class Note(id: String, type: String, quads: List<RdfQuad>, headers: SolidHeaders) :
        SolidRDFResource(id, type, quads, headers)

    private class Photo(id: String, type: String, body: InputStream, headers: SolidHeaders) :
        SolidNonRDFResource(id, type, body, headers)

    @Test
    fun `each type of this module is in the table`() {
        assertRdfType<RDFResource>()
        assertRdfType<SolidRDFResource>()
        assertRdfType<SolidContainer>()
        assertRdfType<SolidStorage>()
        assertRdfType<WebId>()
        assertRdfType<PublicTypeIndex>()
        assertRdfType<PrivateTypeIndex>()
        assertRdfType<SolidACLResource>()
        assertRdfType<SolidACR>()
        assertFileType<NonRDFResource>()
        assertFileType<SolidNonRDFResource>()
    }

    @Test
    fun `an app can add a type of its own`() {
        SolidResourceTypes.registerRdf(Note::class, ::Note)
        SolidResourceTypes.registerFile(Photo::class, ::Photo)

        assertRdfType<Note>()
        assertFileType<Photo>()
    }

    @Test
    fun `an app cannot replace a type of the library`() {
        SolidResourceTypes.registerRdf(WebId::class) { _, _, _, _ -> error("The table of the library comes first.") }

        assertRdfType<WebId>()
    }
}
