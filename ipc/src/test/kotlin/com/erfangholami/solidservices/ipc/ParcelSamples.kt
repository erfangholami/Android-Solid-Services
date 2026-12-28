package com.erfangholami.solidservices.ipc

import android.os.Parcelable
import com.erfangholami.solidservices.contacts.model.AddressBook
import com.erfangholami.solidservices.contacts.model.AddressBookList
import com.erfangholami.solidservices.contacts.model.ContactMatch
import com.erfangholami.solidservices.contacts.model.ContactPhoto
import com.erfangholami.solidservices.contacts.model.FullGroup
import com.erfangholami.solidservices.contacts.model.SolidContactList
import com.erfangholami.solidservices.core.access.AccessProbe
import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.access.ShareReceiver
import com.erfangholami.solidservices.core.access.WacAllow
import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.resource.NonRDFResource
import com.erfangholami.solidservices.core.resource.RDFResource
import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.resource.SolidNonRDFResource
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.resource.SolidSourceReference
import com.erfangholami.solidservices.ipc.grant.AccessRequest
import com.erfangholami.solidservices.ipc.grant.AppGrant
import com.erfangholami.solidservices.ipc.grant.GrantTarget
import com.erfangholami.solidservices.ipc.grant.RequestedTarget
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.sharing.model.AccessGrant
import com.erfangholami.solidservices.sharing.model.CatalogEntry
import com.erfangholami.solidservices.sharing.model.GivenShare
import com.erfangholami.solidservices.sharing.model.ParsedShareLink
import com.erfangholami.solidservices.sharing.model.ReceivedShare
import com.erfangholami.solidservices.sharing.model.ShareNotification
import com.erfangholami.solidservices.sharing.model.ShareRequest
import com.erfangholami.solidservices.tickets.model.NewTicket
import com.erfangholami.solidservices.tickets.model.NewTicketImages
import com.erfangholami.solidservices.tickets.model.Ticket
import com.erfangholami.solidservices.tickets.model.TicketArtifact
import com.erfangholami.solidservices.tickets.model.TicketList
import kotlin.reflect.KClass
import kotlin.reflect.KType
import kotlin.reflect.full.isSubclassOf
import kotlin.reflect.full.primaryConstructor

/**
 * One full and one minimal instance of every type that can cross the Binder.
 *
 * The data classes are filled through their primary constructors, so a field that is added later
 * is part of the sample without any change here.
 */
internal object ParcelSamples {

    private val generated: List<KClass<out Parcelable>> = listOf(
        AccessGrant::class, AccessRequest::class, AddressBook::class, AddressBookList::class, AppGrant::class,
        CatalogEntry::class, ContactMatch::class, ContactPhoto::class, FullGroup::class, GivenShare::class,
        NewTicket::class, NewTicketImages::class, ParsedShareLink::class, ReceivedShare::class,
        ShareNotification::class, ShareRequest::class, SolidContactList::class, SolidMetadata::class,
        SolidSourceReference::class, Ticket::class, TicketArtifact::class, TicketList::class, WacAllow::class,
    )

    private val headers = SolidHeaders(mapOf("ETag" to listOf("\"v1\""), "Set-Cookie" to listOf("a=1", "b=2")))

    private val quads = listOf(
        RdfQuad("https://alice.pod/c/", "http://www.w3.org/ns/ldp#contains", "https://alice.pod/c/a b"),
        RdfQuad("https://alice.pod/c/", "http://purl.org/dc/terms/title", "Één", language = "nl"),
        RdfQuad("_:b0", "http://schema.org/size", "7", "http://www.w3.org/2001/XMLSchema#integer", null, "urn:g"),
    )

    val all: Map<String, Parcelable> = buildMap {
        generated.forEach { type ->
            put("${type.simpleName}/full", instance(type, full = true, depth = 0) as Parcelable)
            put("${type.simpleName}/minimal", instance(type, full = false, depth = 0) as Parcelable)
        }
        put("ShareReceiver/webId", ShareReceiver.WebIdReceiver("https://bob.pod/card#me"))
        put("ShareReceiver/group", ShareReceiver.GroupReceiver("https://bob.pod/group#us"))
        put("ShareReceiver/public", ShareReceiver.Public)
        put("GrantTarget/pod", GrantTarget.Pod)
        put("GrantTarget/resource", GrantTarget.Resource("https://alice.pod/notes/"))
        put("GrantTarget/module", GrantTarget.Module("contacts"))
        put("RequestedTarget/pod", RequestedTarget.Pod)
        put("RequestedTarget/path", RequestedTarget.Path("notes/"))
        put("RequestedTarget/module", RequestedTarget.Module("tickets"))
        put("AccessProbe/accessible", AccessProbe.Accessible(setOf(ShareMode.READ, ShareMode.WRITE), "https://alice.pod/card#me"))
        put("AccessProbe/denied", AccessProbe.Denied)
        put("RDFResource/full", RDFResource("https://alice.pod/a b", "text/turtle", quads, headers))
        put("RDFResource/minimal", RDFResource("https://alice.pod/r"))
        put("SolidRDFResource/full", SolidRDFResource("https://alice.pod/r", "application/ld+json", quads, headers))
        put("SolidContainer/full", SolidContainer("https://alice.pod/c/", "text/turtle", quads, headers))
        put("SolidContainer/enriched", SolidContainer("https://alice.pod/c/", quads, headers).apply { enrichContained(references()) })
        put("NonRDFResource/full", NonRDFResource("https://alice.pod/p.png", "image/png", headers, bytes().inputStream()))
        put("SolidNonRDFResource/full", SolidNonRDFResource("https://alice.pod/p.png", "image/png", bytes().inputStream(), headers))
    }

    private fun bytes(): ByteArray = byteArrayOf(0x89.toByte(), 0x50, 0x00, 0x7F, 0x80.toByte())

    private fun references(): List<SolidSourceReference> =
        listOf(true, false).map { instance(SolidSourceReference::class, it, depth = 0) as SolidSourceReference }

    private fun instance(type: KClass<*>, full: Boolean, depth: Int): Any {
        type.objectInstance?.let { return it }
        if (type.isSealed) {
            val branches = type.sealedSubclasses.sortedBy { it.simpleName }
            return instance(if (full) branches.last() else branches.first(), full, depth)
        }
        val constructor = requireNotNull(type.primaryConstructor) { "$type has no primary constructor" }
        return constructor.call(*constructor.parameters.map { value(it.type, it.name.orEmpty(), full, depth) }.toTypedArray())
    }

    private fun value(type: KType, name: String, full: Boolean, depth: Int): Any? {
        if (type.isMarkedNullable && !full) return null
        val kind = type.classifier as KClass<*>
        return when {
            kind == String::class -> if (full) "$name:é✓" else ""
            kind == Int::class -> name.length
            kind == Long::class -> if (full) Long.MAX_VALUE - name.length else -1L
            kind == Double::class -> name.length + 0.25
            kind == Boolean::class -> full
            kind == ByteArray::class -> if (full) bytes() else ByteArray(0)
            kind == List::class -> elements(type, name, full, depth)
            kind == Set::class -> elements(type, name, full, depth).toSet()
            kind.isSubclassOf(Enum::class) -> kind.java.enumConstants!!.let { if (full) it.last() else it.first() }
            else -> instance(kind, full, depth + 1)
        }
    }

    private fun elements(type: KType, name: String, full: Boolean, depth: Int): List<Any?> {
        if (!full) return emptyList()
        val element = requireNotNull(type.arguments.single().type)
        return listOf("${name}1", "${name}2").map { value(element, it, full = true, depth = depth) }
    }
}
