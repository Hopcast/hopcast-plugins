# Transports, background, limits and typed sends (0.6.0)

Applies to iOS `HopcastKit` 0.6.0, Android `fr.hopcast:sdk-hopcast-android`
0.6.0 and `hopcast_flutter` 0.6.0. Read it whenever the app must reach the
other platform, work in the background, or send media.

## The principle: the SDK proposes, the app decides

The SDK reports **what each neighbour can do right now** (links, Wi-Fi
technologies, largest sendable size, foreground state) and **precise
outcomes** (typed refusals, typed failure reasons). It holds no product policy.
These are **app decisions**, so the integration must implement them:

- compress / downscale a media file under the Bluetooth cap, send a thumbnail,
  or give up;
- wait for Wi-Fi, send to fewer recipients, or retry later;
- choose the transport (and switch all the app's phones together);
- cancel the remaining copies of a message once it is acknowledged.

Never add retry loops or silent fallbacks that hide a refusal from the app's
logic.

## Transports

Chosen at build time. Two peers only talk over a transport **both** enable.

| Goal | iOS `OfflineTransport` | Android `OfflineTransport` | Flutter `HopcastOfflineTransport` |
|---|---|---|---|
| Bluetooth LE + peer-to-peer Wi-Fi (**recommended to reach the other platform**) | `.networkAndBluetooth` | `BLE_WIFI_DIRECT` | `bluetoothAndWifi` |
| Bluetooth LE only (files ≤ cap) | `.bluetooth` | `BLE` | `bluetooth` |
| Bluetooth LE + Wi-Fi Aware | — | `BLE_WIFI_AWARE` | `androidBleWifiAware` |
| Wi-Fi only, same platform | `.network` (Network.framework / AWDL, TLS-PSK) | `NEARBY` (Google Nearby) | `iosNetwork` / `androidNearby` |
| Legacy MultipeerConnectivity (0.4.1 iPhones) | `.multipeer`, `.both` (Network.framework then MPC after ~10 s) | — | `iosMultipeer`, `iosNetworkAndMultipeer` |

**Defaults (differ on purpose):**
- **iOS**: `.networkAndBluetooth` when the app declares
  `NSBluetoothAlwaysUsageDescription`, otherwise `.network`. Without the key the
  SDK never touches CoreBluetooth (that would crash the app). The skill's
  Info.plist always declares the key, so **iOS apps get Bluetooth by default**.
- **Android**: `NEARBY`, exactly the 0.5.2 behaviour. `NEARBY` **never sees
  iPhones**. Bluetooth transports need API 26+ (below, the SDK falls back to
  `NEARBY` with a warning); Wi-Fi Direct without a system dialog needs API 29+.
- **Flutter**: `offlineTransport: null` keeps each native default. A
  platform-specific value (e.g. `androidNearby`) keeps the other platform's
  default.
- Read the transport actually in use after fallbacks: `HopcastSDK.offlineTransport`
  (iOS, Android), `await offlineTransport()` (Flutter).

**What crosses platforms:**

| Pair | Discovery, `sendBytes`, files ≤ cap | Larger files |
|---|---|---|
| iPhone ↔ iPhone | Bluetooth or Wi-Fi | Network.framework (AWDL), the peer is woken over Bluetooth first |
| Android ↔ Android | Bluetooth (`BLE*`) or Nearby | Wi-Fi Direct / Aware (`BLE*`), or Nearby |
| iPhone ↔ Android | **Bluetooth only** (both on a `BLE*` / Bluetooth transport) | **Refused** with `tooLargeForBluetooth` (no shared Wi-Fi by default) |

Rules:
- A `NEARBY` phone and a `BLE*` phone never see each other: switch **all** the
  app's Android phones together (same `serviceId`).
- **iOS 0.4.1 interop caveat.** 0.4.1 always used MultipeerConnectivity. A
  0.6.0 iPhone on `.networkAndBluetooth` / `.network` does **not** see a 0.4.1
  iPhone. During a mixed-version rollout pin `.setOfflineTransport(.both)` (or
  `.multipeer`); Flutter: `iosNetworkAndMultipeer` (or `iosMultipeer`). Remove
  the pin once every phone runs 0.6.0 (`.both` has no Bluetooth: no background,
  no Android interop).
- Interop between iPhone and Android is documented for the **offline flow**
  (discovery, messages, files ≤ cap). For online (cloud-orchestrated) delivery
  across platforms, do not promise it: ask Hopcast.
- Android Nearby-only features are unavailable on `BLE*` transports: auto-sync
  (`ContentProvider`), `setTransferWatchdog`, bulk-send events
  (`BulkSendStarted` / `BulkSendFinished`), telemetry, `setAutoDisconnectAfterTransfer`.
  `peerInfo` returns `null` on `NEARBY`.

## Behaviour by app state

### iPhone (`.networkAndBluetooth` / `.bluetooth`)

| App state | Bluetooth (discovery, links, `sendBytes`, files ≤ cap) | Peer-to-peer Wi-Fi | Large incoming file |
|---|---|---|---|
| Foreground | yes | yes | received over Wi-Fi |
| Background / suspended / screen locked | **yes** (links stay up; slower discovery) | **no** sustained Wi-Fi; a Bluetooth `pending` opens a ~25 s window (`setBackgroundWifiUpgrade`, default on, best effort) | `PendingPayload` delivered once (post a local notification); fetched in the window, else on return to foreground |
| Terminated by the system (memory, update) | **yes**: CoreBluetooth state restoration relaunches the app in the background; the SDK **must** be built in `didFinishLaunching` | as background | as background |
| Force-quit by the user (swipe up) | **no** until the user opens the app again (Apple's choice) | no | no |

Requirements: `UIBackgroundModes` `bluetooth-central` + `bluetooth-peripheral`;
build the SDK and register listeners in
`application(_:didFinishLaunchingWithOptions:)` on **every** launch, before
returning (SwiftUI: `UIApplicationDelegateAdaptor`). Timers do not run while
suspended: resend unacknowledged app messages in `onPeerLinksChanged` / on
return to foreground, never only on a timer. `.network` / `.multipeer` / `.both`
pause in the background.

### Android (`BLE*` transports)

| App state | Bluetooth | Wi-Fi Direct / Aware (large files) |
|---|---|---|
| Foreground | yes | yes (Wi-Fi on) |
| Background with a `connectedDevice` foreground service running | **yes**, Doze included | yes: a `pending` is answered `upgrading` and the group is joined (Doze: designed for, not yet measured) |
| Background without foreground service | not guaranteed (scan stopped, process killed) | not guaranteed |
| Wi-Fi off | yes | no: `pending` answered `unavailable`, sender fails with `payloadFailure` |
| Task swiped from recents | `HopcastService` stops itself: nothing until the app is opened again | no |
| Process killed / reboot | nothing until the app starts again | no |

Requirements: runtime permissions granted, then a foreground service of type
`connectedDevice` (the SDK's `HopcastService` or the app's own), started from a
**visible** activity (Android 14+). No wakelock is needed. Flutter: also
`build(keepSharingInBackground: true)`. Setup: `platforms/android.md`,
`platforms/flutter.md`.

## Limits

| Limit | Value |
|---|---|
| Files over Bluetooth | **256 KiB per send** (sum of the call's files) by default; `setBluetoothMaxFileBytes` / Flutter `bluetoothMaxFileBytes`: 0…2 MiB (`0` = never send files over Bluetooth). Effective cap with a peer = min of both sides = `PeerInfo.maxFileBytes` (`nil`/`null` = no limit, a Wi-Fi channel is open). 256 KiB take 7–20 s. |
| End-to-end padding | The cap applies to the bytes the SDK sends. An app that encrypts and pads (size buckets) sizes the **plaintext** so that the **padded ciphertext** stays under the cap (HopChat: ≤ 131 068 bytes of plaintext for private media to Android). |
| `sendBytes` | ≤ 24 000 bytes per call (`kHopcastMaxAppBytes`) |
| Bluetooth links | 8 simultaneous; Android: one Wi-Fi Direct group at a time |
| `pending` (Bluetooth wake) | lives 10 min, then `connectionTimeout`; `customMetadata` > 2 048 bytes is not carried by the `pending` (it still arrives with the invitation) |
| Progress watchdog (Bluetooth transports) | 10 s without progress → `payloadFailure` |

Security and identifiers:
- **The Bluetooth link is not encrypted** (protocol v1). Network.framework uses
  TLS-PSK. **Wi-Fi Direct / Aware frames have no TLS** (WPA2 / Aware PSK only).
  Encrypt private content end to end in the app.
- Android advertisements use the Bluetooth SIG **test company ID `0xFFFF`**
  (provisional, to be replaced by an assigned ID). Mention it if the developer
  asks about store review or BLE scanners.

## Typed sends

Prefer `trySendFiles` to `sendFiles` (Flutter: `sendFiles` is deprecated). The
route is decided per recipient **before** anything is created:

| Per recipient | `trySendFiles` |
|---|---|
| Wi-Fi channel open | `started`, files over Wi-Fi |
| Bluetooth only, total ≤ `maxFileBytes` | `started`, over Bluetooth |
| Bluetooth only, total > cap, a Wi-Fi technology is shared (same platform) | `started`; a `pending` wakes the peer, the invitation leaves over Wi-Fi when it comes up (state stays `invited`; `connectionTimeout` after 10 min) |
| Bluetooth only, total > cap, no shared Wi-Fi (**iPhone ↔ Android**) | **`refused(tooLargeForBluetooth)`**. One such recipient refuses the whole call |
| Not connected | `refused(noConnectedRecipient)` |
| SDK not provisioned / not built | `refused(notReady)` |
| No readable file | `refused(sourceUnreadable)` |

- `started(transferId)`: the outcome arrives **per recipient** on the transfer
  listener: `finished`, `cancelled`, or `failed` preceded by
  `transferFailed(reason)`. Flutter: `stateChanged` events
  (`HopcastTransferState`) + `transferFailed.errorReason`.
- `refused(reason)`: nothing was created, nothing left the device, **no event
  follows**. `sendFiles` behaves the same and returns `nil`/`null`.
- Read `peerInfo(endpointId).maxFileBytes` (Flutter: `peer.info?.maxFileBytes`,
  `info.fits(totalBytes)`) **before** sending media, and get the same answer as
  a typed refusal if you don't.
- Keep a fallback branch on every switch over SDK enums (Swift
  `@unknown default`, Kotlin `when` covering `TOO_LARGE_FOR_BLUETOOTH` or an
  `else`, Dart `default`).

Typed failure reasons (`TransferErrorReason` / `HopcastTransferErrorReason`):
`peerDisconnected`, `invitationRejected`, `sourceUnreadable` (file vanished
after start), `storageFailure`, `payloadFailure` (link failure, receiver had no
Wi-Fi, or 10 s watchdog), `cancelled`, `connectionTimeout` (a `pending` never
got its Wi-Fi channel; Android Nearby: bulk peer never connected), `stalled`
(Android Nearby watchdog), `backendError`, `controlChannelError`, `unknown`.
Kotlin spells them `UPPER_SNAKE`.

**Behaviour change on every transport:** a recipient that rejects the
invitation now ends in `failed` + `transferFailed(invitationRejected)` (before:
`cancelled`), and a recipient leaving mid-send always gets `failed` +
`transferFailed(peerDisconnected)`. UI code that read "cancelled" as
"rejected" must be updated (Flutter `wasRejected` already follows).

### `cancelTransfer`

Valid for all recipients and every sender-side state (waiting for acceptance,
waiting for Wi-Fi, in flight). The SDK then reports `cancelled` once per
recipient and **nothing else** for that transfer, so the app may delete the
source file right after. Unknown or finished id: no-op. Flutter:
`cancelTransfer(transferId)` (also accepts a legacy `sendFiles` bulk id).

### The HopChat pattern (relayed / multi-copy messages)

An app that sends the same content to several neighbours (the recipient plus
relay copies) keeps the transfer ids, and **on the end-to-end receipt of the
message, cancels every copy still queued or waiting, then deletes the source
file**. Deleting first makes the remaining copies fail (`sourceUnreadable`).
Which copies to cancel, and when, stays app policy.

```swift
// iOS — app-side bookkeeping (the SDK keeps no message ids)
var copies: [String: [String]] = [:]   // messageId → transferIds

func send(_ file: URL, messageId: String, to peers: [Neighbor]) {
    for peer in peers {
        switch HopcastSDK.trySendFiles(endpointIds: [peer.endpointId], files: [file]) {
        case .started(let id): copies[messageId, default: []].append(id)
        case .refused(.tooLargeForBluetooth): break   // app: recompress under peerInfo(...).maxFileBytes, or skip
        case .refused: break
        @unknown default: break
        }
    }
}

func onReceipt(messageId: String, file: URL) {
    copies.removeValue(forKey: messageId)?.forEach { HopcastSDK.cancelTransfer(transferId: $0) }
    try? FileManager.default.removeItem(at: file)   // safe: only `cancelled` follows
}
```

## Small messages and Bluetooth wake

- `sendBytes(endpointIds, bytes)` (≤ 24 000 bytes) to connected peers; receive
  with `setOnAppBytesReceivedListener(_, tag)` (iOS: the old
  `setAppBytesListener` is a deprecated development-build alias). Flutter:
  `sendBytes()` + `appBytes` stream.
- `PendingPayloadListener` / Flutter `pendingPayloads`: "a large payload waits
  for you", delivered **once per transfer id**, also on an iOS background
  relaunch: the moment to post a local notification (the app asks notification
  permission in the foreground). The regular invitation (same `transferId`)
  follows over Wi-Fi.
- `peerInfo(endpointId)` → `PeerInfo { neighbor, platform, links,
  wifiCapabilities, maxFileBytes, isForeground }`, changes on
  `PeerLinksListener.onPeerLinksChanged` (Flutter: the `peers` stream of
  `HopcastPeer`).

## Experimental: Android access point → iPhone (off by default)

Large files between an Android phone and an iPhone over the Android phone's
Wi-Fi Direct group, joined by the iPhone with `NEHotspotConfiguration`.

- **Off in 0.6.0.** Enabled only when the app passes a non-nil
  `WifiSecretSealer` to `setCrossPlatformWifi(…)` on **both** sides. Without it,
  `wifi:ap` is never advertised, chosen, offered or accepted.
- The app's sealer encrypts the SSID / passphrase that travel over Bluetooth
  (called off the main thread); returning `nil` refuses the offer.
- iOS needs the `com.apple.developer.networking.HotspotConfiguration`
  entitlement, the user's system "Join" alert, and the iPhone app in the
  foreground. Android: `BLE_WIFI_DIRECT` / `BLE_WIFI_AWARE`, API 29+.
- Flutter: **not exposed in Dart**. Native-only hook, set before the Dart
  `build()`: `HopcastPlugin.experimentalWifiSecretSealer` (iOS, in
  `didFinishLaunching`) / `fr.hopcast.flutter.HopcastBridge.experimentalWifiSecretSealer`
  (Android, `Application.onCreate` / `MainActivity.onCreate`).
- Behaviour and wire format may change in a minor release. **Do not enable it
  in production builds** and do not propose it unless the developer asks for
  large files between iPhone and Android; the default answer is "compress under
  the cap or refuse".

## Release vs diagnostic artifacts

- The published binaries contain **no SDK log string** and no test knob. Do not
  expect `os_log` / logcat output from a release integration.
- Diagnostic variants exist for test devices only: iOS `LOGS=diagnostic`
  xcframework (its Info.plist has `HopcastDiagnosticLogs = true`, logs under
  subsystem `fr.hopcast.sdk`), Android `fr.hopcast:sdk-hopcast-android-debug`
  (logcat tag `Hopcast`, from `publishToMavenLocal` only). **Never ship, archive
  or publish an app linked to a diagnostic / `-debug` artifact**; never point a
  release build at `mavenLocal()` for `fr.hopcast`.
