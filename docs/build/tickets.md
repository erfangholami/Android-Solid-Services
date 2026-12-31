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

`NewTicket` has all data of a ticket. Only the `title` is necessary. Fill in what your source has.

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
    The bytes go from your app to Solid Share through Binder. Android has a limit of approximately 1 MB for this, thus
    a call with a larger file fails. Direct to the pod, there is no such limit.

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

The list is one document, thus the number of tickets makes no difference. A `TicketSummary` has the title, the
category, the dates, the issuer and the colours. Read the complete ticket when the user opens it.

An empty list means that there are no tickets. When the pod does not answer, the call fails. Thus your app can trust
an empty list, for example to clean its own copy of the wallet.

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

An update replaces all data of the ticket: a field that is not in the `NewTicket` goes away. The original file, the
pictures and the date of the creation stay.

Two devices can change different tickets of the same wallet at the same time, and no change gets lost.

### Replace the original file { #replace-the-artifact }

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

The library writes the file first, and then the link in the ticket. If the connection stops between the two steps, the
ticket has no link to a missing file. The parameter `images` replaces the pictures too.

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
    Lib->>Pod: PUT {uuid}/artifact.pkpass
    Pod-->>Lib: 201
    Note over Lib: the file first: the ticket never<br/>has a link to a missing file
    Lib->>Pod: PUT {uuid}/ticket (schema.org RDF)
    Pod-->>Lib: 201
    Lib->>Pod: PUT the list of the wallet (If-Match)
    Pod-->>Lib: 205
    Lib-->>App: Ticket
```

## Errors you'll hit

| What you see | Why | What to do |
|---|---|---|
| A call with a large file fails | the limit of 1 MB through Solid Share | save the ticket without the file |
| The wallet is empty on a new pod | there is no ticket yet | nothing: the first ticket makes the list |
| `403` when you create a ticket | the user has no right to write to this place | use the pod of the user, and not one of another person |
| `artifactUri` is `null` | nobody gave a file for this ticket | show the ticket without the button for the file |
| A deleted ticket is still in the list | the delete stopped before its last step | call `delete` again |

## Under the hood

A wallet is a list, and a container for each ticket. A ticket is a `schema:Ticket`, and its container also has the
original file and the pictures.

The module uses the [toolkit for data modules](../project/adding-a-data-module.md). The toolkit makes the containers,
the entries in the type index and the names of the files, and its page describes them. This page has only what is special
for tickets.

<details class="info" markdown id="pod-shape">
<summary>Pod shape</summary>

```
{storage}datamodule/tickets/
├── index                       ← the list (solidshare:TicketIndex); the type index has its address
└── {uuid}/                     ← one container for each ticket
    ├── ticket                  ← the document, with the subject #this
    ├── artifact.pkpass         ← the original file (solidshare:artifact)
    └── logo.png, icon.png, …   ← the pictures, one file for each role
```

`index` and `ticket` have no file extension. See [Data modules](../project/adding-a-data-module.md#pod-shape) for the
reason. Everything of a ticket is in its container, thus one access rule for the container shares the complete ticket.

#### The document of a ticket

The subject `#this` is a `schema:Ticket`. In schema.org, only a reservation points to a ticket (`reservedTicket`). The
library also needs the opposite direction, and it uses `solidshare:reservation` for it. The other parts are nodes in the
same document:

```
#this        schema:Ticket
├─ #reservation  schema:*Reservation  →(reservationFor) #event | #trip
│  #trip         schema:Flight | TrainTrip | BusTrip | BoatTrip  →(dep/arr) #from / #to
│  #event        schema:Event | subtype  →(location) #venue
├─ #seat{n}, #barcode{n}, #detail{n}, #rel{n}, #wifi{n}, #beacon{n}
└─ #issuer, #holder, #membership, #style, #carrier
```

This is a bus ticket from a `.pkpass` file, as `TicketRDF.setTicketData` writes it:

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

The library reads a ticket through its links, and never through the names of the nodes. Thus another app can give
different names to them.

#### Terms of our own

A term with `solidshare:` is from this project, in the namespace `https://solidshare.app/ns#`. The library uses such a term
only when schema.org has none. These are the groups:

- **The ticket:** `category`, `source`, `reservation`, `fareClass`.
- **The files:** `artifact`, `artifactVerified`, and a link for each picture, for example `logoImage`.
- **The barcode:** `Barcode`, `payload`, `symbology`, `encoding`, `altText`.
- **The look:** `PassStyle`, `backgroundColor`, and the other colours and texts.
- **The trip:** `departurePlatform` for buses and boats, `duration`, `cityName`, `timeZone`, `boardingTime`,
  `originalDepartureTime`, `transitStatus`.
- **The Apple pass:** `serialNumber`, `passTypeIdentifier`, `teamIdentifier`, `webServiceUrl`, `authenticationToken`,
  `sharingProhibited`, `groupingIdentifier`, `voided`, `silenceRequested`, `organizationName`.
- **The time and the place to show a pass:** `relevantDate`, `RelevantLocation`, `Beacon`, `WifiNetwork`.
- **All other fields:** `Detail`, with a label and a value.

The repository of Solid Share has the complete list with the reason for each term:
[`TICKET_VOCAB.md`](https://github.com/erfangholami/SolidShare/blob/main/documents/TICKET_VOCAB.md).

#### The list

The list has one row for each ticket, thus a wallet needs only one `GET`:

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

A row can also have `solidshare:backgroundColor` and `solidshare:foregroundColor`. The name of the issuer is a text here,
and not a node as in the ticket. The library skips a row without a title.

</details>

<details class="info" markdown id="public-surface">
<summary>Public surface</summary>

`SolidTicketsDataModule.getInstance(…)` takes your `Authenticator` or a `SolidResourceManager`. It has two members:

- `tickets` is the `TicketStore`. Each of its functions returns a `SolidResult`.
- `rootContainers(ownerWebId)` gives the containers of this module on a pod. A host needs them for the access of other apps.

#### `TicketStore`

| Function | What it does |
|---|---|
| `list(ownerWebId)` | Reads each list that the two type indexes have. It leaves out a list that is missing, closed or broken. |
| `get(ownerWebId, ticketUri)` | Reads one ticket. |
| `create(ownerWebId, newTicket, storage, artifact, artifactContentType, images, isPrivate, container)` | Makes a ticket in a new container, with its file and its pictures. The first ticket also makes the list. |
| `update(ownerWebId, ticketUri, updated)` | Replaces the data of the ticket, and changes its row. |
| `putArtifact(ownerWebId, ticketUri, artifact, artifactContentType, images)` | Replaces the original file, and the pictures that you give. Use it when the issuer sends a new version of a pass. |
| `delete(ownerWebId, ticketUri)` | Deletes the container of the ticket and its row, and returns the ticket. |
| `getArtifact(ownerWebId, artifactUri)` | Reads the original file or a picture. |

`isPrivate` selects the type index for a new list, and the private one is the default. `container` selects a different
collection.

The types are in the package `tickets.model`. `NewTicket` has all data that your app can write. `Ticket` also has the fields
that the library makes: `uri`, `artifactUri`, `artifactVerified`, `images`, the dates and the `etag`.

A different app can write a value that the library does not know. The ticket opens nevertheless, with these values:
`GENERIC` for the category, `MANUAL` for the source, and `QR_CODE` for the kind of the barcode.

#### A ticket as a share

`TicketStore` is a `ShareableEntityStore<Ticket>`. The module `sharing` thus can share a ticket, and does not know what a
ticket is:

- **`entityTypeIri`** is `https://schema.org/Ticket`. It is in the list of the shares and in the messages.
- **`shareTarget(entityUri)`** is the container `…/{uuid}/`. One access rule is for the document, the file and the pictures.
- **`publicShareTarget(entity)`** is the original file, because a person without a Solid app can open it. It is `null` when
  there is no file, or when the pass has `sharingProhibited`.
- **`displayName(entity)`** is the title.
- **`findInContainer(ownerWebId, containerUri)`** finds the ticket in a container that another person shared.

</details>

<details class="info" markdown id="how-it-flows">
<summary>How it flows</summary>

#### Making a ticket

1. `ensureIndex` finds the list. On a new pod, it makes the container, the list and the entry in the type index.
2. `allocateEntity` makes the container `{uuid}/`.
3. The library writes the original file as `artifact`, with the extension of its content type: `artifact.pkpass`.
4. It writes each picture as `{role}.png`. The roles are `logo`, `icon`, `strip`, `thumbnail`, `footer` and `background`.
5. It writes the document of the ticket, with the links to these files and the two dates.
6. `updateIndex` adds the row to the list, with `If-Match`.

#### Changing a ticket

`update` reads the document, replaces the data, and writes it with `If-Match`. After a `412`, it starts again. These parts
stay, because they are not in a `NewTicket`: `dcterms:created`, `solidshare:artifact`, `solidshare:artifactVerified` and the
links to the pictures.

`putArtifact` writes the new file to the address of the old one, thus the link stays the same. A picture without a new
version stays too. If the link leads out of the container of the ticket, the library does not write there. It makes a new
file in the container.

Both functions then replace the row in the list. When the row is missing, they add it. A ticket that another person shared
is in the list of that person. The library leaves this list as it is.

#### Deleting a ticket

`delete` first removes the container `{uuid}/` with all files, and then the row. If the first step fails, the row stays, and
the user can try it again.

#### Finding a ticket in a shared container

The receiver of a share knows only the address of a container. `findInContainer` reads the list of its members. It takes the
member with the name `ticket`. When there is none, it reads each document, and looks for a `schema:Ticket`. A different app
can thus use other names.

</details>

<details class="info" markdown id="failure-behaviour">
<summary>Failure behaviour</summary>

- **A pod that does not answer gives a failure.** `list` is empty only when there are no tickets that the user can read.
- **A ticket without a file is correct.** `publicShareTarget` is then `null`. `putArtifact` can add a file later.
- **A file that is missing is only a problem of the file.** `getArtifact` fails with `NotFound`, and the ticket opens.
- **An old ticket can be next to the list**, without a container of its own. `delete` then removes only the document and its
  file. `putArtifact` makes the name of the file from the name of the document, and it writes no pictures. Two such tickets
  would otherwise use the same names.
- **A ticket that is missing or broken can be deleted.** The library removes the container and the row. The returned `Ticket`
  has an empty title.
- **Two devices can write at the same time.** Each change of the list has the condition `If-Match`, thus no row gets lost.

The rules for the list and the type index are on the page
[Data modules](../project/adding-a-data-module.md#failure-behaviour).

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>

The module gives this `CollectionSpec` to the toolkit:

| Field | Value |
|---|---|
| `registeredTypeIri` | `schema:Ticket` |
| `entityTypeIri` | `schema:Ticket` |
| `rootSuffix` | `datamodule/tickets/` |
| `entityDocumentName` | `ticket` |
| `entityFragment` | `#this` |
| `indexDocumentName` | `index` |
| `indexCodec` | `TicketsIndexRDF` |
| `newIndex` | an empty `TicketsIndexRDF` |

The classes `TicketRDF` and `TicketsIndexRDF` are in `tickets-model`. They change a ticket to RDF and back. Your own data
module needs two classes like these: see [Data modules](../project/adding-a-data-module.md).

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>

- `TicketEngineTest`: all functions of the store with a pod in the memory. It also has the tickets next to the list, a pod that
  does not answer, and a share.
- `TicketContainersTest`: the containers for the access of other apps.
- `TicketRDFTest`, `TicketRDFHygieneTest` and `TicketsIndexRDFTest` in `tickets-model`: each field of a ticket, there and back.
- `TicketsIpcTest` in `client`: a ticket on its way through Solid Share.
- `SolidServerTest`: a ticket on a real server. See [Contributing](../project/contributing.md#against-a-real-server).

</details>

<details class="info" markdown id="specifications">
<summary>Specifications</summary>

- [schema.org `Ticket`](https://schema.org/Ticket) and the reservations, for example `FlightReservation` and
  `EventReservation`. The first barcode is also in `schema:ticketToken`, thus an app without our terms can read it.
  `BoatReservation` and `BoatTrip` are "pending" terms of schema.org.
- [Solid type index](https://github.com/solid/type-indexes): `solid:instance` for `schema:Ticket`. Its address is the list,
  and not each ticket. The specification permits this, because such an instance can be "an index".
- [Solid Protocol](https://solidproject.org/TR/protocol): the requests, and the conditions for a write.

</details>
