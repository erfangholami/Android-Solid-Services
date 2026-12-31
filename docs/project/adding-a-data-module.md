---
title: Add a data module
description: Keep a kind of data of your own on a pod - with its container, its list, its files and its shares - in approximately 100 lines.
---

# Add a data module

A data module reads and writes one kind of data on a pod: contacts, tickets, or the kind that you add. All data
modules do the same things. They have a container, they register it so that an app finds it again, and they
keep a list of all entries. The module `datamodule` has the code for all of this, thus your module has only
the parts that are special for your data.

This page adds bookmarks to a pod: a title and a web address. The code on this page is a test of the
library, [`Bookmarks.kt`](https://github.com/erfangholami/Android-Solid-Services/blob/dev/datamodule/src/commonTest/kotlin/com/erfangholami/solidservices/datamodule/example/Bookmarks.kt).
Thus it compiles, and it does what this page says.

## Two places for your module

=== "In your own app"

    ```kotlin title="build.gradle.kts"
    kotlin {
        compilerOptions {
            optIn.add("com.erfangholami.solidservices.core.InternalSolidApi")
        }
    }

    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:auth")
        implementation("com.erfangholami.solidservices:datamodule")
    }
    ```

    !!! warning "The engine can change in each version"
        The types of the engine have the annotation `@InternalSolidApi`. This is why the build file needs the
        line with `optIn`. A new version of the library can change them. If you do not want this, write
        your module with `SolidResourceManager` alone: see [Resources](../build/resources.md).

=== "In this repository"

    Make two modules, for example `bookmarks-model` and `bookmarks`:

    | Module | Plugins | Depends on | Has |
    |---|---|---|---|
    | `bookmarks-model` | `solidservices.parcelize`, `solidservices.publication` | `core` | the types and their RDF |
    | `bookmarks` | `solidservices.multiplatform`, `solidservices.publication` | `bookmarks-model`, `datamodule` | the interface and its code |

    `ipc` and `client` need only the types, thus the types are in a module of their own. Add both modules to
    `settings.gradle.kts` and to the table `LAYERS` in `LayeringTest`. The BOM and the API reference find them
    on their own.

## Write your module { #adding-a-module }

Write all of it in `commonMain`. Then it works on Android and on iOS.

### 1. The type { #the-type }

```kotlin
--8<-- "datamodule/src/commonTest/kotlin/com/erfangholami/solidservices/datamodule/example/Bookmarks.kt:model"
```

### 2. The document of one entry { #the-document }

This class changes your type to RDF, and RDF to your type. This is the part that only you can write.

```kotlin
--8<-- "datamodule/src/commonTest/kotlin/com/erfangholami/solidservices/datamodule/example/Bookmarks.kt:entity"
```

!!! tip "Look for a vocabulary first"
    Other apps can read your data only when they know its words. [Linked Open Vocabularies](https://lov.linkeddata.es/)
    has a search for them. Use a word of your own only when there is no word for it.

`addQuad` and `addQuadLiteral` replace the old value of a property. For a property with more than one value,
give them `maxNumber`.

### 3. The list { #the-list }

A list has one row for each entry, with the data that a screen shows first. Thus an app gets the complete list
with one request.

```kotlin
--8<-- "datamodule/src/commonTest/kotlin/com/erfangholami/solidservices/datamodule/example/Bookmarks.kt:index"
```

### 4. The description { #the-description }

```kotlin
--8<-- "datamodule/src/commonTest/kotlin/com/erfangholami/solidservices/datamodule/example/Bookmarks.kt:spec"
```

| Field | Its use |
|---|---|
| `registeredTypeIri` | The class in the type index. The type index tells an app where the list of this class is. |
| `entityTypeIri` | The class of one entry. A receiver looks for it in a shared container. |
| `rootSuffix` | The place for a new collection, below `datamodule/`. |
| `entityDocumentName`, `entityFragment` | The name of the document of an entry, and the name of the entry in it. |
| `indexDocumentName` | The name of the list. |
| `indexCodec`, `newIndex` | The class of the list, and a function that makes an empty one. |

### 5. The interface for the app { #the-interface }

```kotlin
--8<-- "datamodule/src/commonTest/kotlin/com/erfangholami/solidservices/datamodule/example/Bookmarks.kt:store"
```

- **`registerRdf` is necessary.** On iOS, Kotlin cannot make an object from only the name of its class. Thus the
  library has a table with a function for each class.
- **`solidCatching`** changes an exception to a `SolidResult`, and it lets a cancellation go through.
- **The document comes first, and the row after it.** If the connection stops between the two steps, the list
  has no row without a document.

### 6. Use it { #use-it }

```kotlin
val bookmarks = BookmarkStore(SolidResourceManager.getInstance(authenticator))

bookmarks.add(webId, "Solid", "https://solidproject.org/").getOrThrow()
val all = bookmarks.list(webId).getOrThrow()
```

### 7. Offer it through Solid Share { #through-solid-share }

Do you want that other apps use the module through Solid Share? Then it needs a place in this repository, and
three parts for Android:

1. `ipc`: an AIDL interface with your verbs, and a method for it in `ISolidDataModulesService`. All verbs use
   the callbacks that are already there.
2. `host`: a binder that calls your module. Each verb goes through the `AccessGuard` first. Use the
   functions in `AidlDispatch.kt`.
3. `client`: a class with the same verbs. Use the bridges in `CallbackBridges.kt`.

Add an entry to `DataModuleId` too. The user then sees your module on the consent screen.

## What you get from the engine { #what-you-get }

| You call | It does |
|---|---|
| `ensureIndex` | finds the list of the user. If there is none, it makes the container and the list, and registers them. |
| `indexes` | gives the addresses of all lists of this class, from both type indexes |
| `readIndexes` | reads all these lists, for a function that shows the entries. It fails when the pod does not answer. |
| `allocateEntity` | makes a container with a new name for an entry |
| `readIndex`, `updateIndex` | reads the list, or changes it without losing the change of another device |
| `indexFor` | finds the list that has an entry. The result is `null` when the entry is in no list of the user, for example a shared entry. |
| `findEntity` | finds the entry in a container that another person shared |
| `putAttachment`, `readAttachment` | writes or reads a file of an entry. The file has the name of its role, for example `photo.jpg`, thus a new photo replaces the old one. |
| `deleteTolerant` | deletes, and accepts that the resource is already gone |
| `isPartOfEntity` | says whether an address is in the container of an entry. Ask it before you change or delete a resource that a document names. |
| `requireStorage` | gives the storage that the caller selected, or the one of the profile |

## Pod shape

All modules put new containers below one folder of the pod:

```
{storage}
├── datamodule/
│   ├── bookmarks/
│   │   ├── index                ← the list, registered in the type index
│   │   └── {uuid}/              ← a container for each entry
│   │       └── bookmark         ← the document, with the entry #this
│   ├── tickets/
│   │   ├── index
│   │   └── {uuid}/
│   │       ├── ticket
│   │       ├── artifact.pkpass
│   │       └── logo.png, strip.png, …
│   └── contacts/
│       └── {uuid}/              ← an address book
│           ├── index.ttl        ← the book, #this
│           ├── people.ttl       ← the list of its contacts
│           ├── groups.ttl
│           └── Person/{uuid}/
│               ├── index.ttl    ← the contact, #this
│               └── photo.jpg
└── solidshare/                  ← the lists of the shares; this is not a data module
```

- **An entry has a container of its own.** Thus one share includes the document and its files.
- **The names `index`, `bookmark` and `ticket` have no ending.** The pod can give the same document as Turtle
  or as JSON-LD. An ending would be wrong for one of them.
- **Contacts have more levels**, because the layout is the one of SolidOS.

### An old collection stays where it is { #existing-pods-are-not-relocated-and-that-is-a-decision }

A pod can have a collection at another place: from an old version, or from another app. The module uses it
there, and it moves nothing. This is on purpose. The address of a resource is its identity. If the module
moved a container, each share, each link and each access rule for it would be wrong.

For this reason, a module never makes an address from a path. It asks the
[type index](../build/type-index.md), and goes to the address that it gets.

## Failure behaviour

- **A `404` is not a failure.** A pod without a list gives an empty list. A delete of something that is not
  there is correct.
- **A pod that does not answer is a failure.** Never change it to an empty list. An app can keep a copy of the
  data, and an empty list tells it to delete this copy. `readIndexes` leaves out only a list that is missing,
  closed or broken.
- **Two devices can start at the same time.** If another device made the list first, `ensureIndex` uses it.
- **A change of the list is conditional.** `updateIndex` reads the list, changes it, and writes it with
  `If-Match`. If another device was faster, it starts again.
- **Without a storage, nothing is written.** `requireStorage` fails, and the message has the WebID.
- **A link can name each address.** Another person or app can write a document of your module. Change or delete a linked
  resource only when `isPartOfEntity` gives `true`.

## Tests

`EntityCollectionTest` has the tests for the engine, and `BookmarksTest` for the example on this page. Both use
`inMemoryPod(…)` from the module `testing`. It has an identity and both type indexes, thus a test starts at its
first real step. The module `testing` is not on Maven Central.

## Specifications

- [Solid Protocol](https://solidproject.org/TR/protocol): containers, and the identity of a resource.
- [Solid type index](https://github.com/solid/type-indexes): how an app finds data by its class.
- [Shape Trees](https://shapetrees.org/TR/specification/): the library does not use them. The `CollectionSpec`
  describes the layout of a module in code.
