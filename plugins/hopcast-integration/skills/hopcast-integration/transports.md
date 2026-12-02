# Transports, background, limits and typed sends (0.6.0+)

Applies to iOS `HopcastKit` 0.6.0 – 0.7.2, Android
`fr.hopcast:sdk-hopcast-android` 0.6.0 – 0.7.2 and `hopcast_flutter` 0.6.0 –
0.7.2 (transports unchanged since 0.6.0; 0.7.2 changes only the send to a
discovered, not-yet-connected recipient). Read it whenever the app must reach the
other platform, work in the background, or send media.

## The principle: the SDK proposes, the app decides

The SDK reports **what each neighbour can do right now** (links, Wi-Fi
technologies, largest sendable size, foreground state) and **precise
outcomes** (typed refusals, typed failure reasons). It holds no product policy.
These are **app decisions**, so the integration must implement them:

- compress / downscale a media file under the Bluetooth cap, send a thumbnail,
  or give up;
- wait for Wi-Fi, send to fewer recipients, or retry later;
- show "waiting for Wi-Fi" while a large send waits for its channel;
- cancel the remaining copies of a message once it is acknowledged.

Never add retry loops or silent fallbacks that hide a refusal from the app's
logic.

## Transports: one automatic mode

There is **nothing to choose**. Every 0.6.0+ SDK runs one automatic mode:

- **Bluetooth LE** for discovery, wake-up, messages (`sendBytes`) and small
  files (≤ the Bluetooth cap);
- a **silent switch to peer-to-peer Wi-Fi** for large files between phones of
  the same platform: iPhone ↔ iPhone over Network.framework / AWDL (TLS-PSK),
  Android ↔ Android over Wi-Fi Direct (API 29+, no system dialog; Wi-Fi Aware
  as fallback).

Do not call `setOfflineTransport` (iOS, Android) or pass `offlineTransport:`
(Flutter): they are **deprecated** and only exist as a migration escape hatch
for a mixed rollout with older phones (`migration-0.6.0.md`).
`HopcastSDK.offlineTransport` / Flutter `offlineTransport()` remain as
read-only diagnostics.

**What crosses platforms:**

| Pair | Discovery, `sendBytes`, files ≤ cap | Larger files |
|---|---|---|
| iPhone ↔ iPhone | Bluetooth, or Wi-Fi when a channel is open | Network.framework (AWDL): the send **waits for Wi-Fi**, the peer is woken over Bluetooth first |
| Android ↔ Android | Bluetooth, or Wi-Fi when a channel is open | Wi-Fi Direct / Aware: the send **waits for Wi-Fi** (both sides Wi-Fi on, API 29+); otherwise refused |
| iPhone ↔ Android | **Bluetooth only** | **Refused / failed** with `tooLargeForBluetooth`: there is no Wi-Fi between iPhone and Android |

Rules:
- iPhone ↔ Android: files are capped at the Bluetooth cap (256 KiB by
  default, end-to-end padding counts). The app is told through
  `peerInfo.maxFileBytes` + `canUpgradeToWifi == false`, a
  `refused(tooLargeForBluetooth)` from `trySendFiles`, or
  `TransferErrorReason.tooLargeForBluetooth` after the start (also for the
  legacy `sendFiles`). **The app decides**: compress, send a thumbnail, or skip.
- Same platform, peer reachable only over Bluetooth: a large send is
  `started` and **waits for Wi-Fi**; the sender is told through
  `PendingPayloadListener.onOutgoingPendingPayload` (Flutter
  `outgoingPendingPayloads`). Show "waiting for Wi-Fi".
- A 0.6.0 phone does **not** see a 0.4.1 iPhone (MultipeerConnectivity) nor a
  0.5.2 Android phone (Nearby). Mixed-version rollouts: `migration-0.6.0.md`.
- Online / hybrid: the logic is unchanged; the device-to-device leg uses the
  same automatic engine. A server-instructed iPhone ↔ Android transfer above the
  Bluetooth cap fails with `tooLargeForBluetooth`.
- There is no Android access point → iPhone Wi-Fi in the public API.

## Behaviour by app state

### iPhone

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
return to foreground, never only on a timer.

### Android

| App state | Bluetooth | Wi-Fi Direct / Aware (large files) |
|---|---|---|
| Foreground | yes | yes (Wi-Fi on) |
| Background with a `connectedDevice` foreground service running | **yes**, Doze included | yes: a `pending` is answered `upgrading` and the group is joined (Doze: designed for, not yet measured) |
| Background without foreground service | not guaranteed (scan stopped, process killed) | not guaranteed |
| Wi-Fi off | yes | no: `pending` answered `unavailable`, sender fails with `tooLargeForBluetooth` |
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
| Progress watchdog (Bluetooth) | 10 s without progress → `payloadFailure` |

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
| Bluetooth only, total > cap, `canUpgradeToWifi` (same platform) | `started`; a `pending` wakes the peer, the sender gets `onOutgoingPendingPayload`, the invitation leaves over Wi-Fi when it comes up (state stays `invited`; `connectionTimeout` after 10 min) |
| Bluetooth only, total > cap, no Wi-Fi possible (**iPhone ↔ Android**, Wi-Fi off, Android API < 29) | **`refused(tooLargeForBluetooth)`**. One such recipient refuses the whole call |
| Discovered (known) but not connected | **0.7.2:** the SDK connects to it itself; `started`, then routed as above once linked. Not linked within **25 s** → `failed` + `transferFailed(connectionTimeout)` for that recipient. Exception: on iOS a lost (out-of-range) peer is refused immediately; on Android a lost but remembered peer waits the 25 s, then fails. (0.6.x / 0.7.0 senders: `refused(noConnectedRecipient)`.) |
| No id connected or known | `refused(noConnectedRecipient)` |
| SDK not provisioned / not built | `refused(notReady)` |
| No readable file | `refused(sourceUnreadable)` |

- No `inviteNeighbors` before sending (0.7.2): it is only a way to
  pre-connect. A mixed send (some recipients connected, some not) waits for
  the not-yet-linked ones (up to 25 s) before starting for everyone. The
  Bluetooth cap of a recipient that is not linked yet may only be known once
  linked: it then fails with `transferFailed(tooLargeForBluetooth)` instead of
  a refusal.
- `started(transferId)`: the outcome arrives **per recipient** on the transfer
  listener: `finished`, `cancelled`, or `failed` preceded by
  `transferFailed(reason)`. Flutter: `stateChanged` events
  (`HopcastTransferState`) + `transferFailed.errorReason`.
- `refused(reason)`: nothing was created, nothing left the device, **no event
  follows**. The legacy `sendFiles` instead returns an id, then `failed` +
  `transferFailed(tooLargeForBluetooth)` per recipient.
- After the start (recipient's Wi-Fi off, Wi-Fi lost before the file left),
  a too-large send fails with `transferFailed(tooLargeForBluetooth)`. Handle it
  in **both** places: refusal and failure.
- Read `peerInfo(endpointId).maxFileBytes` (Flutter: `peer.info?.maxFileBytes`,
  `info.fits(totalBytes)`, `info.wouldBeRefused(totalBytes)`) and
  `canUpgradeToWifi` **before** sending media, and get the same answer as a
  typed refusal if you don't.
- Keep a fallback branch on every switch over SDK enums (Swift
  `@unknown default`, Kotlin `when` covering `TOO_LARGE_FOR_BLUETOOTH` or an
  `else`, Dart `default`).

Typed failure reasons (`TransferErrorReason` / `HopcastTransferErrorReason`):
`peerDisconnected`, `invitationRejected`, `sourceUnreadable` (file vanished
after start), `storageFailure`, `payloadFailure` (link failure or 10 s
watchdog), `tooLargeForBluetooth` (no Wi-Fi possible with that peer after the
start), `cancelled`, `connectionTimeout` (a `pending` never got its Wi-Fi
channel; since 0.7.2 also "recipient not linked within 25 s"), `stalled` (Android), `backendError`, `controlChannelError`, `unknown`.
Kotlin spells them `UPPER_SNAKE`.

**Behaviour change:** a recipient that rejects the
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
  wifiCapabilities, maxFileBytes, canUpgradeToWifi, isForeground, alias }`,
  changes on `PeerLinksListener.onPeerLinksChanged` (Flutter: the `peers`
  stream of `HopcastPeer`). Show `alias ?? displayName` (Flutter `peer.label`):
  in online / hybrid mode `displayName` is a backend id.

## Release vs diagnostic artifacts

- The published binaries contain **no SDK log string** and no test knob. Do not
  expect `os_log` / logcat output from a release integration.
- Diagnostic variants exist for test devices only: iOS `LOGS=diagnostic`
  xcframework (its Info.plist has `HopcastDiagnosticLogs = true`, logs under
  subsystem `fr.hopcast.sdk`), Android `fr.hopcast:sdk-hopcast-android-debug`
  (logcat tag `Hopcast`, from `publishToMavenLocal` only). **Never ship, archive
  or publish an app linked to a diagnostic / `-debug` artifact**; never point a
  release build at `mavenLocal()` for `fr.hopcast`.
