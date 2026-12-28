package com.erfangholami.solidservices.resources.implementation.access

import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.resource.SolidMetadata
import kotlin.test.Test
import kotlin.test.assertSame

class AuthBackendDiscoveryTest {

    private val pod = InMemoryAccessPod()
    private val wac = WacBackend(pod)
    private val acp = AcpBackend(pod)
    private val resource = "https://alice.pod/notes/one.ttl"

    private fun backendFor(acl: String?): AccessBackend {
        val links = acl?.let { mapOf("Link" to listOf("<$it>; rel=\"acl\"")) }.orEmpty()
        return pickBackend(SolidMetadata.from(SolidHeaders(links)), resource, wac, acp)
    }

    @Test
    fun `an acl document next to the resource means WAC`() = assertSame(wac, backendFor("$resource.acl"))

    @Test
    fun `rules on another host mean ACP`() = assertSame(acp, backendFor("https://authorization.example/acr/42"))

    @Test
    fun `an acr document means ACP also next to the resource`() = assertSame(acp, backendFor("$resource.acr"))

    @Test
    fun `no link to rules means ACP`() = assertSame(acp, backendFor(null))
}
