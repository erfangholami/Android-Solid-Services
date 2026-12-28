---
title: Upgrade to 1.0.0
description: The way from Android Solid Services 0.8 or older to Solid Services 1.0.0 - new names, new modules, a script that does most of the work, and the versions that fit together.
---

# Upgrade to 1.0.0

**Android Solid Services is now Solid Services.** Version 1.0.0 has a new name, new modules and support for iOS.
Your code stays nearly the same. The names of the packages and of the artifacts change, and a script changes them
for you.

| | Before | Now |
|---|---|---|
| Name | Android Solid Services | Solid Services |
| Maven group and packages | `com.erfangholami.androidsolidservices` | `com.erfangholami.solidservices` |
| Artifacts | `client`, `api`, `host`, `shared` | [19 modules](../reference/modules.md) and a BOM: take only those that you need |
| Platforms | Android | Android and iOS |

This page starts at version 0.8. If your version is older, read [From 0.7 or older](#from-07-or-older) first. The
page [Releases](releases.md) has the complete list of changes.

## Which versions fit together

An app with `client` and Solid Share talk to each other. With 1.0.0, the names of their messages change. Thus both
must have the new version.

| Your app | The app that holds the accounts | Works |
|---|---|---|
| `client` 1.0 | a Solid Share with `host` 1.0 | yes |
| `client` 1.0 | Solid Share 0.5 (`host` 0.8) | no: `SolidAppOutdatedException` |
| `client` 0.8 | a Solid Share with `host` 1.0 | no: `SolidServiceConnectionException` after ten seconds |
| `client` 0.8 | Solid Share 0.5 (`host` 0.8) | yes |
| `client` 0.7 or older | the Android Solid Services app 0.7.2 | yes |

!!! warning "Release your app after Solid Share"
    Publish your app with `client` 1.0 when a Solid Share with `host` 1.0 is in the store. A user with an old Solid
    Share gets a `SolidAppOutdatedException`. Show the text "Update Solid Share" then, with the Intent from
    `Solid.hostInstallIntent(context)`.

An app that signs in itself does not use Solid Share, thus this table is not important for it.

## Upgrade an app

### 1. Prepare

1. Commit your work. The script changes many files.
2. Use `compileSdk` 37 and `minSdk` 26 or higher, and Java 17 or newer.
3. If your build uses Hilt, use Hilt 2.60.1 and `androidx.hilt` 1.4.0 or newer. An older version cannot read classes
   of the current Kotlin.

### 2. Change the names

Get the script [migrate-to-1.0.0.py](migrate-to-1.0.0.py). It needs only Python 3. It uses no network, and it changes
only files in the folder of your project.

```sh
python3 migrate-to-1.0.0.py path/to/your/project           # shows the changes
python3 migrate-to-1.0.0.py path/to/your/project --write   # writes them
```

The script changes the names in Kotlin, Java, XML and R8 files. At the end, it tells you:

- the places that you must change by hand
- the lines in your build files that name the old artifacts
- the artifacts that your code needs now

### 3. Change your build files

Use the artifacts from the list of the script:

```kotlin title="build.gradle.kts"
dependencies {
    --8<-- "bom.kts"
    implementation("com.erfangholami.solidservices:client")   // for example
}
```

| Your code uses | Before | Now |
|---|---|---|
| Solid Share | `client` | `client` |
| the sign-in button | `client` | `compose` |
| a sign-in of its own | `api` | `auth` |
| files, containers, documents, access rules | `api` | `resources` |
| shares and their notifications | `api` | `sharing` |
| the inbox and live updates | `api` | `notifications` |
| contacts | `api` | `contacts` |
| tickets | `api` | `tickets` |
| the services for other apps | `host` | `host` |
| only the types | `shared` | `core`, `sharing-model`, `contacts-model`, `tickets-model` |

[Choose your modules](../start/modules.md) helps you to find the correct ones.

### 4. Change the rest by hand

Build your app. Most apps are ready now. If not, look here:

=== "Your app uses `client`"

    | What changed | What to do |
    |---|---|
    | `SignInButton` is in the module `compose` | add this artifact |
    | `SolidAppOutdatedException` is new | add it to each `when` that has all types of `SolidException` |
    | `Solid.isHostInstalled` gives `false` for an old Solid Share | nothing: offer the install Intent, as before |
    | `AuthorizeWithSolid` gives a failure when there is no usable Solid Share | handle `SolidSignInResult.Failed`. Before, the start of the activity threw an exception. |
    | `client` does not bring Compose and AppAuth any more | add them to your own dependencies, if your code uses them |
    | A list fails when the pod does not answer | handle the `SolidException`. Before, the lists of tickets, address books and messages were empty then. |
    | `ensureInbox`, and each call on a document with access rules (`.acl`, `.acr`), needs Full access | ask for this level, or remove the call. See [App access](../build/app-access.md). |
    | `Solid` is an `object` | in Java, write `Solid.INSTANCE` in place of `Solid.Companion` |

=== "Your app uses `api`"

    | What changed | What to do |
    |---|---|
    | `SharingException` is gone | read the `SolidError` of the result: [Errors](../reference/errors.md) has the types |
    | The parameter `auth` of `getInstance` is now `session` | change the name, if you write it. You still give your `Authenticator`. |
    | `encodeUri` and `encodeUriString` are gone | use `encodeIri`. It takes and gives a `String`. |
    | `IriUtils.toUriOrNull` is gone | use `Iri.parse` of `rdf-core`, or `java.net.URI` in your own code |
    | `addressBookUriForContact` is gone | keep the address of the book next to the contact |
    | `getEntity()` of an RDF resource writes the format of `getContentType()` | look at the content type first. Before, the text was always JSON-LD. |
    | `RDFResource.parseJsonLd` has no parameter `i18nDirection` | remove the argument. The function does not use the network: a document with an unknown remote context gives an `RdfDocumentRequiredException`. |
    | The constructors with a `Parcel` are gone | read the parent with its `CREATOR`, and copy the values |
    | `StreamingResource` is an `AutoCloseable` | nothing, if you use it with `use { }` |
    | `SolidNonRDFResource.getCreatedTime` is gone | it was always empty |
    | A malformed address gives `SolidError.Malformed` | remove the `catch` for `IllegalArgumentException` |
    | A list fails when the pod does not answer | handle the failure. Before, the lists of tickets, address books and messages were empty then. |
    | `listContainer` sends one request | add `enrichWithHead = true`, if your code reads `headMetadata` of a member |
    | The errors of a sign-in have the class `OidcException` | change the filters of your crash reports, if they name `AuthorizationException` of AppAuth |

=== "Your app uses `host`"

    | What changed | What to do |
    |---|---|
    | The actions of the services have new names | the script changes them in your manifest |
    | `host` needs no R8 rule | remove the rules for the library, Titanium, `jakarta.json` and JJWT |
    | An app with `client` 0.8 cannot connect | tell the developers of these apps to update |

### 5. Test

Test the release build of your app, because R8 changes only this one. Use the Solid Share from the store, and not a
build of your own.

## What your users see

- **They stay signed in.** An app with `auth` reads the sessions that `api` 0.8 wrote.
- **The apps keep their access.** Solid Share reads the access that the user gave to other apps before.
- **Nothing on the pod changes.** All documents, containers and shares stay as they are.

## All packages, old and new { #packages }

The script knows this table. You need it only when you change a name by hand.

??? note "Show the table"

    The common part is not in the table: `com.erfangholami.androidsolidservices.` at the left side, and
    `com.erfangholami.solidservices.` at the right side.

    | Before | Now |
    |---|---|
    | `api.auth` | `auth`. `SolidSession` is in `http`. |
    | `api.resource` | `resources`. `StreamingResource` is in `http`. |
    | `api.sharing` | `sharing` |
    | `api.notifications` | `sharing.notifications`. `NotificationTransport` and `RawNotification` are in `notifications`. |
    | `api.datamodule` | `datamodule` |
    | `api.datamodule.contacts` | `contacts` |
    | `api.datamodule.tickets` | `tickets` |
    | `client`, `client.sdk` | `client` |
    | `client.ui` | `compose` |
    | `host.…` | `host.…` |
    | `shared.host`, `shared.ipc`, `shared.model.auth` | `ipc` |
    | `shared.model.grant` | `ipc.grant` |
    | `shared.model.datamodule` | `datamodule`. `DataModuleId` is in `ipc.grant`. |
    | `shared.model.profile` | `auth`. `WebId` is in `core.profile`. |
    | `shared.model.resource` | `core.resource`. `AccessProbe` is in `core.access`, and `RdfQuad` is in `rdf`. |
    | `shared.model.access` | `core.access` |
    | `shared.model.typeindex` | `core.typeindex` |
    | `shared.model.sharing` | `sharing.model`. `ShareMode` and `ShareReceiver` are in `core.access`. |
    | `shared.model.contacts` | `contacts.model`. The names of files and containers are in `contacts`. |
    | `shared.model.tickets` | `tickets.model`. The names of files and containers are in `tickets`. |
    | `shared.rdf.patch` | `core.rdf` |
    | `shared.rdf.sharing` | `sharing.model.rdf` |
    | `shared.rdf.contacts` | `contacts.model.rdf` |
    | `shared.rdf.tickets` | `tickets.model.rdf` |
    | `shared.result` | `core.result`. `ExceptionsErrorCode` is in `ipc`. |
    | `shared.http` | `core.http` |
    | `shared.telemetry` | `core.telemetry` |
    | `shared.util` | `core.util` |
    | `shared.vocab` | `core.vocab`. The vocabularies of the shares are in `sharing.model`. |

## From 0.7 or older

Do the steps of your version first, and of each version after it. Use the names of the old version there: the script
changes them at the end.

??? note "From 0.7"

    This is the largest step for an app with `client`, because the app that holds the accounts changes. Before, it was
    the Android Solid Services app. From 0.8, it is [Solid Share](https://solidshare.app). Your users install Solid
    Share, sign in, and approve your app again. [Migrating from 0.7](releases.md#migrating-from-07) has all steps:

    - Ask for the access that you need: `AuthorizeWithSolid` takes an `AccessRequest`. Read the approved access from
      `SolidSignInResult.Authorized.grant`.
    - `NotPermissionException` now means "your app did not get this access".
    - `getAccount` and `disconnectFromSolid` are `suspend` functions.
    - `getInstance(context, hasInstalled…)` is `getInstance(context)`.
    - `requestLogin` is gone.

??? note "From 0.6"

    - **Contacts have three parts**: `contacts.books`, `contacts.contacts` and `contacts.groups`. `NewContact` and
      `FullContact` are gone. Make a `ContactData` with `contactData { }`, or change one with `buildUpon { }`.
    - **`ContactStore.update` replaces the contact.** It removes each value that is not in your `ContactData`. Thus
      start with the contact from the pod.
    - **`getAccount(webId)`** has the WebID as its parameter.
    - **New data is in the folder `datamodule/` of the pod.** Old data stays at its place, and the library finds it
      there.

??? note "From 0.5"

    - **All functions give a `SolidResult<T>`** with a typed `SolidError`.
    - **All addresses are a `String`**, and not a `java.net.URI`. Give the address as it is: the library encodes it.
    - `Profile` is `SolidAccount`, the tickets are behind `TicketStore`, and `ContactStore.getAll` is `list`.

??? note "From 0.4 or older"

    The names changed one time before, with 0.4.1. Change them to the names of 0.8, and then use the script:

    | Before | In 0.8 |
    |---|---|
    | `com.pondersource.solidandroidclient` | `com.erfangholami.androidsolidservices.client` |
    | `com.pondersource.solidandroidapi` | `com.erfangholami.androidsolidservices.api` |
    | `com.pondersource.shared` | `com.erfangholami.androidsolidservices.shared` |

    First raise `compileSdk` and update Hilt, and commit this. Your app still builds with the old library then. Change
    the names after that.

## Versions from now on

The project uses [Semantic Versioning](https://semver.org). A version 1.x does not break your code, and a version with
an incompatible change is 2.0. Declarations with the annotation `@InternalSolidApi` are not a part of this promise.

Do you see something that is not on this page? Please
[open an issue](https://github.com/erfangholami/Android-Solid-Services/issues).
