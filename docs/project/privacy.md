---
title: Privacy
description: What the libraries do with the data of a user - they collect nothing, and they send data only to the pod of the user.
---

# Privacy

_Last updated: 28th December 2026_

This page is about the **libraries** of Solid Services. They are a part of the apps of other people, and you cannot
install them as an app.

In short: **the libraries collect nothing, and they send nothing to us.** The data goes from the device to the pod
that the user selected, and back. This project has no servers, and it has no copy of the data.

!!! info "Looking for the app's privacy policy?"
    The app is [Solid Share](https://solidshare.app), and it has its own policy at
    [solidshare.app/privacy](https://solidshare.app/privacy). The Android Solid Services app, which this page
    also covered in the past, ended with version 0.7.2.

## What the libraries never collect

- **The data on the pod**: contacts, tickets, files and all other resources.
- **WebIDs and addresses of pods.**
- **Passwords.** The user signs in on the page of the pod provider. The app never sees the password.
- **Contacts, photos, files or the location** from the device.

The tokens of a session stay on the device. On Android, the library encrypts them with AES-256-GCM, and the key is in
the Android Keystore. On iOS, they are in the Keychain. The library sends them only to the provider and to the pod.

## Reports are the decision of the app

The libraries have an interface for reports, `Telemetry` in the module `core`. Until an app calls
`Telemetry.install(…)`, this interface does nothing: it collects nothing, writes nothing and sends nothing. The
libraries contain no monitoring product, for example no Crashlytics and no Analytics.

If you install something there, the reports go to your server, and your privacy policy applies. Nothing comes to this
project. The page [Telemetry](../build/telemetry.md) shows what is in a report.

Two rules are a part of the library, for each app:

- **A report about a request has only the server**, for example `https://alice.example`. The path of an address can
  have the names of the files of a user, thus it is never in a report.
- **A report has no WebID and no token**, and no part of a token.

## The access of an app

Through Solid Share, an app has only the access that the user approved. This is a level for the complete pod, for some
folders, or for one kind of data, for example the contacts. Solid Share checks each call. The user can change or remove the access at
each time. See [App access](../build/app-access.md).

An app that signs in itself has the complete access of the account. There is no such check.

## Who else has a part in this

- **The pod provider.** The user selects it, and the data is there. The privacy policy of the provider applies.
- **The publisher of an app**, for all that the app collects.

This project sells no data, and it gives no data to other people.

## Contact

Open an issue at
[github.com/erfangholami/Android-Solid-Services](https://github.com/erfangholami/Android-Solid-Services/issues),
or email <erfangholami76@gmail.com>.
