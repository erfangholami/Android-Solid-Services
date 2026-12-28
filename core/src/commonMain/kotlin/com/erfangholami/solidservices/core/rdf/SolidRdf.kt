package com.erfangholami.solidservices.core.rdf

import com.erfangholami.solidservices.core.vocab.ACL
import com.erfangholami.solidservices.core.vocab.ACP
import com.erfangholami.solidservices.core.vocab.AS
import com.erfangholami.solidservices.core.vocab.Cert
import com.erfangholami.solidservices.core.vocab.DC
import com.erfangholami.solidservices.core.vocab.FOAF
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.core.vocab.Notify
import com.erfangholami.solidservices.core.vocab.OWL
import com.erfangholami.solidservices.core.vocab.PIM
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.core.vocab.RDFS
import com.erfangholami.solidservices.core.vocab.SAI
import com.erfangholami.solidservices.core.vocab.STAT
import com.erfangholami.solidservices.core.vocab.Schema
import com.erfangholami.solidservices.core.vocab.ShapeTree
import com.erfangholami.solidservices.core.vocab.Solid
import com.erfangholami.solidservices.core.vocab.VCARD
import com.erfangholami.solidservices.core.vocab.XSD
import com.erfangholami.solidservices.rdf.RdfFormats
import com.erfangholami.solidservices.rdf.jsonld.JsonLdFormat
import com.erfangholami.solidservices.rdf.turtle.NQuadsFormat
import com.erfangholami.solidservices.rdf.turtle.NTriplesFormat
import com.erfangholami.solidservices.rdf.turtle.TurtleFormat
import kotlin.concurrent.Volatile

/**
 * The RDF syntaxes that Solid Services reads and writes.
 *
 * All modules use the one set in [formats]. The set also makes the `Accept` header of a request: the
 * library asks a server for the first format and accepts the others.
 *
 * Call [install] before the first request, for example in `Application.onCreate`, to replace a format
 * or to add one. A format of your own implements
 * [RdfFormat][com.erfangholami.solidservices.rdf.RdfFormat]:
 *
 * ```
 * SolidRdf.install(SolidRdf.defaults + MyTurtleFormat())
 * ```
 */
public object SolidRdf {

    /** Turtle, JSON-LD, N-Triples and N-Quads, in this order of preference. */
    public val defaults: RdfFormats = RdfFormats(TurtleFormat(), JsonLdFormat(), NTriplesFormat(), NQuadsFormat())

    /** The formats that are in use. */
    @Volatile
    public var formats: RdfFormats = defaults
        private set

    /** Uses [formats] in the place of the current set, from the next document on. */
    public fun install(formats: RdfFormats) {
        this.formats = formats
    }

    internal val prefixes: Map<String, String> = mapOf(
        "rdf" to RDF.NAMESPACE,
        "rdfs" to RDFS.NAMESPACE,
        "owl" to OWL.NAMESPACE,
        "xsd" to XSD.NAMESPACE,
        "ldp" to LDP.NAMESPACE,
        "dcterms" to DC.NAMESPACE,
        "solid" to Solid.NAMESPACE,
        "foaf" to FOAF.NAMESPACE,
        "pim" to PIM.NAMESPACE,
        "acl" to ACL.NAMESPACE,
        "acp" to ACP.NAMESPACE,
        "cert" to Cert.NAMESPACE,
        "as" to AS.NAMESPACE,
        "notify" to Notify.NAMESPACE,
        "schema" to Schema.NAMESPACE,
        "interop" to SAI.NAMESPACE,
        "st" to ShapeTree.NAMESPACE,
        "stat" to STAT.NAMESPACE,
        "vcard" to VCARD.NAMESPACE,
    )
}
