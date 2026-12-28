package com.erfangholami.androidsolidservices.shared.result

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException

class TransportErrorsTest {

    @Test
    fun `fromThrowable classifies the failures of the JVM transports`() {
        assertEquals(SolidErrorCode.TIMEOUT, SolidError.fromThrowable(SocketTimeoutException()).code)
        assertEquals(SolidErrorCode.TIMEOUT, SolidError.fromThrowable(TimeoutException()).code)
        assertEquals(SolidErrorCode.TLS, SolidError.fromThrowable(SSLException("bad cert")).code)
        assertEquals(SolidErrorCode.NETWORK, SolidError.fromThrowable(UnknownHostException()).code)
        assertEquals(SolidErrorCode.NETWORK, SolidError.fromThrowable(IOException()).code)
        assertEquals(SolidErrorCode.UNKNOWN, SolidError.fromThrowable(IllegalStateException("x")).code)
    }

    @Test
    fun `a JDK CancellationException maps to Cancelled`() {
        assertSame(SolidError.Cancelled, SolidError.fromThrowable(CancellationException()))
    }

    @Test
    fun `timeout and network are retryable, tls is not`() {
        assertTrue(SolidError.fromThrowable(SocketTimeoutException()).retryable)
        assertTrue(SolidError.fromThrowable(IOException()).retryable)
        assertFalse(SolidError.fromThrowable(SSLException("x")).retryable)
    }
}
