---
title: Install Solid Share
description: Install Solid Share on your phone and sign in to your Solid pod, so that each Solid app can use it.
---

# Install Solid Share

[Solid Share](https://solidshare.app) holds your Solid accounts, so that each Solid app on your phone can
use them. You install it one time.

!!! info "For app developers"
    The module `client` talks to Solid Share, thus you need it on your phone or emulator. The modules that
    go direct to the pod do not need it. See [Choose your modules](modules.md).

!!! warning "Not the Android Solid Services app"
    The old app with the name Android Solid Services stopped at version 0.7.2. The module `client` never
    uses it, because that app cannot limit what another app can do. On a phone that has only the old app,
    each call fails with a `SolidAppNotFoundException`. Install Solid Share in its place.

## Get it

<div class="store-badges" markdown>
[![Get it on Google Play](../assets/badges/google-play.png)](https://play.google.com/store/apps/details?id=com.erfangholami.solidshare)
[![Get it on F-Droid](../assets/badges/f-droid.png)](https://f-droid.org/packages/com.erfangholami.solidshare/)
</div>

The APK files are also on [GitHub](https://github.com/erfangholami/SolidShare/releases).

Solid Share needs Android 8.0 (API 26) or later.

In your own app, look for Solid Share before you start the sign-in:

```kotlin
if (!Solid.isHostInstalled(context)) {
    startActivity(Solid.hostInstallIntent(context))   // the store, or solidshare.app
}
```

`isHostInstalled` also gives `false` when Solid Share is too old for your version of `client`. See
[which versions fit together](../project/upgrading.md#which-versions-fit-together).

## Sign in

1. Open Solid Share, and tap **Add account**.
2. Select your pod provider. If it is not in the list, type its address.
3. Sign in on the page of your provider. You type your password only there, and never in Solid Share.

You can add accounts of different providers, and all of them stay signed in. An app names the account that
it wants by its WebID.

??? question "Which provider do I use?"
    You have no pod? [solidcommunity.net](https://solidcommunity.net) and
    [solidweb.org](https://solidweb.org) give you one, free of charge. Inrupt has the commercial
    [PodSpaces](https://start.inrupt.com). Each server that follows the Solid protocol works.

## Give an app access

When an app asks for your pod for the first time, Solid Share shows you which account it wants, what it
wants to do, and where. The app gets nothing until you approve it.

An app asks for a **level**: View, Add, Edit or Full access. The level is for the **complete pod**, for
**some folders**, or for a **data module** such as your contacts. You can reduce it before you approve it.

You find all approvals on the tab **Apps**, on the page **Share** of Solid Share. You can reduce or remove
each of them at any time. This has an effect at once: the next call of the app fails.

Your accounts are also in the Android settings, below **Accounts**. When you remove an account there, you
sign it out here too.

## What leaves your device

Your tokens and keys do not leave your phone. The keys are in the Android Keystore, and the tokens are in
an encrypted file. Another app gets the *results* of its calls. It never gets a token that it could use
again.

The [privacy policy](https://solidshare.app/privacy) of Solid Share has all details. If the sign-in does not
work, read [Troubleshooting](../project/troubleshooting.md).
