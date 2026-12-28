---
title: Contributing
description: Build Android Solid Services from source, run the tests, and the conventions a change is expected to follow.
tags:
  - contributing
---

# Contributing

Contributions are welcome — bug reports, fixes, documentation and pod-server compatibility
reports all help. Please open an issue first for anything large, so the approach can be agreed
before you spend time on it.

## Build from source

**Requires JDK 17** (JetBrains Runtime 17.0.9 is what the project is developed against). Set
`JAVA_HOME` if the build complains.

```sh
git clone https://github.com/erfangholami/Android-Solid-Services.git
cd Android-Solid-Services
```

```sh
./gradlew assemble             # all libraries
```

Versions are derived from the git tag, so a working copy needs no version edits —
`-PassVersion=X.Y.Z` overrides for a build without git, and is how an unreleased version is
published to mavenLocal. The host app, Solid Share, lives in its own repository.

## Run the tests

```sh
./gradlew test                                   # unit tests on the JVM, all modules
./gradlew :host:testDebugUnitTest                # one Android module
./gradlew :Shared:testAndroidHostTest            # `Shared`, a multiplatform module
./gradlew iosSimulatorArm64Test                  # the common tests on iOS — needs a Mac with Xcode
./gradlew connectedAndroidTest                   # instrumented — needs a device or emulator
```

The modules `rdf-core`, `rdf-turtle`, `rdf-jsonld`, `Shared` and `api` are Kotlin Multiplatform modules.
Put a test in `commonTest` when it does not need Android, Java or iOS. It then runs on both platforms.

The `client` module's instrumented suite drives real calls across a process boundary. That is
where most defects in this project have lived, so it is worth running before a change to the SDK
or the AIDL surface.

### Against a real server

`SolidServerTest` in `api` runs the managers against a real Solid server: documents in each RDF syntax,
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
    ./gradlew :api:testAndroidHostTest --tests '*SolidServerTest' \
      -DsolidServers=http://localhost:3055/,http://localhost:3056/
    ```

The same test runs on iOS, because it signs in at the provider of the server and needs no browser:

```sh
./gradlew :api:iosSimulatorArm64Test --tests '*SolidServerTest' -DsolidServers=http://localhost:3055/
```

Run it before a change to the sign-in, the HTTP code, the RDF code or the access rules goes into a release.

### The Keychain of iOS

Gradle starts the iOS tests in a simulator without a Keychain. The tests of the Keychain then skip
themselves. Give Gradle a simulator that runs, and they run too:

```sh
xcrun simctl boot "iPhone 16"
./gradlew :api:iosSimulatorArm64Test -PiosDevice="iPhone 16"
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
   tunnel, for example `fd3e:46e8:7d17::1`. The Mac has the same address with `::2` at the end.

    ```sh
    xcrun devicectl device info details --device <identifier> | grep -i tunnel
    ```

4. Run the UI tests. The library accepts `http` only for `localhost`, thus the tests make the server of the
   Mac the `localhost` of the iPhone.

    ```sh
    TEST_RUNNER_SOLID_SERVER=http://localhost:3055/ TEST_RUNNER_SOLID_SERVER_MAC=fd3e:46e8:7d17::2 \
      xcodebuild -project ios-sample/SolidSample.xcodeproj -scheme SolidSample \
      -destination 'id=<identifier>' test
    ```

5. For the Kotlin tests of `api`, open the project in Xcode, select the scheme `KotlinTests` and the iPhone,
   and run it. The app has no screen. The console of Xcode shows each test and the result.

## Style and static analysis

```sh
./gradlew spotlessApply detekt
```

CI runs `spotlessCheck` and `detekt`, plus the unit and instrumented suites. Pre-existing detekt
findings are recorded per module in `detekt-baseline.xml`; re-record with `./gradlew detektBaseline`
after an intentional change.

## Try SDK changes in a consumer app

```sh
./gradlew publishToMavenLocal
```

Then add `mavenLocal()` to the consumer's repositories. The
[client sample app](https://github.com/erfangholami/Android-Solid-Service_client-sample) goes one
better: point it at a sibling checkout and it builds the SDK from source, so edits show up on the
next build with nothing to publish.

## Pull requests

- Branch from `dev` and open the pull request against it.
- Run `./gradlew spotlessApply detekt test` before pushing.
- Cover behaviour with a test where you can.
- Found something odd against a particular pod server? Say **which server** and **how it
  responded** — those reports have led to several fixes. Test pods used here are Inrupt PodSpaces
  and a Community Solid Server instance.

## Writing documentation

Docs live in `docs/` and are published with MkDocs Material. `mkdocs serve` after
`pip install -r docs-requirements.txt`.

Each capability page under **Build with it** follows the same shape, so a reader can move between
them without relearning the layout:

1. **What you can build** — concrete outcomes, not API names.
2. **Setup** — the dependency and the entry point, in Client/API tabs.
3. **Recipes** — one heading per task, phrased as the task, each with copy-paste code.
4. **How it flows** — one diagram of the path a call takes.
5. **Errors you'll hit** — symptom, cause, fix.
6. **Under the hood** — collapsed: pod shape and RDF, detailed flows, failure behaviour,
   extension points, tests, specifications implemented.

Three rules that keep the pages honest:

- **Describe what the code does**, not what it should do one day.
- **When behaviour is deliberately absent, say so and say why**, so a reader can tell a decision
  from an omission.
- **Never hand-write a version number.** Dependency blocks come from `docs/_includes/`, generated
  by `./gradlew docsIncludes` from the git tag. Three sites drifted apart the last time they were
  typed by hand.

Code examples should carry their imports. A snippet that only compiles in the context of the page
above it is not much use to someone who pasted it — or to an agent that lifted it.

## Releasing

Releasing is tagging: all Maven coordinates get their version from `vX.Y.Z`. The only file edited by
hand is `CHANGELOG.md`, which the release workflow's `versions` gate requires. The workflow publishes from
Linux: Kotlin also makes the iOS libraries there, and only the iOS tests need a Mac. Full detail in
[Releases](releases.md).
