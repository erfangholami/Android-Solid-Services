---
title: Build with it
description: Each part of Solid Services on one page - what it is for, which module it needs, how you call it, and what happens on the pod.
---

# Build with it

Each part of the library has one page. A page starts with what you can build, the module that you need, and
the code for it. The details about the pod are at the end, for the moment when something surprises you.

The pages have the tabs **Through Solid Share** and **Direct to the pod**. Select one, and all pages show it.
[Choose your modules](../start/modules.md) helps you to decide.

The code in the tabs **Direct to the pod** also works in an app for iOS. Only the sign-in is different there:
see [Use it on iOS](../start/ios.md).

<div class="grid cards" markdown>

-   :material-login-variant: **[Sign in & accounts](auth.md)**

    ---

    Get a WebID, stay signed in, and use more than one account on one device.

    `client` or `auth`

-   :material-shield-key-outline: **[App access](app-access.md)**

    ---

    What your app asks the user for when it goes through Solid Share, and what each call needs.

    `client`

-   :material-file-document-outline: **[Resources & containers](resources.md)**

    ---

    Read, write, patch, list, copy and stream. All other parts use these verbs.

    `client` or `resources`

-   :material-code-braces: **[RDF](rdf.md)**

    ---

    Turtle and JSON-LD, with or without a pod. Replace a parser with your own.

    `rdf-turtle`, `rdf-jsonld`

-   :material-account-box-outline: **[Contacts](contacts.md)**

    ---

    Address books, contacts and groups as vCard RDF, which other Solid apps can read too.

    `client` or `contacts`

-   :material-ticket-confirmation-outline: **[Tickets](tickets.md)**

    ---

    A wallet on the pod: passes, with their files and pictures.

    `client` or `tickets`

-   :material-share-variant-outline: **[Sharing](sharing.md)**

    ---

    Give a person access to a resource, see what you gave and got, and share with a link.

    `client` or `sharing`

-   :material-inbox-arrow-down-outline: **[Notifications](notifications.md)**

    ---

    The inbox of a user: offers, requests and answers. Also the live changes of a resource.

    `client`, `sharing` or `notifications`

-   :material-lock-outline: **[Access control](access-control.md)**

    ---

    What WAC and ACP do, and which one your pod server uses.

    `client` or `sharing`

-   :material-format-list-bulleted-type: **[Type index](type-index.md)**

    ---

    How an app finds data by its type, and not by its path.

    `contacts`, `tickets` or `datamodule`

-   :material-chart-line: **[Telemetry](telemetry.md)**

    ---

    Reports for your own monitoring, and what is never in them.

    all modules

-   :material-server-network: **[Hosting the services](hosting.md)**

    ---

    For an app that serves other apps, as Solid Share does.

    `host`

</div>

## Three things that apply to each page

**Each call has a `webId` first.** A device can have more than one Solid account, and the WebID selects the
session that signs the request. Keep the WebID that you got from the sign-in.

**Through Solid Share, each call needs a grant.** The user approves what your app can do. A call outside this
access fails with a `NotPermissionException`. Ask only for what you need. [App access](app-access.md) has a
table with all verbs.

**Through Solid Share, each call waits for the connection.** You do not need to wait for it yourself. Each
client also has a `Flow<Boolean>` with the state of its connection, for a screen that shows it:

```kotlin
resources.resourceServiceConnectionState().collect { connected -> render(connected) }
```

Direct to the pod, there is no such connection.

## You do not find it here?

- The [API reference](../api/index.html) has each function.
- [Adding a data module](../project/adding-a-data-module.md) shows how to keep a kind of data of your own.
- The [sample app](https://github.com/erfangholami/Android-Solid-Service_client-sample) runs each call of
  `client` against a real pod, next to the code that made it.
