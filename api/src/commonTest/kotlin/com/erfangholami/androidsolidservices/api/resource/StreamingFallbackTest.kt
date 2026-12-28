package com.erfangholami.androidsolidservices.api.resource

import com.erfangholami.androidsolidservices.api.testing.InMemoryPodResourceManager
import com.erfangholami.androidsolidservices.shared.io.asInputStream
import com.erfangholami.androidsolidservices.shared.io.readBytes
import com.erfangholami.androidsolidservices.shared.model.resource.SolidNonRDFResource
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StreamingFallbackTest {

    private val webId = "https://alice.pod/profile/card#me"

    @Test
    fun `default writeStream buffers the source reports progress and delegates to putRaw`() {
        val pod = InMemoryPodResourceManager()
        val uri = "https://alice.pod/f.txt"
        val progress = mutableListOf<Long>()

        val result = runBlocking {
            pod.writeStream(webId, uri.toString(), "text/plain", onProgress = { written, _ -> progress += written }) {
                "data".encodeToByteArray().asInputStream()
            }
        }

        assertTrue(result is SolidResult.Success)
        assertEquals("data", pod.rawPuts[uri.toString()]?.decodeToString())
        assertEquals(listOf(4L), progress)
    }

    @Test
    fun `default readStream wraps a buffered read`() {
        val pod = InMemoryPodResourceManager()
        val uri = "https://alice.pod/f.txt"
        pod.put(SolidNonRDFResource(uri, "text/plain", "hi".encodeToByteArray().asInputStream()))

        runBlocking {
            pod.readStream(webId, uri.toString()).getOrThrow().use { res ->
                assertEquals("text/plain", res.contentType)
                assertEquals("hi", res.stream().readBytes().decodeToString())
            }
        }
    }
}
