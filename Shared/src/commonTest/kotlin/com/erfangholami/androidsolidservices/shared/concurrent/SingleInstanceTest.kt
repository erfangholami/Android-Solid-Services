package com.erfangholami.androidsolidservices.shared.concurrent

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

    private class Service(var isOpen: Boolean = true)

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
    fun `an instance that is not usable is replaced`() {
        val first = instance.getOrCreate({ it.isOpen }) { Service() }
        assertSame(first, instance.getOrCreate({ it.isOpen }) { Service() })

        first.isOpen = false

        assertNotSame(first, instance.getOrCreate({ it.isOpen }) { Service() })
    }

    @Test
    fun `reset makes room for a new instance`() {
        val first = instance.getOrCreate { Service() }

        instance.reset()

        assertNotSame(first, instance.getOrCreate { Service() })
    }

    @Test
    fun `a failure to create leaves nothing behind`() {
        assertFailsWith<IllegalStateException> { instance.getOrCreate { error("not today") } }

        val service = instance.getOrCreate { Service() }

        assertSame(service, instance.getOrCreate { error("There is an instance.") })
    }
}
