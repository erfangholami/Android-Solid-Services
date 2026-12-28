package com.erfangholami.androidsolidservices.shared.model.resource

import com.erfangholami.androidsolidservices.shared.InternalSolidApi
import com.erfangholami.androidsolidservices.shared.concurrent.SharedMap
import com.erfangholami.androidsolidservices.shared.http.SolidHeaders
import com.erfangholami.androidsolidservices.shared.io.InputStream
import com.erfangholami.androidsolidservices.shared.model.access.SolidACLResource
import com.erfangholami.androidsolidservices.shared.model.access.SolidACR
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.model.typeindex.PrivateTypeIndex
import com.erfangholami.androidsolidservices.shared.model.typeindex.PublicTypeIndex
import com.erfangholami.androidsolidservices.shared.rdf.contacts.AddressBookRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.ContactRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.GroupRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.GroupsIndexRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.NameEmailIndexRDF
import com.erfangholami.androidsolidservices.shared.rdf.sharing.CatalogRDF
import com.erfangholami.androidsolidservices.shared.rdf.sharing.GivenSharesIndexRDF
import com.erfangholami.androidsolidservices.shared.rdf.sharing.ReceivedSharesIndexRDF
import com.erfangholami.androidsolidservices.shared.rdf.sharing.ShareNotificationRDF
import com.erfangholami.androidsolidservices.shared.rdf.sharing.ShareRequestRDF
import com.erfangholami.androidsolidservices.shared.rdf.tickets.TicketRDF
import com.erfangholami.androidsolidservices.shared.rdf.tickets.TicketsIndexRDF
import kotlin.reflect.KClass

/**
 * The resource types that a read can give back.
 *
 * All types of this library are in the table. To read a document as a type of your own, add this type
 * one time, before the first read:
 *
 * ```
 * SolidResourceTypes.registerRdf(NoteRDF::class, ::NoteRDF)
 * ```
 *
 * On iOS, this step is necessary. On Android, a type that is not in the table also works when it has a
 * public constructor with the parameters `(String, String, List<RdfQuad>, SolidHeaders)`, or
 * `(String, String, InputStream, SolidHeaders)` for a file.
 */
public object SolidResourceTypes {

    private val registered = SharedMap<KClass<*>, ResourceFactory<*>>()

    /** Adds [type], a resource with RDF content. [create] makes it from the parts of an answer. */
    public fun <T : RDFResource> registerRdf(
        type: KClass<T>,
        create: (identifier: String, contentType: String, quads: List<RdfQuad>, headers: SolidHeaders) -> T,
    ) {
        registered[type] = ResourceFactory.Rdf(create)
    }

    /** Adds [type], a resource with other content than RDF. [create] makes it from the parts of an answer. */
    public fun <T : NonRDFResource> registerFile(
        type: KClass<T>,
        create: (identifier: String, contentType: String, body: InputStream, headers: SolidHeaders) -> T,
    ) {
        registered[type] = ResourceFactory.File(create)
    }

    /**
     * Returns the function that makes resources of the type [clazz].
     *
     * @throws IllegalArgumentException when the type is not in the table, and the platform cannot call the
     *   constructor of a class that it knows only by its name.
     */
    @InternalSolidApi
    @Suppress("UNCHECKED_CAST")
    public fun <T : Any> factoryFor(clazz: ResourceClass<T>): ResourceFactory<T> {
        val factory = BUILT_IN[clazz.type] ?: registered[clazz.type] ?: factoryFromConstructor(clazz)
        requireNotNull(factory) {
            "The library does not know the type ${clazz.type.simpleName}. Add it with SolidResourceTypes."
        }
        return factory as ResourceFactory<T>
    }

    internal val BUILT_IN: Map<KClass<*>, ResourceFactory<*>> = buildMap {
        rdf(RDFResource::class) { id, type, quads, headers -> RDFResource(id, type, quads, headers) }
        rdf(SolidRDFResource::class) { id, type, quads, headers -> SolidRDFResource(id, type, quads, headers) }
        rdf(SolidContainer::class) { id, type, quads, headers -> SolidContainer(id, type, quads, headers) }
        rdf(SolidStorage::class, ::SolidStorage)
        rdf(WebId::class, ::WebId)
        rdf(PublicTypeIndex::class, ::PublicTypeIndex)
        rdf(PrivateTypeIndex::class, ::PrivateTypeIndex)
        rdf(SolidACLResource::class, ::SolidACLResource)
        rdf(SolidACR::class, ::SolidACR)

        rdf(AddressBookRDF::class, ::AddressBookRDF)
        rdf(NameEmailIndexRDF::class, ::NameEmailIndexRDF)
        rdf(GroupsIndexRDF::class, ::GroupsIndexRDF)
        rdf(ContactRDF::class, ::ContactRDF)
        rdf(GroupRDF::class, ::GroupRDF)

        rdf(TicketRDF::class, ::TicketRDF)
        rdf(TicketsIndexRDF::class, ::TicketsIndexRDF)

        rdf(GivenSharesIndexRDF::class, ::GivenSharesIndexRDF)
        rdf(ReceivedSharesIndexRDF::class, ::ReceivedSharesIndexRDF)
        rdf(CatalogRDF::class, ::CatalogRDF)
        rdf(ShareNotificationRDF::class, ::ShareNotificationRDF)
        rdf(ShareRequestRDF::class, ::ShareRequestRDF)

        file(NonRDFResource::class) { id, type, body, headers -> NonRDFResource(id, type, headers, body) }
        file(SolidNonRDFResource::class, ::SolidNonRDFResource)
    }

    private fun <T : RDFResource> MutableMap<KClass<*>, ResourceFactory<*>>.rdf(
        type: KClass<T>,
        create: (String, String, List<RdfQuad>, SolidHeaders) -> T,
    ) {
        put(type, ResourceFactory.Rdf(create))
    }

    private fun <T : NonRDFResource> MutableMap<KClass<*>, ResourceFactory<*>>.file(
        type: KClass<T>,
        create: (String, String, InputStream, SolidHeaders) -> T,
    ) {
        put(type, ResourceFactory.File(create))
    }
}

/** Makes resources of the type [T] from the parts of an answer. */
@InternalSolidApi
public sealed class ResourceFactory<T : Any> {

    /** @property create makes a resource from its identifier, its content type, its statements and the headers. */
    @InternalSolidApi
    public class Rdf<T : Any>(
        public val create: (identifier: String, contentType: String, quads: List<RdfQuad>, headers: SolidHeaders) -> T,
    ) : ResourceFactory<T>()

    /** @property create makes a resource from its identifier, its content type, its body and the headers. */
    @InternalSolidApi
    public class File<T : Any>(
        public val create: (identifier: String, contentType: String, body: InputStream, headers: SolidHeaders) -> T,
    ) : ResourceFactory<T>()
}

/** Returns a factory that calls the public constructor of [clazz], or `null` when the platform cannot do this. */
internal expect fun <T : Any> factoryFromConstructor(clazz: ResourceClass<T>): ResourceFactory<T>?
