---
title: Quickstart
description: Sign a user in to their Solid pod and write your first file, in about ten minutes.
---

# Quickstart

At the end of this page, your app signs a user in to their Solid pod and writes a file to it.

The page shows two ways: **through Solid Share**, and **direct to the pod**. If you do not know which one
you want, read [Choose your modules](modules.md) first. It takes one minute.

## 1. Before you start

=== "Through Solid Share"

    Install [Solid Share](install-app.md) on your phone or emulator, and sign in to a pod there. Your app
    talks to Solid Share, thus it must be on the device.

    You have no pod? [solidcommunity.net](https://solidcommunity.net) gives you one, free of charge.

=== "Direct to the pod"

    You need no other app, but you need a pod. [solidcommunity.net](https://solidcommunity.net) gives you
    one, free of charge.

    This page shows an Android app. For an app on both platforms, read [Use it on iOS](ios.md) after it.

## 2. Add the modules

=== "Through Solid Share"

    ```kotlin title="build.gradle.kts"
    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:client")
    }
    ```

=== "Direct to the pod"

    ```kotlin title="build.gradle.kts"
    android {
        defaultConfig {
            // The scheme of the address that the browser opens after the sign-in.
            manifestPlaceholders["appAuthRedirectScheme"] = "com.example.yourapp"
        }
    }

    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:auth")
        implementation("com.erfangholami.solidservices:resources")
    }
    ```

The first line is the BOM. It holds the versions of all modules, thus the other lines have none.

Your app needs `minSdk = 26` and `compileSdk = 37`, or higher.

## 3. Sign in

=== "Through Solid Share"

    The sign-in is an activity result. Your app opens the consent screen of Solid Share, and it tells the
    user what it needs. This example writes into one folder, thus it asks for this folder at the level Edit.

    ```{ .kotlin .annotate title="MainActivity.kt" }
    import androidx.activity.ComponentActivity
    import com.erfangholami.solidservices.client.AuthorizeWithSolid
    import com.erfangholami.solidservices.client.SolidSignInResult
    import com.erfangholami.solidservices.ipc.grant.AccessLevel
    import com.erfangholami.solidservices.ipc.grant.AccessRequest
    import com.erfangholami.solidservices.ipc.grant.RequestedTarget

    class MainActivity : ComponentActivity() {

        // A property of the activity, and not a line in a click handler. (1)!
        private val authorize = registerForActivityResult(
            AuthorizeWithSolid(
                AccessRequest(   // (2)!
                    level = AccessLevel.EDIT,
                    targets = listOf(RequestedTarget.Path("notes/")),
                    reason = "Your notes are in the folder notes/ of your pod.",
                ),
            ),
        ) { result ->
            when (result) {
                is SolidSignInResult.Authorized -> onSignedIn(result.webId)   // (3)!
                SolidSignInResult.Dismissed     -> showMessage("You did not sign in.")
                is SolidSignInResult.Failed     -> showError(result.exception)
            }
        }

        private fun startSignIn() = authorize.launch(Unit)
    }
    ```

    1. Android accepts a contract only before the activity starts. A later registration throws an
       exception.
    2. What your app needs: a level, and the complete pod, some folders, or one kind of data. The user can
       change it. Without a request, your app asks for the complete pod at the level Edit. See
       [App access](../build/app-access.md).
    3. Keep this WebID. Each call to the pod takes it as the first argument, because a phone can have more
       than one account. `result.grant` has what the user approved. This can be less than what you asked
       for.

=== "Direct to the pod"

    Your app runs the sign-in itself. This has two steps: open the page of the provider, then give the
    answer of the browser to the library.

    ```{ .kotlin .annotate title="MainActivity.kt" }
    import androidx.activity.ComponentActivity
    import androidx.activity.result.contract.ActivityResultContracts
    import androidx.lifecycle.lifecycleScope
    import com.erfangholami.solidservices.auth.Authenticator
    import kotlinx.coroutines.launch

    class MainActivity : ComponentActivity() {

        private val authenticator by lazy { Authenticator.getInstance(this) }

        private val login = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            lifecycleScope.launch {
                val webId = authenticator.submitAuthorizationResponse(result.data)  // (1)!
                if (webId != null) onSignedIn(webId) else showMessage("You did not sign in.")
            }
        }

        private fun startSignIn() = lifecycleScope.launch {
            val (intent, error) = authenticator.createAuthenticationIntent(
                oidcIssuer = "https://solidcommunity.net",
                appName = "Your App",
                redirectUri = "com.example.yourapp:/callback",
            )
            if (intent != null) login.launch(intent) else showMessage(error.orEmpty())
        }
    }
    ```

    1. Here the library exchanges the code for tokens that belong to a key on this device. It then checks
       the ID token, and it checks that the WebID names this provider. The result is the WebID, or `null`
       when the user went back.

    Before you publish your app, make a [Client ID Document](../reference/client-id-document.md). Without
    it, some providers end the session after a day.

## 4. Find the storage

The WebID document tells you where the storage of the user is. Do not write the address of a pod into your
code.

=== "Through Solid Share"

    ```kotlin
    val resources = Solid.getResourceClient(context)

    val profile = resources.getWebId(webId)
    val storage = profile.getStorages().firstOrNull()
        ?: error("This WebID names no storage.")
    ```

=== "Direct to the pod"

    The library read the profile during the sign-in, thus this needs no request.

    ```{ .kotlin .annotate }
    val resources = SolidResourceManager.getInstance(authenticator)   // (1)!

    val storage = authenticator.getProfile(webId).webId
        ?.getStorages()
        ?.firstOrNull()
        ?: error("This WebID names no storage.")
    ```

    1. The manager signs its requests with the session that you give to it. It needs no `Context`.

## 5. Write a file

=== "Through Solid Share"

    ```{ .kotlin .annotate }
    val address = "${storage}notes/hello.txt"

    resources.ensureContainer(webId, "${storage}notes/")        // (1)!
    resources.putRaw(
        webId = webId,
        uri = address,
        contentType = "text/plain",
        body = "Hello from Android".encodeToByteArray(),
    )
    ```

    1. Makes the folder, and each folder above it that does not exist. You can call it each time: it does
       nothing when the folder is there.

=== "Direct to the pod"

    ```{ .kotlin .annotate }
    val address = "${storage}notes/hello.txt"

    resources.ensureContainer(webId, "${storage}notes/").getOrThrow()   // (1)!
    resources.putRaw(
        webId = webId,
        uri = address,
        contentType = "text/plain",
        body = "Hello from Android".encodeToByteArray(),
    ).getOrThrow()
    ```

    1. Makes the folder, and each folder above it that does not exist. You can call it each time: it does
       nothing when the folder is there.

## 6. Read it back

=== "Through Solid Share"

    ```kotlin
    val text = resources.readStream(webId, address).use { stream ->
        stream.stream().readBytes().decodeToString()
    }
    ```

=== "Direct to the pod"

    ```kotlin
    val text = resources.readStream(webId, address).getOrThrow().use { stream ->
        stream.stream().readBytes().decodeToString()
    }
    ```

!!! warning "Close the stream"
    `readStream` gives you an open connection. Use it inside `use { }`. A stream that nobody closes keeps
    the connection until your process ends.

You signed a user in, you wrote a file, and you read it back.

## Where to go next

<div class="grid cards" markdown>

-   :material-file-document-outline: **[Resources & containers](../build/resources.md)**

    ---

    All verbs: safe writes, patches, folders, copy and move, and large files.

-   :material-account-box-outline: **[Contacts](../build/contacts.md)**

    ---

    Address books, contacts and groups as standard RDF. You write no RDF yourself.

-   :material-share-variant-outline: **[Sharing](../build/sharing.md)**

    ---

    Give another person access to a resource, and see what other people share with you.

-   :material-cog-outline: **[How it works](how-it-works.md)**

    ---

    What happens between your call and the pod.

</div>

!!! tip "An app that you can run"
    The [sample app](https://github.com/erfangholami/Android-Solid-Service_client-sample) runs each call of
    `client` against a real pod, and it shows each call next to the code that made it.
