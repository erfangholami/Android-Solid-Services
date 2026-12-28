package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.testing.FakeSession
import com.erfangholami.androidsolidservices.api.testing.LocalServer
import com.erfangholami.androidsolidservices.shared.result.SolidResultException
import com.erfangholami.androidsolidservices.shared.vocab.FOAF
import com.erfangholami.androidsolidservices.shared.vocab.PIM
import com.erfangholami.androidsolidservices.shared.vocab.RDFS
import com.erfangholami.androidsolidservices.shared.vocab.VCARD
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class WebIdResolverTest {

    private val documents = mutableMapOf<String, String>()
    private val servers = List(3) {
        LocalServer { request ->
            when (val document = documents[request.path]) {
                null -> LocalServer.Reply(404)
                else -> LocalServer.Reply(200, listOf("Content-Type" to "text/turtle"), document.encodeToByteArray())
            }
        }
    }
    private val home = servers[0]
    private val storage = servers[1]
    private val stranger = servers[2]
    private val webId = home.url("/card#me")
    private val resolver = WebIdResolver()

    @AfterTest
    fun close() = servers.forEach { it.close() }

    @Test
    fun `the extended profile does not mix its blank nodes with those of the WebID document`() = runBlocking<Unit> {
        documents["/card"] = """
            <#me> <${FOAF.NAME}> "Alice" ;
                <${RDFS.SEE_ALSO}> </extended> ;
                <${VCARD.HAS_TELEPHONE}> [ <${VCARD.VALUE}> <tel:1> ] .
        """
        documents["/extended"] = "</card#me> <${VCARD.HAS_EMAIL}> [ <${VCARD.VALUE}> <mailto:alice@alice.example> ] ."

        val resolved = resolver.readWithExtendedProfiles(webId, session = null)

        fun valueOf(property: String): List<String> {
            val node = assertNotNull(resolved.merged.findPropertyForSubject(webId, property))
            return resolved.merged.findAllPropertiesForSubject(node, VCARD.VALUE)
        }
        assertEquals(listOf("tel:1"), valueOf(VCARD.HAS_TELEPHONE))
        assertEquals(listOf("mailto:alice@alice.example"), valueOf(VCARD.HAS_EMAIL))
        assertEquals("Alice", resolved.merged.getName())
        assertEquals(null, resolved.primary.findProperty(VCARD.HAS_EMAIL))
        assertEquals(
            "text/turtle, application/ld+json;q=0.9, application/n-triples;q=0.8, application/n-quads;q=0.7",
            home.takeRequest().header("Accept"),
        )
    }

    @Test
    fun `the token goes to the WebID and to its storages and to nobody else`() = runBlocking<Unit> {
        documents["/card"] = """
            <#me> <${PIM.STORAGE}> <${storage.url("/")}> ;
                <${RDFS.SEE_ALSO}> <${storage.url("/mine")}>, <${stranger.url("/other")}> .
        """
        documents["/mine"] = "<$webId> <${FOAF.NAME}> \"Alice\" ."
        documents["/other"] = "<$webId> <${FOAF.NICK}> \"Ali\" ."

        val resolved = resolver.readWithExtendedProfiles(webId, FakeSession())

        assertEquals("Alice", resolved.merged.getName())
        assertEquals(listOf("Ali"), resolved.merged.findAllPropertiesForSubject(webId, FOAF.NICK))
        assertEquals("DPoP token-123", home.takeRequest().header("Authorization"))
        assertEquals("DPoP token-123", storage.takeRequest().header("Authorization"))
        assertEquals(null, stranger.takeRequest().header("Authorization"))
    }

    @Test
    fun `an extended document that is gone does not stop the sign-in`() = runBlocking<Unit> {
        documents["/card"] = "<#me> <${FOAF.NAME}> \"Alice\" ; <${RDFS.SEE_ALSO}> </gone>, <not:an-address> ."

        val resolved = resolver.readWithExtendedProfiles(webId, session = null)

        assertEquals("Alice", resolved.merged.getName())
    }

    @Test
    fun `a WebID that nobody can read is an error`() = runBlocking<Unit> {
        assertFailsWith<SolidResultException> { resolver.read(webId) }
        assertFailsWith<SolidResultException> { resolver.read("not an address") }
        assertFailsWith<SolidResultException> { resolver.readWithExtendedProfiles(webId, session = null) }
    }
}
