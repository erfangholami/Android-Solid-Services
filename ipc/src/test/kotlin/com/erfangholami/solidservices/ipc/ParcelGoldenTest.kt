package com.erfangholami.solidservices.ipc

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import com.erfangholami.solidservices.contacts.model.AddressBook
import com.erfangholami.solidservices.core.access.WacAllow
import com.erfangholami.solidservices.ipc.grant.AppGrant
import com.erfangholami.solidservices.sharing.model.AccessGrant
import com.erfangholami.solidservices.testing.classesOfModule
import com.erfangholami.solidservices.tickets.model.Ticket
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.lang.reflect.Modifier

/**
 * The wire contract with every app that already ships `client`: the class name and the bytes of
 * each parcelable stay what version 1.0.0 wrote.
 *
 * A failure here means that an installed app can no longer talk to an updated host. Change the
 * model back; do not record the file again. `-DrecordParcels=true` writes the samples of a *new*
 * type.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class ParcelGoldenTest {

    private val golden: Map<String, String> by lazy {
        GOLDEN.readLines().filter { it.isNotBlank() }.associate { it.substringBefore(' ') to it.substringAfter(' ') }
    }

    @Test
    fun `every parcelable writes the bytes that 1_0_0 wrote`() {
        val written = ParcelSamples.all.mapValues { (_, sample) -> marshal(sample).toHex() }
        if (System.getProperty("recordParcels") == "true") {
            GOLDEN.parentFile!!.mkdirs()
            GOLDEN.writeText(written.entries.joinToString("\n", postfix = "\n") { "${it.key} ${it.value}" })
        }

        assertEquals("the set of parcelable types changed", golden.keys, written.keys)
        written.forEach { (name, bytes) -> assertEquals("the parcel of $name changed", golden[name], bytes) }
    }

    @Test
    fun `every parcel that 1_0_0 wrote can be read and written again`() {
        golden.forEach { (name, hex) ->
            val restored = unmarshal(hex.fromHex())
            assertEquals("the class of $name changed", ParcelSamples.all.getValue(name).javaClass, restored.javaClass)
            assertArrayEquals("$name lost data", hex.fromHex(), marshal(restored))
        }
    }

    @Test
    fun `each parcelable class has a CREATOR`() {
        val types = listOf(WacAllow::class, AddressBook::class, AccessGrant::class, Ticket::class, AppGrant::class)
            .flatMap(::classesOfModule)
            .filter { Parcelable::class.java.isAssignableFrom(it) && !Modifier.isAbstract(it.modifiers) }

        val without = types.filter { type -> type.fields.none { it.name == "CREATOR" && Modifier.isStatic(it.modifiers) } }

        assertEquals("a class without the annotation CommonParcelize or Parcelize", emptyList<Class<*>>(), without)
    }

    private fun marshal(value: Parcelable): ByteArray = withParcel { parcel ->
        parcel.writeBundle(Bundle(1).apply { putParcelable(IpcEnvelope.KEY_VALUE, value) })
        parcel.marshall()
    }

    private fun unmarshal(bytes: ByteArray): Parcelable = withParcel { parcel ->
        parcel.unmarshall(bytes, 0, bytes.size)
        parcel.setDataPosition(0)
        requireNotNull(parcel.readBundle(null).parcelable(Parcelable::class.java, IpcEnvelope::class.java))
    }

    private fun Bundle?.parcelable(type: Class<Parcelable>, loaderOf: Class<*>): Parcelable? =
        this?.apply { classLoader = loaderOf.classLoader }?.getParcelable(IpcEnvelope.KEY_VALUE, type)

    private fun <T> withParcel(block: (Parcel) -> T): T {
        val parcel = Parcel.obtain()
        try {
            return block(parcel)
        } finally {
            parcel.recycle()
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.fromHex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private companion object {
        val GOLDEN: File = File("src/test/resources/ipc/parcels-1.0.0.txt")
    }
}
