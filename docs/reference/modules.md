---
title: Modules
description: Each artifact of Solid Services - what it has, its packages, its platforms, and the modules that it brings.
---

# Modules

All artifacts have the group `com.erfangholami.solidservices` and the same version. The name of an artifact is
the name of its module. If you do not know which ones you need, read
[Choose your modules](../start/modules.md).

```mermaid
graph BT
    core["core"] --> rdf["rdf-core · rdf-turtle · rdf-jsonld"]
    http --> core
    auth --> http
    resources --> http
    notifications --> resources
    sharing --> notifications
    datamodule --> resources
    contacts --> datamodule
    tickets --> datamodule
    host --> auth
    host --> sharing
    host --> contacts
    host --> tickets
    host --> ipc
    client --> ipc
    ipc --> core
```

An arrow points to a module that the other module brings. Your app gets it, and you can use its types.

Four modules are not in the picture. The three modules with models (`sharing-model`, `contacts-model`,
`tickets-model`) come with `sharing`, `contacts`, `tickets` and `ipc`. The module `compose` stands alone.

## The pod

| Module | What it has | Platforms | Brings |
|---|---|---|---|
| `auth` | The sign-in with Solid-OIDC, the accounts and their tokens, and the keys. Start with `Authenticator` or `SolidAccounts`. | Android, iOS | `http` |
| `resources` | `SolidResourceManager`: read, write, patch, list, copy and stream. It also has the code for access control and for type indexes. | Android, iOS | `http` |
| `notifications` | `NotificationTransport`: the inbox of a WebID, and the live changes of a resource. | Android, iOS | `resources` |
| `sharing` | `SharingManager` and `NotificationsManager`: shares, share links, and the messages about them. | Android, iOS | `sharing-model`, `notifications`, `resources` |
| `contacts` | `SolidContactsDataModule`: address books, contacts and groups. | Android, iOS | `contacts-model`, `datamodule` |
| `tickets` | `SolidTicketsDataModule`: tickets and passes. | Android, iOS | `tickets-model`, `datamodule` |
| `datamodule` | The engine below `contacts` and `tickets`, for a [kind of data of your own](../project/adding-a-data-module.md). It needs the opt-in `@InternalSolidApi`. | Android, iOS | `resources` |
| `http` | `SolidSession`, and the code that signs and sends a request. | Android, iOS | `core` |
| `core` | The types that all modules use: resources, results, errors, access modes, vocabularies, telemetry. | Android, iOS | `rdf-core`; also `rdf-turtle` and `rdf-jsonld`, but only at run time |

## RDF

| Module | What it has | Platforms | Brings |
|---|---|---|---|
| `rdf-core` | `RdfQuad`, `Iri`, and `RdfFormat`, the interface for a syntax. It has no parser. | JVM, Android, iOS | – |
| `rdf-turtle` | Turtle, N-Triples and N-Quads | JVM, Android, iOS | `rdf-core` |
| `rdf-jsonld` | JSON-LD 1.1 | JVM, Android, iOS | `rdf-core` |

These modules know nothing about Solid. You can use them alone: see [RDF](../build/rdf.md).

## Through Solid Share

| Module | What it has | Platforms | Brings |
|---|---|---|---|
| `client` | `Solid` and its clients: the sign-in, resources, sharing, notifications, contacts and tickets, all through Solid Share. | Android | `ipc` |
| `host` | What an app needs to be the other side of `client`, as Solid Share is. | Android | `auth`, `resources`, `sharing`, `contacts`, `tickets`, `ipc` |
| `ipc` | The contract between the two: the AIDL files, `SolidHostContract`, and the types of a grant. | Android | `core` and the modules with models |

## The other modules

| Module | What it has | Platforms | Brings |
|---|---|---|---|
| `compose` | `SignInButton`, the button "Sign in with Solid" for Jetpack Compose. It needs no other module of this library. | Android | – |
| `contacts-model` | The types of contacts, and their RDF (vCard). | Android, iOS | `core` |
| `tickets-model` | The types of tickets, and their RDF (schema.org). | Android, iOS | `core` |
| `sharing-model` | The types of shares and of the messages about them, and their RDF. | Android, iOS | `core` |
| `bom` | The versions of all modules, for `platform(…)`. | all | – |

A module with models has no code that talks to a pod. Thus `client` can use the types of a contact without the
code of `contacts`.

## Names and packages

The package of a module follows its name, below `com.erfangholami.solidservices`:

| Module | Package |
|---|---|
| `auth` | `com.erfangholami.solidservices.auth` |
| `contacts-model` | `com.erfangholami.solidservices.contacts.model` |
| `rdf-core` | `com.erfangholami.solidservices.rdf` |
| `rdf-turtle` | `com.erfangholami.solidservices.rdf.turtle` |

`core` has a package for each group of its types: `core.resource`, `core.result`, `core.access`,
`core.profile`, `core.http`, `core.rdf`, `core.vocab`, `core.typeindex`, `core.telemetry` and `core.util`.

A package with the name `implementation` or `internal` is not for your app. Its public declarations have the
annotation `@InternalSolidApi`, and the compiler stops your build when you use one of them. They can change
in each version.

## Without Gradle

The artifact `resources` holds only the metadata for Gradle, and Gradle selects the file for your platform. A
build tool that reads only the POM needs the name of the platform too:

| You build for | Artifact |
|---|---|
| Android | `resources-android`. The modules `client`, `host`, `ipc` and `compose` have no such ending. |
| the JVM (only RDF) | `rdf-turtle-jvm` |
| iOS | `resources-iosarm64`, `resources-iossimulatorarm64` |

## All artifacts

The badges show the newest version on Maven Central.

| | |
|---|---|
| `client` | [![client](https://img.shields.io/maven-central/v/com.erfangholami.solidservices/client.svg?label=client)](https://central.sonatype.com/artifact/com.erfangholami.solidservices/client) |
| `auth` | [![auth](https://img.shields.io/maven-central/v/com.erfangholami.solidservices/auth.svg?label=auth)](https://central.sonatype.com/artifact/com.erfangholami.solidservices/auth) |
| `resources` | [![resources](https://img.shields.io/maven-central/v/com.erfangholami.solidservices/resources.svg?label=resources)](https://central.sonatype.com/artifact/com.erfangholami.solidservices/resources) |
| the others | [Search in the group on Maven Central](https://central.sonatype.com/namespace/com.erfangholami.solidservices) |
