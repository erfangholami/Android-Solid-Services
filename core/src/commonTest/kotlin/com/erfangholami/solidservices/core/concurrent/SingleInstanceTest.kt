package com.erfangholami.solidservices.core.concurrent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class SingleInstanceTest {

    private class Service

    private val instance = SingleInstance<Service>()

    @Test
    fun `all callers get the same instance`() = runBlocking {
        var created = 0

        val services = List(200) {
            async(Dispatchers.Default) {
                instance.getOrCreate {
                    created++
                    Service()
                }
            }
        }.awaitAll()

        assertEquals(1, created)
        assertEquals(1, services.distinct().size)
    }

    @Test
    fun `callers with the same key get the same instance`() {
        val first = instance.getOrCreate("alice", null) { Service() }

        assertSame(first, instance.getOrCreate("alice", null) { Service() })
    }

    @Test
    fun `a caller with another key never gets the instance of the first one`() {
        val first = instance.getOrCreate("alice") { Service() }

        val second = instance.getOrCreate("bob") { Service() }

        assertNotSame(first, second)
        assertSame(second, instance.getOrCreate("bob") { Service() })
    }

    @Test
    fun `a failure to create leaves nothing behind`() {
        assertFailsWith<IllegalStateException> { instance.getOrCreate { error("not today") } }

        val service = instance.getOrCreate { Service() }

        assertSame(service, instance.getOrCreate { error("There is an instance.") })
    }
}
