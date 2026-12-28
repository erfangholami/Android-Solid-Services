package com.erfangholami.solidservices.testing

import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.io.asInputStream
import com.erfangholami.solidservices.core.resource.NonRDFResource
import com.erfangholami.solidservices.core.resource.RDFResource
import com.erfangholami.solidservices.core.resource.ResourceFactory
import com.erfangholami.solidservices.core.resource.SolidResourceTypes
import com.erfangholami.solidservices.core.resource.resourceClass
import com.erfangholami.solidservices.rdf.RdfQuad
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

const val CHECKED_ADDRESS = "https://alice.pod/a/"
const val CHECKED_PREDICATE = "https://example.org/p"

/** Checks that a read can give back an RDF document as the type [T], on each platform. */
inline fun <reified T : RDFResource> assertRdfType() {
    val quads = listOf(RdfQuad(CHECKED_ADDRESS, CHECKED_PREDICATE, "text", null, null))
    assertTrue(SolidResourceTypes.isInTable(T::class), "${T::class.simpleName} is not in the table.")
    val factory = assertIs<ResourceFactory.Rdf<T>>(SolidResourceTypes.factoryFor(resourceClass<T>()))

    val resource = factory.create(CHECKED_ADDRESS, "text/turtle", quads, SolidHeaders(mapOf("ETag" to listOf("\"1\""))))

    assertEquals<Any>(T::class, resource::class)
    assertEquals(CHECKED_ADDRESS, resource.getIdentifier())
    assertEquals("text/turtle", resource.getContentType())
    assertEquals("\"1\"", resource.getHeaders()["ETag"])
    assertEquals("text", resource.findPropertyForSubject(CHECKED_ADDRESS, CHECKED_PREDICATE))
}

/** Checks that a read can give back a file as the type [T], on each platform. */
inline fun <reified T : NonRDFResource> assertFileType() {
    val body = "text".encodeToByteArray().asInputStream()
    assertTrue(SolidResourceTypes.isInTable(T::class), "${T::class.simpleName} is not in the table.")
    val factory = assertIs<ResourceFactory.File<T>>(SolidResourceTypes.factoryFor(resourceClass<T>()))

    val resource = factory.create(CHECKED_ADDRESS, "text/plain", body, SolidHeaders(mapOf("ETag" to listOf("\"1\""))))

    assertEquals<Any>(T::class, resource::class)
    assertEquals(CHECKED_ADDRESS, resource.getIdentifier())
    assertEquals("text/plain", resource.getContentType())
    assertEquals("\"1\"", resource.getHeaders()["ETag"])
    assertSame(body, resource.getEntity())
}
