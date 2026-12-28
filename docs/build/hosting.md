---
title: Hosting the services
description: The module host - how an app serves the calls of other apps, checks their grants, and shows a consent screen.
---

# Hosting the services

Each call of `client` goes to a **host app**. The host has the accounts, the tokens and the keys. It exports
five bound services, and it decides what each calling app can do.
[Solid Share](https://solidshare.app) is the host, and it is made with the module `host`.

!!! warning "Most probably, you do not need this page"
    An app that uses `client` needs only Solid Share on the phone. A second host puts the accounts of the user
    into two apps, and this is difficult to understand for the user. Read this page if you work on Solid Share,
    or if you make a version of it for phones that cannot have Solid Share.

```kotlin title="build.gradle.kts"
dependencies {
    --8<-- "bom.kts"
    implementation("com.erfangholami.solidservices:host")
}
```

`host` brings `auth`, `resources`, `sharing`, `contacts` and `tickets`, because it answers a call with a call
of its own: your app is the one that talks to the pod.

## The five services

Each service is a few lines. Extend `HostService`, build the binder from what you inject, and let
the base class own the dispatch scope and caller attribution.

```kotlin
@AndroidEntryPoint
class MyResourceService : HostService() {

    @Inject lateinit var resourceManager: SolidResourceManager
    @Inject lateinit var session: HostSession
    @Inject lateinit var guard: AccessGuard

    override fun createBinder(): IBinder = ResourceBinder(
        resourceManager = resourceManager,
        session = session,
        guard = guard,
        scope = serviceScope,          // (1)!
        spoolDirectory = cacheDir,     // (2)!
    )
}
```

1. `HostService` cancels this in `onDestroy`, so no pod call outlives its service.
2. Where a streamed upload is spooled before it is sent, because the request may legitimately be
   re-sent.

Declare each service with its action from `SolidHostContract`. `client` looks for the **action in your
package**, and not for the name of a class. Thus you can rename your classes.

```xml
<service android:name=".ipc.MyResourceService" android:exported="true">
    <intent-filter>
        <action android:name="com.erfangholami.solidservices.action.RESOURCES" />
    </intent-filter>
</service>
```

| Binder | Action | Wraps |
|---|---|---|
| `AuthenticatorBinder` | `ACTION_AUTHENTICATOR_SERVICE` | the state of the session, and the grant of the calling app |
| `ResourceBinder` | `ACTION_RESOURCE_SERVICE` | `SolidResourceManager` |
| `DataModulesBinder` | `ACTION_DATA_MODULES_SERVICE` | `SolidContactsDataModule` and `SolidTicketsDataModule` |
| `SharingBinder` | `ACTION_SHARING_SERVICE` | `SharingManager` |
| `NotificationsBinder` | `ACTION_NOTIFICATIONS_SERVICE` | `NotificationsManager` |

!!! danger "Do not add `android:permission`"
    The grant is the guard. A custom permission adds nothing, because any app can declare one, and
    it would only stop apps that had already been refused.

## The guard

`AccessGuard` is the three gates every verb passes: the caller resolves to a package, the WebID has
a live session, and the grant covers the verb. Build one and share it across the binders.

```kotlin
val grants: AppGrantStore = DataStoreAppGrantStore(preferencesDataStore)
val moduleRoots: ModuleRootResolver = CachingModuleRootResolver(
    DataModuleRootResolver(contactsDataModule, ticketsDataModule),
)
val guard = AccessGuard(
    session = AuthenticatorHostSession(authenticator),
    policy = ScopedAccessPolicy(grants, moduleRoots),
)
```

`ScopedAccessPolicy` implements the rules the [App access](app-access.md) page documents, and
`VerbAccess` is that verb table in code. `ModuleRootResolver` answers where a data module lives on
a given pod, so a grant on Contacts can cover a call that names one of its containers; only the host
can know that, which is why it is an interface you supply. When the pod does not answer, let the
resolver throw: the app then gets this error, and not "no permission".

The caller's package comes from `Binder.getCallingUid()`, which is trustworthy — but it is readable
only while the binder transaction is on the stack. `AccessGuard.gate(...)` captures it for you at
the right moment; if you write your own dispatch, read it before you `launch`.

## The consent screen

`AuthorizeProtocol` is the host's half of the sign-in contract. Your activity reads the request,
lets the user decide, and finishes with one of three results.

```kotlin
class MyAuthorizeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val caller = CallerIdentity.of(this) ?: return finishWith(     // (1)!
            AuthorizeProtocol.errorResult(ExceptionsErrorCode.UNKNOWN, "Start me for a result."),
        )
        val request = AuthorizeProtocol.requestFrom(intent)            // (2)!

        // …show the caller, the accounts, the level and the targets…
    }

    private suspend fun approve(webId: String, caller: CallerIdentity, request: AccessRequest) {
        val entries = AuthorizeProtocol.entriesFor(request, storageRootsOf(webId))   // (3)!
        val grant = AppGrant(caller.packageName, webId, caller.label, entries, Instant.now().toString())
        grants.put(grant)
        finishWith(AuthorizeProtocol.grantedResult(webId, grant))
    }
}
```

1. `null` when the activity was not started for a result. Refuse then: Android names the calling
   package only in that case, and a grant recorded against a caller you cannot name is a grant for
   whoever asks next.
2. `AccessRequest.DEFAULT` when the app sent none — the whole pod at Edit.
3. Requested paths are storage-relative, because at request time the app does not know the WebID.
   This resolves each against every storage root of the chosen account.

Declare the activity with `ACTION_AUTHORIZE` **and the category `DEFAULT`**. `client` sends an Intent with an
action and a package, but without the name of a class. Android then looks only at filters with the category
`DEFAULT`.

```xml
<activity android:name=".MyAuthorizeActivity" android:exported="true">
    <intent-filter>
        <action android:name="com.erfangholami.solidservices.action.AUTHORIZE" />
        <category android:name="android.intent.category.DEFAULT" />
    </intent-filter>
</activity>
```

## Storing grants

`AppGrantStore` keeps one grant per `(package, WebID)`. `DataStoreAppGrantStore` is the
implementation over a Preferences `DataStore`; a value it cannot parse reads as no grants, which
refuses every call rather than allowing one.

Two lifecycle hooks matter, and forgetting either is a security bug rather than a rough edge:

- **Signing an account out** must call `revokeAll(webId)`. A grant that outlives its session comes
  back to life when the user signs in again.
- **An app being uninstalled** should call `revokePackage(packageName)`, from a receiver for
  `ACTION_PACKAGE_FULLY_REMOVED`. Ignore the replacing case, or an ordinary update drops access.

Grants are **only on the device, on purpose**. Nothing about them is on the pod: the pod knows the user, and it
cannot see which app on the phone sent a request. The
[description of app access](https://github.com/erfangholami/SolidShare/blob/main/documents/APP_ACCESS.md) in
the repository of Solid Share has the reasons, and tells why this is not Web Access Control.

## See the apps

A list of grants needs the name and the icon of each app. `CallerIdentity.of(packageManager, packageName)`
gives them. Read them when you show them, because an app can change both in an update.

Since Android 11, the apps on a phone do not see each other. The library solves this, and you add nothing to
your manifest: each app with `client` has a service with the action `ACTION_CLIENT_MARKER`, and `host` has a
`<queries>` entry for this action.

## The client's side

An app with `client` connects to you only if `client` knows your package **and** your signing key.
`HostResolver` in `client` has this list, and today it has one entry: Solid Share. A second host thus needs a
change in `client`. This is on purpose. If the action were sufficient, each app could declare it and get the
data of the user.

The key is necessary because the name of a package is not a proof. On a phone without Solid Share, another
app could have its name. `client` compares the SHA-256 of the signing certificate with the values that it
knows. If they are different, the call fails, and the message says why.

`client` does not check the key when the **calling** app is a debug build. Thus you can test with a host that
you built yourself.

See [App access](app-access.md) for what each verb needs, and
[Architecture](../project/architecture.md) for how the modules fit together.
