---
title: Contributing
description: Build Solid Services from its source, run the tests, and follow the rules of the project.
tags:
  - contributing
---

# Contributing

Each help is welcome: reports of problems, corrections, documentation, and reports about pod servers. For a large
change, please open an issue first. Then we can agree on the way before you spend time on it.

## Build from source

You need **JDK 17** and the Android SDK 37. For iOS, you also need a Mac with Xcode.

```sh
git clone https://github.com/erfangholami/Android-Solid-Services.git
cd Android-Solid-Services
```

```sh
./gradlew assemble             # all modules
```

The version comes from the git tag, thus no file has it. Use `-PlibraryVersion=X.Y.Z` for a build without git, or to
publish a version of your own on your computer. Solid Share has a repository of its own.

Each folder is a module, and the module `client` is also the artifact `client`. The page
[Architecture](architecture.md) shows how the modules depend on each other. The folder `build-logic` has the build
code that they share: a module only names its plugins and its dependencies.

## Run the tests

```sh
./gradlew test                                   # the unit tests of all modules, on your computer
./gradlew :sharing:testAndroidHostTest           # one module for Android and iOS
./gradlew :host:testDebugUnitTest                # one module only for Android
./gradlew iosSimulatorArm64Test                  # the common tests on iOS: needs a Mac with Xcode
./gradlew connectedAndroidTest                   # needs a phone or an emulator
```

The modules `ipc`, `client`, `host` and `compose` are only for Android. All others are for both platforms. Put a test
in `commonTest` when it does not need Android, Java or iOS. It then runs on both platforms.

The tests of `client` on a phone do real calls between two processes. Run them before you change `ipc`, `client` or
`host`.

`LayeringTest` in the module `testing` checks the borders between the modules. If it fails, its message names the rule.

### Against a real server

`SolidServerTest` in `auth` runs the managers against a real Solid server: documents in each RDF syntax,
sharing, contacts, tickets, the inbox and live notifications. It makes its own accounts and pods. A
normal test run skips it, because it needs a server.

1. Start a [Community Solid Server](https://github.com/CommunitySolidServer/CommunitySolidServer). It
   needs Node.js, and it keeps its data in memory.

    ```sh
    npx @solid/community-server -p 3055
    ```

2. Start a second one with ACP, if your change is about access rules. It keeps its data in a folder.

    ```sh
    npx @solid/community-server -p 3056 -c @css:config/file-acp.json -f ./acp-pods
    ```

3. Name the servers in the test run.

    ```sh
    ./gradlew :auth:testAndroidHostTest --tests '*SolidServerTest' \
      -DsolidServers=http://localhost:3055/,http://localhost:3056/
    ```

The same test runs on iOS, because it signs in at the provider of the server and needs no browser:

```sh
./gradlew :auth:iosSimulatorArm64Test --tests '*SolidServerTest' -DsolidServers=http://localhost:3055/
```

Run it before a change to the sign-in, the HTTP code, the RDF code or the access rules goes into a release.

### The Keychain of iOS

Gradle starts the iOS tests in a simulator without a Keychain. The tests of the Keychain then skip
themselves. Give Gradle a simulator that runs, and they run too:

```sh
xcrun simctl boot "iPhone 16"
./gradlew :auth:iosSimulatorArm64Test -PiosDevice="iPhone 16"
```

### The iOS sample

`ios-sample` is an app with one screen: it signs in, lists the pod, writes a file and signs out. Its UI
tests use the real browser sheet of iOS and a real server.

1. Start a Community Solid Server on port 3055, as in the part above.
2. Run the tests on a simulator.

    ```sh
    TEST_RUNNER_SOLID_SERVER=http://localhost:3055/ \
      xcodebuild -project ios-sample/SolidSample.xcodeproj -scheme SolidSample \
      -destination 'platform=iOS Simulator,name=iPhone 16' test
    ```

You can also open the project in Xcode, change the address in the app to `http://localhost:3055/`, and
sign in by hand.

### On an iPhone

A simulator has no real Secure Enclave, and it uses the network of the Mac. Thus, before a release, run the
tests on an iPhone too. The iPhone needs the Developer Mode, and it must be unlocked.

1. Make the file `ios-sample/Local.xcconfig` with your team. Git ignores this file.

    ```text
    DEVELOPMENT_TEAM = ABCDE12345
    ```

2. Connect the iPhone, and find its identifier.

    ```sh
    xcrun devicectl list devices
    ```

3. Find the address of the Mac for this iPhone. This command shows the address of the iPhone in the USB
   tunnel, for example `fd00:1234:5678::1`. The Mac has the same address with `::2` at the end.

    ```sh
    xcrun devicectl device info details --device <identifier> | grep -i tunnel
    ```

4. Run the UI tests. The library accepts `http` only for `localhost`, thus the tests make the server of the
   Mac the `localhost` of the iPhone.

    ```sh
    TEST_RUNNER_SOLID_SERVER=http://localhost:3055/ TEST_RUNNER_SOLID_SERVER_MAC=fd00:1234:5678::2 \
      xcodebuild -project ios-sample/SolidSample.xcodeproj -scheme SolidSample \
      -destination 'id=<identifier>' test
    ```

5. For the Kotlin tests of a module, write its name into `ios-sample/Config.xcconfig`, at `KOTLIN_TESTS_MODULE`.
   Open the project in Xcode, select the scheme `KotlinTests` and the iPhone, and run it. The app has no screen.
   The console of Xcode shows each test and the result.

## Style and static analysis

```sh
./gradlew spotlessApply detekt
```

The CI of the project runs `spotlessCheck`, `detekt`, `lint`, `checkKotlinAbi` and all tests. The file
`detekt-baseline.xml` of a module has the old findings. After a change that you want, write it again with
`./gradlew detektBaseline`.

### The public API

The folder `api` of a module has a text file with its complete public API. `checkKotlinAbi` fails when the code and
this file are different. Thus nobody changes the public API without knowing it. When you want the change, write the
file again:

```sh
./gradlew updateKotlinAbi
```

## Try a change in your app

```sh
./gradlew publishToMavenLocal -PlibraryVersion=1.1.0-SNAPSHOT
```

Add `mavenLocal()` to the repositories of your app, and use this version. The version must end with `-SNAPSHOT`,
because all other versions need the signing key of the project.

## Pull requests

- Make your branch from `dev`, and open the pull request for `dev`.
- Run `./gradlew spotlessApply detekt checkKotlinAbi test` before you push.
- Write a test for each change of the behaviour.
- Do you have a problem with one pod server? Tell us **which server**, and **what it answered**. Such reports
  led to many corrections.

## Documentation

The pages are in `docs/`, and MkDocs Material makes the site from them:

```sh
pip install -r docs-requirements.txt
./gradlew dokkaToDocs docsIncludes
mkdocs serve
```

Each page below **Build with it** has the same parts, in this order:

1. **What you can build**: results for a user, and no names of functions.
2. **Setup**: the modules and the first object, for both ways to the pod.
3. **Recipes**: one heading for each task, with code to copy.
4. **How it flows**: one diagram of a call.
5. **Errors you'll hit**: what you see, why, and what to do.
6. **Under the hood**: details for people who change the library. The reader opens them.

These rules apply to each page:

- **Write what the code does**, and not what it will do one day.
- **If something is missing on purpose, say it, and say why.**
- **Do not write a version number by hand.** The lines with the BOM come from `docs/_includes/`. The task
  `docsIncludes` takes the version from the changelog.
- **Write short sentences** with simple words, in the present tense. The project uses the rules of Simplified
  Technical English (ASD-STE100).

## Releases

A tag `vX.Y.Z` starts a release: all artifacts get their version from it. Before the tag, `CHANGELOG.md` must have an
entry for the version. The workflow publishes from Linux, because Kotlin can also make the libraries for iOS there. Only
the tests for iOS need a Mac.
