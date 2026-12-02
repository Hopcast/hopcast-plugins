# Getting the Hopcast SDK and the SDK key

> **Release status: 0.7.2 on all three channels.** iOS tag `0.7.2` + GitHub
> Release asset on `Hopcast/hopcast-sdk-ios` (previous public iOS: 0.7.0),
> Android Maven `0.7.2` in `Hopcast/hopcast-sdk-android` (+ optional
> `sdk-hopcast-android-media3`; previous public Android: 0.6.0), and tag
> `0.7.2` on `Hopcast/hopcast-sdk-flutter` (wraps the native SDKs 0.7.2).
> Watch Together and the kill switch exist natively on iOS and Android; sends
> link discovered peers by themselves (`migration-0.7.2.md`). Previous
> versions (iOS `0.7.0` / `0.6.0`, Android `0.6.0`, Flutter `0.6.0`, and
> iOS `0.4.1`, Android `0.5.2`, Flutter `0.4.1`) stay resolvable for apps not
> migrated yet. Never point the app at a local build, `mavenLocal()` or a
> private repository.

## Access model: the key is the gate

The SDK packages can be **downloaded freely**, with no registry credentials and
no git access to request. What unlocks them is the **SDK key** (`pk_live_…`).

- Until `provision(sdkKey, userId)` has succeeded with a valid key, every SDK
  call is a silent no-op.
- Hopcast can revoke a key from the console at any time. On iOS (0.6.1+) and
  Android (0.7.2) the SDK then switches itself off on the enrolled phones
  (kill switch, `platforms/ios.md`, `platforms/android.md`); a new key shipped
  in an app update revives it.

So the only credential to obtain is the key.

| Need | Where |
|---|---|
| SDK key (`pk_live_…`) | Create an account and a key at **https://console.hopcast.io**. If the developer has no access, they ask Hopcast (see Support). |
| Support | **contact@hopcast.io** |

**Never commit the key.** Inject it at build time (`--dart-define`, `xcconfig`,
`local.properties` / `BuildConfig`). The platform guides show how. If the key is
missing, stop and ask the developer for it. Never invent one.

---

## iOS (native): Swift Package Manager

| | |
|---|---|
| Package URL | `https://github.com/Hopcast/hopcast-sdk-ios` |
| Product / module | `HopcastKit` (`import HopcastKit`) |
| Version rule | `exact: "0.7.2"` (pre-1.0 minors may change experimental APIs) |
| Min | iOS 14 (Flutter plugin: iOS 15), Xcode 15+ |
| Auth | none |

The repository's `Package.swift` declares a `binaryTarget(url:checksum:)`: the
`HopcastKit.xcframework.zip` is an asset of the GitHub Release `0.7.2`
(`https://github.com/Hopcast/hopcast-sdk-ios/releases/download/0.7.2/HopcastKit.xcframework.zip`),
and SwiftPM downloads it and verifies its checksum. The app only adds the
package. Never download the zip by hand, vendor it, or edit the checksum: a
checksum mismatch means a wrong or tampered asset; contact Hopcast.

How to add it depends on the project type:

1. **`Package.swift` project**: add it to `dependencies`:
   ```swift
   .package(url: "https://github.com/Hopcast/hopcast-sdk-ios", exact: "0.7.2")
   ```
   Then add it to the target:
   ```swift
   .product(name: "HopcastKit", package: "hopcast-sdk-ios")
   ```
2. **XcodeGen (`project.yml`) or Tuist (`Project.swift`)**: declare the package
   in the spec, then regenerate the project.
   ```yaml
   # XcodeGen
   packages:
     HopcastKit:
       url: https://github.com/Hopcast/hopcast-sdk-ios
       exactVersion: 0.7.2
   targets:
     App:
       dependencies:
         - package: HopcastKit
   ```
3. **Plain `.xcodeproj`**: ask the developer to do the GUI step, which takes
   about 30 seconds:
   1. **File → Add Package Dependencies…**
   2. Paste `https://github.com/Hopcast/hopcast-sdk-ios`.
   3. Choose "Exact Version" `0.7.2`.
   4. Add `HopcastKit` to the app target.

   Wait for confirmation before continuing. Edit `project.pbxproj` by hand only
   if the developer explicitly asks for it.

Check the result with `xcodebuild -resolvePackageDependencies`, then build.

---

## Android (native): Maven

| | |
|---|---|
| Coordinates | `fr.hopcast:sdk-hopcast-android:0.7.2` (+ optional `fr.hopcast:sdk-hopcast-android-media3:0.7.2` for Watch Together with Media3) |
| Repository | `https://raw.githubusercontent.com/Hopcast/hopcast-sdk-android/main/maven` (a static Maven repo served from the public GitHub repo `Hopcast/hopcast-sdk-android`) |
| Auth | none |

1. **Declare the repository** where the project resolves its dependencies.

   Modern projects (`settings.gradle.kts`, `dependencyResolutionManagement`):
   ```kotlin
   dependencyResolutionManagement {
       repositories {
           google()
           mavenCentral()
           maven("https://raw.githubusercontent.com/Hopcast/hopcast-sdk-android/main/maven")
       }
   }
   ```
   Groovy `settings.gradle`:
   ```groovy
   dependencyResolutionManagement {
       repositories {
           google()
           mavenCentral()
           maven { url 'https://raw.githubusercontent.com/Hopcast/hopcast-sdk-android/main/maven' }
       }
   }
   ```
   Legacy projects that declare repositories in the root `build.gradle` put the
   same `maven { url '…' }` line in `allprojects { repositories { … } }`.

2. **Add the dependency** (plus the mandatory host configuration described in
   `platforms/android.md`, step 2):
   ```kotlin
   // app/build.gradle.kts
   dependencies {
       implementation("fr.hopcast:sdk-hopcast-android:0.7.2")
       coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")   // mandatory
       // Optional, only for Watch Together with Media3 / ExoPlayer (ready-made Media3PlayerClock):
       // implementation("fr.hopcast:sdk-hopcast-android-media3:0.7.2")
       // implementation("androidx.media3:media3-exoplayer:1.2.1")        // or the app's Media3 version
   }
   ```

   The `-media3` artifact comes from the same repository. The core artifact
   does not depend on Media3: apps without Watch Together, or with another
   player, do not add it (`watch-together.md`).

The SDK's transitive dependencies (Nearby, OkHttp, the MQTT client and its
WebSocket transport `io.netty:netty-codec-http`, coroutines…) resolve
automatically from `google()` and `mavenCentral()`. Do not add
`netty-codec-http` yourself: that workaround was only needed with 0.5.1, whose
POM missed it (online mode never reached `onCloudReady`). If the project pins
0.5.1, upgrade and remove the manual dependency.

Only `fr.hopcast:sdk-hopcast-android` (and, optionally,
`fr.hopcast:sdk-hopcast-android-media3`) is for apps. The
`fr.hopcast:sdk-hopcast-android-debug` diagnostic artifact (SDK logs) exists
only in Hopcast's local builds for test devices: never depend on it, and never
resolve `fr.hopcast` from `mavenLocal()` in an app.
`com.google.firebase:firebase-messaging` is **not** pulled in: apps that use the
online or hybrid mode add it themselves (see `modes/online.md`).

Check the result with `./gradlew :app:dependencies --configuration releaseRuntimeClasspath`
or simply `./gradlew assembleDebug`.

---

## Flutter: `hopcast_flutter`

| | |
|---|---|
| Package | `hopcast_flutter` `0.7.2` |
| Source | git repository `https://github.com/Hopcast/hopcast-sdk-flutter`, tag `0.7.2` (**not** published on pub.dev) |
| Auth | none |

```yaml
# pubspec.yaml
dependencies:
  hopcast_flutter:
    git:
      url: https://github.com/Hopcast/hopcast-sdk-flutter
      ref: 0.7.2
```

Then run `flutter pub get`. Do **not** use `flutter pub add hopcast_flutter`
without the git options: the package is not on pub.dev.

The plugin brings both native SDKs 0.7.2, so there is nothing to add natively:
- Android: the AAR `fr.hopcast:sdk-hopcast-android:0.7.2` is resolved from the
  public static Maven repository
  `https://raw.githubusercontent.com/Hopcast/hopcast-sdk-android/main/maven`,
  which the plugin's Gradle script injects into every project (restricted to
  the `fr.hopcast` group). Do **not** add the Android dependency yourself. Add
  the repository to `dependencyResolutionManagement` only if
  `settings.gradle(.kts)` uses `RepositoriesMode.FAIL_ON_PROJECT_REPOS`.
  (Plugin ≤ 0.4.1 embedded the AAR instead; a network-restricted CI must now
  allow that URL.) `HOPCAST_MAVEN_LOCAL=1` / `hopcastMavenLocal=true` is for
  Hopcast's RC testing only: never use it for a release build.
- iOS: the public `HopcastKit.xcframework` 0.7.2 (module `HopcastKit`) is
  vendored by the plugin's podspec. Do **not** add the `hopcast-sdk-ios` Swift
  package to the Runner. (Plugin ≤ 0.4.1 vendored `HopcastSDKKit`.)

Plugin 0.7.2 wraps the native SDKs 0.7.2 (0.6.0 wrapped the native 0.6.0;
0.4.1 wrapped iOS 0.4.1 and Android 0.5.2). It has no Watch Together API. Drop any manual `netty-codec-http` dependency or Hopcast-specific R8
rule left from plugin 0.4.0.

The host app still needs the Gradle settings (desugaring, packaging excludes)
and the iOS settings (deployment target, Info.plist) from
`platforms/flutter.md`.

---

> **If installation fails** (repository unreachable, tag or version not found):
> do not guess other coordinates or versions. Tell the developer to contact
> contact@hopcast.io.
