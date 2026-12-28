package com.erfangholami.androidsolidservices.api.auth.store

import androidx.datastore.core.CorruptionException
import com.erfangholami.androidsolidservices.api.testing.RecordingTelemetry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class ProfileListSerializerTest {

    private val marker = File.createTempFile("profile_store_failures", null)
    private val serializer = ProfileListSerializer(marker)
    private val ciphertextLike = ByteArray(64) { (it * 7 + 5).toByte() }

    private fun read(bytes: ByteArray) = runBlocking { serializer.readFrom(ByteArrayInputStream(bytes)) }

    @Before
    fun setUp() {
        marker.delete()
    }

    @After
    fun tearDown() {
        marker.delete()
    }

    @Test
    fun `empty file reads as an empty profile list`() {
        assertEquals(0, read(ByteArray(0)).profiles.size)
    }

    @Test
    fun `legacy plaintext store still parses when decryption is unavailable`() {
        assertEquals(0, read("""{"profiles":{}}""".encodeToByteArray()).profiles.size)
        assertFalse(marker.exists())
    }

    @Test
    fun `undecryptable bytes fail transiently before the strike limit and keep counting`() {
        repeat(2) { attempt ->
            val failure = assertThrows(IOException::class.java) { read(ciphertextLike) }
            assertFalse("strike ${attempt + 1} must not be a CorruptionException", failure is CorruptionException)
        }
        assertEquals("2", marker.readText().trim())
    }

    @Test
    fun `undecryptable bytes concede corruption once the strike limit is reached`() {
        marker.writeText("2")

        val failure = assertThrows(CorruptionException::class.java) { read(ciphertextLike) }

        assertTrue("the reason names the strike count: ${failure.message}", failure.message.orEmpty().contains("3 reads"))
        assertFalse("strike marker must reset after conceding", marker.exists())
    }

    @Test
    fun `a file that decrypts again forgets the failures before it`() {
        KeystoreCipher.installKeyForTest(KeyGenerator.getInstance("AES").generateKey())
        marker.writeText("2")
        val file = ByteArrayOutputStream()
        runBlocking { serializer.writeTo(serializer.defaultValue, file) }

        assertEquals(serializer.defaultValue, read(file.toByteArray()))

        assertFalse(marker.exists())
    }

    @Test
    fun `a report about a broken file does not show what is in it`() = RecordingTelemetry().use { telemetry ->
        val broken = """{"profiles":{"https://alice.example/#me":{"authState":"secret-token","userInfo":"""

        val failure = assertThrows(CorruptionException::class.java) { read(broken.encodeToByteArray()) }

        assertEquals("store_corrupt", telemetry.failures.single().second["auth_error"])
        (telemetry.failures.map { it.first } + failure).forEach { report ->
            assertFalse(report.stackTraceToString(), "secret-token" in report.stackTraceToString())
        }
    }
}
