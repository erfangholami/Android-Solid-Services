---
title: Solid Services
description: Libraries for Solid pods on Android and iOS. Take only the modules that your app needs - sign-in, resources, sharing, contacts, tickets, or only the RDF parsers.
hide:
  - navigation
---

# Solid Services

**Libraries for [Solid](https://solidproject.org/) pods, for Android and iOS.**
Solid Services is a set of small modules, and each module is an artifact of its own. Take only the parts
that your app needs: the sign-in, the resources of a pod, sharing, contacts, tickets, or only the RDF
parsers.

<div class="grid cards" markdown>

-   :material-puzzle-outline: **[Choose your modules](start/modules.md)**

    ---

    Two questions, and you know which artifacts your app needs.

-   :material-rocket-launch-outline: **[Quickstart](start/quickstart.md)**

    ---

    Sign a user in and write to their pod, in about ten minutes.

-   :material-apple-ios: **[Use it on iOS](start/ios.md)**

    ---

    One code for the pod, for Android and iOS, with Kotlin Multiplatform.

-   :material-toolbox-outline: **[Build with it](build/index.md)**

    ---

    Resources, sharing, contacts, tickets, notifications and RDF. Each has one page.

-   :material-cellphone-arrow-down: **[Install Solid Share](start/install-app.md)**

    ---

    The app that holds the pod accounts of a user, for all Solid apps on the phone.

-   :material-arrow-up-bold-circle-outline: **[Upgrade to 1.0.0](project/upgrading.md)**

    ---

    You use Android Solid Services 0.8 or older? A script changes your code to the new names.

</div>

## Two ways to a pod

An app that uses a pod is normally also an identity client. It runs the OpenID Connect flow, makes DPoP
proofs, and stores the tokens in a safe place. The user must sign in again in each app.

**Through Solid Share**, your app does none of this. [Solid Share](https://solidshare.app) holds the
accounts of the user, and your app asks it over Android IPC. Your app gets results, and it never gets a
token. The user decides for each app what it can do, and where: in the complete pod, in some folders, or in
one kind of data.

```kotlin
// This is all the code for the sign-in.
val authorize = registerForActivityResult(
    AuthorizeWithSolid(
        AccessRequest(level = AccessLevel.EDIT, targets = listOf(RequestedTarget.Path("notes/"))),
    ),
) { result ->
    if (result is SolidSignInResult.Authorized) onSignedIn(result.webId, result.grant)
}
```

**Direct to the pod**, your app signs the user in itself, and it does not need another app. The library does
the difficult parts: the OpenID Connect flow, the DPoP proofs, and the refresh of the tokens. The key is in the
Android Keystore or in the Secure Enclave. This way also works on iOS.

```kotlin
// commonMain: the same code on Android and iOS.
val resources = SolidResourceManager.getInstance(accounts)

resources.putRaw(webId, "${storage}notes/hello.txt", "text/plain", "Hello".encodeToByteArray())
```

[Choose your modules](start/modules.md) compares the two ways.

## What you get

<div class="grid cards" markdown>

-   :material-account-multiple-outline: **More than one account**

    ---

    A user can have accounts at different providers, all of them signed in. Each call names the WebID that it
    is for.

-   :material-shield-key-outline: **Access that the user controls**

    ---

    An app that goes through Solid Share asks for a level on the complete pod, on folders, or on one kind of
    data. Solid Share checks each call. The user can reduce the access at any time.

-   :material-share-variant-outline: **Sharing that a pod understands**

    ---

    View, Add and Edit for other people, over Web Access Control or Access Control Policy. Share links, and an
    inbox for offers and requests.

-   :material-database-outline: **Contacts and tickets**

    ---

    Address books and passes as standard RDF, in a layout that other Solid apps can read.

-   :material-code-braces: **RDF in pure Kotlin**

    ---

    Turtle, N-Triples, N-Quads and JSON-LD 1.1. The parsers pass the W3C test suites. You can use them without
    a pod, and you can replace each of them.

-   :material-puzzle-outline: **Only what you use**

    ---

    19 modules, and one BOM for their versions. An app that only reads files does not get the code for
    contacts.

</div>

## The modules

| You want to | Take |
|---|---|
| use a pod through Solid Share | [`client`](start/modules.md) |
| use a pod directly, on Android and iOS | [`auth`](build/auth.md) and [`resources`](build/resources.md) |
| share with other people | [`sharing`](build/sharing.md) |
| read and write contacts or tickets | [`contacts`](build/contacts.md), [`tickets`](build/tickets.md) |
| read and write RDF without a pod | [`rdf-turtle`, `rdf-jsonld`](build/rdf.md) |
| show the button "Sign in with Solid" | [`compose`](build/auth.md#the-sign-in-button) |
| serve other apps, as Solid Share does | [`host`](build/hosting.md) |

All artifacts are on Maven Central, in the group `com.erfangholami.solidservices`. The page
[Modules](reference/modules.md) has the complete list.

A [sample app](https://github.com/erfangholami/Android-Solid-Service_client-sample) runs each call of
`client` against a real pod, and it shows each call next to the code that made it.

<figure markdown>
![The sample app with its connection to Solid Share, and the list of its demonstrations](assets/screenshots/client-sample.png){ width="320" }
<figcaption>The sample app, connected to Solid Share.</figcaption>
</figure>

## New to Solid?

[Solid](https://solidproject.org/) is an open standard, led by Sir Tim Berners-Lee, that gives people the
control of their own data. The data is not on the servers of an app. It is in a **pod** that belongs to the
user. An app asks for permission to read or write it, and the user can take this permission back at any
time.

Data and apps are thus separate. You can change to a different app and lose nothing, and two apps can use
the same data without a copy.

## Questions, bugs, contributions

Please [open an issue](https://github.com/erfangholami/Android-Solid-Services/issues). A report about a
problem with one pod server helps too: such reports led to many corrections.
[Contributing](project/contributing.md) tells you how to build the library.

## Acknowledgments

[NLnet](https://nlnet.nl/) funds this project.
