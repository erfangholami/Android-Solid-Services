package com.erfangholami.solidservices.core.typeindex

import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.core.vocab.Solid
import com.erfangholami.solidservices.rdf.RdfQuad
import kotlin.uuid.Uuid

/**
 * Represents a Solid Type Index document (public or private).
 *
 * A type index maps RDF classes to specific resource instances or containers
 * in a pod. It contains `solid:TypeRegistration` entries, each with a
 * `solid:forClass` predicate and either `solid:instance` or
 * `solid:instanceContainer`.
 *
 * Spec: https://solid.github.io/webid-profile/ — Type Indexes
 */
public abstract class SettingTypeIndex : SolidRDFResource {

    protected val typeKey: String = RDF.TYPE
    protected val typeRegistration: String = Solid.TYPE_REGISTRATION
    protected val forClassKey: String = Solid.FOR_CLASS
    protected val instanceKey: String = Solid.INSTANCE
    protected val instanceContainerKey: String = Solid.INSTANCE_CONTAINER
    protected val typeIndex: String = Solid.TYPE_INDEX
    protected val unlistedDocument: String = Solid.UNLISTED_DOCUMENT
    protected val listedDocument: String = Solid.LISTED_DOCUMENT

    public constructor(
        identifier: String,
        contentType: String,
        quads: List<RdfQuad>?,
        headers: SolidHeaders?
    ) : super(identifier, contentType, quads, headers)

    init {
        setTypes()
    }

    internal abstract fun setTypes()

    /**
     * Returns all `solid:instance` URIs registered for the given [forClass] IRI. One
     * registration can have more than one URI.
     */
    public fun getInstances(forClass: String): List<String> = registered(forClass, Solid.INSTANCE)

    /**
     * Returns all `solid:instanceContainer` URIs registered for the given [forClass] IRI. One
     * registration can have more than one URI.
     */
    public fun getInstanceContainers(forClass: String): List<String> = registered(forClass, Solid.INSTANCE_CONTAINER)

    private fun registered(forClass: String, predicate: String): List<String> =
        quads
            .filter { it.predicate == Solid.FOR_CLASS && it.`object` == forClass }
            .flatMap { registration -> findAllPropertiesForSubject(registration.subject, predicate) }

    /**
     * Registers a `solid:instance` entry for [forClass] pointing to [instanceUri].
     */
    public fun addInstance(forClass: String, instanceUri: String) {
        val subject = "${getIdentifier()}#${Uuid.random()}"
        addQuad(subject, RDF.TYPE, Solid.TYPE_REGISTRATION, maxNumber = Int.MAX_VALUE)
        addQuad(subject, Solid.FOR_CLASS, forClass, maxNumber = Int.MAX_VALUE)
        addQuad(subject, Solid.INSTANCE, instanceUri, maxNumber = Int.MAX_VALUE)
    }

    /**
     * Registers a `solid:instanceContainer` entry for [forClass] pointing to
     * [containerUri].
     */
    public fun addInstanceContainer(forClass: String, containerUri: String) {
        val subject = "${getIdentifier()}#${Uuid.random()}"
        addQuad(subject, RDF.TYPE, Solid.TYPE_REGISTRATION, maxNumber = Int.MAX_VALUE)
        addQuad(subject, Solid.FOR_CLASS, forClass, maxNumber = Int.MAX_VALUE)
        addQuad(subject, Solid.INSTANCE_CONTAINER, containerUri, maxNumber = Int.MAX_VALUE)
    }

    /**
     * Returns `true` if [resourceUri] is registered (as either instance or
     * instanceContainer) for any class.
     */
    public fun containsResource(resourceUri: String): Boolean =
        quads.any { it.isPointer && it.`object` == resourceUri }

    /**
     * Removes [resourceUri] from each registration that has it. A registration without any other
     * instance or instanceContainer goes away completely, with its forClass and type triples.
     */
    public fun removeResource(resourceUri: String) {
        val changed = quads.filter { it.isPointer && it.`object` == resourceUri }.map { it.subject }.toSet()
        quads.removeAll { it.isPointer && it.`object` == resourceUri }
        val unused = changed - quads.filter { it.isPointer }.map { it.subject }.toSet()
        quads.removeAll { it.subject in unused || it.`object` in unused }
    }

    private val RdfQuad.isPointer: Boolean
        get() = predicate == Solid.INSTANCE || predicate == Solid.INSTANCE_CONTAINER
}
