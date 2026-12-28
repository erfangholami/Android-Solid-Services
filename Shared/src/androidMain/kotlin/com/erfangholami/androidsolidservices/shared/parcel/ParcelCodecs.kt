package com.erfangholami.androidsolidservices.shared.parcel

import android.os.Build
import android.os.Parcel
import android.os.Parcelable
import com.erfangholami.androidsolidservices.shared.http.SolidHeaders
import com.erfangholami.androidsolidservices.shared.model.access.WacAllow
import com.erfangholami.androidsolidservices.shared.model.resource.AccessProbe
import com.erfangholami.androidsolidservices.shared.model.resource.NonRDFResource
import com.erfangholami.androidsolidservices.shared.model.resource.RDFResource
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import com.erfangholami.androidsolidservices.shared.model.resource.SolidContainer
import com.erfangholami.androidsolidservices.shared.model.resource.SolidMetadata
import com.erfangholami.androidsolidservices.shared.model.resource.SolidNonRDFResource
import com.erfangholami.androidsolidservices.shared.model.resource.SolidRDFResource
import com.erfangholami.androidsolidservices.shared.model.resource.SolidSourceReference
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareMode
import kotlinx.serialization.json.Json

/**
 * The parcel layout of every [CodecParcelable].
 *
 * The order of the fields is a contract with the apps that ship an older `client` or `host`. The golden
 * parcels in the module `ipc` check it.
 */
internal object ParcelCodecs {

    private const val PROBE_ACCESSIBLE = 0
    private const val PROBE_DENIED = 1

    fun write(value: CodecParcelable, dest: Parcel, flags: Int) {
        when (value) {
            is SolidContainer -> writeContainer(value, dest)
            is RDFResource -> writeRdf(value, dest)
            is NonRDFResource -> writeNonRdf(value, dest)
            is SolidMetadata -> writeMetadata(value, dest, flags)
            is SolidSourceReference -> writeReference(value, dest, flags)
            is WacAllow -> writeWacAllow(value, dest)
            is AccessProbe -> writeAccessProbe(value, dest)
            else -> error("${value.javaClass.name} has no parcel codec. Override writeToParcel.")
        }
    }

    fun <T : CodecParcelable> read(type: Class<T>, source: Parcel): T {
        val value: CodecParcelable = when (type) {
            SolidContainer::class.java -> readContainer(source)
            SolidRDFResource::class.java -> readRdf(source, ::SolidRDFResource)
            RDFResource::class.java -> readRdf(source, ::RDFResource)
            SolidNonRDFResource::class.java -> readSolidNonRdf(source)
            NonRDFResource::class.java -> readNonRdf(source)
            SolidMetadata::class.java -> readMetadata(source)
            SolidSourceReference::class.java -> readReference(source)
            WacAllow::class.java -> readWacAllow(source)
            AccessProbe::class.java -> readAccessProbe(source)
            else -> error("${type.name} has no parcel codec. Give the class a CREATOR of its own.")
        }
        return type.cast(value)!!
    }

    private fun writeRdf(value: RDFResource, dest: Parcel) {
        dest.writeString(value.getIdentifier())
        dest.writeHeaders(value.getHeaders())
        dest.writeString(value.getContentType())
        dest.writeString(Json.encodeToString(value.getAllQuads()))
        dest.writeString(value.ownSubject)
    }

    private inline fun <T : RDFResource> readRdf(
        source: Parcel,
        create: (String, String, List<RdfQuad>, SolidHeaders, String) -> T,
    ): T {
        val identifier = source.readString()!!
        val headers = source.readHeaders()
        val contentType = source.readString()!!
        val quads = Json.decodeFromString<List<RdfQuad>>(source.readString()!!)
        return create(identifier, contentType, quads, headers, source.readString()!!)
    }

    private fun writeContainer(value: SolidContainer, dest: Parcel) {
        writeRdf(value, dest)
        dest.writeTypedList(value.getContained())
    }

    private fun readContainer(source: Parcel): SolidContainer {
        val container = readRdf(source, ::SolidContainer)
        source.createTypedArrayList(SolidSourceReference.CREATOR)?.let(container::enrichContained)
        return container
    }

    private fun writeNonRdf(value: NonRDFResource, dest: Parcel) {
        dest.writeString(value.getIdentifier())
        dest.writeString(value.getContentType())
        dest.writeHeaders(value.getHeaders())
        dest.writeByteArray(value.getEntity().use { it.readBytes() })
    }

    private fun readNonRdf(source: Parcel): NonRDFResource {
        val identifier = source.readString()!!
        val contentType = source.readString()!!
        val headers = source.readHeaders()
        return NonRDFResource(identifier, contentType, headers, source.readBody().inputStream())
    }

    private fun readSolidNonRdf(source: Parcel): SolidNonRDFResource {
        val identifier = source.readString()!!
        val contentType = source.readString()!!
        val headers = source.readHeaders()
        return SolidNonRDFResource(identifier, contentType, source.readBody().inputStream(), headers)
    }

    private fun writeMetadata(value: SolidMetadata, dest: Parcel, flags: Int) {
        dest.writeString(value.aclUri)
        dest.writeString(value.storageDescriptionUri)
        dest.writeString(value.ownerUri)
        dest.writeParcelable(value.wacAllow, flags)
        dest.writeStringList(value.allowedMethods.toList())
        dest.writeStringList(value.linkTypes.toList())
        dest.writeString(value.etag)
        dest.writeString(value.lastModified)
        dest.writeString(value.location)
        dest.writeString(value.contentType)
        dest.writeLong(value.contentLength)
        dest.writeString(value.describeByUri)
        dest.writeStringList(value.acceptPatch)
        dest.writeStringList(value.acceptPost)
        dest.writeStringList(value.acceptPut)
        dest.writeString(value.wwwAuthenticate)
        dest.writeString(value.oidcIssuerUri)
        dest.writeByte(if (value.isStorage) 1 else 0)
        dest.writeString(value.inboxUri)
    }

    private fun readMetadata(source: Parcel): SolidMetadata = SolidMetadata(
        aclUri = source.readString(),
        storageDescriptionUri = source.readString(),
        ownerUri = source.readString(),
        wacAllow = source.readNested<WacAllow>(),
        allowedMethods = source.createStringArrayList()!!.toSet(),
        linkTypes = source.createStringArrayList()!!.toSet(),
        etag = source.readString(),
        lastModified = source.readString(),
        location = source.readString(),
        contentType = source.readString(),
        contentLength = source.readLong(),
        describeByUri = source.readString(),
        acceptPatch = source.createStringArrayList()!!,
        acceptPost = source.createStringArrayList()!!,
        acceptPut = source.createStringArrayList()!!,
        wwwAuthenticate = source.readString(),
        oidcIssuerUri = source.readString(),
        isStorage = source.readByte() != 0.toByte(),
        inboxUri = source.readString(),
    )

    private fun writeReference(value: SolidSourceReference, dest: Parcel, flags: Int) {
        dest.writeString(value.identifier)
        dest.writeStringList(value.types)
        dest.writeValue(value.size)
        dest.writeString(value.modified)
        dest.writeValue(value.mtime)
        dest.writeString(value.contentType)
        dest.writeParcelable(value.headMetadata, flags)
    }

    private fun readReference(source: Parcel): SolidSourceReference = SolidSourceReference(
        identifier = source.readString()!!,
        types = source.createStringArrayList()!!,
        size = source.readValue(Long::class.java.classLoader) as Long?,
        modified = source.readString(),
        mtime = source.readValue(Long::class.java.classLoader) as Long?,
        contentType = source.readString(),
        headMetadata = source.readNested<SolidMetadata>(),
    )

    private fun writeWacAllow(value: WacAllow, dest: Parcel) {
        dest.writeStringList(value.userModes.toList())
        dest.writeStringList(value.publicModes.toList())
    }

    private fun readWacAllow(source: Parcel): WacAllow = WacAllow(
        userModes = source.createStringArrayList()!!.toSet(),
        publicModes = source.createStringArrayList()!!.toSet(),
    )

    private fun writeAccessProbe(value: AccessProbe, dest: Parcel) {
        when (value) {
            is AccessProbe.Accessible -> {
                dest.writeInt(PROBE_ACCESSIBLE)
                dest.writeStringList(value.modes.map { it.name })
                dest.writeString(value.ownerWebId)
            }

            AccessProbe.Denied -> dest.writeInt(PROBE_DENIED)
        }
    }

    private fun readAccessProbe(source: Parcel): AccessProbe = when (source.readInt()) {
        PROBE_ACCESSIBLE -> AccessProbe.Accessible(
            modes = source.createStringArrayList()
                .orEmpty()
                .mapNotNull { name -> runCatching { ShareMode.valueOf(name) }.getOrNull() }
                .toSet(),
            ownerWebId = source.readString(),
        )

        else -> AccessProbe.Denied
    }

    private fun Parcel.writeHeaders(headers: SolidHeaders) {
        writeString(Json.encodeToString(headers.toMultimap()))
    }

    private fun Parcel.readHeaders(): SolidHeaders =
        SolidHeaders(Json.decodeFromString<Map<String, List<String>>>(readString()!!))

    private fun Parcel.readBody(): ByteArray = createByteArray() ?: ByteArray(0)

    private inline fun <reified T : Parcelable> Parcel.readNested(): T? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            readParcelable(T::class.java.classLoader, T::class.java)
        } else {
            @Suppress("DEPRECATION")
            readParcelable(T::class.java.classLoader)
        }
}
