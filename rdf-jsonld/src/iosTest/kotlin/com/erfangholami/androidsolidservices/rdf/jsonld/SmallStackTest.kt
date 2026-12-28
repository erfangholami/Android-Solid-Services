package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.RdfReadOptions
import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.test.Test
import kotlin.test.assertEquals

/** A secondary thread of iOS has a stack of 512 KB. The deepest legal document must fit in it. */
@OptIn(ObsoleteWorkersApi::class)
class SmallStackTest {

    @Test
    fun theDeepestLegalDocumentReadsOnASecondaryThread() {
        val worker = Worker.start()
        val nodes = "{\"@id\": \"urn:s\", \"urn:p\": ".repeat(64) + "1" + "}".repeat(64)
        val lists = "{\"urn:p\": " + "{\"@list\": ".repeat(63) + "1" + "}".repeat(64)
        val contexts = "\"@context\": {\"t\": {\"@id\": \"urn:t\", ".repeat(15) + "\"@type\": \"@id\"" + "}}".repeat(15)
        val nodesWithContexts = "{\"@id\": \"urn:s\", \"urn:p\": ".repeat(33) + "{$contexts, \"t\": 1}" + "}".repeat(33)

        val sizes = listOf(nodes, lists, nodesWithContexts).map { document ->
            worker.execute(TransferMode.SAFE, { document }) { JsonLdFormat().reader.read(it, RdfReadOptions()).size }.result
        }

        assertEquals(listOf(2, 1 + 63 * 2, 3), sizes)
        worker.requestTermination().result
    }
}
