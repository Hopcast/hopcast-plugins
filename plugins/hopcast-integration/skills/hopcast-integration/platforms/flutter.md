# Flutter — `hopcast_flutter` setup

`hopcast_flutter` 0.6.0 supports the **offline, online and hybrid** modes on
both Android and iOS, through one Dart API, and iPhone ↔ Android over
Bluetooth LE. Transports, background and limits: `transports.md`.

Support matrix:

| | Android | iOS |
|---|---|---|
| Min version | API 21 (Android 5.0) | **iOS 15.0** (plugin podspec and app) |
| Native core | AAR `fr.hopcast:sdk-hopcast-android:0.6.0`, resolved from the Hopcast Maven repo (injected by the plugin) | `HopcastKit.xcframework` 0.6.0, vendored by the plugin |
| Bluetooth transports | API 26+ | `NSBluetoothAlwaysUsageDescription` |
| Registration | automatic (plugin loader) | automatic (plugin loader) |

Package constraints: Dart SDK `>=2.17.0 <4.0.0`, Flutter `>=3.0.0`.

---

## Step 1 — Add the dependency

Follow the **Flutter** section of `distribution.md`. **Do not invent a source or
a version.** The package is a git dependency, not a pub.dev package:

```yaml
# pubspec.yaml
dependencies:
  hopcast_flutter:
    git:
      url: https://github.com/Hopcast/hopcast-sdk-flutter
      ref: 0.6.0
```

Then `flutter pub get`. The plugin brings both native SDKs: do **not** add the
Android dependency, nor the iOS Swift package (repository caveat: step 3). No wiring is
needed in `MainActivity` / `AppDelegate`: the plugin registers itself.

## Step 2 — Choose a `serviceId`

The `serviceId` is the discovery namespace: **only devices built with the same
`serviceId` see each other.** Use a short, lowercase ASCII string (letters and
digits only, no spaces) that is specific to the app, e.g. `acmeshare`. Put it in
one Dart constant: the iOS `Info.plist` (step 4) must repeat it exactly.

## Step 3 — Android host configuration

Edit `android/app/build.gradle.kts`. If the project uses `build.gradle` (Groovy),
translate the syntax and keep the same values.

```kotlin
android {
    defaultConfig {
        minSdk = maxOf(flutter.minSdkVersion, 21)
    }

    compileOptions {
        // REQUIRED: the SDK uses java.time / java.nio
        isCoreLibraryDesugaringEnabled = true
    }

    // REQUIRED: transitive jars ship duplicate META-INF entries
    packaging {
        resources {
            excludes += setOf(
                "META-INF/INDEX.LIST",
                "META-INF/io.netty.versions.properties",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE", "META-INF/LICENSE.txt",
                "META-INF/NOTICE", "META-INF/NOTICE.txt",
            )
            pickFirsts += setOf("META-INF/native-image/**")
        }
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")
}
```

Groovy equivalent:

```groovy
android {
    defaultConfig { minSdkVersion Math.max(flutter.minSdkVersion, 21) }
    compileOptions { coreLibraryDesugaringEnabled true }
    packaging {
        resources {
            excludes += ['META-INF/INDEX.LIST', 'META-INF/io.netty.versions.properties',
                         'META-INF/DEPENDENCIES', 'META-INF/LICENSE', 'META-INF/LICENSE.txt',
                         'META-INF/NOTICE', 'META-INF/NOTICE.txt']
            pickFirsts += ['META-INF/native-image/**']
        }
    }
}
dependencies { coreLibraryDesugaring 'com.android.tools:desugar_jdk_libs:2.1.4' }
```

- **Permissions**: the bundled AAR declares all the permissions it needs, and they
  are merged into the app automatically. **Do not add `<uses-permission>`
  entries.** They still have to be requested at runtime: call
  `requestPermissions()` from Dart.
- **Maven repository**: the plugin's Gradle script injects
  `https://raw.githubusercontent.com/Hopcast/hopcast-sdk-android/main/maven`
  (group `fr.hopcast`) into every project. If `settings.gradle(.kts)` forces
  `RepositoriesMode.FAIL_ON_PROJECT_REPOS`, declare that repository in
  `dependencyResolutionManagement` yourself (Flutter's default template does
  not force it). Network-restricted CI must allow the URL. Never set
  `HOPCAST_MAVEN_LOCAL=1` / `hopcastMavenLocal=true` (Hopcast RC testing only).
- **Release builds (R8)**: no Hopcast rule is needed. The AAR ships complete
  consumer rules (full mode included) and a reflection-free D2D protocol, so
  debug and release builds interoperate.
  Remove any Hopcast-specific rule or manual `io.netty:netty-codec-http`
  dependency added as a workaround for plugin 0.4.0.
- **Online / hybrid push**: the native SDK declares `firebase-messaging` as
  `compileOnly`. Apps that want push wake-ups add `firebase_messaging` (and the
  usual FlutterFire setup), which brings it. See `modes/online.md`.
- **Never strip, shrink or repackage the AAR.** It is already hardened, and
  re-processing it breaks the SDK or slows down transfers badly.
- **Bluetooth transport and background (0.6.0)**: to reach iPhones build every
  Android phone with `offlineTransport: HopcastOfflineTransport.bluetoothAndWifi`
  (API 26+, else Nearby fallback: check `offlineTransport()`). By default the
  plugin stops sharing in the background; to keep Bluetooth links pass
  `keepSharingInBackground: true` **and** run a `connectedDevice` foreground
  service (the SDK's `HopcastService` declared in `AndroidManifest.xml`, or the
  app's own), started from a visible activity after the permissions; declare
  it in the Play Console (targetSdk 34+). Details: `platforms/android.md`,
  "Foreground service".

## Step 4 — iOS host configuration

`ios/Podfile`:

```ruby
platform :ios, '15.0'
```

Also set the Runner target's iOS Deployment Target to 15.0 (Xcode → Runner →
General, or `IPHONEOS_DEPLOYMENT_TARGET = 15.0`). Since 0.4.1 the plugin itself
requires iOS 15.0 (Xcode 27 rejects lower targets). Then run
`cd ios && pod install`.

`ios/Runner/Info.plist`: replace `acmeshare` with the `serviceId` from step 2.
The Bonjour entries must use **exactly** the same value (`_udp` is only needed
for `iosMultipeer` / `iosNetworkAndMultipeer`).

```xml
<key>NSLocalNetworkUsageDescription</key>
<string>Used to discover and share files with nearby devices.</string>
<key>NSBonjourServices</key>
<array>
    <string>_acmeshare._tcp</string>
    <string>_acmeshare._udp</string>
</array>
<key>NSBluetoothAlwaysUsageDescription</key>
<string>Used to exchange messages and files with nearby phones, without a network.</string>
<key>UIBackgroundModes</key>
<array>
    <string>bluetooth-central</string>
    <string>bluetooth-peripheral</string>
</array>
```

With `NSBluetoothAlwaysUsageDescription` the iOS default transport is
Bluetooth + Network.framework; without it, Wi-Fi only (iPhone ↔ iPhone).
Mixed rollout with 0.4.x iPhones (MultipeerConnectivity): pass
`offlineTransport: HopcastOfflineTransport.iosNetworkAndMultipeer` until every
phone runs 0.6.0.

If `NSBonjourServices` does not match the `serviceId`, iOS **silently** blocks
discovery: no error and no permission prompt.

The `HopcastKit.xcframework` is vendored by the plugin's podspec, so there is
nothing more to declare.

## Step 5 — Inject the `sdkKey` without committing it

```bash
flutter run --dart-define=HOPCAST_SDK_KEY=pk_live_xxx
```

```dart
const String kHopcastSdkKey = String.fromEnvironment('HOPCAST_SDK_KEY');
// Fail loudly in debug if it is missing:
assert(kHopcastSdkKey.isNotEmpty, 'Pass --dart-define=HOPCAST_SDK_KEY=…');
```

## Step 6 — Wire the SDK

Follow the mode guide (`modes/offline.md`, `modes/online.md`,
`modes/hybrid.md`, Flutter sections). A complete reference service covering the
three modes lives in `examples/flutter/hopcast_service.dart`: copy it and adapt
it.

Order in Flutter: **`requestPermissions` → `build(mode:)` → `provision` (if
needed) → subscribe to streams → `startSharing()` / `enableOnlineMode()`**.

- `provision` requires `build` first (otherwise `HopcastIdentityException` with
  `error == notBuilt`).
- Online / hybrid on iOS: the name advertised to peers is fixed at `build()` and
  must be the provisioned device id. If the device was **not** provisioned when
  `build()` ran, call `release()` then `build()` again once, right after the
  first successful `provision`. The reference service does this. It is harmless
  on Android.
- **iOS background relaunch caveat.** HopcastKit wants to be built in
  `didFinishLaunching` on every launch, also when iOS relaunches the app in the
  background for a Bluetooth event. In Flutter the SDK is built from Dart, after
  the engine started, so the event that relaunched the app may be handled late
  or lost. Call `build()` (and attach the streams) **as early as possible in
  `main()`**, before `runApp` work that waits on the UI, when the device is
  already provisioned. A native early-build hook is planned for a 0.6.x
  release; do not write one through a custom platform channel.

**0.6.0 build options and typed send:**

```dart
await HopcastFlutter.instance.build(
  deviceId: deviceName,
  serviceId: 'acmeshare',
  offlineTransport: HopcastOfflineTransport.bluetoothAndWifi, // null = native defaults
  bluetoothMaxFileBytes: kHopcastDefaultBluetoothMaxFileBytes, // 0…2 MiB; ArgumentError out of range
  backgroundWifiUpgrade: true,       // iOS only
  keepSharingInBackground: false,    // Android only; true needs a connectedDevice foreground service
);

final r = await HopcastFlutter.instance.trySendFiles(
  endpointIds: [peer.neighbor.endpointId],   // resolved fresh from the `peers` stream
  filePaths: [path],
);
if (r.refusalReason == HopcastSendRefusalReason.tooLargeForBluetooth) {
  final cap = peer.info?.maxFileBytes ?? kHopcastDefaultBluetoothMaxFileBytes;
  // App decision: recompress under `cap`, send a thumbnail, or tell the user.
} else if (r.isStarted) {
  // Outcome per recipient: transferEvents `stateChanged` (finished / cancelled /
  // failed) + `transferFailed.errorReason`. Cancel: cancelTransfer(r.transferId!).
}
```

## Flutter API at a glance

Everything goes through the singleton `HopcastFlutter.instance`
(`import 'package:hopcast_flutter/hopcast_flutter.dart';`).

| Method | Notes |
|---|---|
| `Future<bool> requestPermissions()` | Android runtime permissions. Always returns `true` on iOS: the system shows the Local Network prompt on the first discovery. |
| `Future<List<String>> getRequiredPermissions()` | Exact permission list for this API level. Empty on iOS. |
| `Future<void> build({required String deviceId, String serviceId = 'hopcast', HopcastMode mode = HopcastMode.offlineOnly, HopcastOnlineConfig? onlineConfig, bool autoDisconnectAfterTransfer = true, HopcastOfflineTransport? offlineTransport, int? bluetoothMaxFileBytes, bool? backgroundWifiUpgrade, bool keepSharingInBackground = false})` | 0.6.0 options: see above. Idempotent: one native instance per process until `release()` (later calls ignore their arguments). Always pass `serviceId`. Online / hybrid: pass `onlineConfig: const HopcastOnlineConfig()`. `autoDisconnectAfterTransfer` is **Android only** (ignored on iOS): pass `false` when the app sends repeatedly to the same peer (see below). |
| `Future<void> provision({required String sdkKey, required String userId})` | One-time online enrollment, called after `build`. Idempotent: succeeds without network, ignoring its arguments, while an identity is stored. Throws `HopcastIdentityException` (a `PlatformException`, code `PROVISION_FAILED` or `NOT_BUILT`), or `PlatformException` `BAD_ARGS`. |
| `Future<bool> isProvisioned()` | `false` means the SDK is **inert** and every D2D call is a silent no-op. |
| `Future<void> clearIdentity()` | Removes the stored identity. Call it, then `provision(...)` again, to switch user or rotate the key. |
| `Future<String> deviceUuid()` | Backend device id; `"unknown"` until provisioned. |
| `Future<HopcastMode> mode()` | The mode the SDK was built with. |
| `Future<void> startSharing()` / `stopSharing()` | The **offline** subsystem toggle (advertising, discovery, user-driven transfers). Calling `startSharing()` again is safe and refreshes discovery. No-op in `onlineOnly`. |
| `Future<void> enableOnlineMode()` / `disableOnlineMode()` | The **online** subsystem toggle. Idempotent. No-op in `offlineOnly` or while unprovisioned (replayed after a successful `provision`). |
| `Future<void> reportDownloadedFile({required HopcastInfraType infraType, required List<String> contentIds})` | Online inventory: this device now holds these contents. |
| `Future<void> reportRemovedFile(List<String> contentIds)` | Online inventory: contents deleted locally. |
| `Future<String?> declareNeed({required String contentId, required int ttlSeconds})` | Online: ask for a content. Returns a `needId`, or `null`. Do not call it while one of your own `sendFiles` is still running (wait for its `bulkFinished`). |
| `Future<void> cancelNeed(String needId)` | Online: drop a need. |
| `Future<void> handleFcmMessage(Map<String, dynamic> data)` / `handleFcmToken(String token)` | Forward FCM data messages and tokens (from `firebase_messaging`). |
| `Future<bool> isWifiEnabled()` | Always returns `true` on iOS. |
| `Future<HopcastSendFilesResult> trySendFiles({required List<String> endpointIds, required List<String> filePaths, String? metadata, bool? disconnectAfterTransfer})` | **0.6.0, preferred.** `isStarted` + `transferId`, or `isRefused` + `refusalReason` (`notReady`, `sourceUnreadable`, `noConnectedRecipient`, `tooLargeForBluetooth`, `unknown`). A refusal creates nothing and emits no event. Not-yet-connected recipients are invited first (bounded wait, ~25 s on Wi-Fi-only iOS transports). |
| `Future<String?> sendFiles({required List<String> endpointIds, required List<String> filePaths, String? metadata})` | **Deprecated in 0.6.0.** Returns a bulk id, or `null` on any refusal. Still emits `bulkStarted` / `bulkFinished`. |
| `Future<void> cancelTransfer(String transferId)` | 0.6.0. Any state, all recipients, either side; then only `stateChanged(cancelled)` per recipient. Accepts a legacy bulk id. |
| `Future<HopcastPeerInfo?> peerInfo(String endpointId)` / `Future<List<HopcastNeighbor>> connectedPeers()` / `Future<void> inviteNeighbors(List<String> endpointIds)` | 0.6.0. Capabilities now (`null` on transports that don't report them), established links, explicit connection request. |
| `Future<bool> sendBytes({required List<String> endpointIds, required Uint8List bytes})` | 0.6.0. ≤ 24 000 bytes (`kHopcastMaxAppBytes`) to connected peers; received on `appBytes`. |
| `Future<HopcastOfflineTransport?> offlineTransport()` | 0.6.0. Transport in use after native defaults / fallbacks. |
| `Future<void> acceptTransfer(String transferId)` / `rejectTransfer(String transferId)` | Answer an `invitation` event. |
| `Future<void> release()` | Frees the native resources. Call `build` again to reuse the SDK. |

| Stream | Emits |
|---|---|
| `Stream<List<HopcastNeighbor>> neighbors` | A **full snapshot** on every change. An empty list means nobody is in range. Late subscribers get the last snapshot. |
| `Stream<HopcastTransferEvent> transferEvents` | Typed transfer lifecycle events. **Not buffered**: subscribe before `startSharing()`. |
| `Stream<Map> transfers` | The raw maps behind `transferEvents`. |
| `Stream<HopcastOnlineEvent> onlineEvents` | Online events: `type` (`HopcastOnlineEventType.filesToBeDownloaded` with `fileIds`, `cloudReady` with `deviceUuid`, `cloudDisconnected`, `cloudError` with `reason`, `unknown`). |
| `Stream<List<HopcastPeer>> peers` | 0.6.0. Neighbours **with capabilities**: `HopcastPeer { neighbor, info, platform }`, `HopcastPeerInfo { platform, links, wifiCapabilities, maxFileBytes (null = no limit), isForeground, hasWifi, hasBluetooth, fits(totalBytes) }`. Use it instead of `neighbors` for media sends. |
| `Stream<HopcastAppBytes> appBytes` | 0.6.0. Small messages: `from`, `bytes`. |
| `Stream<HopcastPendingPayload> pendingPayloads` | 0.6.0. Bluetooth wake ("a large payload waits"), once per transfer id: post a local notification. |
| `Stream<HopcastTransferHandoff> transferHandoffs` | One summary per **orchestrated** (online) transfer: `instructionId`, `status` (`HopcastHandoffStatus.success/failure`), `reason`, `bytesTotal`, `files` (`HopcastHandoffFile { fileId, bytes, direction }`), `isSuccess`. |

Online types: `HopcastMode { offlineOnly, onlineOnly, hybrid }`;
`HopcastOnlineConfig({String? brokerUrl, bool isSecondaryFcm = true, bool runAsService = false})`:
always use `const HopcastOnlineConfig()` and never set `brokerUrl`;
`HopcastInfraType { d2d, wifi, cellular, stored }`.

Errors: `HopcastIdentityException` (extends `PlatformException`) with
`error` (`HopcastIdentityError.server` + `statusCode`, `invalidResponse`,
`transport`, `notProvisioned`, `notBuilt`, `unknown`) and `statusCode`.

`HopcastNeighbor`: `endpointId` (volatile, **never persist it**), `displayName`.

0.6.0 transport enum `HopcastOfflineTransport`: `bluetoothAndWifi` (iOS
`.networkAndBluetooth` / Android `BLE_WIFI_DIRECT`), `bluetooth`,
`androidBleWifiAware`, `androidNearby`, `iosNetwork`, `iosMultipeer`,
`iosNetworkAndMultipeer`. Constants: `kHopcastFlutterVersion` (`'0.6.0'`),
`kHopcastDefaultBluetoothMaxFileBytes` (262144),
`kHopcastMaxBluetoothMaxFileBytes` (2097152), `kHopcastMaxAppBytes` (24000).

`HopcastTransferEvent` fields: `type`, `isReceiver`, `transferId`, `peerName`,
`endpointId` (0.6.0), `state` (0.6.0, `HopcastTransferState`), `errorReason`
(0.6.0, typed `HopcastTransferErrorReason`; replaces the deprecated `reason`),
`fileName`, `localPath`, `reason`, `bytesTransferred`, `totalBytes`,
`fileIndex`, `fileTotal`, `totalPeers`, `totalFiles`, `senderName`,
`fileCount`, `meta`, `outcomes`. Getters: `isInvitation`, `isFileCompleted`,
`isBulkFinished`, `isFailed`, `progressFraction`, `anyOutcomeSuccess`,
`wasRejected`.

| `HopcastTransferType` | Side | Extra fields |
|---|---|---|
| `invitation` | receiver | `senderName`, `fileCount`, `totalBytes`, `meta`. Answer it with accept or reject. |
| `bulkStarted` | sender | `totalPeers`, `totalFiles` |
| `transferProgress` | both | `bytesTransferred`, `totalBytes`, `peerName` |
| `fileProgress` | both | `fileName`, `bytesTransferred`, `totalBytes`, `peerName` |
| `fileCompleted` | both | `fileName`, `localPath` (receiver: absolute path in the SDK inbox), `fileIndex`, `fileTotal`, `peerName` |
| `fileFailed` | both | `fileName`, `reason`, `peerName` |
| `transferFailed` | both | `reason`, `peerName` |
| `bulkFinished` | sender | `outcomes`: a list of `HopcastTransferOutcome { peerName, status (SUCCESS/FAILED), reason?, isSuccess }` |
| `stateChanged` | both | 0.6.0. `state` (`HopcastTransferState`: `invited`, `accepted`, `inProgress`, `finished`, `cancelled`, `failed`…, `isTerminal`), `endpointId`, `peerName`. The per-recipient outcome of a `trySendFiles` send. |
| `unknown` | — | Ignore it. Always keep a `default:` branch. |

Content layout (online / hybrid): the SDK's `cacheDirectory` is
`<getApplicationSupportDirectory()>/hopcast_inbox` (`path_provider`; it is
`filesDir/hopcast_inbox` on Android and `Application Support/hopcast_inbox` on
iOS). A content can be served only if its file exists at
`<that directory>/<contentId>`.

Failure reasons: use the typed `errorReason` (`HopcastTransferErrorReason`:
`peerDisconnected`, `invitationRejected`, `sourceUnreadable`, `storageFailure`,
`payloadFailure`, `cancelled`, `connectionTimeout`, `stalled`, `backendError`,
`controlChannelError`, `unknown`). The deprecated `reason` / `status` strings
hold opaque native enum names (`PEERDISCONNECTED`…): never match them
exhaustively. A rejected invitation now reads `stateChanged(failed)` +
`invitationRejected` (0.4.x: cancelled).

There is no `disconnect`, `activeTransfers`, `isTransferInProgress`,
`runProtocolSelfCheck`, foreground-service helper or `setCrossPlatformWifi` in
Dart: they are platform-specific in the native SDK. The experimental Android
access point → iPhone is reachable only through the native hooks described in
`transports.md`. Track your own sends through `transferEvents`, keyed by the id
`trySendFiles` / `sendFiles` returned. Never reach native APIs through a custom
platform channel.

## Repeated sends to the same peer (Android, Nearby transport)

By default (`autoDisconnectAfterTransfer: true`) the Android link is dropped
after every send, so each `sendFiles` pays a new connection **and** the
Bluetooth → Wi-Fi Direct upgrade: **13–16 s** when the phones are on different
networks (e.g. one on 4G). For an app that sends file after file to the same
peer (a photographer sending each shot), build with:

```dart
await HopcastFlutter.instance.build(
  deviceId: deviceName,
  serviceId: 'acmeshare',
  autoDisconnectAfterTransfer: false, // Android only; ignored on iOS
);
```

- The first `sendFiles` connects; the following ones to that peer reuse the open
  link and start immediately. **On Android such a send to an already-connected
  peer emits no `bulkStarted` / `bulkFinished`**: it ends with the sender-side
  `fileCompleted` whose `fileIndex == fileTotal` (or a `transferFailed`), both
  carrying the id `sendFiles` returned. The reference service handles both. Or batch several files in **one** `sendFiles`
  call: one transfer over one connection.
- A device holds **one** D2D link at a time: while it keeps a link to A, a
  device B cannot connect to it. The link is freed when the app sends to another
  peer (after running transfers finish) or calls `stopSharing()`; call
  `stopSharing()` (or `release()`) when the sharing session ends.
- iOS ignores the option: its session already stays open until `stopSharing()`
  / `release()`.
- **Mobile hotspot (Android).** A phone with Wi-Fi tethering on cannot create the
  Wi-Fi Direct link (Nearby: `WIFI_HOTSPOT_ENABLED`); transfers fall back to a
  much slower path (about 38 s to start observed). OS limitation, not fixable:
  ask users to turn the hotspot off.
