# Migrating an existing integration to 0.6.0

Use this when the project already pins iOS `HopcastKit` 0.4.x, Android
`sdk-hopcast-android` 0.5.x or `hopcast_flutter` 0.4.x. No public declaration
of iOS 0.4.1, Android 0.5.2 or the Flutter 0.4.x Dart API was removed: the code
compiles, but **behaviour changes** must be reviewed. Background: `transports.md`.

Before starting, check the release status in `distribution.md`: if 0.6.0 is
not published yet, do not migrate a production app. <!-- flip-at-0.6.0-publication -->

## iOS `HopcastKit` 0.4.1 → 0.6.0

- [ ] Bump the package: `.package(url: "https://github.com/Hopcast/hopcast-sdk-ios", exact: "0.6.0")`
      (or "Exact Version 0.6.0" in Xcode), then `xcodebuild -resolvePackageDependencies`.
- [ ] **Default transport changed.** 0.4.1 always used MultipeerConnectivity;
      0.6.0 uses `.networkAndBluetooth` (Info.plist has
      `NSBluetoothAlwaysUsageDescription`) or `.network`. Neither sees a 0.4.1
      iPhone. If users will mix versions, pin `.setOfflineTransport(.both)` (or
      `.multipeer`) until everyone runs 0.6.0. Ask the developer.
- [ ] Info.plist: `NSBonjourServices` keeps `_<serviceId>._tcp` (`_udp` is only
      needed for `.multipeer` / `.both`). For Bluetooth (background, Android
      interop) add `UIBackgroundModes` `bluetooth-central` +
      `bluetooth-peripheral`.
- [ ] Build the SDK and register listeners in
      `application(_:didFinishLaunchingWithOptions:)` on every launch (SwiftUI:
      `UIApplicationDelegateAdaptor`). Provision can still happen later (after
      login); in online / hybrid mode keep the existing "release + rebuild once
      after the first provision" logic.
- [ ] Prefer `trySendFiles` to `sendFiles`; handle `tooLargeForBluetooth`
      (read `peerInfo(endpointId:)?.maxFileBytes` before sending media).
- [ ] Rejected invitation: the sender now gets `.failed` +
      `transferFailed(.invitationRejected)` (was `.cancelled`); a recipient
      leaving mid-send always gets `.failed` + `transferFailed(.peerDisconnected)`.
      Fix UI that treated `.cancelled` as "rejected".
- [ ] Add `@unknown default` to every `switch` over an SDK enum
      (`TransferErrorReason` gained `connectionTimeout`).
- [ ] Swift 6 language mode: declare listener conformances `@preconcurrency`.
- [ ] Release builds have no SDK logs any more; for field debugging use the
      diagnostic variant on test devices only (`transports.md`).

## Android `sdk-hopcast-android` 0.5.2 → 0.6.0

- [ ] Bump `implementation("fr.hopcast:sdk-hopcast-android:0.6.0")`. Repository,
      desugaring and packaging excludes are unchanged.
- [ ] With the default `NEARBY` transport the app behaves as in 0.5.2, except
      the per-recipient outcomes: rejected invitation → `TRANSFER_FAILED` +
      `TransferFailed(INVITATION_REJECTED)` (was `TRANSFER_CANCELLED`); recipient
      leaving mid-send → `TRANSFER_FAILED` + `TransferFailed(PEER_DISCONNECTED)`.
      Fix UI that read `TRANSFER_CANCELLED` as "rejected".
- [ ] Merged manifest gains `FOREGROUND_SERVICE_CONNECTED_DEVICE`,
      `CHANGE_NETWORK_STATE` and optional `uses-feature` entries. Targeting API
      34+ **and** running a `connectedDevice` foreground service → declare it in
      the Play Console. Never running one → the app may remove the permission
      with `tools:node="remove"`.
- [ ] To reach iPhones: `.setOfflineTransport(OfflineTransport.BLE_WIFI_DIRECT)`
      on **all** the app's phones (a `NEARBY` phone and a `BLE*` phone never see
      each other), runtime permissions of `getRequiredPermissions()`, and a
      `connectedDevice` foreground service for background operation. Code that
      relies on Nearby-only features (bulk events, `setAutoDisconnectAfterTransfer`,
      watchdog, auto-sync) must be reviewed before switching.
- [ ] Prefer `trySendFiles`; `when` over `SendRefusalReason` must cover
      `TOO_LARGE_FOR_BLUETOOTH` (or have an `else`).
- [ ] Never depend on `fr.hopcast:sdk-hopcast-android-debug` and never resolve
      `fr.hopcast` from `mavenLocal()` in a release build.

## Flutter `hopcast_flutter` 0.4.1 → 0.6.0

- [ ] Bump the git `ref` to `0.6.0`, `flutter pub get`, `cd ios && pod install`.
- [ ] **Android binary source changed**: the AAR is no longer embedded; the
      plugin injects `https://raw.githubusercontent.com/Hopcast/hopcast-sdk-android/main/maven`
      (group `fr.hopcast`) into every project. If `settings.gradle(.kts)` uses
      `RepositoriesMode.FAIL_ON_PROJECT_REPOS`, add that repository to
      `dependencyResolutionManagement` yourself. Network-restricted CI must
      allow it.
- [ ] iOS binary: the plugin now vendors the public `HopcastKit.xcframework`
      (was `HopcastSDKKit`); the Dart API did not change. Native code that
      imported `HopcastSDKKit` must import `HopcastKit`.
- [ ] iOS default transport changed (see the iOS list). Mixed rollout with
      0.4.x iPhones: `build(offlineTransport: HopcastOfflineTransport.iosNetworkAndMultipeer)`.
- [ ] iOS Info.plist: for Bluetooth add `UIBackgroundModes`
      `bluetooth-central` + `bluetooth-peripheral` (`NSBluetoothAlwaysUsageDescription`
      is already there).
- [ ] To reach iPhones from Android: `build(offlineTransport: HopcastOfflineTransport.bluetoothAndWifi)`
      on every phone; background on Android also needs
      `keepSharingInBackground: true` and a `connectedDevice` foreground service
      (+ Play Console declaration).
- [ ] Deprecations (warnings, removal planned for 1.0): `sendFiles` →
      `trySendFiles`; `HopcastTransferEvent.reason` /
      `HopcastTransferOutcome.reason` → `errorReason` (typed).
- [ ] Track `trySendFiles` outcomes per recipient with `stateChanged`
      (`finished` / `cancelled` / `failed`) + `transferFailed.errorReason`. The
      `bulkStarted` / `bulkFinished` bracket only remains for the deprecated
      `sendFiles` and Android Nearby bulk sends.
- [ ] Rejected invitations: `stateChanged(failed)` + `invitationRejected`
      (was cancelled). `wasRejected` already follows.
- [ ] Keep a `default:` branch on every switch over plugin enums (unknown wire
      values parse to `unknown`).
- [ ] iOS background relaunch: build as early as possible in `main()` (see
      `platforms/flutter.md`).

## After any migration

Run the checklist of `SKILL.md` step 5, then test on two physical devices of
each platform pair the app supports (iPhone ↔ iPhone, Android ↔ Android, and
iPhone ↔ Android if a Bluetooth transport is used).
