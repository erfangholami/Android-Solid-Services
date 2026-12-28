package com.erfangholami.androidsolidservices.shared.concurrent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class SharedMapTest {

    private class Value(val name: String)

    private val map = SharedMap<String, Value>()

    @Test
    fun `a value stays until it is replaced or cleared`() {
        val first = Value("first")
        val second = Value("second")

        assertNull(map["a"])
        map["a"] = first
        assertSame(first, map["a"])
        map["a"] = second
        assertSame(second, map["a"])

        assertEquals(listOf(second), map.clear())
        assertNull(map["a"])
        assertEquals(emptyList(), map.clear())
    }

    @Test
    fun `getOrPut makes a value only when there is none`() {
        val first = map.getOrPut("a") { Value("first") }

        assertSame(first, map.getOrPut("a") { error("There is a value.") })
    }

    @Test
    fun `putIfAbsent keeps the first value and returns it`() {
        val first = Value("first")

        assertNull(map.putIfAbsent("a", first))
        assertSame(first, map.putIfAbsent("a", Value("second")))
        assertSame(first, map["a"])
    }

    @Test
    fun `remove takes away only the given value`() {
        val value = Value("a")
        map["a"] = value

        map.remove("a", Value("a"))
        assertSame(value, map["a"])

        map.remove("a", value)
        assertNull(map["a"])
    }

    @Test
    fun `remove gives back what was there`() {
        val value = Value("a")
        map["a"] = value

        assertSame(value, map.remove("a"))
        assertNull(map.remove("a"))
        assertNull(map["a"])
    }

    @Test
    fun `many threads get the same value`() = runBlocking {
        val counters = SharedMap<String, IntArray>()
        val lock = Lock()
        var created = 0

        val values = List(64) { worker ->
            async(Dispatchers.Default) {
                (1..200).map { round ->
                    counters.getOrPut("${round % 10}") {
                        created++
                        IntArray(1)
                    }.also { lock.withLock { it[0]++ } }
                }.distinct().size to worker
            }
        }.awaitAll()

        assertEquals(10, created)
        assertEquals(setOf(10), values.map { it.first }.toSet())
        assertEquals(64 * 200, (0..9).sumOf { requireNotNull(counters["$it"])[0] })
    }
}
