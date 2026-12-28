---
title: Choose your modules
description: Solid Services is a set of small modules. Two questions tell you which artifacts your app needs.
---

# Choose your modules

Solid Services is not one library. It is a set of modules, and each module is an artifact of its own on
Maven Central. You name the modules that your app uses directly, and each module brings the others that it
needs.

Two questions tell you which ones to take.

## 1. Who holds the account of the user?

<div class="grid cards" markdown>

-   :material-account-key: **Through Solid Share**

    ---

    Your app talks to [Solid Share](install-app.md) on the same phone. Solid Share has the login, the tokens
    and the keys. Your app gets results, and only inside the access that the user gave to it.

    **Choose this** for an Android app, when you can ask the user to install Solid Share.

-   :material-server-network: **Direct to the pod**

    ---

    Your app signs the user in, and it talks to the pod itself. The library makes the DPoP proofs, and it
    stores and refreshes the tokens.

    **Choose this** for iOS, and when your app must work without another app.

</div>

| | Through Solid Share | Direct to the pod |
|---|---|---|
| Module | `client` | `auth`, and one module for each feature |
| Platforms | Android | Android, iOS |
| Who holds the tokens | Solid Share | your app |
| The page for the sign-in | the consent screen of Solid Share | the page of the provider, in the browser |
| The user signs in | one time, for all Solid apps on the phone | one time in each app |
| Needs Solid Share on the phone | yes | no |
| What your app can do | what the user approved: a level on the complete pod, on folders, or on one kind of data | all that the account can do |
| Result of a call | the value, or `null` | a `SolidResult<T>`: `getOrThrow()`, `getOrNull()` |
| Problems | a `SolidException` | a `SolidError` in the `SolidResult` |

The calls have the same names on both ways. Thus you can start with one and change to the other later. You
then change the sign-in and the code for the results, and not the code for the data.

!!! tip "The tabs remember your choice"
    Each page under **Build with it** has the tabs **Through Solid Share** and **Direct to the pod**. When
    you select one, all pages show it.

## 2. What does your app do?

| Your app wants to | Through Solid Share | Direct to the pod |
|---|---|---|
| [sign a user in](../build/auth.md) | `client` | `auth` |
| [read and write files and RDF documents](../build/resources.md) | `client` | `auth`, `resources` |
| [share with other people](../build/sharing.md), and [read the inbox](../build/notifications.md) | `client` | `auth`, `sharing` |
| [read and write contacts](../build/contacts.md) | `client` | `auth`, `contacts` |
| [read and write tickets](../build/tickets.md) | `client` | `auth`, `tickets` |
| [see the live changes of a resource](../build/notifications.md#follow-a-resource-live) | – | `auth`, `notifications` |
| [keep a kind of data of its own](../project/adding-a-data-module.md) | – | `auth`, `datamodule` |
| [show the button "Sign in with Solid"](../build/auth.md#the-sign-in-button) | `compose` | `compose` |
| [read and write Turtle or JSON-LD](../build/rdf.md), without a pod | `rdf-turtle`, `rdf-jsonld` | `rdf-turtle`, `rdf-jsonld` |
| [serve other apps, as Solid Share does](../build/hosting.md) | – | `host` |

`client` is one module for all features, because the code for them is in Solid Share.

`datamodule` needs an opt-in in your build file, because its engine can change in each version. The page
[Data modules](../project/adding-a-data-module.md) shows it.

The features add up. An app that signs in directly and uses resources, sharing and contacts takes `auth`,
`sharing` and `contacts`. It does not need to name `resources`: `sharing` brings it.

## 3. Add them

The BOM holds the versions of all modules. Thus only one line has a version, and the versions always fit
together.

=== "Through Solid Share"

    ```kotlin title="build.gradle.kts"
    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:client")

        // Optional: the button "Sign in with Solid" for Jetpack Compose.
        implementation("com.erfangholami.solidservices:compose")
    }
    ```

    `client` needs nothing in your manifest.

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

        // Take only what your app uses.
        implementation("com.erfangholami.solidservices:sharing")
        implementation("com.erfangholami.solidservices:contacts")
        implementation("com.erfangholami.solidservices:tickets")
    }
    ```

For an app on **Android and iOS**, put the same lines into `commonMain`:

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

??? example "With a version catalog"

    ```toml title="gradle/libs.versions.toml"
    [versions]
    --8<-- "version.toml"

    [libraries]
    solidservices-bom = { group = "com.erfangholami.solidservices", name = "bom", version.ref = "solidservices" }
    solidservices-auth = { group = "com.erfangholami.solidservices", name = "auth" }
    solidservices-resources = { group = "com.erfangholami.solidservices", name = "resources" }
    ```

    ```kotlin title="build.gradle.kts"
    dependencies {
        implementation(platform(libs.solidservices.bom))
        implementation(libs.solidservices.auth)
        implementation(libs.solidservices.resources)
    }
    ```

## What the modules need

| | |
|---|---|
| Android | `minSdk = 26` and `compileSdk = 37`. A lower `compileSdk` stops the build with the message *"requires libraries and applications that depend on it to compile against version 37 or later"*. Your `targetSdk` stays your own choice. |
| iOS | iOS 15 or later, on a device and on the simulator of an Apple silicon Mac |
| Kotlin | 2.3 or later for an app on Android, and 2.4 or later for an app on iOS |

## Where to go next

- [Quickstart](quickstart.md) signs a user in and writes to the pod.
- [Modules](../reference/modules.md) lists each module, with its packages and with what it brings.
- [Upgrade guide](../project/upgrading.md): the way from Android Solid Services 0.8 or older.
