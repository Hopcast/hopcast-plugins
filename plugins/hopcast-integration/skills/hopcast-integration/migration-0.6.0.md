# Migrating an existing integration to 0.6.0

Use this when the project already pins iOS `HopcastKit` 0.4.x, Android
`sdk-hopcast-android` 0.5.x, `hopcast_flutter` 0.4.x, or a 0.6.0 release
candidate (rc1). No public declaration of iOS 0.4.1, Android 0.5.2 or the
Flutter 0.4.x Dart API was removed: the code compiles, but **new integration
requirements and behaviour changes** must be handled. Background:
`transports.md`. These checklists were validated on partner apps (Jellyfin
Swiftfin / jellyfin-android, HopChat, AfreekaPlay).

0.6.0 is published (2026-11-04); the current release is **0.7.2**. Apply this
checklist for the 0.6.0 changes, but pin **0.7.2** directly (iOS `exact:
"0.7.2"`, Android `0.7.2`, Flutter `ref: 0.7.2`, `distribution.md`) wherever
it says `0.6.0`, then apply `migration-0.7.2.md` (sends link discovered peers
by themselves, Android Watch Together and kill switch).

## What changed for every platform

- **One automatic mode, no transport choice**: Bluetooth LE for discovery,
  wake-up, messages and small files; a silent switch to peer-to-peer Wi-Fi for
  large files between phones of the same platform.
- **Requirements checked at build**: missing → no engine, `integrationError`
  (or `buildOrThrow` throws) naming every item. No silent fallback.
- **iPhone ↔ Android is Bluetooth only**: files ≤ the Bluetooth cap (256 KiB by
  default, end-to-end padding counts). Above it: `refused(tooLargeForBluetooth)`
  up front, or `TransferErrorReason.tooLargeForBluetooth` after the start (also
  for the legacy `sendFiles`). The app decides (compress / skip).
- **Same platform, large file to a Bluetooth-only peer**: waits for Wi-Fi; the
  sender is told through `onOutgoingPendingPayload` (Flutter
  `outgoingPendingPayloads`).
- **Rejected invitation** → `failed` + `invitationRejected` (was `cancelled`);
  **peer leaving mid-send** → `failed` + `peerDisconnected`.
- `PeerInfo.alias`: show `alias ?? displayName` (online / hybrid: the
  advertised name is a backend id).
- **Online / hybrid**: logic unchanged; the D2D leg uses the automatic engine. A
  server-instructed iPhone ↔ Android transfer above the Bluetooth cap fails with
  `tooLargeForBluetooth`.

### Mixed-version rollouts (the only use of the transport option)

A 0.6.0 phone does **not** see a 0.4.1 iPhone (MultipeerConnectivity) nor a
0.5.2 Android phone (Google Nearby). Only while older phones are still in the
field, the **deprecated** escape hatch keeps the old links (and gives up
Bluetooth: no background, no iPhone ↔ Android):

| Platform | Escape hatch | Extra need |
|---|---|---|
| iOS | `.setOfflineTransport(.both)` (or `.multipeer`) | `NSBonjourServices` also `_<serviceId>._udp` |
| Android | `.setOfflineTransport(OfflineTransport.NEARBY)` | Google Play Services |
| Flutter | `build(offlineTransport: HopcastOfflineTransport.iosNetworkAndMultipeer)` on iPhones / `androidNearby` on Android | same as native |

Ask the developer whether such a rollout is needed; remove the option once
every phone runs 0.6.0.

## iOS `HopcastKit` → 0.6.0

- [ ] Bump the package: `.package(url: "https://github.com/Hopcast/hopcast-sdk-ios", exact: "0.6.0")`
      (or "Exact Version 0.6.0" in Xcode), then `xcodebuild -resolvePackageDependencies`.
- [ ] Remove `setOfflineTransport` (unless a mixed rollout, above),
      `setCrossPlatformWifi` and the app's `WifiSecretSealer`, and the
      `com.apple.developer.networking.HotspotConfiguration` entitlement if it
      was only used for them.
- [ ] Info.plist, the four checked items: `NSBluetoothAlwaysUsageDescription`,
      `UIBackgroundModes` `bluetooth-central` + `bluetooth-peripheral`,
      `NSLocalNetworkUsageDescription`, `NSBonjourServices` `_<serviceId>._tcp`
      (`_udp` not needed outside the escape hatch).
- [ ] Build the SDK and register listeners in
      `application(_:didFinishLaunchingWithOptions:)` on every launch (SwiftUI:
      `UIApplicationDelegateAdaptor`) with `buildOrThrow()`, or `build()` then
      check `HopcastSDK.integrationError`; surface the error (debug assertion,
      error screen), never swallow it. Provision can still happen later; in
      online / hybrid mode keep the "release + rebuild once after the first
      provision" logic.
- [ ] Prefer `trySendFiles`; handle `tooLargeForBluetooth` both as a refusal
      (`.refused(.tooLargeForBluetooth)`) and as a failure
      (`transferFailed(.tooLargeForBluetooth)`). Keep `@unknown default` on every
      `switch` over an SDK enum (`TransferErrorReason` gained
      `connectionTimeout` and `tooLargeForBluetooth`).
- [ ] Optional: `onOutgoingPendingPayload` → "waiting for Wi-Fi" UI.
- [ ] Before sending media, read `peerInfo(endpointId:)?.maxFileBytes` and
      `canUpgradeToWifi`.
- [ ] Peer names: `peerInfo(endpointId:)?.alias ?? neighbor.displayName`.
- [ ] Rejected invitation / peer leaving: fix UI that treated `.cancelled` as
      "rejected".
- [ ] Swift 6 language mode: declare listener conformances `@preconcurrency`.
- [ ] Xcode 27: deployment target iOS 15+; third-party packages may fail to
      build (not Hopcast).
- [ ] From rc1: `setAppBytesListener` → `setOnAppBytesReceivedListener`
      (deprecated alias kept); rc1 silently fell back to Wi-Fi only without the
      Bluetooth key, 0.6.0 reports an integration error.
- [ ] Release builds have no SDK logs; for field debugging use the diagnostic
      variant on test devices only (`transports.md`).

## Android `sdk-hopcast-android` → 0.6.0

- [ ] Bump `implementation("fr.hopcast:sdk-hopcast-android:0.6.0")`. Repository,
      desugaring and packaging excludes are unchanged.
- [ ] Remove `setOfflineTransport` (keep `NEARBY` only during a mixed rollout
      with 0.5.2 phones) and `setCrossPlatformWifi` / `WifiSecretSealer`.
      Nearby-only options (`setAutoDisconnectAfterTransfer`,
      `setTransferWatchdog`, auto-sync, bulk-send events, telemetry) do nothing
      in automatic mode: review code that relies on them.
- [ ] Never strip SDK permissions with `tools:node="remove"`, especially
      `FOREGROUND_SERVICE_CONNECTED_DEVICE` (`build()` reports them missing).
- [ ] Declare a `connectedDevice` foreground service (`HopcastService` or the
      app's own with `android:foregroundServiceType="connectedDevice"`); targetSdk
      34+ → declare it in the Play Console.
- [ ] App `minSdk 26`, or handle `IntegrationRequirement.MinApiLevel` (no Nearby
      fallback any more).
- [ ] `buildOrThrow()` (or `build()` + `HopcastSDK.integrationError`), then
      `HopcastSDK.getMissingPermissions()` requested before `startSharing()`.
- [ ] Kotlin `when` over `TransferErrorReason` / `SendRefusalReason`: add `else`
      branches, and an explicit `TOO_LARGE_FOR_BLUETOOTH` text on both paths
      (`Refused(TOO_LARGE_FOR_BLUETOOTH)` and
      `TransferFailed(TOO_LARGE_FOR_BLUETOOTH)`).
- [ ] Java implementers of `PendingPayloadListener` must implement
      `onOutgoingPendingPayload` (Kotlin: default no-op). Optional "waiting for
      Wi-Fi" UI.
- [ ] Read `peerInfo(endpointId)` (`maxFileBytes`, `canUpgradeToWifi`) before
      sending media.
- [ ] Peer names: `peerInfo(id)?.alias ?: neighbor.displayName`.
- [ ] Rejected invitation → `TRANSFER_FAILED` + `TransferFailed(INVITATION_REJECTED)`
      (was `TRANSFER_CANCELLED`); peer leaving → `TRANSFER_FAILED` +
      `TransferFailed(PEER_DISCONNECTED)`. Fix UI that read
      `TRANSFER_CANCELLED` as "rejected".
- [ ] Never depend on `fr.hopcast:sdk-hopcast-android-debug` and never resolve
      `fr.hopcast` from `mavenLocal()` in a release build.

## Flutter `hopcast_flutter` → 0.6.0

- [ ] Bump the git `ref` to `0.6.0`, `flutter pub get`, `cd ios && pod install`.
- [ ] Remove `offlineTransport:` from `build()` (except a mixed rollout, above)
      and any native `experimentalWifiSecretSealer` hook and sealer.
- [ ] **Android binary source changed** (from 0.4.x): the AAR is no longer
      embedded; the plugin injects
      `https://raw.githubusercontent.com/Hopcast/hopcast-sdk-android/main/maven`
      (group `fr.hopcast`). Under `RepositoriesMode.FAIL_ON_PROJECT_REPOS`, add
      it to `dependencyResolutionManagement` yourself. Network-restricted CI
      must allow it.
- [ ] iOS binary: the plugin vendors `HopcastKit.xcframework` (was
      `HopcastSDKKit`); native code that imported `HopcastSDKKit` must import
      `HopcastKit`.
- [ ] iOS Info.plist: the four checked items (as for iOS native). Deployment
      target 15.0; on iPadOS 27 adopt the UIScene lifecycle.
- [ ] Android: `minSdk 26`, `connectedDevice` service declared in
      `AndroidManifest.xml` (+ Play Console), SDK permissions not stripped;
      background needs `keepSharingInBackground: true`.
- [ ] `buildOrThrow()` (catch `HopcastIntegrationException`, show an
      integration-error screen) or `build()` + `integrationError()`; then
      `missingPermissions()` / `requestPermissions()` before `startSharing()`.
- [ ] iOS early build: the plugin rebuilds the SDK natively on every launch
      from the last configuration (opt out with `HopcastEarlyBuild = NO`). Keep
      calling `build()` early; call `release()` only on logout.
- [ ] Handle `HopcastSendRefusalReason.tooLargeForBluetooth` and
      `HopcastTransferErrorReason.tooLargeForBluetooth`; read
      `peer.info?.canUpgradeToWifi` / `wouldBeRefused(totalBytes)` before
      sending media.
- [ ] Optional: `outgoingPendingPayloads` → "waiting for Wi-Fi".
- [ ] Show `peer.label` (`alias ?? displayName`).
- [ ] Deprecations (warnings, removal planned for 1.0): `sendFiles` →
      `trySendFiles`; `HopcastTransferEvent.reason` /
      `HopcastTransferOutcome.reason` → `errorReason` (typed). Track
      `trySendFiles` outcomes per recipient with `stateChanged` +
      `transferFailed.errorReason`.
- [ ] Rejected invitations: `stateChanged(failed)` + `invitationRejected`
      (`wasRejected` already follows).
- [ ] Keep a `default:` branch on every switch over plugin enums.
- [ ] Apps that call the plugin's native channels directly (`hopcast/methods`,
      event channels) keep working.

## After any migration

Run the checklist of `SKILL.md` step 5, then test on two physical devices of
each platform pair the app supports (iPhone ↔ iPhone, Android ↔ Android,
iPhone ↔ Android).
