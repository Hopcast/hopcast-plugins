---
name: hopcast-integration
description: Integrate the Hopcast device-to-device (D2D) file-sharing SDK (0.6.0) into a Flutter, native iOS (Swift) or native Android (Kotlin) app, in offline (user-driven, AirDrop-like), online (cloud-orchestrated) or hybrid mode, over Bluetooth LE and peer-to-peer Wi-Fi, including iPhone ↔ Android. Use when the user asks to add Hopcast, hopcast_flutter, HopcastKit or sdk-hopcast-android to an app, to wire nearby/peer-to-peer file sharing or messaging with Hopcast, to migrate a Hopcast integration to 0.6.0, or to debug one (no devices discovered, transfers refused or not arriving, background, provisioning errors).
---

# Hopcast SDK integration

You are integrating Hopcast into the developer's app. Hopcast moves files
**directly between nearby phones**: Bluetooth LE for discovery, messages and
small files (also between an iPhone and an Android phone), peer-to-peer Wi-Fi
for large files between phones of the same platform. The core ships as
hardened binaries, so only the public API described in this skill exists.
**Never invent APIs, URLs, versions or keys.** If something is not covered
here, say so and point the developer to Hopcast support (`distribution.md`).

## Step 0 — Read the shared concepts

Read `concepts.md` first: modes, provisioning, `serviceId`, volatile
`endpointId`, platform limits. It is short and applies everywhere. Then
`transports.md` whenever the app mixes iPhones and Android phones, must work in
the background, or sends media: transports, behaviour by app state, the
256 KiB Bluetooth cap, typed sends.

**The SDK proposes, the app decides.** The SDK reports what each neighbour can
do and precise outcomes (typed refusals and failure reasons); it holds no
policy. Compressing under the Bluetooth cap, choosing the transport, waiting for
Wi-Fi and cancelling stale copies are code **you write in the app**.

> **Release status: 0.6.0 is a release candidate (rc1), not published yet.**
> <!-- flip-at-0.6.0-publication -->
> If resolving `0.6.0` fails (tag, release asset or Maven version not found),
> it is not published yet: say so, do not guess other versions or sources, and
> either wait or stay on iOS 0.4.1 / Android 0.5.2 / Flutter 0.4.1 (skill
> v1.2.0) after asking the developer. Details: `distribution.md`.

**Existing integration?** If the project already pins an older Hopcast
version, follow `migration-0.6.0.md` before anything else.

## Step 1 — Detect the platform

| Evidence in the project | Platform | Guide |
|---|---|---|
| `pubspec.yaml` with a `flutter:` section | **Flutter** | `platforms/flutter.md` |
| `*.xcodeproj` / `Package.swift`, Swift sources, no `pubspec.yaml` | **iOS native** | `platforms/ios.md` |
| `build.gradle(.kts)` with `com.android.application`, no `pubspec.yaml` | **Android native** | `platforms/android.md` |

If several platforms apply (e.g. a native app with both iOS and Android
targets), ask which ones to integrate.

## Step 2 — Pick the mode

| Mode | Use when | Flutter | iOS | Android |
|---|---|---|---|---|
| **offline** | Users choose what to send to whom (AirDrop-like). Works without internet after a one-time enrollment. | ✅ | ✅ | ✅ |
| **online** | The app distributes **its own content** (episodes, media, documents…) and wants Hopcast to deliver it automatically from nearby devices that already have it. | ✅ | ✅ | ✅ |
| **hybrid** | Both, with user-facing switches. | ✅ | ✅ | ✅ |

Current versions: Flutter `hopcast_flutter` 0.6.0, iOS `HopcastKit` 0.6.0,
Android `fr.hopcast:sdk-hopcast-android` 0.6.0.

- If the developer did not say which mode, **ask**, and explain the difference in
  one sentence each.
- Every mode is available on every platform. In Flutter, use only the
  `hopcast_flutter` Dart API: never reach the native SDKs through custom
  platform channels.

Then read the mode guide: `modes/offline.md`, `modes/online.md` or
`modes/hybrid.md`. Online and hybrid also rely on the offline guide's
transfer-listener rules.

## Step 2b — Pick the transport

| The app needs | iOS | Android | Flutter `offlineTransport:` |
|---|---|---|---|
| iPhone ↔ Android, or background operation (**recommended**) | `.networkAndBluetooth` (default when `NSBluetoothAlwaysUsageDescription` is declared) | `BLE_WIFI_DIRECT` (opt in; API 26+) | `bluetoothAndWifi` |
| Same platform only, foreground, 0.5.2 behaviour | `.network` | `NEARBY` (**default**) | `null` (native defaults: iOS Bluetooth if the key is declared, Android Nearby) |
| Coexist with 0.4.1 iPhones during a rollout | `.both` / `.multipeer` | — | `iosNetworkAndMultipeer` |

Ask when unsure: "Will your users exchange between iPhones and Android phones?"
and "Must it work while the app is in the background?". Over Bluetooth only,
files are capped at **256 KiB per send**: tell the developer early, the app
must compress media or refuse (`transports.md`).

## Step 3 — Collect inputs (ask; never guess)

1. **The SDK package.** The packages are public, with no credentials. Install
   them exactly as `distribution.md` describes for the platform (SwiftPM for
   iOS, a Maven repository for Android, a git dependency for Flutter). If
   installation fails, do not guess other sources: tell the developer to
   contact Hopcast.
2. **`sdkKey`** (`pk_live_…`). This is the only credential. The developer gets
   it from https://console.hopcast.io. **Never write it into source files.**
   Inject it at build time; each platform guide shows how. Until a valid key is
   provisioned, the SDK does nothing.
3. **`userId`**: the app's own logged-in user id. Find where login completes in
   the codebase: `provision` belongs right after it.
4. **`serviceId`**: short, lowercase, `a-z0-9`, unique to the app, e.g.
   `acmeshare`. Propose one from the app name and confirm it with the developer.
5. **Device display name**: generate it once and persist it, e.g. the user's
   first name plus a short random suffix.
6. Offline mode only: the **acceptance policy** for incoming transfers. Choose
   between accept all, ask the user every time, or allow/block lists.
7. **Transport and background** (step 2b): mixed iPhone/Android users?
   Background needed? Android background → a `connectedDevice` foreground
   service, declared in the Play Console.
8. Online / hybrid only: the **content id scheme**, where the app downloads its
   content, and whether the app already uses Firebase Cloud Messaging (for push
   wake-ups).

## Step 4 — Implement

1. Apply the platform setup from the guide: dependency, Gradle / Podfile /
   Info.plist (incl. `UIBackgroundModes` for Bluetooth), permissions, Android
   foreground service.
2. Copy the reference implementation into the app and adapt its `ADAPT` spots:

   | Platform | Reference file |
   |---|---|
   | Flutter | `examples/flutter/hopcast_service.dart` |
   | iOS | `examples/ios/HopcastManager.swift` |
   | Android | `examples/android/HopcastManager.kt` |

   These files compile against the real SDK (0.4.1 / 0.5.2 API, unchanged in
   0.6.0). Keep their structure and their order of calls, and apply the 0.6.0
   additions from the platform guide: transport choice, `trySendFiles` with
   refusal handling, iOS build in `didFinishLaunching`.
3. Hook it into the app:
   - start it after login and once permissions are granted;
   - expose neighbours, progress and received files to the UI;
   - tear it down on logout.
4. Match the existing code style, state management and DI of the host project.

## Step 5 — Verify

Go through this checklist and tell the developer the result:

- [ ] `provision` is called after login, guarded by `isProvisioned`, and its
      failure is handled without blocking the app.
- [ ] The `sdkKey` is injected at build time and not committed.
- [ ] iOS: the `serviceId` passed to the SDK matches `NSBonjourServices`
      (`_<id>._tcp`; `_<id>._udp` too for `.multipeer` / `.both`). The
      Bluetooth, Local Network and Bonjour keys are present, plus
      `UIBackgroundModes` `bluetooth-central` + `bluetooth-peripheral` for a
      Bluetooth transport.
- [ ] iOS native: the SDK is built and its listeners registered in
      `application(_:didFinishLaunchingWithOptions:)` on every launch.
      Flutter: `build()` runs as early as possible in `main()`.
- [ ] Transport: the one chosen in step 2b, identical on all the app's phones
      of a platform (`NEARBY` and `BLE*` never see each other). iPhone ↔
      Android needs a Bluetooth transport on **both** sides.
- [ ] Sends use `trySendFiles` and handle every refusal, at least
      `tooLargeForBluetooth` (compress under `maxFileBytes`, or tell the user).
      Per-recipient outcomes treat `failed` + `invitationRejected` as
      "rejected" (not `cancelled`). Switches over SDK enums keep a fallback
      branch (`@unknown default`, `else`, `default`).
- [ ] Android background with a `BLE*` transport: a `connectedDevice`
      foreground service started from a visible activity after permissions
      (Flutter: also `keepSharingInBackground: true`), and the developer knows
      to declare it in the Play Console (targetSdk 34+).
- [ ] Android (native and Flutter): core library desugaring and the META-INF
      packaging excludes are configured, and runtime permissions are requested
      before start. On API 33+ this includes `NEARBY_WIFI_DEVICES`.
- [ ] Android native: the Hopcast Maven repository is declared in
      `settings.gradle(.kts)` (or `allprojects`). Flutter: the plugin injects
      it; declare it yourself only under `FAIL_ON_PROJECT_REPOS`.
- [ ] Versions: iOS `0.6.0`, Android `0.6.0`, Flutter `ref: 0.6.0` (or the
      previous ones if 0.6.0 is not published yet). No Hopcast-specific R8 rule
      and no manual `netty-codec-http` dependency. Native Android release
      build: `HopcastSDK.runProtocolSelfCheck().passed` is `true`.
- [ ] No diagnostic artifact: no `fr.hopcast:sdk-hopcast-android-debug`, no
      `mavenLocal()` for `fr.hopcast`, no diagnostic `HopcastKit` build in an
      app meant for release.
- [ ] Repeated sends to the same peer (Android `NEARBY`): the link is kept open
      (`setAutoDisconnectAfterTransfer(false)` / Flutter
      `build(autoDisconnectAfterTransfer: false)`), with no `disconnect` after
      each transfer; disconnect only when the session ends.
- [ ] Online / hybrid: `declareNeed` is not called while the app's own
      `sendFiles` to the same peer is running.
- [ ] Android online / hybrid with push: `firebase-messaging` is a dependency
      of the app (directly, or through `firebase_messaging` in Flutter).
- [ ] Flutter iOS: `platform :ios, '15.0'` in the Podfile and a Runner
      deployment target of 15.0.
- [ ] Listeners are attached **before** sharing starts (Flutter), or right after
      `build()` (native).
- [ ] `endpointId`s are resolved fresh before each send and never persisted.
- [ ] Every incoming invitation is answered, with accept or reject.
- [ ] Received files are moved out of the SDK cache.
- [ ] Online: inventory is (re)declared on every `onCloudReady` (Flutter:
      `HopcastOnlineEventType.cloudReady`). Content files live at
      `cacheDirectory/<contentId>`. `enableOnlineMode()` is called explicitly.
- [ ] Teardown calls `release()`.
- [ ] The project builds: `flutter analyze` / `flutter build`, `xcodebuild`, or
      `./gradlew assembleDebug`.

Then remind the developer:
- Testing needs **two physical devices**. Test each pair the app supports:
  iPhone ↔ iPhone, Android ↔ Android, and iPhone ↔ Android (Bluetooth
  transport on both, files ≤ 256 KiB).
- Wi-Fi and Bluetooth must be on.
- The Bluetooth link is not encrypted and Wi-Fi Direct has no TLS: private
  content needs end-to-end encryption in the app (padding counts toward the
  Bluetooth cap).

## When something does not work

Use `troubleshooting.md`, and the troubleshooting table in `modes/online.md` for
the online mode. Refused sends, cross-platform and background questions:
`transports.md`. The #1 cause is "not provisioned": the SDK silently ignores
every call until `provision` has succeeded once.

## Hard rules

- Do not call, override or mention backend, broker or API URLs. They belong to
  the SDK. Use `OnlineConfig()` / `const HopcastOnlineConfig()` without
  `brokerUrl`.
- Do not strip, shrink, repackage or re-sign the shipped binaries.
- Do not add `<uses-permission>` entries on Android. The SDK merges its own.
- Do not use APIs that are not listed in the platform guides.
- Do not enable the experimental Android access point → iPhone Wi-Fi
  (`setCrossPlatformWifi` / `WifiSecretSealer`) unless the developer explicitly
  asks for it; never in a production build.
- Never ship an app linked to a diagnostic / `-debug` Hopcast artifact.
- Do not hide refusals with automatic retries or silent fallbacks: surface
  them to the app's own policy.
