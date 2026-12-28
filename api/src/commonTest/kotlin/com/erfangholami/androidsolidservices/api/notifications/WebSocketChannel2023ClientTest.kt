package com.erfangholami.androidsolidservices.api.notifications

import com.erfangholami.androidsolidservices.api.notifications.implementation.WebSocketChannel
import com.erfangholami.androidsolidservices.api.notifications.implementation.WebSocketChannel2023Client
import com.erfangholami.androidsolidservices.api.testing.FakeSession
import com.erfangholami.androidsolidservices.api.testing.LocalServer
import com.erfangholami.androidsolidservices.api.testing.LocalServer.Reply
import com.erfangholami.androidsolidservices.shared.result.SolidResultException
import com.erfangholami.androidsolidservices.shared.vocab.AS
import com.erfangholami.androidsolidservices.shared.vocab.Notify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebSocketChannel2023ClientTest {

    private val webId = "https://alice.pod/profile/card#me"
    private val topic = "https://alice.pod/doc"
    private val server = LocalServer()
    private val other = LocalServer()
    private val client = WebSocketChannel2023Client(FakeSession(), Dispatchers.IO)

    private val frame = """
        { "@id": "urn:uuid:n1",
          "@type": "${AS.NAMESPACE}Update",
          "${AS.NAMESPACE}object": { "@id": "$topic" } }
    """.trimIndent()

    @AfterTest
    fun tearDown() {
        server.close()
        other.close()
    }

    private suspend fun negotiate(answer: String): WebSocketChannel {
        server.enqueue(200, body = answer)
        return client.negotiate(webId, server.url("/subscription"), topic)
    }

    private fun answerWith(receiveFrom: String) = """
        { "@context": ["https://www.w3.org/ns/solid/notifications-context/v1"],
          "type": "WebSocketChannel2023",
          "topic": "$topic",
          "receiveFrom": "$receiveFrom" }
    """.trimIndent()

    private fun LocalServer.webSocketUrl() = url("/ws?id=1").replace("http://", "ws://")

    private fun LocalServer.sendsOneFrame() = enqueue(
        Reply(
            webSocket = {
                send(frame)
                receive()
            },
        ),
    )

    @Test
    fun `negotiate reads receiveFrom from the channel response`() = runBlocking<Unit> {
        val channel = negotiate(answerWith("wss://alice.pod/ws/abc"))

        assertEquals("wss://alice.pod/ws/abc", channel.receiveFrom)
        assertEquals(server.url("/subscription"), channel.service)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertTrue(topic in request.text, "the channel request names the topic")
    }

    @Test
    fun `negotiate also reads an answer with full names`() = runBlocking<Unit> {
        val channel = negotiate("""[{ "${Notify.RECEIVE_FROM}": [{ "@id": "wss://alice.pod/ws/abc" }] }]""")

        assertEquals("wss://alice.pod/ws/abc", channel.receiveFrom)
    }

    @Test
    fun `negotiate accepts only the address of a WebSocket`() = runBlocking<Unit> {
        listOf("https://alice.pod/ws", "file:///etc/hosts", "", "not an address").forEach {
            assertFailsWith<SolidResultException>(it) { negotiate(answerWith(it)) }
        }
        assertFailsWith<SolidResultException> { negotiate("{}") }
    }

    @Test
    fun `connect decodes each pushed frame into a RawNotification`() = runBlocking<Unit> {
        val channel = negotiate(answerWith(server.webSocketUrl()))
        server.sendsOneFrame()

        val notification = withTimeout(5_000) { client.connect(webId, channel).first() }

        assertTrue(notification.types.contains(AS.UPDATE), "carries the AS Update type")
        assertEquals(topic, notification.`object`)
    }

    @Test
    fun `the credentials go only to a WebSocket at the origin of the service`() = runBlocking<Unit> {
        val own = negotiate(answerWith(server.webSocketUrl()))
        server.sendsOneFrame()
        withTimeout(5_000) { client.connect(webId, own).first() }

        val foreign = negotiate(answerWith(other.webSocketUrl()))
        other.sendsOneFrame()
        withTimeout(5_000) { client.connect(webId, foreign).first() }

        server.takeRequest()
        assertEquals("DPoP token-123", server.takeRequest().header("Authorization"))
        val request = other.takeRequest()
        assertEquals("/ws?id=1", request.path)
        assertNull(request.header("Authorization"))
        assertNull(request.header("DPoP"))
    }
}
