package com.erfangholami.androidsolidservices.rdf.turtle

import com.erfangholami.androidsolidservices.rdf.RdfFormat
import com.erfangholami.androidsolidservices.rdf.RdfFormatContract

class TurtleFormatContractTest : RdfFormatContract() {
    override val format: RdfFormat = TurtleFormat()
    override val relativeDocument: String = "<#it> <urn:p> <other> ."
    override val brokenDocument: String = "<#it> <urn:p> ."
}

class NTriplesFormatContractTest : RdfFormatContract() {
    override val format: RdfFormat = NTriplesFormat()
    override val relativeDocument: String = "<#it> <urn:p> <other> .\n"
    override val brokenDocument: String = "<#it> <urn:p> .\n"
}

class NQuadsFormatContractTest : RdfFormatContract() {
    override val format: RdfFormat = NQuadsFormat()
    override val relativeDocument: String = "<#it> <urn:p> <other> .\n"
    override val brokenDocument: String = "<#it> <urn:p> .\n"
}
