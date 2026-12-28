---
title: Sharing
description: Give another person access to a resource, track what you have given and received, and publish what others may request.
tags:
  - sharing
  - access control
  - wac
---

# Sharing

Give another person access to a resource, see all that you gave, and see what other people gave to you.

The pod itself enforces the access: with Web Access Control, or with Access Control Policy on a server that
uses it. The module `sharing` writes these rules for you. It also keeps a list on the pod, thus an app does not
read the complete pod to show what the user shares.

## What you can build

- A button "Share this with…" for a resource, a container, a contact or a ticket.
- A list "Shared with me" that is still there after a new installation, because the list is on the pod.
- Links for people who are not in the address book.
- Requests: the user publishes what they own, other people ask, and the user approves or refuses.
- A clear way to take the access back.

## Setup

!!! info "Needs Full access"
    Through Solid Share, each of these calls needs a grant at the level **Full access**. The grant must be for the
    resource in the call. When the call reads the lists of shares, it must be for the complete pod. Ask for it in your
    `AccessRequest`: see [App access](app-access.md).

=== "Through Solid Share"

    ```kotlin title="build.gradle.kts"
    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:client")
    }
    ```

    ```kotlin
    import com.erfangholami.solidservices.client.Solid

    val sharing = Solid.getSharingClient(context)
    ```

=== "Direct to the pod"

    ```kotlin title="build.gradle.kts"
    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:auth")
        implementation("com.erfangholami.solidservices:sharing")
    }
    ```

    ```kotlin
    import com.erfangholami.solidservices.sharing.SharingManager

    val sharing = SharingManager.getInstance(authenticator)
    ```

`ShareReceiver` and `ShareMode` are in the package `com.erfangholami.solidservices.core.access`. The types of
a share are in `com.erfangholami.solidservices.sharing.model`.

## The two things every call needs

```kotlin
enum class ShareMode { READ, APPEND, WRITE }   // shown to users as View / Add / Edit

sealed class ShareReceiver {
    data class WebIdReceiver(val webId: String)     // one person
    data class GroupReceiver(val groupUri: String)  // the members of a vcard:Group (only with WAC)
    data object Public                              // anyone with the URL
}
```

With `APPEND`, the receiver can read the resource and add new items, but cannot change what is there. A level includes
the lower ones: *Add* is Read and Append, and *Edit* is Read and Write. When you read the shares, you get one level for
each receiver.

## Recipes

### Share something with someone

=== "Through Solid Share"

    ```{ .kotlin .annotate }
    sharing.createShare(
        webId = webId,
        resourceUri = "${storage}notes/trip.ttl",
        mode = ShareMode.WRITE,
        receiver = ShareReceiver.WebIdReceiver("https://bob.example/profile/card#me"),
        notifyReceiver = true,   // (1)!
    )
    ```

    1. The receiver gets a message in the inbox of their pod, thus they see the share and need no link. If
       the message does not arrive, the share is there nevertheless.

=== "Direct to the pod"

    ```kotlin
    sharing.createShare(
        webId = webId,
        resourceUri = "${storage}notes/trip.ttl",
        mode = ShareMode.WRITE,
        receiver = ShareReceiver.WebIdReceiver("https://bob.example/profile/card#me"),
        notifyReceiver = true,
    ).getOrThrow()
    ```

When you share a **container**, you also share its members.

### Share with anyone who has the link

```kotlin
sharing.createShare(webId, resourceUri, ShareMode.READ, ShareReceiver.Public)
```

!!! warning "Public means public"
    Each person who knows the address can read the resource. Some kinds of data refuse this. For example, you cannot
    make a contact public, because it has the data of a different person.

### List what you have shared

```kotlin
val given = sharing.getStoredGivenShares(webId)      // fast: reads the on-pod index
val fresh = sharing.refreshGivenShares(webId)        // re-validates against live ACLs
```

Use the stored list for your screen, and the refresh when the user asks for new data. For one resource,
`getGivenSharesForResource` reads the access rules themselves, thus its answer is always correct.

### List what has been shared with you

```kotlin
val received = sharing.getStoredReceivedShares(webId)
val fresh = sharing.refreshReceivedShares(webId)

// Someone sent you a link or a QR code:
sharing.addReceivedShare(webId, resourceUri)
```

### Change or withdraw access

```kotlin
sharing.updateShare(webId, resourceUri, ShareMode.READ, receiver)   // downgrade
sharing.revokeShare(webId, resourceUri, receiver)                    // remove entirely
sharing.makePrivate(webId, resourceUri)                              // strip every share at once
```

`revokeShare` also sends a message to the receiver. The share then goes away from their list too.

### Clean up shares for resources you are deleting

When you delete a resource, its access rules go away with it. But the list of your shares is a different document. It
keeps the entries for this resource until you remove them:

```kotlin
sharing.purgeGivenShares(
    webId = webId,
    resourceUri = containerUri,
    includeDescendants = true,
    notifyReceivers = true,
)
```

Call this function **before** the delete. The receivers then get their message while the resource is still there.

### Publish what others may ask for

A catalog is a public list of things that you own. Each person can read the list, but the resources stay private until
you give access:

```kotlin
sharing.publishCatalogEntry(
    webId,
    CatalogEntry(
        resourceUri = uri,
        title = "Trip notes",
        description = "Ask if you want in",
        depictionUri = null,
    ),
)

val theirs = sharing.getOwnerCatalog(viewerWebId = webId, ownerWebId = otherPerson)
sharing.removeCatalogEntry(webId, uri)
```

The other person does not use your device: the library finds their catalog through their public profile. After
`removeCatalogEntry`, nobody can read this entry. If the library cannot remove it, the call fails.

### Answer an access request

Requests arrive through the [inbox](notifications.md):

```kotlin
val requests = notifications.listRequests(webId)

sharing.acceptShareRequest(webId, requests.first())          // creates the share, notifies them
sharing.rejectShareRequest(webId, requests.first(), "not this one")
```

### Repair an index that has drifted

```kotlin
val rebuilt = sharing.rebuildGivenIndex(webId)
```

!!! warning "This walks the whole pod"
    The call sends one request for each resource, and this can take minutes. Through Solid Share, you cannot
    stop it: a cancellation only ends the wait in your app. Start it only when the user asks for it.

## How it flows

```mermaid
sequenceDiagram
    autonumber
    participant App as Your app
    participant Lib as sharing
    participant Pod as Your pod
    participant Their as Their pod

    App->>Lib: createShare(uri, WRITE, bob)
    Lib->>Pod: HEAD uri: which system for access?
    Pod-->>Lib: Link rel="acl", for WAC or ACP
    Lib->>Pod: write the ACL or the ACR
    Note over Lib,Pod: with the implied modes:<br/>Edit = Read + Write
    Pod-->>Lib: 205
    Lib->>Pod: PATCH the list of given shares
    Lib->>Their: POST an Offer to the inbox of bob
    Their-->>Lib: 201 (if not, the share stays)
    Lib-->>App: GivenShare
```

## Errors you'll hit

Direct to the pod, the errors are types of `SolidError`. Through Solid Share, the exceptions have the same names
with the ending `Exception`: for example, `NoInbox` is `NoInboxException`. `Forbidden` arrives as an
`UnknownException` with `403` in its message.

| What you see | Why | What to do |
|---|---|---|
| `Forbidden` | the user is not the owner of the resource | only the owner can change the access |
| `AccessDenied` from `addReceivedShare` | the user has no access to this resource | offer to ask the owner: `sendRequest` on the page [Notifications](notifications.md#ask-someone-for-access) |
| `UnsupportedAuthBackend` | the pod uses neither WAC nor ACP, or the receiver is a group and the pod uses ACP | select a person, or share with a link |
| `NoInbox` | the receiver has no inbox | the share is there, but the receiver gets no message: send a link |
| `StaleAcl` | another app changed the access rules at the same time | read the shares again, and do the change again |
| `ImpersonationDetected` | the sender of a message is not the owner of the resource | ignore the message |
| The list shows a share that is not in the ACL | another app changed the ACL | call `refreshGivenShares`, or `rebuildGivenIndex` |
| Shares of resources that are deleted | the list was not cleaned first | call `purgeGivenShares` before the delete |
| `rebuildGivenIndex` takes minutes | it reads the complete pod | this is normal: start it only when the user asks for it |

## Under the hood

The module does these things for a share:

1. It writes the access rule, with WAC or with ACP. See [Access control](access-control.md).
2. It writes the share into a private list on the pod of the owner.
3. It sends a message to the receiver. See [Notifications](notifications.md).
4. On the side of the receiver, it writes the share into a list of received shares.

`SharingManager` is the public interface. `GivenSharesEngine` has the code for the shares that a user gives, and
`ReceivedSharesEngine` has the code for the shares that a user gets. `SharingManagerHelper` reads and writes both lists.

A share can also have a type and a title. The receiver then sees "a ticket with the name X", and not only "a folder".

The screens, for example the QR scanner, are in Solid Share. Its
[repository](https://github.com/erfangholami/SolidShare/tree/main/documents) describes them.

<details class="info" markdown id="pod-shape">
<summary>Pod shape</summary>

The lists are in the container `{podRoot}solidshare/`. They are not in `datamodule/`, because they are the data of one
account and not a collection:

```
{podRoot}
└── solidshare/
    ├── shares/                     ← only the owner has access
    │   ├── given_shares.ttl        ← the shares that this account gave
    │   └── received_shares.ttl     ← the shares that this account got
    └── catalog.ttl                 ← public, and only when the profile has a catalog
```

`ShareStorageLayout` has these paths. The name does not start with a dot, because the Community Solid Server keeps the
names `/.*` for itself, and answers `403` for them.

Before the first use, `SharingManagerHelper.ensurePrivateSharesContainer` makes the containers and two empty lists. It
gives the container `shares/` only to the owner. It also puts the container into the private type index, for the class
`solidshare:Share`. Other apps of the same user can thus find it.

- The ending `.ttl` does not tell the format. The library makes the empty lists as JSON-LD, and then it changes them with
  patches.
- The name of an entry is always the same for the same receiver and resource. It is `#share-` and 20 characters of
  `SHA-1(counterpart|resourceUri)`. Two devices thus write to the same entry, and a patch can remove exactly what an older
  patch wrote.

Each share is an entry with a name, because one triple has no place for a date or a type. This is a share of a ticket:

```turtle
@prefix rdf:        <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
@prefix acl:        <http://www.w3.org/ns/auth/acl#> .
@prefix dcterms:    <http://purl.org/dc/terms/> .
@prefix xsd:        <http://www.w3.org/2001/XMLSchema#> .
@prefix schema:     <https://schema.org/> .
@prefix solidshare: <https://solidshare.app/ns#> .

<#share-…>
    rdf:type                solidshare:Share ;
    solidshare:resource     <https://alice.pod/tickets/u1/> ;
    solidshare:receiver     <https://bob.pod/profile/card#me> ;
    acl:mode                acl:Read ;
    dcterms:created         "2026-08-01T10:00:00Z"^^xsd:dateTime ;
    solidshare:resourceType schema:Ticket ;
    dcterms:title           "Coldplay — Music of the Spheres" .
```

In the list of received shares, an entry has `solidshare:owner` in place of `solidshare:receiver`.

The terms come from these vocabularies:

| Term | Vocabulary |
|---|---|
| `solidshare:Share`, `solidshare:resource`, `solidshare:receiver`, `solidshare:owner`, `solidshare:resourceType` | `https://solidshare.app/ns#`, made for this library. No public vocabulary has a term for an entry about a share. |
| `acl:mode`, `acl:Read`, `acl:Append`, `acl:Write` | Web Access Control |
| `dcterms:created`, `dcterms:title` | Dublin Core terms |
| `rdf:type` | RDF |
| `vcard:Group`, for a receiver that is a group | vCard ontology |

Only the share of an entity, for example a ticket, has `solidshare:resourceType` and `dcterms:title`. An app that does not
know the type shows the share as a normal resource.

The receiver of a public share is `foaf:Agent`. A group also has the type `vcard:Group`, because its address looks like a
WebID.

One entry has all modes of one receiver for one resource. Thus it also has only one date.

Older versions wrote a share as one triple: `<receiver> <acl:Read> <resource>`. The library still reads these triples, and
their `createdAt` is `null`. When you change such a share, the library writes an entry in place of the old triple.

</details>

<details class="info" markdown id="public-surface">
<summary>Public surface</summary>

`SharingManager.getInstance(session)` gives the manager. Each suspend function returns a `SolidResult`, and it moves its work
to `Dispatchers.IO` itself. These are the most important functions:

| Function | What it does |
|---|---|
| `createShare` | Writes the access rule and the entry, and sends an `as:Offer`. |
| `updateShare` | Does the same with a new level, and keeps the date of the share. It sends an `as:Update` only when you ask for it. |
| `revokeShare` | Removes the access and the entry, and sends an `as:Undo`. |
| `purgeGivenShares` | Removes the entries for a resource and for all resources in it. It does **not** change the access. Use it when you delete the resource. |
| `getGivenSharesForResource` | Reads the access rules of one resource. The list can be different. |
| `refreshGivenShares` | Compares the list with the access rules, and corrects the list. |
| `addReceivedShare` | Checks the access to one resource, and corrects the list of received shares. Use it for a link or a QR code. |
| `syncReceivedShares` | Does the same for the messages from the inbox. |
| `getShareDeepLink` | Makes the link for a QR code. `parseShareDeepLink` reads it, and `getShareBareUrl` gives only the address. |

**The type of an entity.** `resourceType` is the RDF class of the entity, for example `https://schema.org/Ticket`.
`resourceName` is its title on the day of the share. The library writes both into the entry and into the message. The app of
the receiver can thus show "a ticket" before it reads the resource. See [Notifications](notifications.md#pod-shape).

When you share the same resource again without a type, the entry keeps the type that it has.

The other functions:

- `getStoredGivenShares` and `getStoredReceivedShares` only read the list. This is one request.
- `rebuildGivenIndex` reads the access rules of the complete pod, and writes the list again.
- `refreshReceivedShares` checks the access to each received share. It removes the entries without access.
- `removeReceivedShare` removes one entry. It does not change the resource.
- `makePrivate` and `repairOwnerControl` protect the access of the owner. See
  [Access control](access-control.md#public-surface).
- `acceptShareRequest` and `rejectShareRequest` answer a request from the inbox with an `as:Accept` or an `as:Reject`. They
  also write the decision into the inbox of the owner.
- `getAccessGrants` joins both lists, the open requests, and the grants in the SAI registries of the pod. A problem with the
  registries does not stop the call.
- `publishCatalogEntry`, `removeCatalogEntry` and `getOwnerCatalog` are for the public list `catalog.ttl`. An entry there has
  a title, a description and a picture. Two devices of the owner can write at the same time, and no entry gets lost.

There are two kinds of links:

- **The link for Solid apps** is `https://solidshare.app/s?resource=…&owner=…&type=…`. `owner` tells who shares the resource,
  and `type` tells the kind of the entity. The title is not in the link, because it can be private. `parseShareDeepLink` also
  reads the old form `solidshare://`.
- **The address of the resource alone** is for a public share. Each browser can open it.

</details>

<details class="info" markdown id="how-it-flows">
<summary>How it flows</summary>

#### Creating a share

`GivenSharesEngine.createShare` does these steps:

1. It finds the pod in the profile of the user. It makes the containers for the lists when they are not there.
2. **It finds the correct WebID of the receiver.** WAC and ACP compare the exact address. An address without a `#` is normally
   the profile document, and not the person. The library reads this document, and `foaf:primaryTopic` or
   `foaf:isPrimaryTopicOf` tells the WebID. For example, `https://bob.pod/profile/card` becomes
   `https://bob.pod/profile/card#me`.
3. It looks if the receiver already has access. Step 6 needs this answer.
4. It writes the access rule. See [Access control](access-control.md#how-it-flows). It also writes the owner into the
   resource, as `dcterms:creator`, when this is an RDF document without an owner. A person who has only a link can thus find
   the owner.
5. **It writes the entry into the list.** The patch has only the difference to the old entry, and it has the condition
   `If-Match`. The library makes three attempts when the answer is `412`.
6. If the library cannot write the list, the result depends on step 3. It takes the access of a new receiver away again,
   because nobody could see this share in the list. An old receiver keeps the access with the new level.
7. It sends the message, when the receiver is a WebID. The share is there also when the message does not arrive.

`updateShare` does the same steps, and it sends an `as:Update` in place of the `as:Offer`. `SharingEngineTest` checks step 6.

#### The refresh of the given shares

`refreshGivenShares` reads the access rules of each resource in the list. Then it corrects the list, and it returns **the
list, and not the access rules**. The access rules have no date, no type and no title. Only the list has the complete data of a
share.

The library removes an entry only when it is sure:

- The library read the access rules, and the receiver is not there any more.
- Or the server answered `404`, thus the resource is gone. After a `401`, a `403`, a `5xx` or no answer, the entry stays.

`rebuildGivenIndex` uses the same rule for the complete pod. `PodShareScanner` reads eight resources at the same time. It does
not look at `solidshare/`, because the lists themselves are there. It also does not look at the inbox and at the profile
document. Other people must have access to these two, thus the user cannot take it away.

When the scanner cannot read a part of the pod, the entries for this part stay. All other entries keep their dates, types and
titles.

#### Receiving

A received share comes into the list in one of two ways. For each account, the library makes only one change of this list at the
same time.

**From a message.** The app reads the inbox, and gives all messages to `syncReceivedShares`. The code for the inbox already
removed the [false messages](notifications.md#reading-the-inbox).

1. For each owner and resource, only the newest message counts. When two messages have the same time, a grant counts more than
   an `UNDO`.
2. For an `UNDO`, the library removes the entry.
3. For an `OFFER`, an `ACCEPTED` or an `UPDATED`, the library checks the access. If the server refuses it, the library skips the
   message. In all other cases, it writes the entry, with the date, the level, the type and the title of the message.
4. A `REJECT` and the decisions of the user change nothing.

A problem with one message does not stop the others.

**From a link or a QR code.** `addReceivedShare` checks the access to the resource, and writes an entry with the strongest level.
It looks for the owner in this order:

1. the owner in the link
2. `solid:owner` in the answer of the server
3. `dcterms:creator` in the resource
4. `solid:owner` in the description of the storage
5. the address of the pod, only as a text for the screen, because it is not a WebID

When there is no access any more, the function removes the old entry.

</details>

<details class="info" markdown id="failure-behaviour">
<summary>Failure behaviour</summary>

- **A resource that is gone leaves no entries.** After a `404`, `revokeShare` removes only the entry, and
  `getGivenSharesForResource` returns the entries of the list. An app can thus remove them. `purgeGivenShares` removes the
  entries of the resource and of all resources in it, and it sends an `as:Undo` to each receiver.
- **A network problem never removes an entry.** Only a `404` means that a resource is gone. An old entry is only one line too
  many on a screen. But without the entry, the user does not see who has access.
- **A receiver gets the share also without a profile.** The library then uses the address as it is. It also writes a warning to
  the log. WAC possibly does not know the person by this address. Share again when the profile is there.
- **`addReceivedShare` tells why it failed.** `AccessDenied` means that there is no access. `AccessIndeterminate` means that the
  library cannot find it out now, for example without a network.
- **Each change of a list has a condition.** It is a patch with `If-Match`, and the library makes three attempts. The list and
  the access rules can still become different. `refreshGivenShares` corrects this.
- **A receiver has one level for each resource.** The access rules can have more than one mode for the same person.
  `collapseByReceiver` and `collapseByOwner` join them: the strongest level, the first date, the first type and the first title.

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>

- **The module does not know the kinds of data.** `resourceType` and `resourceName` are only texts for it. It does not depend on
  `datamodule`, `contacts` or `tickets`, and `LayeringTest` checks this. Users can thus share the data of a new module without a
  change here.
- **`ShareableEntityStore` is the interface for a data module.** It has these members:
    - `entityTypeIri`: the class of the entity.
    - `shareTarget`: the container of the entity. One grant is thus for the document and its attachments.
    - `publicShareTarget`: the one file for a public share. It is `null` when the entity must not be public.
    - `displayName`: the title.
    - `findInContainer`: finds the entity in a container of a different person.

    The sharing engine never calls this interface: your app gives the values to `createShare`. Tickets and contacts have it, and
    [Adding a data module](../project/adding-a-data-module.md#adding-a-module) shows how to write it.
- **`SharingProfile` changes the names and the places.** It has the vocabulary (`ShareVocabulary`), the paths
  (`ShareStorageLayout`) and the links (`ShareLinkCodec`). It also tells if there is a public catalog. The default,
  `SolidShareProfile`, is the format of Solid Share. `ShareNotificationProfile` does the same for the messages.

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>

The tests are in the module `sharing`, with two pods in memory:

- `InMemorySharingPod` refuses each patch of the list. `SharingEngineTest` thus checks that a new share loses its access again,
  and that a changed share keeps it.
- `PatchApplyingSharingPod` does the patches. It can also delete a container, and it can fail for a short time.

| File | What it checks |
|---|---|
| `TypedShareEngineTest` | The type and the title of a share in each step, the refresh, the end of old entries, and both ways to a received share. |
| `SolidShareLinkCodecTest` | The links with and without a type, and the old form `solidshare://`. |
| `SolidShareProfileTest` | The paths and the names of the default profile, and a layout of your own. |
| `PodShareScannerTest` | The scan of a pod. It must stay inside each container. |

The tests of the access rules are on the page [Access control](access-control.md#tests), and the tests of the messages are on the
page [Notifications](notifications.md#tests).

</details>

<details class="info" markdown id="specifications">
<summary>Specifications</summary>

- [Web Access Control](https://solidproject.org/TR/wac): the access rules, and the names of the levels in an entry. The details
  are on the page [Access control](access-control.md#specifications).
- [Access Control Policy](https://solidproject.org/TR/acp): the second kind of access rules. The code for sharing does not know
  which of the two a pod has.
- [Activity Streams 2.0](https://www.w3.org/TR/activitystreams-core/): the messages Offer, Update, Undo, Accept and Reject. The
  page [Notifications](notifications.md) describes them.
- [Linked Data Notifications](https://www.w3.org/TR/ldn/): the inbox for these messages.
- [Dublin Core terms](https://www.dublincore.org/specifications/dublin-core/dcmi-terms/): the date, the title, the owner and the
  description. The library uses a public vocabulary when there is one. `solidshare:` has only the terms that no public vocabulary
  has.

</details>