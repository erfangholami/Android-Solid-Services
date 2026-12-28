package com.erfangholami.androidsolidservices.rdf.jsonld

/** Documents in the forms that Solid servers and Solid apps write. */
internal object SolidDocuments {

    val all: Map<String, String> = mapOf(
        "a profile in expanded form" to """
            [
              {
                "@id": "",
                "@type": ["http://xmlns.com/foaf/0.1/PersonalProfileDocument"],
                "http://xmlns.com/foaf/0.1/maker": [{"@id": "#me"}],
                "http://xmlns.com/foaf/0.1/primaryTopic": [{"@id": "https://alice.example/profile/card#me"}]
              },
              {
                "@id": "#me",
                "@type": ["http://xmlns.com/foaf/0.1/Person", "http://schema.org/Person"],
                "http://www.w3.org/ns/solid/terms#oidcIssuer": [{"@id": "https://login.example/"}],
                "http://www.w3.org/ns/pim/space#storage": [{"@id": "/"}, {"@id": "https://storage.example/alice/"}],
                "http://xmlns.com/foaf/0.1/name": [{"@value": "Alice"}, {"@value": "Алиса", "@language": "ru"}],
                "http://www.w3.org/2006/vcard/ns#hasAddress": [{"@id": "_:n3-0"}]
              },
              {"@id": "_:n3-0", "http://www.w3.org/2006/vcard/ns#locality": [{"@value": "Wien"}]}
            ]
        """,
        "a container in compact form" to """
            {
              "@context": {
                "ldp": "http://www.w3.org/ns/ldp#",
                "dcterms": "http://purl.org/dc/terms/",
                "xsd": "http://www.w3.org/2001/XMLSchema#",
                "stat": "http://www.w3.org/ns/posix/stat#",
                "contains": {"@id": "ldp:contains", "@type": "@id"},
                "modified": {"@id": "dcterms:modified", "@type": "xsd:dateTime"}
              },
              "@graph": [
                {
                  "@id": "https://alice.example/notes/",
                  "@type": ["ldp:BasicContainer", "ldp:Container"],
                  "contains": ["https://alice.example/notes/a.ttl", "https://alice.example/notes/b%20c.ttl"],
                  "modified": "2026-12-27T08:00:00Z"
                },
                {"@id": "https://alice.example/notes/a.ttl", "@type": "ldp:Resource", "stat:size": 1024, "stat:mtime": 1.7983E9}
              ]
            }
        """,
        "an access control resource" to """
            {
              "@context": {
                "acp": "http://www.w3.org/ns/solid/acp#",
                "acl": "http://www.w3.org/ns/auth/acl#",
                "allow": {"@id": "acp:allow", "@type": "@vocab"},
                "allOf": {"@id": "acp:allOf", "@type": "@id"},
                "agent": {"@id": "acp:agent", "@type": "@id"},
                "accessControl": {"@id": "acp:accessControl", "@type": "@id"},
                "apply": {"@id": "acp:apply", "@type": "@id"}
              },
              "@id": "https://alice.example/notes/.acr",
              "@type": "acp:AccessControlResource",
              "acp:resource": {"@id": "https://alice.example/notes/"},
              "accessControl": {
                "@type": "acp:AccessControl",
                "apply": {
                  "@type": "acp:Policy",
                  "allow": ["acl:Read", "acl:Write"],
                  "allOf": [{"@type": "acp:Matcher", "agent": "https://bob.example/profile/card#me"}]
                }
              }
            }
        """,
        "a document with lists, a named graph and nested nodes" to """
            {
              "@context": {"@vocab": "https://vocabulary.example/", "steps": {"@container": "@list"}, "label": {"@language": "en"}},
              "@id": "#plan",
              "steps": ["one", {"label": "two"}, ["three", 4]],
              "empty": {"@list": []},
              "done": false,
              "ratio": 0.25,
              "about": {"@id": "#graph", "@graph": [{"@id": "#inside", "label": "inside"}]},
              "@reverse": {"plans": {"@id": "https://bob.example/profile/card#me"}}
            }
        """,
    )
}
