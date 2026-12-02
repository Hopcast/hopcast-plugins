# Flutter — `hopcast_flutter` setup

`hopcast_flutter` 0.7.2 supports the **offline, online and hybrid** modes on
both Android and iOS, through one Dart API, and iPhone ↔ Android over
Bluetooth LE. It wraps the native SDKs **0.7.2** on both platforms; the Dart
API is the 0.6.0 one (the "0.6.0" markers below say when a member appeared).
Watch Together is **not** available in Flutter. Transports, background and
limits: `transports.md`.

Support matrix:

| | Android | iOS |
|---|---|---|
| Min version | **API 26** (Android 8.0; app `minSdk 26`, as in the example) | **iOS 15.0** (plugin podspec and app) |
| Native core | AAR `fr.hopcast:sdk-hopcast-android:0.7.2`, resolved from the Hopcast Maven repo (injected by the plugin) | `HopcastKit.xcframework` 0.7.2, vendored by the plugin |
| Integration requirements (checked by `build()`) | API 26+, merged permissions kept, `connectedDevice` foreground service | `NSBluetoothAlwaysUsageDescription`, `UIBackgroundModes` Bluetooth, `NSLocalNetworkUsageDescription`, `NSBonjourServices` `_<serviceId>._tcp` |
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
      ref: 0.7.2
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
        minSdk = maxOf(flutter.minSdkVersion, 26) // the SDK's engine requires API 26+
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
    defaultConfig { minSdkVersion Math.max(flutter.minSdkVersion, 26) }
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
  entries, and never remove them with `tools:node="remove"`** (`build()`
  reports them missing). Runtime permissions: `missingPermissions()` lists those
  the user has not granted; `requestPermissions()` requests exactly those, before
  `startSharing()`.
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
- **`connectedDevice` foreground service (mandatory, 0.6.0)**: declare it in
  `android/app/src/main/AndroidManifest.xml` (the SDK's `HopcastService`, or the
  app's own service with `android:foregroundServiceType="connectedDevice"`);
  without it `build()` reports an integration error. Declare its use in the Play
  Console (targetSdk 34+). By default the plugin stops sharing in the
  background; to keep Bluetooth links pass `keepSharingInBackground: true`
  (the service is then started from a visible activity after the permissions).
  Details: `platforms/android.md`, "Foreground service".

```xml
<service
    android:name="fr.hopcast.sdk.service.HopcastService"
    android:exported="false"
    android:foregroundServiceType="connectedDevice" />
```

## Step 4 — iOS host configuration

`ios/Podfile`:

```ruby
platform :ios, '15.0'
```

Also set the Runner target's iOS Deployment Target to 15.0 (Xcode → Runner →
General, or `IPHONEOS_DEPLOYMENT_TARGET = 15.0`). Since 0.4.1 the plugin itself
requires iOS 15.0 (Xcode 27 rejects lower targets). Then run
`cd ios && pod install`. On iPadOS 27 Flutter apps must adopt the **UIScene
lifecycle** (Flutter's migration guide); some third-party packages may fail
with Xcode 27 (not Hopcast-related).

`ios/Runner/Info.plist`: replace `acmeshare` with the `serviceId` from step 2.
All four items are **checked by `build()`** (missing → no engine,
`integrationError()`). The Bonjour entry must use **exactly** the same value
(`_udp` is not needed).

```xml
<key>NSLocalNetworkUsageDescription</key>
<string>Used to discover and share files with nearby devices.</string>
<key>NSBonjourServices</key>
<array>
    <string>_acmeshare._tcp</string>
</array>
<key>NSBluetoothAlwaysUsageDescription</key>
<string>Used to exchange messages and files with nearby phones, without a network.</string>
<key>UIBackgroundModes</key>
<array>
    <string>bluetooth-central</string>
    <string>bluetooth-peripheral</string>
</array>
```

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

Order in Flutter: **`buildOrThrow(mode:)` (or `build` + `integrationError()`)
→ `missingPermissions()` / `requestPermissions()` → `provision` (if needed) →
subscribe to streams → `startSharing()` / `enableOnlineMode()`**.

- `provision` requires `build` first (otherwise `HopcastIdentityException` with
  `error == notBuilt`).
- Online / hybrid on iOS: the name advertised to peers is fixed at `build()` and
  must be the provisioned device id. If the device was **not** provisioned when
  `build()` ran, call `release()` then `build()` again once, right after the
  first successful `provision`. The reference service does this. It is harmless
  on Android.
- **iOS early build on launch (0.6.0).** iOS may relaunch the app in the
  background for a Bluetooth event, before Dart runs. The plugin handles it
  natively: each successful Dart `build()` persists its configuration, and on
  every launch the plugin rebuilds the SDK from the last configuration (and
  restarts sharing if it was on and the device is provisioned);
  `pendingPayloads` and invitations received before Dart listens are replayed.
  Keep calling `build()` early in `main()` as usual (same configuration = no-op).
  Call `release()` only on logout (it forgets the configuration). Opt out with
  the `Info.plist` key `HopcastEarlyBuild` = `NO`. Do not write your own hook.

**0.6.0 build options and typed send:**

```dart
try {
  await HopcastFlutter.instance.buildOrThrow(
    deviceId: deviceName,
    serviceId: 'acmeshare',
    bluetoothMaxFileBytes: kHopcastDefaultBluetoothMaxFileBytes, // 0…2 MiB; ArgumentError out of range
    backgroundWifiUpgrade: true,       // iOS only
    keepSharingInBackground: false,    // Android only; true starts the connectedDevice service
  );
} on HopcastIntegrationException catch (e) {
  // Build/manifest/Info.plist problem, never a user choice: show an
  // integration-error screen in development. e.missing names every item.
  debugPrint('Hopcast integration incomplete: $e');
  return;
}
if ((await HopcastFlutter.instance.missingPermissions()).isNotEmpty) {
  await HopcastFlutter.instance.requestPermissions(); // Android; empty on iOS
}

// Optional "waiting for Wi-Fi" UI (same-platform peer reachable over Bluetooth only):
HopcastFlutter.instance.outgoingPendingPayloads.listen((p) { /* mark p.transferId as waiting */ });

// No inviteNeighbors first: a discovered peer is linked by the SDK itself (0.7.2).
final r = await HopcastFlutter.instance.trySendFiles(
  endpointIds: [peer.neighbor.endpointId],   // resolved fresh from the `peers` stream
  filePaths: [path],
);
if (r.refusalReason == HopcastSendRefusalReason.tooLargeForBluetooth) {
  final cap = peer.info?.maxFileBytes ?? kHopcastDefaultBluetoothMaxFileBytes;
  // App decision: recompress under `cap`, send a thumbnail, or tell the user.
} else if (r.isStarted) {
  // Outcome per recipient: transferEvents `stateChanged` (finished / cancelled /
  // failed) + `transferFailed.errorReason` — handle
  // HopcastTransferErrorReason.tooLargeForBluetooth there too (after the start),
  // and connectionTimeout (peer not linked within 25 s: "could not reach", retry).
  // Cancel: cancelTransfer(r.transferId!).
}
```

Before sending, `peer.info?.canUpgradeToWifi` / `peer.info?.wouldBeRefused(totalBytes)`
tell what will happen. Show `peer.label` (`alias ?? displayName`).

Apps that already call the plugin's native channels directly
(`hopcast/methods`, event channels) keep working; new code uses the Dart API.

## Flutter API at a glance

Everything goes through the singleton `HopcastFlutter.instance`
(`import 'package:hopcast_flutter/hopcast_flutter.dart';`).

| Method | Notes |
|---|---|
| `Future<bool> requestPermissions()` | Requests exactly `missingPermissions()` (Android); `true` once all granted. Best-effort `true` on iOS (system prompts on first use). |
| `Future<List<String>> missingPermissions()` | 0.6.0. Android runtime permissions not granted yet (empty = all granted). Empty on iOS. |
| `Future<List<String>> getRequiredPermissions()` | Exact permission list for this API level. Empty on iOS. |
| `Future<void> build({required String deviceId, String serviceId = 'hopcast', HopcastMode mode = HopcastMode.offlineOnly, HopcastOnlineConfig? onlineConfig, bool autoDisconnectAfterTransfer = true, int? bluetoothMaxFileBytes, bool? backgroundWifiUpgrade, bool keepSharingInBackground = false, @Deprecated HopcastOfflineTransport? offlineTransport})` | Checks the integration requirements: if one is missing the engine does not start and `integrationError()` names it (`build` does not throw for that). Idempotent: one native instance per process until `release()`. Always pass `serviceId`. Online / hybrid: pass `onlineConfig: const HopcastOnlineConfig()`. `offlineTransport`: deprecated, leave `null` (migration escape hatch only). `autoDisconnectAfterTransfer`: Android, effective only with the deprecated `androidNearby`. |
| `Future<void> buildOrThrow({…same parameters…})` | 0.6.0. Same as `build`, then throws `HopcastIntegrationException` (`missing`: `List<HopcastIntegrationRequirement>`). |
| `Future<HopcastIntegrationException?> integrationError()` | 0.6.0. Missing requirements found by the last `build`, or `null`. |
| `Future<void> provision({required String sdkKey, required String userId})` | One-time online enrollment, called after `build`. Idempotent: succeeds without network, ignoring its arguments, while an identity is stored. Throws `HopcastIdentityException` (a `PlatformException`, code `PROVISION_FAILED` or `NOT_BUILT`), or `PlatformException` `BAD_ARGS`. |
| `Future<bool> isProvisioned()` | `false` means the SDK is **inert** and every D2D call is a silent no-op. |
| `Future<bool> isDisabled()` | 0.7.2. `true` once the SDK key was revoked (kill switch). Persisted across launches; only a `provision` with a **new** key brings the SDK back. Android: `false` before `build`. |
| `Future<void> clearIdentity()` | Removes the stored identity. Call it, then `provision(...)` again, to switch user or rotate the key. |
| `Future<String> deviceUuid()` | Backend device id; `"unknown"` until provisioned. |
| `Future<HopcastMode> mode()` | The mode the SDK was built with. |
| `Future<void> startSharing()` / `stopSharing()` | The **offline** subsystem toggle (advertising, discovery, user-driven transfers). Calling `startSharing()` again is safe and refreshes discovery. No-op in `onlineOnly`. |
| `Future<void> enableOnlineMode()` / `disableOnlineMode()` | The **online** subsystem toggle. Idempotent. No-op in `offlineOnly` or while unprovisioned (replayed after a successful `provision`). |
| `Future<void> reportDownloadedFile({required HopcastInfraType infraType, required List<String> contentIds})` | Online inventory: this device now holds these contents. |
| `Future<void> reportRemovedFile(List<String> contentIds)` | Online inventory: contents deleted locally. |
| `Future<String?> declareNeed({required String contentId, required int ttlSeconds})` | Online: ask for a content. Returns a `needId`, or `null`. Do not call it while one of your own sends to that peer is still running. |
| `Future<void> cancelNeed(String needId)` | Online: drop a need. |
| `Future<void> handleFcmMessage(Map<String, dynamic> data)` / `handleFcmToken(String token)` | Forward FCM data messages and tokens (from `firebase_messaging`). |
| `Future<bool> isWifiEnabled()` | Always returns `true` on iOS. |
| `Future<HopcastSendFilesResult> trySendFiles({required List<String> endpointIds, required List<String> filePaths, String? metadata, bool? disconnectAfterTransfer})` | **0.6.0, preferred.** `isStarted` + `transferId`, or `isRefused` + `refusalReason` (`notReady`, `sourceUnreadable`, `noConnectedRecipient`, `tooLargeForBluetooth`, `unknown`). A refusal creates nothing and emits no event. Above the Bluetooth cap: started and waits for Wi-Fi when the peer `canUpgradeToWifi` (`outgoingPendingPayloads`), refused `tooLargeForBluetooth` otherwise. **0.7.2: a discovered, not-yet-connected recipient is linked by the SDK itself on both platforms** (no `inviteNeighbors` first): `isStarted`, the transfer starts once linked, or that recipient fails with `connectionTimeout` after 25 s. `noConnectedRecipient` only when no id is connected or known. |
| `Future<String?> sendFiles({required List<String> endpointIds, required List<String> filePaths, String? metadata})` | **Deprecated in 0.6.0.** Returns a bulk id; too large for Bluetooth → id + `transferFailed(tooLargeForBluetooth)` + `failed` per recipient. Still emits `bulkStarted` / `bulkFinished`. |
| `Future<void> cancelTransfer(String transferId)` | 0.6.0. Any state, all recipients, either side; then only `stateChanged(cancelled)` per recipient. Accepts a legacy bulk id. |
| `Future<HopcastPeerInfo?> peerInfo(String endpointId)` / `Future<List<HopcastNeighbor>> connectedPeers()` / `Future<void> inviteNeighbors(List<String> endpointIds)` | 0.6.0. Capabilities now, established links, explicit connection request (optional since 0.7.2: only to pre-connect, e.g. before `sendBytes`). |
| `Future<bool> sendBytes({required List<String> endpointIds, required Uint8List bytes})` | 0.6.0. ≤ 24 000 bytes (`kHopcastMaxAppBytes`) to connected peers; received on `appBytes`. |
| `Future<HopcastOfflineTransport?> offlineTransport()` | 0.6.0. Read-only diagnostics (`bluetoothAndWifi` = automatic mode). |
| `Future<void> acceptTransfer(String transferId)` / `rejectTransfer(String transferId)` | Answer an `invitation` event. |
| `Future<void> release()` | Frees the native resources, clears `integrationError()`, and on iOS forgets the early-build configuration: call it only on logout. Call `build` again to reuse the SDK. |

| Stream | Emits |
|---|---|
| `Stream<List<HopcastNeighbor>> neighbors` | A **full snapshot** on every change. An empty list means nobody is in range. Late subscribers get the last snapshot. |
| `Stream<HopcastTransferEvent> transferEvents` | Typed transfer lifecycle events. **Not buffered**: subscribe before `startSharing()`. |
| `Stream<Map> transfers` | The raw maps behind `transferEvents`. |
| `Stream<HopcastOnlineEvent> onlineEvents` | Online events: `type` (`HopcastOnlineEventType.filesToBeDownloaded` with `fileIds`, `cloudReady` with `deviceUuid`, `cloudDisconnected`, `cloudError` with `reason`, `unknown`). |
| `Stream<List<HopcastPeer>> peers` | 0.6.0. Neighbours **with capabilities**: `HopcastPeer { neighbor, info, platform, label }` (`label` = `info?.alias ?? displayName`, the name to show), `HopcastPeerInfo { platform, links, wifiCapabilities, maxFileBytes (null = no limit), canUpgradeToWifi, isForeground, alias, hasWifi, hasBluetooth, fits(totalBytes), wouldBeRefused(totalBytes) }`. Use it instead of `neighbors` for media sends. |
| `Stream<HopcastAppBytes> appBytes` | 0.6.0. Small messages: `from`, `bytes`. |
| `Stream<HopcastPendingPayload> pendingPayloads` | 0.6.0. Receiver: Bluetooth wake ("a large payload waits"), once per transfer id: post a local notification. |
| `Stream<HopcastOutgoingPendingPayload> outgoingPendingPayloads` | 0.6.0. Sender: "this send waits for Wi-Fi with that recipient": show "waiting". |
| `Stream<HopcastSdkDisabledReason> sdkDisabled` | 0.7.2, kill switch: emits **once** when the SDK key is revoked (`HopcastSdkDisabledReason.sdkKeyRevoked`, or `unknown`). A notification fired before Dart listens is replayed to the first listener; at a later launch nothing is emitted, read `isDisabled()`. |
| `Stream<HopcastTransferHandoff> transferHandoffs` | One summary per **orchestrated** (online) transfer: `instructionId`, `status` (`HopcastHandoffStatus.success/failure`), `reason`, `bytesTotal`, `files` (`HopcastHandoffFile { fileId, bytes, direction }`), `isSuccess`. |

Online types: `HopcastMode { offlineOnly, onlineOnly, hybrid }`;
`HopcastOnlineConfig({String? brokerUrl, bool isSecondaryFcm = true, bool runAsService = false})`:
always use `const HopcastOnlineConfig()` and never set `brokerUrl`;
`HopcastInfraType { d2d, wifi, cellular, stored }`.

Errors: `HopcastIdentityException` (extends `PlatformException`) with
`error` (`HopcastIdentityError.server` + `statusCode`, `invalidResponse`,
`transport`, `notProvisioned`, `notBuilt`, `sdkDisabled` (0.7.2: the SDK key
was revoked, no network call), `unknown`) and `statusCode`.

`HopcastNeighbor`: `endpointId` (volatile, **never persist it**), `displayName`.

Integration types: `HopcastIntegrationException` (`missing`, `message`),
`HopcastIntegrationRequirement`, `HopcastIntegrationRequirementKind`.
`HopcastOfflineTransport` is only used by the deprecated `offlineTransport:`
option and the diagnostics getter. Constants: `kHopcastFlutterVersion` (the plugin version),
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
`payloadFailure`, `cancelled`, `connectionTimeout`, `tooLargeForBluetooth`,
`stalled`, `backendError`,
`controlChannelError`, `unknown`). Since 0.7.2, `connectionTimeout` also means
"recipient not linked within 25 s" after a `trySendFiles` to a discovered peer. The deprecated `reason` / `status` strings
hold opaque native enum names (`PEERDISCONNECTED`…): never match them
exhaustively. A rejected invitation now reads `stateChanged(failed)` +
`invitationRejected` (0.4.x: cancelled).

There is no `disconnect`, `activeTransfers`, `isTransferInProgress`,
`runProtocolSelfCheck` or foreground-service helper in Dart: they are
platform-specific in the native SDK. Track your own sends through `transferEvents`, keyed by the id
`trySendFiles` / `sendFiles` returned. Never reach native APIs through a custom
platform channel.

## Key revocation (kill switch, 0.7.2)

When the partner revokes the SDK key, the native SDK shuts down for good and
every call is a silent no-op. Dart API (on `HopcastFlutter.instance`):
`Stream<HopcastSdkDisabledReason> sdkDisabled` (emits once;
`HopcastSdkDisabledReason.sdkKeyRevoked` / `unknown`), `Future<bool>
isDisabled()`, and `provision` throwing `HopcastIdentityException` with
`error == HopcastIdentityError.sdkDisabled` for the revoked key (no network
call). Do not retry; hide the sharing UI. A build with a **new** key revives
the SDK through `provision`.

```dart
final hopcast = HopcastFlutter.instance;
hopcast.sdkDisabled.listen((reason) {
  // Once, while the app runs. Log it or hide the sharing UI.
});
await hopcast.build(deviceId: deviceName /* … */);
if (await hopcast.isDisabled()) {
  // Already disabled at this launch: nothing is emitted. Hide the sharing UI.
}
try {
  if (!await hopcast.isProvisioned()) {
    await hopcast.provision(sdkKey: kHopcastSdkKey, userId: userId);
  }
} on HopcastIdentityException catch (e) {
  if (e.error == HopcastIdentityError.sdkDisabled) { /* same revoked key */ }
}
```

Reference code: `examples/flutter/hopcast_service.dart` (`sdkDisabled`,
`HopcastStartResult.disabled`).

## Not in `hopcast_flutter` 0.7.2

- **Watch Together** is native only (iOS `HopcastKit` 0.7.x, Android
  `sdk-hopcast-android` 0.7.2). There is no Dart API for it. Do not call the
  native APIs through a custom platform channel, and do not invent Dart
  equivalents. If the app needs it, it has to be a native iOS / Android
  feature: `watch-together.md`.

## Mobile hotspot (Android)

A phone with Wi-Fi tethering on cannot create the Wi-Fi Direct link, so large
files cannot switch to Wi-Fi. OS limitation, not fixable: ask users to turn the
hotspot off.
