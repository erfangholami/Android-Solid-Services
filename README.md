[![Maven Central](https://img.shields.io/maven-central/v/com.erfangholami.solidservices/bom.svg?label=Maven%20Central)](https://central.sonatype.com/namespace/com.erfangholami.solidservices)
[![Docs](https://img.shields.io/badge/docs-site-blueviolet)](https://androidsolidservices.erfangholami.com)
[![License](https://img.shields.io/github/license/erfangholami/Android-Solid-Services)](LICENSE)

# Solid Services

**Kotlin libraries for [Solid](https://solidproject.org/) pods, for Android and iOS.**

Solid Services is a set of small modules, and each module is an artifact of its own. Take only the parts that
your app needs: the sign-in, the resources of a pod, sharing, contacts, tickets, or only the RDF parsers.

📖 **[Documentation](https://androidsolidservices.erfangholami.com)**: the quickstart, a page for each module, the API
reference and the solutions for frequent problems.

> **Until version 0.8, this library had the name Android Solid Services.** The
> [upgrade guide](https://androidsolidservices.erfangholami.com/latest/project/upgrading/) has a script that changes your
> code to the new names.

## Two ways to a pod

**Through [Solid Share](https://solidshare.app)** (Android). Solid Share holds the accounts of the user, and your app
asks it for the pod. Your app never sees a password or a token. The user decides for each app what it can do, and
where. This is all the code for the sign-in:

```kotlin
private val authorize = registerForActivityResult(
    AuthorizeWithSolid(
        AccessRequest(level = AccessLevel.EDIT, targets = listOf(RequestedTarget.Path("notes/"))),
    ),
) { result ->
    if (result is SolidSignInResult.Authorized) onSignedIn(result.webId, result.grant)
}
```

**Direct to the pod** (Android and iOS). Your app signs the user in itself, and it needs no other app. The library does
the OpenID Connect flow, keeps a DPoP key in the Android Keystore or in the Secure Enclave, and refreshes the tokens.

## Install

The BOM has the versions of all modules:

```kotlin
dependencies {
    implementation(platform("com.erfangholami.solidservices:bom:1.0.0"))

    // Through Solid Share:
    implementation("com.erfangholami.solidservices:client")

    // Or direct to the pod. Take the parts that you need:
    implementation("com.erfangholami.solidservices:auth")
    implementation("com.erfangholami.solidservices:resources")
}
```

| Module | Its use | Platforms |
|---|---|---|
| `client` | the pod of the user through Solid Share | Android |
| `compose` | the button "Sign in with Solid" | Android |
| `auth` | the sign-in of your own app (Solid-OIDC) | Android, iOS |
| `resources` | files, containers, RDF documents, access rules | Android, iOS |
| `sharing` | shares (WAC and ACP), share links, and their notifications | Android, iOS |
| `contacts` | address books, as vCard RDF | Android, iOS |
| `tickets` | tickets and passes, as schema.org RDF | Android, iOS |
| `notifications` | the inbox (LDN) and live updates | Android, iOS |
| `datamodule` | the engine for a kind of data of your own | Android, iOS |
| `host` | what an app needs to serve other apps, as Solid Share does | Android |
| `rdf-core`, `rdf-turtle`, `rdf-jsonld` | RDF, Turtle and JSON-LD in pure Kotlin | Android, iOS, JVM |

Each module brings the modules that it needs. The page
[Modules](https://androidsolidservices.erfangholami.com/latest/reference/modules/) has all of them. On Android, they need
`compileSdk = 37` and `minSdk = 26`. On iOS, they need iOS 15 and Kotlin 2.4.

Your users find Solid Share here:

<p>
  <a href="https://play.google.com/store/apps/details?id=com.erfangholami.solidshare"><img src="docs/assets/badges/google-play.png" alt="Get it on Google Play" height="60"></a>
  &nbsp;
  <a href="https://f-droid.org/packages/com.erfangholami.solidshare/"><img src="docs/assets/badges/f-droid.png" alt="Get it on F-Droid" height="60"></a>
</p>

## Examples

- The [quickstart](https://androidsolidservices.erfangholami.com/latest/start/quickstart/) signs a user in and writes a
  file, in approximately ten minutes.
- The [sample for Android](https://github.com/erfangholami/Android-Solid-Service_client-sample) runs each call of
  `client` with a real pod, next to its code.
- The [sample for iOS](ios-sample) signs in, lists the pod and writes a file.

## Build

You need JDK 17 and the Android SDK 37. For iOS, you also need a Mac with Xcode.

```sh
./gradlew assemble              # all modules
./gradlew test                  # the tests on your computer
./gradlew iosSimulatorArm64Test # the common tests on iOS
./gradlew spotlessApply detekt  # the format and the static analysis
./gradlew publishToMavenLocal -PlibraryVersion=1.1.0-SNAPSHOT   # a version of your own for a test
```

The page [Architecture](https://androidsolidservices.erfangholami.com/latest/project/architecture/) shows how the modules
fit together.

## Contributing

Each help is welcome: reports of problems, corrections, documentation, and reports about pod servers. Make your branch
from `dev`. The page [Contributing](https://androidsolidservices.erfangholami.com/latest/project/contributing/) has the
rules. For a large change, please open an issue first.

## Acknowledgments

This project gets money
from [NLnet](https://nlnet.nl/) <img src="https://nlnet.nl/logo/banner.svg" style="width: 5%; margin: 0 1% 0 1%;">
/ <img src="https://nlnet.nl/image/logos/NGI0Entrust_tag.svg" style="width: 5%; margin: 0 1% 0 1%;">
