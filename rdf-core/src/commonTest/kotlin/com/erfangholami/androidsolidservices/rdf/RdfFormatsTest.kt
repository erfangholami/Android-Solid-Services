package com.erfangholami.androidsolidservices.rdf

import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RdfFormatsTest {

    private class Fake(
        private val name: String,
        override val mediaTypes: List<String>,
        readable: Boolean = true,
        writable: Boolean = true,
    ) : RdfFormat {
        override val reader: RdfReader? =
            if (readable) RdfReader { document, _ -> listOf(RdfQuad(name, "read", document)) } else null
        override val writer: RdfWriter? = if (writable) RdfWriter { quads, _ -> "$name:${quads.size}" } else null
    }

    private val turtle = Fake("turtle", listOf("text/turtle", "application/x-turtle"))
    private val json = Fake("json", listOf("application/ld+json", "application/json"))
    private val formats = RdfFormats(turtle, json)

    @Test
    fun aMediaTypeSelectsItsFormat() {
        assertEquals("json", formats.read("x", "application/json").single().subject)
        assertEquals("turtle:0", formats.write(emptyList(), "text/turtle"))
    }

    @Test
    fun parametersAndCaseOfAMediaTypeDoNotMatter() {
        assertEquals("turtle", formats.read("x", "Text/Turtle ; charset=UTF-8").single().subject)
        assertTrue(formats.canRead("text/turtle;charset=utf-8"))
    }

    @Test
    fun anUnknownMediaTypeIsAnError() {
        assertFalse(formats.canRead("text/html"))
        assertFalse(formats.canWrite("text/html"))
        assertEquals("text/html", assertFailsWith<UnsupportedRdfFormatException> { formats.read("", "text/html; q=1") }.mediaType)
        assertFailsWith<UnsupportedRdfFormatException> { formats.write(emptyList(), "text/html") }
    }

    @Test
    fun theAcceptHeaderFollowsTheOrderAndSkipsFormatsThatCannotRead() {
        val writeOnly = Fake("patch", listOf("text/n3"), readable = false)

        assertEquals("text/turtle, application/ld+json;q=0.9", RdfFormats(turtle, writeOnly, json).acceptHeader)
        assertEquals("application/ld+json, text/turtle;q=0.9", RdfFormats(json, turtle).acceptHeader)
    }

    @Test
    fun aNewFormatTakesThePlaceOfTheOldOne() {
        val mine = Fake("mine", listOf("text/turtle"))
        val replaced = formats + mine

        assertEquals("mine", replaced.read("x", "text/turtle").single().subject)
        assertFalse(replaced.canRead("application/x-turtle"))
        assertEquals("text/turtle, application/ld+json;q=0.9", replaced.acceptHeader)
        assertEquals("turtle", formats.read("x", "text/turtle").single().subject)
    }

    @Test
    fun oneNewFormatCanReplaceSeveral() {
        val all = Fake("all", listOf("application/json", "text/turtle"))

        assertEquals(listOf<RdfFormat>(all), (formats + all).formats)
    }

    @Test
    fun aFormatWithNewMediaTypesComesLast() {
        val trig = Fake("trig", listOf("application/trig"))

        assertEquals("text/turtle, application/ld+json;q=0.9, application/trig;q=0.8", (formats + trig).acceptHeader)
    }
}
