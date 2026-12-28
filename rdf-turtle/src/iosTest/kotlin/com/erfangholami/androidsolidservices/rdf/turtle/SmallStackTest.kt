package com.erfangholami.androidsolidservices.rdf.turtle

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
        val nodes = "<urn:s> <urn:p> " + "[ <urn:p> ".repeat(127) + "1" + " ]".repeat(127) + " ."
        val lists = "<urn:s> <urn:p> " + "( ".repeat(127) + "1" + " )".repeat(127) + " ."

        val sizes = listOf(nodes, lists).map { document ->
            worker.execute(TransferMode.SAFE, { document }) { TurtleFormat().reader.read(it, RdfReadOptions()).size }.result
        }

        assertEquals(listOf(128, 1 + 127 * 2), sizes)
        worker.requestTermination().result
    }
}
