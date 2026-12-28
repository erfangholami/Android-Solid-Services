---
title: Architecture
description: The layers of Solid Services, the rules between them, the code of each platform, and the border between two apps.
---

# Architecture

Solid Services is a set of small modules in layers. Each layer knows only the layers below it. This page shows
the layers, the rules that keep them apart, and the places where you can replace a part.

The page [Modules](../reference/modules.md) has the list of all artifacts.

## The layers

```mermaid
graph TD
    subgraph APPS ["Through another app - Android"]
        client
        host
        ipc
    end
    subgraph DATA ["Kinds of data - Android, iOS"]
        contacts
        tickets
        datamodule
    end
    subgraph POD ["The pod - Android, iOS"]
        sharing
        notifications
        resources
        auth
        http
    end
    subgraph BASE ["Types - Android, iOS"]
        core
        models["contacts-model · tickets-model ·<br/>sharing-model"]
    end
    subgraph RDF ["RDF - JVM, Android, iOS"]
        turtle["rdf-turtle"]
        jsonld["rdf-jsonld"]
        rdfcore["rdf-core"]
    end

    client --> ipc
    host --> ipc
    host --> contacts
    host --> tickets
    host --> sharing
    host --> auth
    ipc --> models
    contacts --> datamodule
    tickets --> datamodule
    datamodule --> resources
    sharing --> notifications
    notifications --> resources
    resources --> http
    auth --> http
    http --> core
    models --> core
    core --> rdfcore
    core -.-> turtle
    core -.-> jsonld
    turtle --> rdfcore
    jsonld --> rdfcore
```

| Layer | Its work |
|---|---|
| **RDF** | Text to statements, and statements to text. It knows nothing about Solid. |
| **Types** | What a resource, a result, an error, a contact or a share is. It sends no request. |
| **The pod** | Sessions, signed requests, resources, the inbox, access control and sharing. |
| **Kinds of data** | A container, an index and documents for one kind of data, for example contacts. |
| **Through another app** | The border between two processes on Android. `client` asks, and `host` answers. |

The two ways to a pod use the same code. Direct to the pod, it runs in your app. Through Solid Share, it runs in
Solid Share, behind the module `host`.

## The rules

A test, `LayeringTest`, checks these rules in each build:

1. **A module uses only the modules of its row in the table `LAYERS`.** Thus nobody adds a dependency by
   accident.
2. **The code of a module is in the package of the module.** `contacts-model` has
   `com.erfangholami.solidservices.contacts.model`. Two modules never share a package.
3. **What is public in a package `implementation` or `internal` has the annotation `@InternalSolidApi`.**
   Kotlin has no visibility for a group of modules. The annotation makes the compiler refuse such code in an
   app.
4. **Only `SolidRdf.kt` names the RDF parsers.** All other code uses the interface of `rdf-core`.
5. **Only the two engines name an HTTP library**, and one small file that loads a picture.
6. **The code has no comments, except KDoc** on public declarations.

`checkKotlinAbi` protects the public API of each multiplatform module. It compares the API with a file in
the folder `api` of the module. When you change the API on purpose, record it with `updateKotlinAbi`.

## Parts that you can replace

Common code never speaks to a platform or to a parser directly. It speaks to a small interface, a **port**.
Each port has one adapter for each platform.

| Port | Module | Android | iOS |
|---|---|---|---|
| `RdfFormat` | `rdf-core` | `TurtleFormat`, `JsonLdFormat`, … | the same |
| `HttpEngine` | `http` | `OkHttpEngine` | `UrlSessionEngine` |
| `ProofKeyStore`, the DPoP keys | `auth` | `KeystoreProofKeys` | `KeychainProofKeys` |
| `SessionStore`, the accounts | `auth` | `DataStoreSessionStore` | `KeychainSessionStore` |
| the browser for the sign-in | `auth` | the activities of AppAuth | `WebAuthenticationBrowser` |
| `AccessBackend`, the access rules of a pod | `resources` | `WacBackend`, `AcpBackend` | the same |

- **The parsers are for you to replace.** An app can install a parser of its own with one line: see
  [Replace or add a syntax](../build/rdf.md#replace-or-add-a-syntax).
- **The other ports are internal for now.** A new HTTP library or a new platform needs a new adapter in this
  repository, and no change in the common code.

### What common code uses in place of Java types

Common code has no `java.io` and no `android.os`. `core` has these types in their place:

| In common code | On Android | On iOS |
|---|---|---|
| `core.io.InputStream`, `IOException` | the types of `java.io` | small classes of the library |
| `core.parcel.CommonParcelize`, `CommonParcelable` | `@Parcelize` and `Parcelable` | nothing |
| `core.resource.ResourceClass<T>` | `Class<T>` | `KClass<T>` |
| `rdf.Iri` | a class of the library that follows RFC 3986 | the same |

An Android app thus gets a normal `java.io.InputStream` and normal parcels.

## Add a feature

Each feature is a module of its own. To add one:

1. **Is it a new kind of data on a pod?** Then use the engine in `datamodule`: see
   [Adding a data module](adding-a-data-module.md). Most of the code is already there.
2. In all other cases, make a module with the plugin `solidservices.multiplatform`, and write it on top of
   `resources`. It sends each request through `SolidResourceManager`, and it knows no platform.
3. Put the public interface into the package of the module, and all other code below `implementation`.
4. Must an app use the feature through Solid Share too? Then put its types into a module `<name>-model`. `ipc`
   needs these types, and it must not get the code for the pod.
5. Add the module to `settings.gradle.kts` and to the table `LAYERS`. The BOM, the API reference and the
   workflows find it on their own.

[Contributing](contributing.md) has the commands for the build.

## The border between two apps

An app with `client` never talks to the pod. It binds to one of five services of Solid Share.

```mermaid
graph LR
    subgraph "Your app"
        C["client"]
    end
    subgraph "Solid Share"
        SVC["Binders of host"]
        GUARD["AccessGuard<br/>with the grant of your app"]
        LIB["resources · sharing ·<br/>contacts · tickets"]
        SVC --> GUARD
        GUARD --> LIB
    end
    POD["Pod server"]

    C -- "AIDL" --> SVC
    LIB -- "HTTPS" --> POD
```

| Entry point in `client` | Action in `SolidHostContract` | Binder in `host` | Its work |
|---|---|---|---|
| `Solid.getSignInClient()` | `ACTION_AUTHENTICATOR_SERVICE` | `AuthenticatorBinder` | the session, and the grant of the app |
| `Solid.getResourceClient()` | `ACTION_RESOURCE_SERVICE` | `ResourceBinder` | resources |
| `Solid.getContactsDataModule()`, `getTicketsDataModule()` | `ACTION_DATA_MODULES_SERVICE` | `DataModulesBinder` | contacts and tickets |
| `Solid.getSharingClient()` | `ACTION_SHARING_SERVICE` | `SharingBinder` | shares |
| `Solid.getNotificationsClient()` | `ACTION_NOTIFICATIONS_SERVICE` | `NotificationsBinder` | the inbox |
| `AuthorizeWithSolid` | `ACTION_AUTHORIZE` | an activity of the host | the consent of the user |

- **The action finds the service**, and not the name of a class. Thus the host can move and rename its
  classes.
- **`client` checks the host.** It compares the signing key of Solid Share with the key that it knows.
- **`host` checks each call** against the grant of the calling app. Android tells it which app calls. See
  [App access](../build/app-access.md).
- **One envelope carries each result**: `IpcEnvelope`, a `Bundle` with a value or an error code.

### The wire format

The names of the classes, the order of their fields in a parcel, and the names of the AIDL files are a wire
format. Two apps on a phone can have two versions of the library, thus a change of the wire format breaks
them.

- `ParcelGoldenTest` compares each parcel with the bytes in `parcels-1.0.0.txt`. If it fails, do not record
  the file again: change the code.
- R8 must not rename the models. `core` brings the rule for this.
- Version 1.0.0 has new names and thus a new wire format. See
  [which versions fit together](upgrading.md#which-versions-fit-together).

## The sign-in

All steps of the sign-in are common code in `auth`. A platform only opens the browser.

1. The user gives a WebID, or selects a provider.
2. The library finds the provider in the WebID document.
3. The browser opens the page of the provider.
4. The provider sends a code back.
5. The library exchanges the code for tokens. When the provider supports DPoP, the tokens belong to a key of
   this account on this device.
6. Each request has the token, and with DPoP also a fresh proof.

More than one account can be signed in at the same time. The accounts are in an encrypted file on Android, and
in the Keychain on iOS. [Sign in & accounts](../build/auth.md) has the details, also for the refresh of the
tokens.

## Reports about problems

The library has no crash reporter and sends nothing to anybody. An app can install a `TelemetrySink`, and
then it gets the reports. See [Telemetry](../build/telemetry.md).

## The technology

| | |
|---|---|
| Language | Kotlin 2.4, coroutines and `Flow`, Kotlin Multiplatform |
| JSON | kotlinx.serialization |
| HTTP | OkHttp on Android, `NSURLSession` on iOS |
| Sign-in on Android | AppAuth, only for the browser |
| Storage | DataStore with a key of the Android Keystore; the Keychain and the Secure Enclave on iOS |
| Android | `minSdk` 26, `compileSdk` 37, JVM 17 |
| iOS | iOS 15 |

!!! note "The old names"
    Until version 0.8, this library had the name Android Solid Services, with the modules `client`, `api`,
    `host` and `shared`. Until 0.7.2 the repository also built an app with the same name. The
    [upgrade guide](upgrading.md) has the new place of each class.
