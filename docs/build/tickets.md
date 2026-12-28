---
title: Tickets
description: A wallet on the user's pod — passes, boarding cards and memberships, with their original artifact and images.
tags:
  - tickets
  - data modules
  - wallet
---

# Tickets

A wallet on the pod of the user: tickets for events, boarding passes, memberships and reservations. Each ticket
keeps its data, and also the file that it came from.

The data uses the words of schema.org, thus other apps can read a ticket too.

## What you can build

- A wallet that stays when the user changes the phone or the app.
- An import from a `.pkpass` file, a PDF or an email, which keeps the original file.
- A button "Share this ticket" for the person who travels with the user.
- A list of a complete trip, with the tickets of all companies.

## Setup

!!! info "Needs the Tickets module"
    Through Solid Share, these calls need a grant for the **Tickets**
    (`RequestedTarget.Module(DataModuleId.TICKETS)`) or for the complete pod: View to read, Add to create,
    Edit to change or delete. See [App access](app-access.md).

=== "Through Solid Share"

    ```kotlin title="build.gradle.kts"
    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:client")
    }
    ```

    ```kotlin
    import com.erfangholami.solidservices.client.Solid

    val tickets = Solid.getTicketsDataModule(context)
    ```

    A call gives a value or `null`, and it throws a `SolidException` when it fails.

=== "Direct to the pod"

    ```kotlin title="build.gradle.kts"
    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:auth")
        implementation("com.erfangholami.solidservices:tickets")
    }
    ```

    ```kotlin
    import com.erfangholami.solidservices.tickets.SolidTicketsDataModule

    val tickets = SolidTicketsDataModule.getInstance(authenticator).tickets
    ```

    A call gives a `SolidResult<T>`.

The types of a ticket are in the package `com.erfangholami.solidservices.tickets.model`.

## Recipes

### Add a ticket

A ticket is described by `NewTicket`. Only `title` is required; fill in what the source gives you.

```kotlin
import com.erfangholami.solidservices.tickets.model.NewTicket
import com.erfangholami.solidservices.tickets.model.TicketCategory

val pass = NewTicket(
    title = "Amsterdam → Berlin",
    category = TicketCategory.TRAIN,   // EVENT, FLIGHT, TRAIN, BUS, BOAT, CINEMA, LODGING, LOYALTY, COUPON, GENERIC
    ticketNumber = "NS-88213",
    validFrom = "2026-09-14T08:12:00Z",
    validThrough = "2026-09-14T14:40:00Z",
    totalPrice = "89.50",
    priceCurrency = "EUR",
)
```

=== "Through Solid Share"

    ```{ .kotlin .annotate }
    val ticket = tickets.createTicket(
        webId = webId,
        newTicket = pass,
        artifact = pkpassBytes,                       // (1)!
        artifactContentType = "application/vnd.apple.pkpass",
        isPrivate = true,
    )
    ```

    1. The file that the ticket came from. The library stores it beside the ticket. Thus the user can still open
       the original, also when your app does not show each field.

=== "Direct to the pod"

    ```kotlin
    val ticket = tickets.create(
        ownerWebId = webId,
        newTicket = pass,
        artifact = pkpassBytes,
        artifactContentType = "application/vnd.apple.pkpass",
        isPrivate = true,
    ).getOrThrow()
    ```

!!! warning "Through Solid Share, a file has a limit of 1 MB"
    The bytes go from your app to Solid Share through Binder, and Android has a limit of approximately 1 MB for
    this. A call with a larger file fails. Direct to the pod, there is no such limit.

### List the wallet

=== "Through Solid Share"

    ```kotlin
    val wallet = tickets.listTickets(webId)?.tickets.orEmpty()
    wallet.forEach { println("${it.title} — ${it.uri}") }
    ```

=== "Direct to the pod"

    ```kotlin
    val wallet = tickets.list(webId).getOrThrow().tickets
    ```

Listing reads the index document only — one request, no matter how many tickets there are. The
summaries carry enough to render a list; fetch the full ticket when someone opens one.

### Read one ticket, and its original file

=== "Through Solid Share"

    ```kotlin
    val ticket = tickets.getTicket(webId, ticketUri)
    val artifact = ticket?.artifactUri?.let { tickets.getTicketArtifact(webId, it) }
    ```

=== "Direct to the pod"

    ```kotlin
    val ticket = tickets.get(webId, ticketUri).getOrThrow()
    val artifact = ticket.artifactUri?.let { tickets.getArtifact(webId, it).getOrThrow() }
    ```

`artifact.bytes` has the original `.pkpass` or PDF, and `artifact.contentType` has its type.

### Update a ticket

=== "Through Solid Share"

    ```kotlin
    tickets.updateTicket(webId, ticketUri, pass.copy(validThrough = "2026-09-14T15:10:00Z"))
    ```

=== "Direct to the pod"

    ```kotlin
    tickets.update(webId, ticketUri, pass.copy(validThrough = "2026-09-14T15:10:00Z")).getOrThrow()
    ```

An update replaces all data of the ticket: a field that is not in the `NewTicket` is removed.

The index is rewritten under compare-and-set, so two devices editing different tickets in the same
wallet do not lose each other's changes.

### Replace the artifact

=== "Through Solid Share"

    ```kotlin
    tickets.putTicketArtifact(
        webId = webId,
        ticketUri = ticketUri,
        artifact = updatedPkpass,
        artifactContentType = "application/vnd.apple.pkpass",
    )
    ```

=== "Direct to the pod"

    ```kotlin
    tickets.putArtifact(
        ownerWebId = webId,
        ticketUri = ticketUri,
        artifact = updatedPkpass,
        artifactContentType = "application/vnd.apple.pkpass",
    ).getOrThrow()
    ```

The binary is stored before the document links it, so an interrupted call never leaves a ticket
pointing at a file that is not there.

### Delete a ticket

=== "Through Solid Share"

    ```kotlin
    tickets.deleteTicket(webId, ticketUri)
    ```

=== "Direct to the pod"

    ```kotlin
    tickets.delete(webId, ticketUri).getOrThrow()
    ```

Each ticket has a container with its file and its pictures. The call deletes this container, and then the row
of the ticket in the list.

### Share a ticket with someone

Share the **container** of the ticket. Then the receiver gets the ticket with its file and its pictures. With
the type and the name, the app of the receiver can show "a ticket", and not only a folder:

=== "Through Solid Share"

    ```kotlin
    sharing.createShare(
        webId = webId,
        resourceUri = ticketUri.substringBeforeLast('/') + "/",
        mode = ShareMode.READ,
        receiver = ShareReceiver.WebIdReceiver(theirWebId),
        resourceType = "https://schema.org/Ticket",
        resourceName = ticket.title,
    )
    ```

=== "Direct to the pod"

    ```kotlin
    sharing.createShare(
        webId = webId,
        resourceUri = tickets.shareTarget(ticketUri),
        mode = ShareMode.READ,
        receiver = ShareReceiver.WebIdReceiver(theirWebId),
        resourceType = tickets.entityTypeIri,
        resourceName = tickets.displayName(ticket),
    ).getOrThrow()
    ```

You can also share a ticket with a public link, but only its original file: `tickets.publicShareTarget(ticket)`
gives the address of the file, or `null` when the issuer does not allow it. See [Sharing](sharing.md).

## How it flows

```mermaid
sequenceDiagram
    autonumber
    participant App as Your app
    participant Lib as tickets
    participant Pod as Solid pod

    App->>Lib: createTicket(…, artifact)
    Lib->>Pod: PUT {ticket}/artifact.pkpass
    Pod-->>Lib: 201
    Note over Lib: artifact first — the document<br/>never links a missing file
    Lib->>Pod: PUT {ticket}/index (schema.org RDF)
    Pod-->>Lib: 201
    Lib->>Pod: PATCH wallet index (compare-and-set)
    Pod-->>Lib: 205
    Lib-->>App: Ticket
```

## Errors you'll hit

| What you see | Why | What to do |
|---|---|---|
| A call with a large pass fails | the limit of 1 MB through Solid Share | save the ticket without the file |
| Empty wallet on a fresh pod | no index registered yet | expected — creating the first ticket bootstraps it |
| `403` on create | no write access to the pod's `datamodule/` root | the account must own the storage |
| A ticket with no artifact | it was created without one, or the upload failed | `artifactUri` is null; the ticket is still valid |
| Index row missing after a failed delete | the container delete failed first, deliberately | the ticket stays discoverable; retry the delete |

## Under the hood

The tickets module stores wallet passes — event tickets, boarding passes, loyalty cards,
coupons — as `schema:Ticket` resources on the user's own pod, one per ticket, each in its own
container beside the original imported file and the pass images. It is a data module on the
shared collection toolkit described in [Data modules](../project/adding-a-data-module.md): container bootstrap,
type-index registration, UUID allocation, index caching and attachment naming
come from the module `datamodule` and are documented there, not here. This page covers only
what is ticket-specific: the RDF a ticket is made of, the `TicketStore` verbs, the artifact and
image handling, and how a ticket behaves as a shareable data identity.

<details class="info" markdown id="pod-shape">
<summary>Pod shape</summary>


```
{storage}datamodule/tickets/
├── index                       ← the tickets index (solidshare:TicketIndex); registered in the
│                                 type index as a solid:instance for schema:Ticket
└── {uuid}/                     ← one container per ticket
    ├── ticket                  ← the schema:Ticket document, subject #this
    ├── artifact.pkpass         ← optional original imported file (solidshare:artifact)
    └── logo.png, icon.png, …   ← optional stored pass images, one file per pkpass image role
```

`index` and `ticket`
are extension-less for the reason given in [Data modules](../project/adding-a-data-module.md#pod-shape) — linked
data reached by followed URL, the URI never encoding a representation. Everything belonging to
one ticket lives inside its `{uuid}/` container, so a single grant on that container shares the
complete pass — document, artifact and images. That layout decision is what the sharing contract
below builds on.

#### The ticket document

The primary subject `#this` is always a `schema:Ticket`. What the ticket admits to hangs off a
reservation envelope — schema.org's only ticket↔event link is `Reservation.reservedTicket`
pointing *inward*, so the module mints `solidshare:reservation` as the forward link — and the
rest of the pass lives on sibling fragment nodes of the same document:

```
#this        schema:Ticket
├─ #reservation  schema:*Reservation  →(reservationFor) #event | #trip
│  #trip         schema:Flight | TrainTrip | BusTrip | BoatTrip  →(dep/arr) #from / #to
│  #event        schema:Event | subtype  →(location) #venue
├─ #seat{n}, #barcode{n}, #detail{n}, #rel{n}, #wifi{n}, #beacon{n}
└─ #issuer, #holder, #membership, #style, #carrier
```

This is the document `TicketRDF.setTicketData` writes for a pkpass-imported
bus ticket — the worked example from the vocabulary reference, with node names exactly as the
codec mints them (zero-based `#seat0` / `#barcode0`, the operating carrier on its own `#carrier`
node):

```turtle
@prefix schema:     <https://schema.org/> .
@prefix solidshare: <https://solidshare.app/ns#> .
@prefix dcterms:    <http://purl.org/dc/terms/> .
@prefix xsd:        <http://www.w3.org/2001/XMLSchema#> .

<#this> a schema:Ticket ;
    schema:name            "Amsterdam → Berlin" ;
    schema:ticketNumber    "TKT-0042" ;
    schema:ticketToken     "MSBYRUZBTiBHSE9MQU1J…" ;
    schema:ticketedSeat    <#seat0> ;
    schema:issuedBy        <#issuer> ;
    schema:underName       <#holder> ;
    schema:totalPrice      "24.99" ;
    schema:priceCurrency   "EUR" ;
    solidshare:category    "BUS" ;
    solidshare:source      "PKPASS" ;
    solidshare:reservation <#reservation> ;
    solidshare:barcode     <#barcode0> ;
    solidshare:style       <#style> ;
    solidshare:artifact    <artifact.pkpass> ;
    solidshare:logoImage   <logo.png> ;
    dcterms:created        "2026-07-14T09:15:00Z"^^xsd:dateTime ;
    dcterms:modified       "2026-07-14T09:15:00Z"^^xsd:dateTime .

<#reservation> a schema:BusReservation ;
    schema:reservedTicket    <#this> ;
    schema:reservationFor    <#trip> ;
    schema:reservationId     "PNR7X2Q" ;
    schema:reservationStatus schema:ReservationConfirmed ;
    solidshare:fareClass     "Standard" .

<#trip> a schema:BusTrip ;
    schema:busNumber             "042" ;
    schema:busName               "FlixBus 042" ;
    schema:provider              <#carrier> ;
    schema:departureBusStop      <#from> ;
    schema:arrivalBusStop        <#to> ;
    schema:departureTime         "2026-08-02T08:15:00+02:00"^^xsd:dateTime ;
    schema:arrivalTime           "2026-08-02T14:40:00+02:00"^^xsd:dateTime ;
    solidshare:departurePlatform "B3" ;
    solidshare:duration          "PT6H25M"^^xsd:duration .

<#carrier> a schema:Organization ; schema:name "FlixBus" .
<#from> a schema:BusStop ; schema:name "Amsterdam Sloterdijk" ;
    solidshare:cityName "Amsterdam" ; solidshare:timeZone "Europe/Amsterdam" .
<#to> a schema:BusStop ; schema:name "Berlin ZOB" ;
    solidshare:cityName "Berlin" ; solidshare:timeZone "Europe/Berlin" .
<#seat0> a schema:Seat ; schema:seatNumber "12A" .
<#issuer> a schema:Organization ; schema:name "FlixBus" .
<#holder> a schema:Person ; schema:name "Erfan Gholami" .

<#barcode0> a solidshare:Barcode ;
    solidshare:payload   "MSBYRUZBTiBHSE9MQU1J…" ;
    solidshare:symbology "AZTEC" ;
    solidshare:encoding  "iso-8859-1" ;
    solidshare:altText   "PNR7X2Q" .

<#style> a solidshare:PassStyle ;
    solidshare:backgroundColor "rgb(115,196,63)" .
```

Reads follow the links, never the node names: the reservation, trip and event are discovered
through `solidshare:reservation` and `schema:reservationFor` regardless of how a foreign writer
named the fragments.

**Every `solidshare:`-prefixed term is minted**, under `https://solidshare.app/ns#`. In the excerpt that is: `category`, `source`,
`reservation`, `artifact`, `logoImage`, `fareClass`, `departurePlatform` (buses and boats only —
trains use `schema:departurePlatform`), `duration`, `cityName`, `timeZone`, the whole barcode
node (`Barcode`, `payload`, `symbology`, `encoding`, `altText`) and the whole style node
(`PassStyle`, `backgroundColor`). The full model mints further families the excerpt does not
show: artifact bookkeeping (`artifactVerified`, the six image-role links), pkpass pass identity
(`serialNumber`, `passTypeIdentifier`, `teamIdentifier`, `webServiceUrl`,
`authenticationToken`, `sharingProhibited`, `groupingIdentifier`, `voided`, `silenceRequested`,
`organizationName`), delay tracking (`originalDepartureTime`, `boardingTime`, `transitStatus`,
…), relevance (`relevantDate`, `RelevantLocation`, `Beacon`, `WifiNetwork`), the `Detail`
label/value catch-all, and per-node extras on seats, stops, venues, events and memberships. The
rule is schema.org first — mint only where schema.org demonstrably has nothing — and the
per-term justification is not repeated here: the normative dictionary is the SolidShare app
repository's `documents/TICKET_VOCAB.md` (which `TicketRDF`'s KDoc cites), with the app-facing
feature context in the same repository's `documents/TICKETS.md`.

#### The index document

`{container}index` is the document the type-index registration points at — a
`solidshare:TicketIndex` (minted) caching one row per ticket so a wallet list renders from a
single GET. The Turtle from the codec's own KDoc:

```turtle
<> rdf:type solidshare:TicketIndex .

<…/{uuid}/ticket#this>
    rdf:type            schema:Ticket ;
    schema:name         "Concert" ;
    solidshare:category "EVENT" ;
    schema:startDate    "2026-07-14T19:30:00Z"^^xsd:dateTime ;
    solidshare:issuer   "Ticketmaster" ;
    schema:validThrough "2026-07-14T23:59:00Z"^^xsd:dateTime .
```

A row also carries the pass colours (`solidshare:backgroundColor` / `foregroundColor`) so the list can paint each card without fetching its document.
`solidshare:issuer` here is minted too — a cached display-name literal, distinct from the
document's `schema:issuedBy` node. Rows without a title are skipped on read.

</details>

<details class="info" markdown id="public-surface">
<summary>Public surface</summary>


`SolidTicketsDataModule` is the
facade, obtained via `getInstance(authenticator)` or `getInstance(resourceManager)`; its single
role interface is `tickets: TicketStore`. The engine behind it is
`TicketEngine`, a thin adapter that wraps
every helper call in `solidCatching` so each verb returns a `SolidResult`.

#### `TicketStore` verbs

| Verb | What it does |
|---|---|
| `list(ownerWebId)` | Ticket summaries from every registered tickets index (`solid:instance`, both type indexes). One GET per index; a missing or unreadable index contributes nothing. |
| `get(ownerWebId, ticketUri)` | The full ticket at a URI, read as `TicketRDF` and decoded to `Ticket`. |
| `create(ownerWebId, newTicket, storage, artifact, artifactContentType, images, isPrivate, container)` | Creates the ticket in its own `{uuid}/` sub-container, storing the artifact and image roles beside it; bootstraps the collection on first use. `isPrivate` picks the type index (private by default); `container` pins a collection instead of the registered one. |
| `update(ownerWebId, ticketUri, updated)` | Rewrites the document from a `NewTicket` with replace semantics under compare-and-set, then re-caches the index row. |
| `putArtifact(ownerWebId, ticketUri, artifact, artifactContentType, images)` | Replaces the stored binaries in place — the artifact, plus whichever image roles are provided — refreshing the document links and `dcterms:modified`. Built for issuer pass refresh (the pkpass web service). |
| `delete(ownerWebId, ticketUri)` | Removes the ticket: its index row and its whole `{uuid}/` container. Returns the removed ticket. |
| `getArtifact(ownerWebId, artifactUri)` | Downloads a stored binary — the artifact or any image — as `TicketArtifact(uri, contentType, bytes)`. |

The models are in the package `tickets.model`: `NewTicket` is the
complete writable state, `Ticket` adds the server-managed fields (`uri`, `artifactUri`,
`artifactVerified`, `images`, timestamps, `etag`), `TicketSummary`/`TicketList` are the index
rows, and `NewTicketImages` carries the binary image slots on create. Unknown stored
enum values are tolerated on read (category falls back to `GENERIC`, source to `MANUAL`,
symbology to `QR_CODE`), so foreign or future writers cannot make a ticket unreadable.

#### The shareable-entity contract

`TicketStore` implements `ShareableEntityStore<Ticket>`, which is what lets the sharing engine treat a
ticket as a data identity while staying type-open:

- **`entityTypeIri`** is `https://schema.org/Ticket` — the discriminator written on typed share
  records and notifications.
- **`shareTarget(entityUri)`** maps `…/{uuid}/ticket#this` to `…/{uuid}/`:
  a person-to-person share grants on the ticket's own container, so one authorization covers the
  document, the artifact and the images (WAC `acl:default` / ACP member policies make members
  inherit).
- **`publicShareTarget(entity)`** is the original artifact
  (`entity.artifactUri`) — the single file an anyone-with-the-link receiver can consume without
  a Solid client — and `null` when there is no artifact or the pass carries
  `solidshare:sharingProhibited`, in which case there is deliberately no public form at all.
- **`displayName(entity)`** is the title, used to label shares and notifications.
- **`findInContainer(ownerWebId, containerUri)`** resolves the ticket inside a container someone
  shared, by followed links only (below).

</details>

<details class="info" markdown id="how-it-flows">
<summary>How it flows</summary>


#### Creating a ticket with an artifact and images

`SolidTicketsDataModuleHelper.createTicket`
is the toolkit's
canonical create, with the ticket-specific cargo:

1. `ensureIndex` returns the index to write to, bootstrapping container, index and registration
   on a fresh pod.
2. `allocateEntity` mints and creates `{collection}{uuid}/`.
3. The `TicketRDF` is built at `{uuid}/ticket#this` from the `NewTicket`, stamped with
   `dcterms:created` and `dcterms:modified`.
4. The artifact, when given, is stored as `{uuid}/artifact{ext}` via the toolkit's
   `putAttachment` (extension derived from the content type, so a pkpass lands as
   `artifact.pkpass`), and each non-null image slot as `{uuid}/{role}.png` with content type
   `image/png`. The returned URIs go into the document
   **before** it is written — the document is never published pointing at files that do not
   exist.
5. The document is created, and `updateIndex` adds the row under compare-and-set.

#### Updating and reindexing

`update` runs a `casUpdate` on the document: re-read,
apply `setTicketData`, write with `If-Match`, retry on conflict. `setTicketData` has replace
semantics — every fragment node and optional property is rebuilt from the snapshot, and anything
absent is gone. Only the type triple, `dcterms:created`, `solidshare:artifact`,
`solidshare:artifactVerified` and the image links survive, because they belong to the resource
lifecycle rather than the ticket's editable content; a document that never
had `dcterms:created` gets one backfilled. The fresh document then goes through `reindex`, which replaces the cached row — or adds it if the index
had somehow lost it.

`putArtifact` reuses the ticket's existing artifact URI
so the file is overwritten in place and no link moves; a ticket that never had an artifact gets
one at `{uuid}/artifact{ext}`. Provided
image roles are re-uploaded and merged link-wise — roles absent from the call keep their stored
files — then the document is CAS-updated with the links and a fresh `dcterms:modified`, and the
row is re-cached.

#### Deleting

`delete` removes the ticket's whole `{uuid}/` container — document, artifact and images in one
tolerant container delete — then drops its index row under compare-and-set.

#### Reading a ticket out of a shared container

A receiver holds only "somebody granted me this container". `findInContainer`
delegates to
the toolkit's `findEntity`: the membership is listed, a member named `ticket` is read typed, and
otherwise each member document is scanned for a subject typed `schema:Ticket` — a container
whose writer named the document differently still resolves, from a foreign pod, with no guessed
names. When the scan already read the document, its quads are wrapped into a `TicketRDF` rather
than fetched again.

</details>

<details class="info" markdown id="failure-behaviour">
<summary>Failure behaviour</summary>


- **A missing artifact is a shape, not an error.** `publicShareTarget` returns `null` and the
  consumer offers no public link; `putArtifact` mints a URI and creates the link;
  `getArtifact` on a dangling link fails with `NOT_FOUND` like any read.
- **An old ticket can be beside the index**, without a container of its own. `putArtifact` then makes the name
  of the file from the name of the document, and it stores no images: two old tickets would use the same
  names. `delete` removes only the document and the file of such a ticket.
- **Delete is tolerant end to end.** If the document cannot be read first, the container (or
  document) is still removed and the index row still cleared; the returned `Ticket` is then an
  empty-titled shell rather than a failure.
- **Index reconciliation is continuous, not a repair job.** `reindex` re-adds a row that went
  missing; `list` swallows a broken or missing index document and simply reads the others; removing a row that is not there is a no-write. All
  index rewrites ride the toolkit's compare-and-set, so two devices reindexing concurrently do
  not lose rows.
- Everything else — bootstrap create races, the 404 rule, storage discovery failure — is the
  toolkit's behaviour, documented in [Data modules](../project/adding-a-data-module.md#failure-behaviour).

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>


What the module contributes to the toolkit is exactly its `CollectionSpec`, and nothing more:

| Field | Tickets value |
|---|---|
| `registeredTypeIri` | `schema:Ticket` |
| `entityTypeIri` | `schema:Ticket` |
| `rootSuffix` | `datamodule/tickets/` |
| `entityDocumentName` | `ticket` |
| `entityFragment` | `#this` |
| `indexDocumentName` | `index` |
| `indexCodec` | `TicketsIndexRDF` |
| `newIndex` | An empty JSON-LD `TicketsIndexRDF` at the given URI |

Unlike contacts, `registeredTypeIri` and `entityTypeIri` are the same class: the type index
registers the index document *for* `schema:Ticket`, and each entity *is* one. The RDF codecs
(`TicketRDF`, `TicketsIndexRDF`) and the store verbs are the module's own work; every seam it
plugs into — `EntityCollection`, the attachment helpers, `ShareableEntityStore` — belongs to the
toolkit and is documented in [Data modules](../project/adding-a-data-module.md).

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>


`TicketEngineTest` runs `TicketEngine` against the shared `inMemoryPod` fixture and pins the ticket-specific
decisions: create puts the document, `artifact.pkpass` and only the provided `{role}.png` files
in one fresh `{uuid}/` container, caches the index row and registers the index in the private
type index; an old `solid:instanceContainer` registration moves to its existing `index.ttl`, thus old rows and
new rows are in the same index; delete removes the whole container of a ticket, but only the files of a
ticket beside the index; update re-caches the row; `copiedFrom` provenance survives the create round trip;
`findInContainer` resolves by the conventional document name, falls back to type-scanning for
unconventional names, and fails `NOT_FOUND` on a ticketless container; the shareable-entity
contract maps both layouts' share targets and withholds the public artifact when it is absent or
the pass prohibits sharing; and `putArtifact` overwrites the artifact and the provided image
roles in place while untouched roles keep their bytes and links. The toolkit behaviour
underneath is pinned separately in `EntityCollectionTest` — see
[Data modules](../project/adding-a-data-module.md#tests).

</details>

<details class="info" markdown id="specifications">
<summary>Specifications</summary>


- [schema.org `Ticket`](https://schema.org/Ticket) and its reservation family
  (`FlightReservation`, `TrainReservation`, `EventReservation`, …). Deliberate deviations, each
  justified term-by-term in the SolidShare app repository's `documents/TICKET_VOCAB.md`: a
  vocabulary is minted under `https://solidshare.app/ns#` only where schema.org confirmably has
  nothing — barcodes (`schema:Barcode` is an image class with no payload or symbology),
  scheduled-versus-actual times, pass presentation, and the `Detail` no-data-lost catch-all are
  the largest families. The primary barcode payload is mirrored into `schema:ticketToken`
so a plain schema.org reader still sees it. Two pending schema.org terms
  are used knowingly (`BoatReservation`/`BoatTrip` have no stable alternative;
  `schema:provider` supersedes `Flight.carrier`), and `FlightReservation`-scoped terms are
  reused on train and bus reservations because `domainIncludes` is non-constraining.
- [Solid type index](https://github.com/solid/type-indexes) — discovery via `solid:instance` for
  `schema:Ticket`, with one deliberate bend: the registration points at the tickets *index
  document* rather than at each ticket instance, trading strict instance semantics for one read of a list.
  The older `solid:instanceContainer` form is still read, and it moves to the new form with the first write.
- [Solid Protocol](https://solidproject.org/TR/protocol) — inherited through the resource
  manager and the toolkit; nothing ticket-specific is added on top.


</details>