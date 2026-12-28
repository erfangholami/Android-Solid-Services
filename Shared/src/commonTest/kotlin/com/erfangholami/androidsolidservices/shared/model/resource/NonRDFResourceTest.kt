package com.erfangholami.androidsolidservices.shared.model.resource

import com.erfangholami.androidsolidservices.shared.io.IOException
import com.erfangholami.androidsolidservices.shared.io.InputStream
import com.erfangholami.androidsolidservices.shared.io.asInputStream
import com.erfangholami.androidsolidservices.shared.util.toPlainString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NonRDFResourceTest {

    private class BrokenStream : InputStream() {
        override fun read(): Int = -1
        override fun close() = throw IOException("The connection is lost.")
    }

    @Test
    fun `the body is the stream of the resource`() {
        val resource = SolidNonRDFResource("https://alice.pod/a.txt", "text/plain", "hello".encodeToByteArray().asInputStream(), null)

        assertEquals("hello", resource.getEntity().toPlainString())
        assertEquals("text/plain", resource.getContentType())
    }

    @Test
    fun `close closes the body and lets its failure through`() {
        val resource = SolidNonRDFResource("https://alice.pod/a.txt", "text/plain", BrokenStream(), null)

        assertFailsWith<IOException> { resource.close() }
    }
}
