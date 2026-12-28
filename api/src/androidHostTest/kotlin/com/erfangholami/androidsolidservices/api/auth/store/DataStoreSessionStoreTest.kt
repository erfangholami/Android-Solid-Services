package com.erfangholami.androidsolidservices.api.auth.store

import android.app.Application
import com.erfangholami.androidsolidservices.api.auth.ProfileList
import com.erfangholami.androidsolidservices.api.auth.implementation.ALICE
import com.erfangholami.androidsolidservices.api.auth.implementation.BOB
import com.erfangholami.androidsolidservices.api.auth.implementation.accountOf
import com.erfangholami.androidsolidservices.api.auth.implementation.sessionWith
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class DataStoreSessionStoreTest {

    private val context: Application = RuntimeEnvironment.getApplication()
    private val directory = File(context.filesDir, "datastore")

    @Before
    fun setUp() = KeystoreCipher.installKeyForTest(KeyGenerator.getInstance("AES").generateKey())

    /** Runs [block] with a store of its own, like one process of the app. */
    private fun <T> process(block: suspend DataStoreSessionStore.() -> T): T = runBlocking {
        val job = Job()
        try {
            DataStoreSessionStore(context, CoroutineScope(Dispatchers.IO + job)).block()
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `the sessions are there after a new start`() {
        val alice = accountOf(ALICE, sessionWith(1_800_000_000_000L, refreshToken = "alice-refresh"))
        val bob = accountOf(BOB, sessionWith(1_800_000_000_000L), dpopKeyId = null)

        process {
            writeProfile(ALICE, alice)
            writeProfile(BOB, bob)
            setActiveWebId(BOB)
        }

        process {
            val stored = profiles().profiles
            assertEquals(setOf(ALICE, BOB), stored.keys)
            assertEquals(alice.session.toJson(), stored.getValue(ALICE).session.toJson())
            assertEquals("key-1", stored.getValue(ALICE).dpopKeyId)
            assertEquals(alice.webId?.getAllQuads(), stored.getValue(ALICE).webId?.getAllQuads())
            assertNull(stored.getValue(BOB).dpopKeyId)
            assertEquals(BOB, activeWebId())
            removeProfile(BOB)
            setActiveWebId(null)
        }

        process {
            assertEquals(setOf(ALICE), profiles().profiles.keys)
            assertNull(activeWebId())
            removeAllProfiles()
        }

        process { assertEquals(ProfileList(), profiles()) }
    }

    @Test
    fun `the files have the names of the versions before`() {
        process {
            writeProfile(ALICE, accountOf(ALICE, sessionWith(1_800_000_000_000L, refreshToken = "alice-refresh")))
            setActiveWebId(ALICE)
        }

        assertEquals(setOf("profiles.json", "user_preferences.preferences_pb"), directory.list().orEmpty().toSet())
        assertFalse("alice-refresh" in File(directory, "profiles.json").readText(Charsets.ISO_8859_1))
        assertTrue("active_web_id" in File(directory, "user_preferences.preferences_pb").readText(Charsets.ISO_8859_1))
    }

    @Test
    fun `an unreadable store is quarantined beside the original, never silently wiped`() {
        directory.mkdirs()
        val original = File(directory, "profiles.json")
        val garbage = "{ this is not a profile list".toByteArray()
        original.writeBytes(garbage)

        process { assertEquals("the app starts empty and asks for a fresh sign-in", ProfileList(), profiles()) }

        val quarantined = directory.listFiles().orEmpty().filter { it.name.startsWith("profiles.json.quarantined.") }
        assertEquals("exactly one quarantined copy: ${directory.list()?.toList()}", 1, quarantined.size)
        assertArrayEquals("the unreadable bytes are preserved for later recovery", garbage, quarantined.single().readBytes())
        assertTrue("the live store must have been replaced with a readable one", original.exists())
    }
}
