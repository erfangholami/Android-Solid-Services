package com.erfangholami.solidservices.rdf.jsonld

import com.erfangholami.solidservices.rdf.RdfFormat
import com.erfangholami.solidservices.rdf.RdfFormatContract

class JsonLdFormatContractTest : RdfFormatContract() {
    override val format: RdfFormat = JsonLdFormat()
    override val relativeDocument: String = """{"@id": "#it", "urn:p": {"@id": "other"}}"""
    override val brokenDocument: String = """{"@id": "#it", "urn:p": """
}
