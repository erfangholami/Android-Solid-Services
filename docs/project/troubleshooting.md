---
title: Troubleshooting
description: Frequent problems with a sign-in, a pod, a share or a build, their causes, and how to correct them.
---

# Troubleshooting

Each part has a problem, its cause and its correction. All types of errors are on the page
[Errors](../reference/errors.md).

Your problem is not here? [Open an issue](https://github.com/erfangholami/Android-Solid-Services/issues) with:

- the version of the library
- the version of Android or iOS
- the name of your pod server
- the complete text of the error

## Solid Share and `client`

### `SolidAppNotFoundException`

**Cause.** Solid Share is not on the phone. The message tells you if only the old Android Solid Services app is
there. That app ended with version 0.7.2, and this library does not use it.

**Correction.** Ask before the first call, and offer the installation:

```kotlin
if (!Solid.isHostInstalled(context)) {
    startActivity(Solid.hostInstallIntent(context))   // the store, or solidshare.app
}
```

### `SolidAppOutdatedException`

**Cause.** Solid Share is on the phone, but its version is too old for your version of `client`.

**Correction.** Offer the same Intent, with the text "Update Solid Share". See
[which versions fit together](upgrading.md#which-versions-fit-together).

### Solid Share is there, but the library does not trust it

**Cause.** The app has the name of Solid Share, but not its signature. This is normal when you built Solid Share
yourself: your build has your own key.

**Correction.** Install Solid Share from Google Play, from F-Droid or from its releases on GitHub. To use your own
build of Solid Share, make a debug build of **your app**: the library then does not look at the signature. A release
build of your app always looks at it.

### `SolidServiceConnectionException`

**Cause.** The connection to Solid Share did not start in ten seconds, or it stopped during a call. An example is an
update of Solid Share at this moment. When it occurs each time, your app has `client` 0.8 and Solid Share is newer.

**Correction.** Do the call again. The library connects again on its own.

### `NotPermissionException` for a call that worked before

**Cause.** The user changed the access of your app in Solid Share, or removed it. The message names the access that
your app has and the access that the call needs.

**Correction.** Read the current access with `signIn.getAccount(webId)?.grant`. Tell the user what you need, and start
`AuthorizeWithSolid` again. See [App access](../build/app-access.md).

## Sign-in

### The browser opens, but it does not come back to your app

**Cause.** The address after the sign-in does not belong to your app.

**Correction on Android.** Write the scheme of the address into your build file. The scheme is the part of
`redirectUri` before the first `:`.

```kotlin title="build.gradle.kts"
android {
    defaultConfig {
        manifestPlaceholders["appAuthRedirectScheme"] = "com.example.yourapp"
    }
}
```

**Correction on iOS.** Use the same scheme in `redirectUri`. You do not need to register it. See
[The address of the redirect](../start/ios.md#the-address-of-the-redirect).

### The user must sign in again each day

**Cause.** Your app has no Client ID Document. The provider then deletes the registration of your app after some time,
and the session ends with it. The second possible cause is the user: some providers ask "Remember this client?", and
without this the session has no refresh token.

**Correction.** Use a [Client ID Document](../reference/client-id-document.md).

### `401` for a pod of another person

**Cause.** This is not always an old session. Some servers refuse each token of a provider that they do not know.

**Correction.** Do not sign the user out. The library refreshes the token when the server says that it is too old.
If the answer stays `401`, the user has no access: offer to ask the owner.

## Resources

### `412` for a write

**Cause.** Another device changed the resource after you read it. Your write had an `ifMatch`, thus it did not
remove that change.

**Correction.** Read the resource again, put your change into it, and write it. See
[Change a file, and keep the work of other devices](../build/resources.md#change-a-file-and-keep-the-work-of-other-devices).

### `409` for `create`

**Cause.** There is already a resource at this address. `create` never replaces a resource.

**Correction.** Use `update`, or another address.

### `404` for a write

**Cause.** The container is not there, and the server does not make it.

**Correction.** Call `ensureContainer` first.

### `403`

**Cause.** The user does not have the access that the call needs.

**Correction.** Ask before you show the button: `probeAccess` gives the access of the user. See
[Find out what the user can do](../build/resources.md#find-out-what-the-user-can-do).

### "The library does not know the type …" on iOS

**Cause.** The read must make an object of your own class, and iOS cannot do this from the class alone.

**Correction.** Call `SolidResourceTypes.registerRdf` one time, before the first read. See
[Read a document as your own type](../build/resources.md#read-a-document-as-your-own-type).

### `TransactionTooLargeException`

**Cause.** Android has a limit of approximately 1 MB for one call between two apps.

**Correction.** Use `readStream` and `writeStream` for files.

## Contacts and tickets

### The list is empty, but there is data on the pod

**Cause.** The library finds data with the [type index](../build/type-index.md) of the pod. The app that wrote the
data did not make an entry there.

**Correction.** Make an entry in the private or in the public type index, for `vcard:AddressBook` or `schema:Ticket`.

## Sharing and notifications

### The receiver gets no message

**Cause.** The share and the message are two steps. The share is correct, but the message did not arrive: the receiver
has no inbox, or the inbox refused the message.

**Correction.** The app of the receiver must call `ensureInbox` one time. Until then, send a link. The receiver also
sees a message only when their app looks into the inbox: a pod has no push messages for phones.

### Nobody can send a message to an Inrupt account

**Cause.** The WebID document of Inrupt is read-only, and the profile on the pod is private. Thus nobody finds the
inbox.

**Correction.** Call `ensureInbox` again with version 0.8 or newer. It makes the document with the address of the inbox
public. All fields of this document are then public too, for example the name and the photo. Tell this to your users.

### A share from a link has the wrong owner

**Cause.** Some servers do not tell who owns a resource, and some refuse each request from another provider.

**Correction.** Give the owner from the link to `addReceivedShare`, with its parameter `ownerHint`.

## Build

### "Unresolved reference" after an update to 1.0.0

**Cause.** The packages have new names.

**Correction.** Use the script of the [upgrade guide](upgrading.md).

### "requires libraries and applications that depend on it to compile against version 37 or later"

**Cause.** The `compileSdk` of your app is too low.

**Correction.** Set `compileSdk = 37`. This does not change which phones can use your app: `minSdk` decides this. You
can also keep your `targetSdk`.

### "Provided Metadata instance has version …, while maximum supported version is …"

**Cause.** A processor in your build, in most cases Hilt, cannot read classes of the current Kotlin.

**Correction.** Use Hilt 2.60.1 and `androidx.hilt` 1.4.0, or newer.

### "Only the modules of Solid Services use this declaration"

**Cause.** Your code calls a function that is not a part of the stable API.

**Correction.** Look for a public function first. If you write a [data module](adding-a-data-module.md) of your own,
the guide tells you how to accept this.

### Two versions of OkHttp or of the Kotlin library

**Cause.** Another library in your app brings an older version.

**Correction.** Find it with `./gradlew :app:dependencies`, and update that library.
