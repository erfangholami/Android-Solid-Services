---
title: Contacts
description: Read and write address books, contacts and groups on a Solid pod as standard vCard RDF, without writing any RDF yourself.
tags:
  - contacts
  - data modules
  - vcard
---

# Contacts

Address books, contacts and groups on the pod of the user, as standard vCard RDF. You use Kotlin data classes,
and the module does the work with the RDF, the indexes and the search.

The files are in the same places as with SolidOS. Thus other Solid apps show the contacts of your app, and your
app shows theirs.

## What you can build

- An app for contacts that needs no server of your own.
- An import from the phone, or from a `.vcf` file, into a pod.
- A button "Share this person".
- A check for duplicates when the user scans a WebID.

## Setup

!!! info "Needs the Contacts module"
    Through Solid Share, these calls need a grant for the **Contacts**
    (`RequestedTarget.Module(DataModuleId.CONTACTS)`) or for the complete pod: View to read, Add to create,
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

    val contacts = Solid.getContactsDataModule(context)
    ```

    A call gives a value or `null`, and it throws a `SolidException` when it fails.

=== "Direct to the pod"

    ```kotlin title="build.gradle.kts"
    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:auth")
        implementation("com.erfangholami.solidservices:contacts")
    }
    ```

    ```kotlin
    import com.erfangholami.solidservices.contacts.SolidContactsDataModule

    val contacts = SolidContactsDataModule.getInstance(authenticator)
    ```

    A call gives a `SolidResult<T>`. Use `getOrThrow()`, or `getOrNull()` when "no value" is normal for you.

Both ways have the same three parts: `books`, `contacts` and `groups`. The recipes below are different only in
how you get the value of a result. The types of a contact are in the package
`com.erfangholami.solidservices.contacts.model`.

## Recipes

### Create an address book

Most apps need only one address book. `ensureDefault` returns the one that is there, or it makes one:

=== "Through Solid Share"

    ```kotlin
    val book = contacts.books.ensureDefault(webId)
        ?: error("could not open an address book")

    val bookUri = book.uri
    ```

=== "Direct to the pod"

    ```kotlin
    val book = contacts.books.ensureDefault(webId).getOrThrow()
    val bookUri = book.uri
    ```

With `create`, you make an address book with a name of your own:

=== "Through Solid Share"

    ```{ .kotlin .annotate }
    val book = contacts.books.create(
        webId = webId,
        title = "Conference contacts",
        isPrivate = true,   // (1)!
    )
    ```

    1. With `true`, the address book goes into the **private** type index, and only the user can find it. With `false`, it
       goes into the public type index, and each person can find it. `true` is nearly always correct.

=== "Direct to the pod"

    ```{ .kotlin .annotate }
    val book = contacts.books.create(
        ownerWebId = webId,
        title = "Conference contacts",
        isPrivate = true,   // (1)!
    ).getOrThrow()
    ```

    1. With `true`, the address book goes into the **private** type index, and only the user can find it. With `false`, it
       goes into the public type index, and each person can find it. `true` is nearly always correct.

### List the address books of a user

=== "Through Solid Share"

    ```kotlin
    val books = contacts.books.list(webId)
    val allUris = books?.let { it.privateAddressBookUris + it.publicAddressBookUris }.orEmpty()
    ```

=== "Direct to the pod"

    ```kotlin
    val books = contacts.books.list(webId).getOrThrow()
    val allUris = books.privateAddressBookUris + books.publicAddressBookUris
    ```

When the pod has no type index, the lists are **empty**. This is not an error: a new pod has no contacts. It is the same for a
type index that the user cannot read.

When the pod does not answer, the call fails. Thus your app can trust an empty list, for example to clean its own copy of the
contacts.

### Add a contact

Write the data of the contact in a `contactData { }` block:

```{ .kotlin .annotate }
import com.erfangholami.solidservices.contacts.model.AddressType
import com.erfangholami.solidservices.contacts.model.EmailType
import com.erfangholami.solidservices.contacts.model.PhoneType
import com.erfangholami.solidservices.contacts.model.contactData

val jane = contactData {
    fullName = "Dr. Jane A. Doe"
    name {                                   // (1)!
        given = "Jane"
        family = "Doe"
        prefix = "Dr."
    }
    nickname = "Janey"
    phone("+31 6 1234 5678", PhoneType.CELL)
    email("jane@example.com", EmailType.HOME)
    email("jane@work.example", EmailType.WORK)
    address(AddressType.HOME) {
        street = "Kerkstraat 1"
        locality = "Amsterdam"
        countryName = "Netherlands"
    }
    organizationName = "NLnet"
    title = "Senior Software Engineer"
    birthday = "1990-04-01"
    category("Friends")
    webId("https://jane.solidcommunity.net/profile/card#me")   // (2)!
    note = "Met at FOSDEM"
}
```

1. The parts of the name are optional: `fullName` alone is enough. Write both when you have them, because other apps sort by
   the parts.
2. With the WebID, `findByWebId` finds this contact later, and your app can share resources with this person.

Then write it to the pod:

=== "Through Solid Share"

    ```kotlin
    val created = contacts.contacts.create(
        webId = webId,
        addressBookUri = bookUri,
        data = jane,
    ) ?: error("the module returned no contact")

    val contactUri = created.uri
    ```

=== "Direct to the pod"

    ```kotlin
    val created = contacts.contacts.create(
        ownerWebId = webId,
        addressBookUri = bookUri,
        data = jane,
    ).getOrThrow()

    val contactUri = created.uri
    ```

A contact needs a name. Without a `fullName` and without parts of a name, the module uses the nickname, the first email address
or the first phone number. The call fails only when there is nothing of this.

### List and read contacts

=== "Through Solid Share"

    ```kotlin
    // The address and the name of each contact, for a list on the screen.
    val names = contacts.books.get(webId, bookUri)?.contacts.orEmpty()

    // All details of one contact.
    val full = contacts.contacts.get(webId, contactUri)
    val emails = full?.data?.emails.orEmpty()
    ```

=== "Direct to the pod"

    ```kotlin
    // The address and the name of each contact, for a list on the screen.
    val names = contacts.books.get(webId, bookUri).getOrThrow().contacts

    // All details of one contact.
    val full = contacts.contacts.get(webId, contactUri).getOrThrow()
    val emails = full.data.emails
    ```

An address book has a list with the address and the name of each contact. `books.get` reads this list with a few requests, and
the number of contacts does not change this. Use it for the screen with all contacts.

`contacts.list` returns the complete contacts. It thus sends one request for each contact. Use it only when you need all details,
for example for an export.

### Update a contact

!!! danger "`update` replaces the complete contact"
    A field that is not in the new data goes away from the pod. Thus always start with the data that is there, and change it
    with `buildUpon { }`. With a new `contactData { }`, you delete each field that you do not name.

=== "Through Solid Share"

    ```kotlin
    import com.erfangholami.solidservices.contacts.model.buildUpon

    val stored = contacts.contacts.get(webId, contactUri) ?: return
    val updated = stored.data.buildUpon {
        phone("+31 20 123 4567", PhoneType.WORK)   // added; everything else survives
        note = "Met at FOSDEM, follow up in March"
    }

    contacts.contacts.update(webId, bookUri, contactUri, updated)
    ```

=== "Direct to the pod"

    ```kotlin
    import com.erfangholami.solidservices.contacts.model.buildUpon

    val stored = contacts.contacts.get(webId, contactUri).getOrThrow()
    val updated = stored.data.buildUpon {
        phone("+31 20 123 4567", PhoneType.WORK)
        note = "Met at FOSDEM, follow up in March"
    }

    contacts.contacts.update(webId, bookUri, contactUri, updated).getOrThrow()
    ```

Two things stay, although they are not in the new data:

- **The photo.** Use `setPhoto` and `removePhoto` for it.
- **The UID.** With `null`, the contact keeps the UID that it has.

A new name also goes into the list of the address book, and into each group of this contact.

### Attach a photo

=== "Through Solid Share"

    ```kotlin
    contacts.contacts.setPhoto(
        webId = webId,
        contactUri = contactUri,
        photo = jpegBytes,
        contentType = "image/jpeg",
    )

    // Reading it back
    val photo = contacts.contacts.getPhoto(webId, requireNotNull(stored.photoUri))
    ```

=== "Direct to the pod"

    ```kotlin
    contacts.contacts.setPhoto(
        ownerWebId = webId,
        contactUri = contactUri,
        photo = jpegBytes,
        contentType = "image/jpeg",
    ).getOrThrow()

    val photo = contacts.contacts.getPhoto(webId, requireNotNull(stored.photoUri)).getOrThrow()
    ```

!!! warning "Through Solid Share, a photo has a limit of 1 MB"
    Android permits approximately 1 MB for a call between two apps. A call with a larger picture fails. Thus make the
    picture smaller first. Direct to the pod, there is no such limit.

The library first uploads the picture, and then it writes the link. When the call stops between the two steps, the contact has
no link to a picture that is not there.

### Group contacts

=== "Through Solid Share"

    ```kotlin
    val group = contacts.groups.create(webId, bookUri, "FOSDEM 2026")
        ?: error("could not create the group")

    contacts.groups.addMember(webId, group.uri, contactUri)
    contacts.groups.removeMember(webId, group.uri, contactUri)
    ```

=== "Direct to the pod"

    ```kotlin
    val group = contacts.groups.create(webId, bookUri, "FOSDEM 2026").getOrThrow()

    contacts.groups.addMember(webId, group.uri, contactUri).getOrThrow()
    contacts.groups.removeMember(webId, group.uri, contactUri).getOrThrow()
    ```

A group is a `vcard:Group` document in the address book. When you delete the address book, its groups go away too.

### Find someone by WebID

Use this before you add a person from a QR code, to find duplicates:

=== "Through Solid Share"

    ```kotlin
    val match = contacts.contacts.findByWebId(webId, "https://jane.example/profile/card#me")
    if (match?.exists() == true) {
        // The contact is already on the pod: offer to open `match.contact`.
    }
    ```

=== "Direct to the pod"

    ```kotlin
    val match = contacts.contacts.findByWebId(webId, "https://jane.example/profile/card#me")
        .getOrThrow()
    if (match.exists()) {
        // The contact is already on the pod: offer to open `match.contact`.
    }
    ```

!!! warning "This call reads each contact"
    It sends one request for each contact in each address book. Use it one time for one person, and not for a search field. It
    skips an address book that it cannot read.

### Delete a contact

=== "Through Solid Share"

    ```kotlin
    contacts.contacts.delete(webId, bookUri, contactUri)
    ```

=== "Direct to the pod"

    ```kotlin
    contacts.contacts.delete(webId, bookUri, contactUri).getOrThrow()
    ```

The call first removes the document with its photo. Then it removes the entry in the list of the address book, and the entry in
each group. If the first step fails, your app can thus still find the contact.

`contacts.books.delete` removes an address book with everything in it, and its entry in the type index.

## How it flows

This is how your app makes a contact through Solid Share:

```mermaid
sequenceDiagram
    autonumber
    participant App as Your app
    participant Lib as client
    participant Host as Solid Share
    participant Pod as Solid pod

    App->>Lib: contacts.create(webId, bookUri, data)
    Lib->>Host: AIDL createContact(…)
    Note over Host: routes on webId to<br/>the right account's tokens
    Host->>Pod: PUT Person/{uuid}/index.ttl
    Pod-->>Host: 201 Created
    Host->>Pod: PATCH people.ttl (compare-and-set)
    Pod-->>Host: 205 Reset Content
    Host-->>Lib: SolidContact
    Lib-->>App: SolidContact
```

Direct to the pod, the two parts in the middle are not there: your app talks to the pod. The requests to the
pod are the same.

## Errors you'll hit

| What you see | Why | What to do |
|---|---|---|
| `SolidNotLoggedInException` | nobody is signed in with this WebID | let the user sign in again |
| `SolidAppNotFoundException` | Solid Share is not installed | offer to [install it](../start/install-app.md) |
| `NotPermissionException` | your app has no grant for the contacts, or its level is too low | ask again with an `AccessRequest`: see [App access](app-access.md) |
| `403` when you write | the user has no access to this container | the owner of the pod must give it: see [Sharing](sharing.md) |
| The list is empty | the pod has no address book | this is normal for a new pod. Call `books.ensureDefault` |
| `update` removes fields | the call replaces the complete contact | start with the data that is there: `buildUpon { }` |
| A call with a large photo fails | the limit of 1 MB through Solid Share | make the picture smaller first |
| `findByWebId` is slow | it reads each contact | call it one time, and not for a list or a search field |
| A change fails with `Malformed` | the address book names its lists outside its container | correct the links of the book. A read works also without this |

## Under the hood

This part describes what the module does on the pod. You do not need it for the functions above.

<details class="info" markdown id="pod-shape-and-rdf">
<summary>Pod shape and RDF</summary>

The module has the vCard ontology of the W3C and the layout of SolidOS. It is a
[data module](../project/adding-a-data-module.md) with more than one level. Tickets are one flat list, but an address book is a
container with containers in it, and it has three documents of its own:

```
{storage}datamodule/contacts/
└── {bookUuid}/                     ← one address book
    ├── index.ttl#this              ← vcard:AddressBook: owner, title, links to the two lists
    ├── people.ttl                  ← the list of contacts: address and name
    ├── groups.ttl                  ← the list of groups: address and name
    ├── Person/
    │   └── {uuid}/                 ← one container for each contact
    │       ├── index.ttl#this      ← vcard:Individual: the contact
    │       └── photo.jpg           ← the photo
    └── Group/
        └── {uuid}.ttl              ← vcard:Group: one document for each group
```

New address books are in `datamodule/contacts/`. The library finds an address book through the type index, and not through its
path. Thus an address book in the older place `{storage}contacts/` stays where it is, and it continues to work. See
[the reason for this](../project/adding-a-data-module.md#existing-pods-are-not-relocated-and-that-is-a-decision).

The names end with `.ttl`, as in SolidOS. But the module writes the documents as JSON-LD, and the server gives each reader the
format that it asks for. An update keeps the format of the document. The examples below show the triples as Turtle.

#### The book root

`AddressBookEngine.createBook` writes this document:

```turtle
@prefix vcard:   <http://www.w3.org/2006/vcard/ns#> .
@prefix dcterms: <http://purl.org/dc/terms/> .
@prefix acl:     <http://www.w3.org/ns/auth/acl#> .

<https://alice.pod/datamodule/contacts/b1/index.ttl#this>
    a vcard:AddressBook ;
    acl:owner <https://alice.pod/profile/card#me> ;
    dcterms:title "Contacts" ;
    vcard:nameEmailIndex <https://alice.pod/datamodule/contacts/b1/people.ttl> ;
    vcard:groupIndex     <https://alice.pod/datamodule/contacts/b1/groups.ttl> .
```

`people.ttl` has a small entry for each contact, with its name. Your app can thus show the list before it reads the contacts.
`groups.ttl` has the same for the groups, with `vcard:includesGroup`.

The library changes only the lists and the groups in the container of the book. In a shared address book, another person can
write the links. Thus a link to another place must not lead a change of the user to a document outside the book.

The relation `vcard:inAddressBook` is there in both directions. SolidOS and other apps read the first one, from the contact to the
address book. Older versions of this library know only the opposite one. The library reads both.

```turtle
<https://alice.pod/datamodule/contacts/b1/Person/p1/index.ttl#this>
    a vcard:Individual ;
    vcard:fn "Jane" ;
    vcard:inAddressBook <https://alice.pod/datamodule/contacts/b1/index.ttl#this> .

<https://alice.pod/datamodule/contacts/b1/index.ttl#this>
    vcard:inAddressBook <https://alice.pod/datamodule/contacts/b1/Person/p1/index.ttl#this> .
```

#### A contact

This is a contact with all fields. The test `ContactRDFDataTest` has the same data, in the older folder:

```turtle
@prefix vcard: <http://www.w3.org/2006/vcard/ns#> .
@prefix xsd:   <http://www.w3.org/2001/XMLSchema#> .

<https://alice.pod/contacts/book1/Person/p1/index.ttl#this>
    a vcard:Individual ;
    vcard:fn "Dr. Jane A. Doe" ;
    vcard:hasName <https://alice.pod/contacts/book1/Person/p1/index.ttl#name> ;
    vcard:nickname "Janey" ;
    vcard:hasTelephone _:phone0, _:phone1 ;
    vcard:hasEmail _:email0, _:email1 ;
    vcard:hasInstantMessage _:im0, _:im1 ;
    vcard:hasAddress _:addr0, _:addr1 ;
    vcard:bday "1990-04-01"^^xsd:date ;
    vcard:anniversary "2015-06-20"^^xsd:date ;
    vcard:organization-name "NLnet" ;
    vcard:organization-unit "Grants" ;
    vcard:role "Engineer" ;
    vcard:title "Senior Software Engineer" ;
    vcard:note "Met at FOSDEM" ;
    vcard:hasCategory "Friends", "Colleagues" ;
    vcard:hasGender vcard:Female ;
    vcard:hasGeo <geo:52.3676,4.9041> ;
    vcard:hasLanguage _:lang0, _:lang1 ;
    vcard:url _:url0, _:url1 ;
    vcard:hasUID <urn:uuid:2f1c0000-0000-0000-0000-000000000001> ;
    vcard:hasPhoto <https://alice.pod/contacts/book1/Person/p1/photo.jpg> .

<https://alice.pod/contacts/book1/Person/p1/index.ttl#name>
    vcard:family-name "Doe" ;
    vcard:given-name "Jane" ;
    vcard:additional-name "A." ;
    vcard:honorific-prefix "Dr." ;
    vcard:honorific-suffix "PhD" .

_:phone0 a vcard:Cell ; vcard:value "tel:+31612345678" .
_:phone1 a vcard:Work ; vcard:value "tel:+31201234567" .
_:email0 a vcard:Home ; vcard:value "mailto:jane@example.com" .
_:email1 a vcard:Work ; vcard:value "mailto:jane@work.example" .
_:im0    a vcard:Home ; vcard:value "xmpp:jane@jabber.example" .
_:im1    a vcard:Work ; vcard:value "skype:jane.doe" .

_:addr0 a vcard:Address, vcard:Home ;
    vcard:street-address "Kerkstraat 1" ;
    vcard:locality "Amsterdam" ;
    vcard:region "NH" ;
    vcard:postal-code "1017GA" ;
    vcard:country-name "Netherlands" .

_:addr1 a vcard:Address, vcard:Work ;
    vcard:street-address "Science Park 400" ;
    vcard:locality "Amsterdam" ;
    vcard:country-name "Netherlands" ;
    vcard:post-office-box "94079" .

_:lang0 vcard:language "nl" .
_:lang1 vcard:language "en-GB" .

_:url0 a vcard:WebId, vcard:WebID ; vcard:value <https://jane.solidcommunity.net/profile/card#me> .
_:url1 a vcard:Homepage ;           vcard:value <https://jane.example> .
```

`ContactRDFDataTest` checks that all these fields stay the same when the library writes and reads them. `ContactRDF` writes them
in this form:

| Property | How the library writes it |
|---|---|
| The parts of the name | A node with the address `{document}#name`. |
| Phone numbers | `_:phone{n}` with a class, for example `Cell` or `Work`. The value is a `tel:` address without spaces, hyphens and brackets. |
| Email addresses | `_:email{n}` with the class `Home` or `Work`. The value is a `mailto:` address. |
| Instant messages | `_:im{n}` with the class `Home` or `Work`. The value stays exactly as you give it. |
| Postal addresses | `_:addr{n}` with the class `vcard:Address`, and `Home` or `Work`. It has six parts. |
| Web addresses | `_:url{n}` with the class `Home`, `Work`, `Homepage` or `PublicId`. The value is an address, and not a text. |
| The WebID | As a web address, with two classes: `WebId`, and `WebID` for SolidOS. |
| Dates | The text as you give it. Its type is `xsd:dateTime` when there is a `T` in it, and `xsd:date` without it. |
| Gender | One of the five classes of the ontology. |
| Location | A `geo:` address. When you give only `lat,lng`, the library adds `geo:`. |
| Languages | `_:lang{n}` with a BCP 47 tag. The order is the preference of the person. |
| UID | An address. The library writes a different text as `urn:uid:…`, and reads it back as your text. |

A phone number or an address without a class has the type `OTHER`. The library reads a class that it does not know in the same
way, thus no entry of a different app gets lost. The names of the nodes are only numbers, for example `_:phone0`.

</details>

<details class="info" markdown id="the-public-surface-in-full">
<summary>The public surface in full</summary>

`SolidContactsDataModule` has three parts. `getInstance(session)` or `getInstance(resourceManager)` gives it to you:

| Part | Functions |
|---|---|
| `books: AddressBookStore` | `list`, `ensureContainer`, `get`, `create`, `rename`, `delete`, `ensureDefault` |
| `contacts: ContactStore` | `get`, `list`, `create`, `update`, `delete`, `setPhoto`, `removePhoto`, `getPhoto`, `findByWebId`, and the functions for a share |
| `groups: GroupStore` | `create`, `get`, `delete`, `addMember`, `removeMember` |

Each function returns a `SolidResult<T>`. These are the types:

- **`ContactData`** has all fields that you can write. You make it with `contactData { }`, and you change it with `buildUpon { }`.
- **`SolidContact`** is a contact on the pod. It has its address, its ETag, the time of the last change, the address of its
  photo, and its `ContactData`.
- **`Contact`** has only the address and the name. It comes from the list of the address book.
- **`AddressBook`** has the title, the list of its contacts and the list of its groups.

`create` gives a contact the UID `urn:uuid:{contactId}` when you give none.

`ContactStore` is also a `ShareableEntityStore<SolidContact>`, for the module [Sharing](sharing.md). The class of the entity is
`vcard:Individual`. A share is for the container `Person/{uuid}/`, thus the receiver gets the document and the photo.

**A contact cannot be public.** `publicShareTarget` always returns `null`, because the contact has the data of a different
person. With a public share, each person with the link could read it.

</details>

<details class="info" markdown id="how-it-flows-in-detail">
<summary>How it flows in detail</summary>

#### Bootstrapping a book

`AddressBookEngine.createBook` makes the three documents of an address book:

1. It makes the container `{storage}datamodule/contacts/{uuid}/`. When you give no storage, it finds the storage in the profile.
2. It writes the empty documents `people.ttl` and `groups.ttl`.
3. It writes `index.ttl#this` with the owner, the title and the links to the two lists. This is the last document, thus no link
   leads to a document that is not there.
4. It writes the address book into the private type index, or into the public one, for the class `vcard:AddressBook`.

`ensureDefault` returns the first address book of the private type index. If there is none, it makes one with the title
"Contacts". `ensureContainer` only makes the container `datamodule/contacts/`, and returns the address books. It never fails
because a pod is new.

#### Creating a contact with a photo

`ContactEngine.create` and then `setPhoto` do these steps:

1. The library makes a new UUID and the container `{book}Person/{uuid}/`.
2. It writes the contact to `index.ttl#this`.
3. It adds an entry to `people.ttl`, and to the groups that you name.
4. `setPhoto` uploads the picture as `photo.jpg`, or with the ending of its type. Then it writes the link `vcard:hasPhoto`.
5. When the old picture has a different name, the library deletes it at the end.

When `update` changes the name, the library also changes it in `people.ttl` and in each group. Each of these updates has the
condition `If-Match`.

#### Deleting a contact and its group memberships

`ContactEngine.delete` does these steps:

1. It reads the contact, because the call returns it.
2. It deletes the container `Person/{uuid}/` with the document and the photo. When the container also has the files of other
   contacts, only the document and the photo of this contact go. If this step fails, the call fails here, and the entry in the
   list stays.
3. It removes the entry in `people.ttl`.
4. It removes the contact from each group.

`AddressBookStore.delete` does the same for an address book: first the container, and then the entry in the type index. If the first
step fails, the user can still find the address book.

#### Finding a contact inside a shared container

When a different person shares a contact, the receiver gets the container `Person/{uuid}/`. `contacts.findInContainer(ownerWebId,
containerUri)` finds the contact in it. It first looks for `index.ttl`. If this document is not there, it reads each document in the
container, and looks for the class `vcard:Individual`.

</details>

<details class="info" markdown id="failure-behaviour">
<summary>Failure behaviour</summary>

- **A list that is not there is empty.** This is not an error. It is the same for a type index that the user cannot read. An
  address book of another app can also have no list of its contacts.
- **A pod that does not answer gives a failure.** This is true for `books.list`, `contacts.list` and `findByWebId`. An app that
  keeps a copy of the contacts must know the difference: an empty list tells it to delete its copy.
- **One bad contact does not hide the others.** `contacts.list` leaves out a contact that is missing, closed or broken.
- **A photo that does not load is only a problem of the photo.** The contact opens nevertheless, and only `getPhoto` fails.
- **`findByWebId` skips an address book that is missing or closed.** When it finds nobody, the result is an empty
  `ContactMatch`.
- **Two devices can write at the same time.** Each update of a list has the condition `If-Match`. After a `412`, the library reads
  the list again. Thus no device removes the entry of the other one.
- **A delete that stops leaves the entry.** The library first deletes the data, and then the entry. Thus nothing stays on the pod
  that the user cannot find.

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>

The module uses these parts of the [toolkit for data modules](../project/adding-a-data-module.md):

- the type index: `TypeIndexResolver.addInstance` and `removeResource`
- the storage of the user: `requireStorage`
- the pictures: `putAttachment`, `readAttachment` and `deleteTolerant`
- the search in a shared container: `findEntityInContainer`
- the safe update of a document: `casUpdate`

It does not use `EntityCollection`, because this type has one list for one class of entities. An address book has two lists, and
two kinds of entities.

Your app can use these parts:

- **`ShareableEntityStore`** for a share of a contact, with its type and its name.
- **`contactData { }`** for each source of contacts, for example the phone, a `.vcf` file or a QR code.
- **The module `client`** has the same three parts, for an app that goes through Solid Share.

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>

`ContactEngineTest`, in `contacts`, uses a pod in memory. It checks each function, a new pod without address books, and the order of
the steps in a delete.

These tests are in `contacts-model`:

| File | What it checks |
|---|---|
| `ContactRDFDataTest` | Each field stays the same when the library writes and reads it. |
| `SolidOsFormatTest` | The library reads and writes the documents of SolidOS. |
| `AddressBookRDFTest` | An address book with missing parts does not stop the app. |
| `ContactForeignTypeTest` | A class that a different app wrote stays. |
| `ContactRDFEncodingTest` | Special characters in a phone number, an email address or a UID. |

The tests of the client, `ContactsIpcTest` in `client`, check the way through Solid Share.

</details>

<details class="info" markdown id="specifications-implemented">
<summary>Specifications implemented</summary>

- [vCard Ontology](https://www.w3.org/TR/vcard-rdf/) of the W3C: the terms for a contact. There are two differences. Phone numbers
  and similar entries are nodes with a class and a value, as in SolidOS. The terms for the address book, for example
  `vcard:AddressBook` and `vcard:inAddressBook`, come from SolidOS and not from the ontology.
- [Address book convention](https://pdsinterop.org/conventions/addressbook/): the documents of an address book, as SolidOS writes
  them.
- [RFC 6350](https://www.rfc-editor.org/rfc/rfc6350), vCard 4.0: the meaning of the fields. The module has no `RELATED`, `TZ`, `KEY`,
  `LOGO` and `SOUND`. When a contact on the pod has them, an update does not remove them.
- [Solid type index](https://github.com/solid/type-indexes): where the address books are.

</details>
