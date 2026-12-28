package com.erfangholami.androidsolidservices.shared.concurrent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LockTest {

    private val lock = Lock()

    @Test
    fun `one thread at a time runs the block`() = runBlocking {
        var count = 0

        List(32) { async(Dispatchers.Default) { repeat(1_000) { lock.withLock { count++ } } } }.awaitAll()

        assertEquals(32_000, count)
    }

    @Test
    fun `the thread that holds the lock can take it again`() {
        assertEquals("inside", lock.withLock { lock.withLock { "inside" } })
    }

    @Test
    fun `a failure gives the lock back`() = runBlocking {
        assertFailsWith<IllegalStateException> { lock.withLock { error("failed") } }

        assertEquals("free", async(Dispatchers.Default) { lock.withLock { "free" } }.await())
    }
}
