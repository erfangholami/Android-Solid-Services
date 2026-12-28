package com.erfangholami.solidservices.core.result

import com.erfangholami.solidservices.core.io.IOException
import com.erfangholami.solidservices.rdf.RdfException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SolidErrorTest {

    @Test
    fun `fromHttp maps each status to its typed error and code and http status`() {
        assertEquals(SolidErrorCode.UNAUTHORIZED, SolidError.fromHttp(401).code)
        assertEquals(SolidErrorCode.FORBIDDEN, SolidError.fromHttp(403).code)
        assertEquals(SolidErrorCode.NOT_FOUND, SolidError.fromHttp(404).code)
        assertEquals(SolidErrorCode.METHOD_NOT_ALLOWED, SolidError.fromHttp(405).code)
        assertEquals(SolidErrorCode.CONFLICT, SolidError.fromHttp(409).code)
        assertEquals(SolidErrorCode.PRECONDITION_FAILED, SolidError.fromHttp(412).code)
        assertEquals(SolidErrorCode.RATE_LIMITED, SolidError.fromHttp(429).code)
        assertEquals(SolidErrorCode.SERVER_ERROR, SolidError.fromHttp(503).code)
        assertEquals(SolidErrorCode.UNEXPECTED_RESPONSE, SolidError.fromHttp(418).code)

        assertEquals(412, SolidError.fromHttp(412).httpStatus)
        assertEquals(503, SolidError.fromHttp(503).httpStatus)
    }

    @Test
    fun `410 Gone maps to NotFound preserving the status`() {
        val error = SolidError.fromHttp(410)
        assertEquals(SolidErrorCode.NOT_FOUND, error.code)
        assertEquals(410, error.httpStatus)
    }

    @Test
    fun `only transient statuses are retryable`() {
        assertTrue(SolidError.fromHttp(429).retryable)
        assertTrue(SolidError.fromHttp(500).retryable)
        assertTrue(SolidError.fromHttp(502).retryable)
        assertFalse(SolidError.fromHttp(403).retryable)
        assertFalse(SolidError.fromHttp(404).retryable)
        assertFalse(SolidError.fromHttp(412).retryable)
        assertFalse(SolidError.fromHttp(418).retryable)
        assertTrue(SolidError.fromHttp(408).retryable, "Request Timeout")
        assertTrue(SolidError.fromHttp(425).retryable, "Too Early")
    }

    @Test
    fun `only an answer about the resource means that there is nothing`() {
        val nothing = listOf(403, 404, 410, 406).map { SolidError.fromHttp(it) } + SolidError.Malformed()
        val notKnown = listOf(401, 408, 429, 500, 503).map { SolidError.fromHttp(it) } +
            listOf(SolidError.Network(), SolidError.Timeout(), SolidError.Tls(), SolidError.NotAuthenticated(), SolidError.Unknown("?"))

        nothing.forEach { assertNull(SolidResult.Failure(it).getOrNullIfMissing(), it.message) }
        notKnown.forEach { error ->
            val thrown = assertFailsWith<SolidResultException>(error.message) { SolidResult.Failure(error).getOrNullIfMissing() }
            assertSame(error, thrown.error)
        }
        assertEquals("a", SolidResult.Success("a").getOrNullIfMissing())
    }

    @Test
    fun `fromHttp keeps a server-provided detail message`() {
        assertEquals("quota exceeded", SolidError.fromHttp(403, "quota exceeded").message)
    }

    @Test
    fun `an input or output failure is a network error that a caller can try again`() {
        val error = SolidError.fromThrowable(IOException("down"))

        assertEquals(SolidErrorCode.NETWORK, error.code)
        assertEquals("down", error.message)
        assertTrue(error.retryable)
    }

    @Test
    fun `an unreadable document is malformed and another failure is unknown`() {
        assertEquals(SolidErrorCode.MALFORMED, SolidError.fromThrowable(RdfException("bad")).code)
        assertEquals(SolidErrorCode.UNKNOWN, SolidError.fromThrowable(IllegalStateException("x")).code)
        assertEquals("IllegalStateException", SolidError.fromThrowable(IllegalStateException()).message)
    }

    @Test
    fun `a cancellation maps to Cancelled`() {
        assertSame(SolidError.Cancelled, SolidError.fromThrowable(CancellationException("gone")))
    }

    @Test
    fun `asException carries the error and preserves the cause`() {
        val cause = IOException("boom")
        val error = SolidError.Network(cause)
        val ex = error.asException()
        assertSame(error, ex.error)
        assertSame(cause, ex.cause)
        assertSame(error, SolidError.fromThrowable(ex))
    }
}
