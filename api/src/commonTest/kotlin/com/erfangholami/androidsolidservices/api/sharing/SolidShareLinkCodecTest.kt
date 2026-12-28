package com.erfangholami.androidsolidservices.api.sharing

import com.erfangholami.androidsolidservices.api.sharing.implementation.SolidShareLinkCodec
import com.erfangholami.androidsolidservices.shared.util.encodeQueryValue
import com.erfangholami.androidsolidservices.shared.vocab.Schema
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SolidShareLinkCodecTest {

    private val resource = "https://alice.pod/tickets/u1/"
    private val owner = "https://alice.pod/profile/card#me"

    @Test
    fun `a typed deep link round-trips resource owner and type`() {
        val link = SolidShareLinkCodec.deepLink(resource, owner, Schema.TICKET)

        val parsed = requireNotNull(SolidShareLinkCodec.parse(link))
        assertEquals(resource, parsed.resourceUri)
        assertEquals(owner, parsed.ownerWebId)
        assertEquals(Schema.TICKET, parsed.resourceType)
    }

    @Test
    fun `an untyped deep link parses with a null type`() {
        val link = SolidShareLinkCodec.deepLink(resource, owner, null)

        val parsed = requireNotNull(SolidShareLinkCodec.parse(link))
        assertEquals(resource, parsed.resourceUri)
        assertNull(parsed.resourceType)
    }

    @Test
    fun `a legacy custom-scheme link still parses`() {
        val parsed = SolidShareLinkCodec.parse(
            "solidshare://share?resource=" + encodeQueryValue(resource),
        )

        assertEquals(resource, requireNotNull(parsed).resourceUri)
        assertNull(parsed.ownerWebId)
        assertNull(parsed.resourceType)
    }

    @Test
    fun `each character of an address survives a deep link`() {
        listOf(
            "https://alice.pod/a%20b/caf%C3%A9.txt?x=1&y=2#frag",
            "https://alice.pod/a+b=c&resource=d.txt",
            "https://alice.pod/旅行 😀.jpg",
        ).forEach { uri ->
            assertEquals(uri, SolidShareLinkCodec.parse(SolidShareLinkCodec.deepLink(uri, owner, null))?.resourceUri)
        }
    }

    @Test
    fun `the first parameter with a name counts`() {
        val link = SolidShareLinkCodec.deepLink(resource, owner, null) + "&resource=https%3A%2F%2Fevil.example%2F&owner=x"

        val parsed = requireNotNull(SolidShareLinkCodec.parse(link))

        assertEquals(resource, parsed.resourceUri)
        assertEquals(owner, parsed.ownerWebId)
    }

    @Test
    fun `a link of another kind is not a share`() {
        listOf(
            "", "https://solidshare.app/s", "https://solidshare.app/s?owner=a", "https://alice.pod/s?resource=a",
            "mailto:alice@alice.example", "solidshare:share?resource=a",
        ).forEach { assertNull(SolidShareLinkCodec.parse(it), it) }
    }

    @Test
    fun `a blank escape and a wrong escape are read as text`() {
        val parsed = requireNotNull(SolidShareLinkCodec.parse("https://solidshare.app/s?resource=a+b%zz&owner=+"))

        assertEquals("a b%zz", parsed.resourceUri)
        assertNull(parsed.ownerWebId)
    }

    @Test
    fun `the bare address has its escapes`() {
        assertEquals("https://alice.pod/a%20b.txt", SolidShareLinkCodec.bareUrl("https://alice.pod/a b.txt"))
        assertEquals("not an address", SolidShareLinkCodec.bareUrl("not an address"))
    }
}
