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

`host` brings `auth`, `resources`, `sharing`, `contacts` and `tickets`. Your app receives a call of another app, and then
your app talks to the pod.

## The five services

Each service is a small class that extends `HostService`. It only makes its binder:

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

1. `HostService` cancels this scope in `onDestroy`. Thus a call to the pod ends together with its service.
2. The place for the data of an upload. The host first writes it to a file, because it can be necessary to send a request a
   second time.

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
    The grant protects the service. A permission of your own adds nothing, because each app can ask for it. It only stops apps
    that have no grant, and the host refuses these apps already.

## The guard

`AccessGuard` checks each call in three steps:

1. Android must give the package of the calling app.
2. The WebID must have a session in your app.
3. The grant of the calling app must cover the call.

Make one guard, and give it to all binders:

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

The parts of the guard:

- **`ScopedAccessPolicy`** has the rules of the page [App access](app-access.md).
- **`VerbAccess`** has the level that each function needs. A call on a document with access rules, for example `.acl`, always
  needs Full access.
- **`ModuleRootResolver`** gives the containers of a data module. Thus a grant on the contacts also covers a call that names one
  of these containers. When the pod does not answer, let the resolver throw. The app then gets this error, and not "no
  permission".

!!! warning "The guard knows the access rules by their address"
    It knows the forms of the usual servers:

    - `.acl`, `.acr` or `._aux/acl` at the end of the path
    - `ext=acl` or `ext=acr` in the query

    On a server with another form, an app with the level Edit can change the access rules of its folder.

The package comes from `Binder.getCallingUid()`. Another app cannot change this value, but you can read it only on the thread
of the call. `AccessGuard.gate(...)` reads it at the correct time. In your own code, read it before you start a coroutine.

## The consent screen

An app starts the sign-in with an activity of your app. `AuthorizeProtocol` has the functions for this activity: it reads the
request, and it makes the three possible results.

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

1. It is `null` when the app did not start your activity for a result. Android then does not tell the name of the app. Refuse the
   request, because a grant for an unknown app is a grant for each app.
2. Without a request of the app, this is `AccessRequest.DEFAULT`: the complete pod at the level Edit.
3. The paths of a request start at the storage, because the app does not know the account before. This function adds each path to
   each storage of the account.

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

`AppGrantStore` keeps one grant for each app and each WebID. `DataStoreAppGrantStore` does this in a `DataStore` for
preferences. When it cannot read its value, there are no grants, and the host refuses each call.

Two events must remove grants. If you forget one of them, an app keeps an access that it must not have:

- **The user signs an account out.** Call `revokeAll(webId)`. If not, the old grant works again after the next sign-in.
- **The user removes an app from the phone.** Call `revokePackage(packageName)` in a receiver for
  `ACTION_PACKAGE_FULLY_REMOVED`. Do nothing for an update of the app, because the app keeps its access.

Grants are **only on the device, on purpose**. Nothing about them is on the pod: the pod knows the user, and it
cannot see which app on the phone sent a request. The
[description of app access](https://github.com/erfangholami/SolidShare/blob/main/documents/APP_ACCESS.md) in
the repository of Solid Share has the reasons, and tells why this is not Web Access Control.

## See the apps

A list of grants needs the name and the icon of each app. `CallerIdentity.of(packageManager, packageName)`
gives them. Read them when you show them, because an app can change both in an update.

Since Android 11, the apps on a phone do not see each other. The library solves this, and you add nothing to
your manifest. Each app with `client` has a service with the action `ACTION_CLIENT_MARKER`. `host` has a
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
