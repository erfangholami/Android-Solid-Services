---
title: Use it on iOS
description: Sign in to a Solid pod from an iOS app, and use one code for the pod on Android and iOS.
tags:
  - ios
  - kotlin-multiplatform
---

# Use it on iOS

All modules that go direct to the pod are Kotlin Multiplatform libraries. An app for Android and iOS can
share all its code for the pod: resources, sharing, notifications, contacts and tickets. Only the sign-in
is different on each platform, because it opens a browser.

You need a Kotlin Multiplatform project with Kotlin 2.4 or later. There is no API for an app that is only
in Swift.

| Modules | Android | iOS |
|---|---|---|
| `auth`, `resources`, `sharing`, `notifications`, `contacts`, `tickets`, `datamodule` | yes | yes, from iOS 15 |
| `rdf-core`, `rdf-turtle`, `rdf-jsonld` | yes | yes |
| `client`, `host` | yes | no: iOS has no service that another app can use |
| `compose` | yes | no |

## Add the modules

```kotlin title="build.gradle.kts"
kotlin {
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            --8<-- "bom-multiplatform.kts"
            implementation("com.erfangholami.solidservices:auth")
            implementation("com.erfangholami.solidservices:resources")
        }
    }
}
```

Add `sharing`, `contacts` or `tickets` in the same way. See [Choose your modules](modules.md).

## Sign a user in

```kotlin title="iosMain"
import com.erfangholami.solidservices.auth.Authenticator

val authenticator = Authenticator.getInstance()

suspend fun signIn() {
    authenticator.signIn(
        oidcIssuer = "https://solidcommunity.net",
        appName = "Your App",
        redirectUri = "com.example.yourapp:/callback",
        clientId = "https://yourapp.example/client.jsonld",
    ).fold(
        onSuccess = { webId -> if (webId != null) openPod(webId) },
        onFailure = { error -> showMessage(error.message) },
    )
}
```

iOS first asks the user if your app can use the provider. It then shows the page of the provider in a sheet
over your app. The function waits until the user is ready. It gives the WebID, or `null` when the user
closed the page.

A [Client ID Document](../reference/client-id-document.md) is optional, but use one: without it, some
providers end the session after a day.

### The address of the redirect

| Address | What it needs |
|---|---|
| `com.example.yourapp:/callback` | nothing. You do not need an entry in `Info.plist`. |
| `https://yourapp.example/callback` | iOS 17.4, and `webcredentials:yourapp.example` in the associated domains of the app |

Some providers accept only an `https` address in a Client ID Document.

## Share the code for the pod

Your shared code uses `SolidAccounts`. It has the accounts, the active user and the sign-out, and it needs
no browser. The `Authenticator` of each platform is a `SolidAccounts`.

```kotlin title="commonMain"
import com.erfangholami.solidservices.auth.SolidAccounts
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.core.result.SolidResult

class Notes(private val accounts: SolidAccounts) {

    private val resources = SolidResourceManager.getInstance(accounts)

    suspend fun save(webId: String, address: String, text: String): SolidResult<Unit> =
        resources.putRaw(webId, address, "text/plain", text.encodeToByteArray())
}
```

The pages under **Build with it** apply to both platforms. Use the code in their tabs **Direct to the
pod**. A resource type of your own needs one more step on iOS:
[register it](../build/resources.md#read-a-document-as-your-own-type).

## Sign out

```kotlin title="iosMain"
authenticator.terminateSession(webId, logoutRedirectUrl = "com.example.yourapp:/callback")
authenticator.removeProfile(webId)
```

The first call opens the page of the provider, which ends the session of the user there. The second call
removes the account and its key from the device. Without the first call, the provider still knows the user.
The next sign-in then needs no password.

Use the redirect address of the sign-in: the provider accepts only an address that it knows. With a Client
ID Document, the address must also be in its `post_logout_redirect_uris`.

## What is different on iOS

- **The sessions are in the Keychain.** They stay on this device, also when the user moves to a new
  iPhone. A user who installs the app again must sign in again.
- **The key is in the Secure Enclave.** The DPoP key for ES256 cannot leave the device. A provider that
  does not accept ES256 gets a key from the Keychain.
- **The first unlock counts.** After a restart of the device, the functions wait until the user unlocks
  it. After that, your app can use the session in the background too.
- **iOS decides when your app runs in the background.** An app that does not run cannot refresh its
  session. If the provider ends the session, the account goes to `expiredProfilesFlow`.
- **iOS refuses `http`.** For a test server on your Mac, set `NSAllowsLocalNetworking` in `Info.plist`.
  A provider with `http` works only on `localhost`.

## Try the sample

The folder `ios-sample` of the repository has a small app: it signs in, lists the pod, writes a file and
signs out.

1. Get the [repository](https://github.com/erfangholami/Android-Solid-Services), and open
   `ios-sample/SolidSample.xcodeproj` in Xcode.
2. Select the scheme `SolidSample` and a simulator.
3. Run it. The first build compiles the library, thus it needs some minutes.

An iPhone runs only an app that a team signs. To use one, make the file `ios-sample/Local.xcconfig` with
your team. Git ignores this file.

```text
DEVELOPMENT_TEAM = ABCDE12345
```
