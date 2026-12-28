package com.erfangholami.androidsolidservices.shared.rdf

import com.erfangholami.androidsolidservices.rdf.RdfFormats
import com.erfangholami.androidsolidservices.rdf.jsonld.JsonLdFormat
import com.erfangholami.androidsolidservices.rdf.turtle.NQuadsFormat
import com.erfangholami.androidsolidservices.rdf.turtle.NTriplesFormat
import com.erfangholami.androidsolidservices.rdf.turtle.TurtleFormat
import com.erfangholami.androidsolidservices.shared.vocab.ACL
import com.erfangholami.androidsolidservices.shared.vocab.ACP
import com.erfangholami.androidsolidservices.shared.vocab.AS
import com.erfangholami.androidsolidservices.shared.vocab.Cert
import com.erfangholami.androidsolidservices.shared.vocab.DC
import com.erfangholami.androidsolidservices.shared.vocab.FOAF
import com.erfangholami.androidsolidservices.shared.vocab.LDP
import com.erfangholami.androidsolidservices.shared.vocab.Notify
import com.erfangholami.androidsolidservices.shared.vocab.OWL
import com.erfangholami.androidsolidservices.shared.vocab.PIM
import com.erfangholami.androidsolidservices.shared.vocab.RDF
import com.erfangholami.androidsolidservices.shared.vocab.RDFS
import com.erfangholami.androidsolidservices.shared.vocab.SAI
import com.erfangholami.androidsolidservices.shared.vocab.STAT
import com.erfangholami.androidsolidservices.shared.vocab.Schema
import com.erfangholami.androidsolidservices.shared.vocab.ShapeTree
import com.erfangholami.androidsolidservices.shared.vocab.Solid
import com.erfangholami.androidsolidservices.shared.vocab.VCARD
import com.erfangholami.androidsolidservices.shared.vocab.XSD
import kotlin.concurrent.Volatile

/**
 * The RDF syntaxes that Android Solid Services reads and writes.
 *
 * All modules use the one set in [formats]. The set also makes the `Accept` header of a request: the
 * library asks a server for the first format and accepts the others.
 *
 * Call [install] before the first request, for example in `Application.onCreate`, to replace a format
 * or to add one. A format of your own implements
 * [RdfFormat][com.erfangholami.androidsolidservices.rdf.RdfFormat]:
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
