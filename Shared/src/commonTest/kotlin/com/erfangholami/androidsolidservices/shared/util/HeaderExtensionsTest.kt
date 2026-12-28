package com.erfangholami.androidsolidservices.shared.util

import com.erfangholami.androidsolidservices.shared.http.SolidHeaders
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HeaderExtensionsTest {

    private fun headers(vararg values: Pair<String, String>) =
        SolidHeaders(values.groupBy({ it.first }, { it.second }))

    @Test
    fun `the link relations of a resource are found`() {
        val headers = headers(
            "Link" to """<https://alice.pod/a.acl>; rel="acl", <https://alice.pod/a.meta>; rel="describedby"""",
            "Link" to """<https://alice.pod/card#me>; rel="http://www.w3.org/ns/solid/terms#owner"""",
            "Link" to """<http://www.w3.org/ns/ldp#Container>; rel="type"""",
            "Link" to """<http://www.w3.org/ns/pim/space#Storage>; rel="type"""",
        )

        assertEquals("https://alice.pod/a.acl", headers.getAclUri())
        assertEquals("https://alice.pod/a.meta", headers.getDescribedByUri())
        assertEquals("https://alice.pod/card#me", headers.getOwnerUri())
        assertNull(headers.getInboxUri())
        assertTrue(headers.isStorage())
        assertEquals(
            setOf("http://www.w3.org/ns/ldp#Container", "http://www.w3.org/ns/pim/space#Storage"),
            headers.getLinkTypeUris(),
        )
        assertEquals(listOf("acl", "describedby", "http://www.w3.org/ns/solid/terms#owner", "type", "type"), headers.getLinkRelTypes())
    }

    @Test
    fun `an address that is not a URI is left out`() {
        val headers = headers("Location" to "https://alice.pod/my file", "Link" to """<https://alice.pod/a b>; rel="acl"""")

        assertNull(headers.getLocation())
        assertNull(headers.getAclUri())
        assertEquals("/notes/1", headers("location" to "/notes/1").getLocation())
    }

    @Test
    fun `missing headers have an empty value`() {
        val none = headers()

        assertEquals(-1L, none.getContentLength())
        assertNull(none.getLocation())
        assertNull(none.getETag())
        assertFalse(none.isStorage())
        assertEquals(emptySet(), none.getAllowedMethods())
        assertEquals(emptyList(), none.getAcceptPatch())
    }

    @Test
    fun `lists are split at commas`() {
        val headers = headers("Allow" to "GET, HEAD,PATCH", "Accept-Patch" to "text/n3, application/sparql-update")

        assertEquals(setOf("GET", "HEAD", "PATCH"), headers.getAllowedMethods())
        assertEquals(listOf("text/n3", "application/sparql-update"), headers.getAcceptPatch())
    }
}
