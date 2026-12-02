---
name: hopcast-integration
description: Integrate the Hopcast device-to-device (D2D) file-sharing SDK (0.7.2 on iOS, Android and Flutter) into a Flutter, native iOS (Swift) or native Android (Kotlin) app, in offline (user-driven, AirDrop-like), online (cloud-orchestrated) or hybrid mode, over Bluetooth LE and peer-to-peer Wi-Fi, including iPhone ↔ Android; on native iOS and Android also add Watch Together (synced group playback, co-viewing on nearby phones, from one phone's file or a media server). Use when the user asks to add Hopcast, hopcast_flutter, HopcastKit or sdk-hopcast-android to an app, to wire nearby/peer-to-peer file sharing or messaging with Hopcast, to add "watch together", synced playback, co-viewing or shared video watching between nearby phones, to handle SDK key revocation (kill switch), to migrate a Hopcast integration to 0.6.0 or 0.7.2, or to debug one (no devices discovered, transfers refused or not arriving, background, provisioning errors).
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
policy. Compressing under the Bluetooth cap, showing "waiting for Wi-Fi" and
cancelling stale copies are code **you write in the app**.

> **Release status:** **0.7.2** on all three channels. iOS `HopcastKit` 0.7.2
> (Watch Together fixes + send fix; no API change from 0.7.0), Android
> `sdk-hopcast-android` 0.7.2 (first public 0.7.x: Watch Together, kill
> switch, send fix; optional `sdk-hopcast-android-media3`), Flutter
> `hopcast_flutter` 0.7.2 (wraps the native 0.7.2; no Watch Together). Since
> 0.7.2 a send to a discovered peer links it by itself: **no invite before
> sending**. Use these versions; never point the app at a local build,
> `mavenLocal()` or a private repository. Details: `distribution.md`.

**Existing integration?** If the project already pins an older Hopcast
version, follow `migration-0.6.0.md` before anything else (from 0.4.x / 0.5.x);
then `migration-0.7.2.md` for 0.6.x / 0.7.0 → 0.7.2 on every platform (plus
`migration-0.7.0.md` for an iOS app coming from 0.6.x).

**Watch Together request?** If the developer wants synced playback, co-viewing
or "watch together" (nearby phones playing the same media at the same
position), that is a separate native feature on iOS and Android
(interoperable): read `watch-together.md` and use
`examples/ios/WatchTogetherManager.swift` or
`examples/android/WatchTogetherManager.kt`. It needs the base integration
too. Flutter has no Watch Together API: say so, do not invent one. (The kill
switch, unlike Watch Together, does have a Dart API since 0.7.2:
`sdkDisabled`, `isDisabled()`, `HopcastIdentityError.sdkDisabled`; see
`platforms/flutter.md`.)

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

Current versions: Flutter `hopcast_flutter` 0.7.2, iOS `HopcastKit` 0.7.2,
Android `fr.hopcast:sdk-hopcast-android` 0.7.2.

- If the developer did not say which mode, **ask**, and explain the difference in
  one sentence each.
- Every mode is available on every platform. In Flutter, use only the
  `hopcast_flutter` Dart API: never reach the native SDKs through custom
  platform channels.

Then read the mode guide: `modes/offline.md`, `modes/online.md` or
`modes/hybrid.md`. Online and hybrid also rely on the offline guide's
transfer-listener rules.

## Step 2b — Transport: nothing to choose

0.6.0+ runs **one automatic mode** on every platform: Bluetooth LE for
discovery, wake-up, messages and small files, and a silent switch to
peer-to-peer Wi-Fi for large files between phones of the same platform (iOS
Network.framework / AWDL, Android Wi-Fi Direct / Aware). Never call
`setOfflineTransport` / pass Flutter `offlineTransport:` in a new integration
(deprecated; migration escape hatch only, see `migration-0.6.0.md`).

Tell the developer early: **iPhone ↔ Android is Bluetooth only**, files are
capped at **256 KiB per send** (end-to-end padding counts). The SDK says so
(`maxFileBytes`, `canUpgradeToWifi`, `tooLargeForBluetooth`); the app decides
(compress, thumbnail, skip). Details: `transports.md`.

**Integration requirements are checked by `build()`**: if any is missing, the
engine does not start and `integrationError` / `buildOrThrow` name each item.
iOS: `NSBluetoothAlwaysUsageDescription`, `UIBackgroundModes`
`bluetooth-central` + `bluetooth-peripheral`, `NSLocalNetworkUsageDescription`,
`NSBonjourServices` `_<serviceId>._tcp`. Android: device API ≥ 26
(`MinApiLevel`; set app `minSdk 26`), the SDK's merged manifest permissions
kept, a `connectedDevice` foreground service declared (API 29+).

## Step 2c — Watch Together (native iOS and Android, optional)

Synced group playback on nearby phones, from one phone's file or an HTTP
media server: opt-in with `Builder.setWatchTogetherEnabled(true)`, then
`WatchTogether.host` / `setInvitationListener` / `join`, the playback URL
opened in the app's own player (iOS: AVPlayer or VLC adapter; Android:
`Media3PlayerClock` from `fr.hopcast:sdk-hopcast-android-media3`, or a custom
`PlayerClock`), and events for host lost / master changed. Everything is in `watch-together.md`. Mixed iPhone +
Android groups need a media server reachable by both platforms; devices
reachable only over Bluetooth get playback control but no media.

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
7. **Mixed iPhone/Android users and media sizes** (step 2b): what the app
   does with a file above the Bluetooth cap. Android: the `connectedDevice`
   foreground service is mandatory; targetSdk 34+ → declare it in the Play
   Console.
8. Watch Together only (native iOS / Android): the **source** (local file, or HTTP origin with
   byte-range support), the **`sourceGroupId`** for a server stream (an app
   id such as a media-server id), how each device gets its own URL and
   credentials for that server, and which **player** (AVPlayer, VLC, Media3 /
   ExoPlayer…).
9. Online / hybrid only: the **content id scheme**, where the app downloads its
   content, and whether the app already uses Firebase Cloud Messaging (for push
   wake-ups).

## Step 4 — Implement

1. Apply the platform setup from the guide: dependency, Gradle / Podfile /
   Info.plist (the four required items), Android `minSdk 26` and
   `connectedDevice` foreground service.
2. Copy the reference implementation into the app and adapt its `ADAPT` spots:

   | Platform | Reference file |
   |---|---|
   | Flutter | `examples/flutter/hopcast_service.dart` |
   | iOS | `examples/ios/HopcastManager.swift` |
   | Android | `examples/android/HopcastManager.kt` |

   `examples/ios/WatchTogetherManager.swift` (AVPlayer adapter) and
   `examples/android/WatchTogetherManager.kt` (Media3) are the references for
   Watch Together. The iOS and Android files compile against the 0.7.2 SDKs;
   the Flutter one is written against the Dart API kept since 0.4.1. Keep
   their structure and their order of calls, and apply the additions from the
   platform guide: `buildOrThrow` (or `integrationError`) surfaced to the
   developer, Android `getMissingPermissions` before `startSharing`,
   `trySendFiles` straight to a discovered peer (no invite first) with
   `tooLargeForBluetooth` handled as refusal **and** failure and
   `connectionTimeout` handled per recipient, optional "waiting for Wi-Fi" UI,
   `alias ?? displayName`, iOS build in `didFinishLaunching`, the kill switch.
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
- [ ] Integration requirements: `buildOrThrow()` succeeds (or
      `integrationError` is `nil`/`null` after `build()`) and a failure is
      surfaced loudly in development, never swallowed.
- [ ] iOS: the `serviceId` passed to the SDK matches `NSBonjourServices`
      (`_<id>._tcp`). `NSBluetoothAlwaysUsageDescription`,
      `NSLocalNetworkUsageDescription` and `UIBackgroundModes`
      `bluetooth-central` + `bluetooth-peripheral` are present.
- [ ] iOS native: the SDK is built and its listeners registered in
      `application(_:didFinishLaunchingWithOptions:)` on every launch.
      Flutter: `build()` runs as early as possible in `main()`.
- [ ] No `setOfflineTransport` / `offlineTransport:` (except a documented
      mixed-version rollout), no `setCrossPlatformWifi` / `WifiSecretSealer`.
- [ ] Sends call `trySendFiles` directly with a discovered `endpointId` (no
      `inviteNeighbors` / wait-for-`established` before sending, 0.7.2) and
      handle `connectionTimeout` / `CONNECTION_TIMEOUT` per recipient ("could
      not reach", retry). `noConnectedRecipient` is treated as "peer gone".
- [ ] Sends use `trySendFiles` and handle every refusal, at least
      `tooLargeForBluetooth` (compress under `maxFileBytes`, or tell the user),
      and `TransferErrorReason.tooLargeForBluetooth` after the start. A large
      send to a same-platform Bluetooth-only peer may show "waiting for Wi-Fi"
      (`onOutgoingPendingPayload` / `outgoingPendingPayloads`).
- [ ] Peer names shown as `alias ?? displayName` (Flutter `peer.label`).
      Per-recipient outcomes treat `failed` + `invitationRejected` as
      "rejected" (not `cancelled`). Switches over SDK enums keep a fallback
      branch (`@unknown default`, `else`, `default`).
- [ ] Android: `minSdk 26` (or `MinApiLevel` handled), a `connectedDevice`
      foreground service declared (`HopcastService` or the app's own), started
      from a visible activity after permissions for background operation
      (Flutter: also `keepSharingInBackground: true`); the developer knows to
      declare it in the Play Console (targetSdk 34+). No SDK permission removed
      with `tools:node="remove"`.
- [ ] Android (native and Flutter): core library desugaring and the META-INF
      packaging excludes are configured, and `getMissingPermissions()`
      (Flutter `missingPermissions()` / `requestPermissions()`) are requested
      before `startSharing`.
- [ ] Android native: the Hopcast Maven repository is declared in
      `settings.gradle(.kts)` (or `allprojects`). Flutter: the plugin injects
      it; declare it yourself only under `FAIL_ON_PROJECT_REPOS`.
- [ ] A revoked key is handled (kill switch): a `SdkDisabledListener` is
      registered **before** `build()` (Flutter 0.7.2: `sdkDisabled` is
      listened to and `await isDisabled()` is checked after `build()`),
      `HopcastSDK.isDisabled` is checked at launch, and the sharing UI is
      hidden when disabled (no crash, no retry loop). `provision` runs at
      every launch with the key of the current build, so a new key revives
      the SDK (`platforms/ios.md`, `platforms/android.md`).
- [ ] Watch Together (native iOS / Android, only if requested):
      `setWatchTogetherEnabled(true)` on every `build()`, SDK provisioned and
      `startSharing()` / `enableOfflineMode()` called;
      `WatchTogetherError` handled (`sdkDisabled`, `notProvisioned`,
      `notEnabled`, `alreadyInSession`, `invitationExpired`; Kotlin
      `SdkDisabled`…); playback URL opened **before** `attach`; iOS adapter
      kept strongly; Android: main thread only, `resumeAfterForeground()`
      in `Activity.onStart`, cleartext to `127.0.0.1` allowed;
      `setRate` never changes play/pause; player controls routed through the
      session; `.hostLost`, `.needsServerOrSamePlatformPeer` and `.ended`
      handled with an `@unknown default` (`.ended(.endedBy(participantId:name:))`
      shows who stopped); two distinct actions, "Leave" (`leave()`) and "Stop
      for everyone" (`end()`, any participant); every nearby invitation shown
      (a list when there are several, with `participantCount`), not just the
      first; `resumeAfterForeground()` on
      `didBecomeActive`; `setInvitationListener(nil)` and `leave()` when the
      screen goes away; no secrets in `metadata`.
- [ ] Versions: iOS 0.7.2, Android 0.7.2, Flutter `ref: 0.7.2` (Android
      `sdk-hopcast-android-media3:0.7.2` only for Watch Together with Media3). No Hopcast-specific R8 rule
      and no manual `netty-codec-http` dependency. Native Android release
      build: `HopcastSDK.runProtocolSelfCheck().passed` is `true`.
- [ ] No diagnostic artifact: no `fr.hopcast:sdk-hopcast-android-debug`, no
      `mavenLocal()` for `fr.hopcast`, no diagnostic `HopcastKit` build in an
      app meant for release.
- [ ] Online / hybrid: `declareNeed` is not called while the app's own
      `sendFiles` to the same peer is running.
- [ ] Android online / hybrid with push: `firebase-messaging` is a dependency
      of the app (directly, or through `firebase_messaging` in Flutter).
- [ ] Flutter iOS: `platform :ios, '15.0'` in the Podfile and a Runner
      deployment target of 15.0 (Xcode 27 requires iOS 15+ anyway; iPadOS 27
      requires the UIScene lifecycle). The plugin's early native build is on
      (opt out only with `HopcastEarlyBuild = NO`); `release()` only on logout.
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
- Watch Together was validated on simulators, unit tests (Android: JVM tests)
  and a few real iPhones, **not yet on real devices** for multi-device radio
  behaviour, long background suspension, VLC and mixed iPhone + Android: test
  those scenarios on real devices. The 0.7.2 send change (link on send) was
  validated with unit tests: test sends to discovered, not-yet-connected
  peers on real devices too.
- Testing needs **two physical devices**. Test each pair the app supports:
  iPhone ↔ iPhone, Android ↔ Android, and iPhone ↔ Android (files ≤
  256 KiB).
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
- Do not add `<uses-permission>` entries on Android. The SDK merges its own;
  never remove them with `tools:node="remove"` (`build()` reports them
  missing), especially `FOREGROUND_SERVICE_CONNECTED_DEVICE`.
- Do not use APIs that are not listed in the platform guides, nor
  `watch-together.md`. Never document or guess how Watch Together works
  internally: behaviour and public API only.
- Watch Together never replaces the app's player or rights handling: content
  protection (DRM) and licences stay the app's own.
- Do not choose a transport (`setOfflineTransport` / `offlineTransport:`),
  except the documented mixed-rollout escape hatch. Android access point →
  iPhone Wi-Fi is not available.
- Never ship an app linked to a diagnostic / `-debug` Hopcast artifact.
- Do not hide refusals with automatic retries or silent fallbacks: surface
  them to the app's own policy.
- Do not add an invite-then-wait step before sending on 0.7.2: the SDK links
  discovered peers itself (`inviteNeighbors` only to pre-connect).
