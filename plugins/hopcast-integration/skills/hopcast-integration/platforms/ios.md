# iOS (native) — HopcastKit setup

Supports **offline, online and hybrid** modes. `HopcastKit` 0.7.2, iOS 14+
(Xcode 27 requires an app deployment target of iOS 15+), Xcode 15+, Swift 5.9. Module: `import HopcastKit`. Every entry point is static
on the `HopcastSDK` facade. Transports, background and limits: `transports.md`.

## Step 1 — Add the binary package

Follow the **iOS** section of `distribution.md`. It is public SwiftPM, with no
credentials. It covers three project types: `Package.swift`,
XcodeGen/Tuist, and a plain `.xcodeproj`.

```swift
.package(url: "https://github.com/Hopcast/hopcast-sdk-ios", exact: "0.7.2")
// target dependency:
.product(name: "HopcastKit", package: "hopcast-sdk-ios")
```

The binary ships without doc comments. The API semantics are described in this
skill, so rely on it rather than on Xcode quick help.

0.7.x keeps every 0.6.x declaration and adds **Watch Together** (opt-in,
`watch-together.md`, interoperable with Android 0.7.2) on top of the 0.6.1
**key-revocation kill switch** (section "Key revocation" below). No new
`Info.plist` key. 0.7.2 changes no declaration: it fixes sending to a
discovered, not-yet-connected neighbour (below, "Sending to a discovered
neighbour") and ships Watch Together fixes (stable leadership when some phones
only reach other guests, no false "host lost", split-brain convergence, synced
pause / seek frames, lower memory and network use).

## Step 2 — Info.plist (checked by `build()`)

All four items are **mandatory**: `build()` checks them and, if one is missing,
does not start its engine and reports `HopcastSDK.integrationError`
(`HopcastIntegrationError.missing: [IntegrationRequirement]`), or throws from
`buildOrThrow()`. No silent fallback. Replace `acmeshare` with the app's
`serviceId`:

```xml
<key>NSLocalNetworkUsageDescription</key>
<string>$(PRODUCT_NAME) uses the local network to exchange content with nearby devices.</string>
<key>NSBluetoothAlwaysUsageDescription</key>
<string>$(PRODUCT_NAME) uses Bluetooth to exchange with nearby phones, without a network.</string>
<key>NSBonjourServices</key>
<array>
    <string>_acmeshare._tcp</string>
</array>
<key>UIBackgroundModes</key>
<array>
    <string>bluetooth-central</string>
    <string>bluetooth-peripheral</string>
</array>
```

| Item | Reported as when missing |
|---|---|
| `NSBluetoothAlwaysUsageDescription` (non-empty) | `.infoPlistKey("NSBluetoothAlwaysUsageDescription")` |
| `UIBackgroundModes` `bluetooth-central` | `.backgroundMode("bluetooth-central")` |
| `UIBackgroundModes` `bluetooth-peripheral` | `.backgroundMode("bluetooth-peripheral")` |
| `NSLocalNetworkUsageDescription` (non-empty) | `.infoPlistKey("NSLocalNetworkUsageDescription")` |
| `NSBonjourServices` `_<serviceId>._tcp` (`_udp` is not needed) | `.bonjourService("_<serviceId>._tcp")` |

Background modes are Info.plist keys: no entitlement, no capability, a
wildcard provisioning profile is enough. No other entitlement is needed.

- **Always call `.setServiceId(...)` explicitly.** The default comes from the
  bundle id and will not match the plist.
- The service id is normalized: lowercase, `a-z0-9-` only, at most 15
  characters. Choose a value that is already normalized, so the plist matches it
  exactly.
- There is no runtime permission API. iOS shows the Bluetooth and Local
  Network prompts on first use. Local notifications (for `PendingPayload`) are
  the app's job: ask `UNUserNotificationCenter` authorization in the foreground.
- `HopcastSDK.requiredPermissions` lists the required plist keys.
- A user who refuses Bluetooth is a runtime state, not an integration error:
  the SDK keeps running and finds no peer.
- Online push wake-ups optionally need the Push Notifications capability and
  Firebase. See `modes/online.md`.

## Step 3 — Inject the `sdkKey`

Do not commit it. One option:

1. Put `HOPCAST_SDK_KEY = pk_live_xxx` in an untracked `Secrets.xcconfig`.
2. Expose it in Info.plist: `<key>HopcastSdkKey</key><string>$(HOPCAST_SDK_KEY)</string>`.
3. Read it at runtime: `Bundle.main.object(forInfoDictionaryKey: "HopcastSdkKey") as? String`.

## Step 4 — Wire the SDK

Copy `examples/ios/HopcastManager.swift`. It compiles against the SDK and covers
all three modes. Then follow the mode guide in `modes/`.

Order on iOS: **`provision` → `build()` → register listeners →
`enable…Mode()`**.

**Build at every launch.** iOS may relaunch the app in
the background for a Bluetooth event. Build the SDK and register the listeners
in `application(_:didFinishLaunchingWithOptions:)` on **every** launch, before
returning, or the event that woke the app is lost. SwiftUI: use
`@UIApplicationDelegateAdaptor`. When the device is already provisioned this
matches the order above; on the very first launch (not provisioned yet), build
in `didFinishLaunching` anyway and, in online / hybrid mode, `release()` +
`build()` once after the first successful `provision` (the reference manager
handles provisioning; move its `start` call into the app delegate).

```swift
import UIKit
import HopcastKit

final class AppDelegate: NSObject, UIApplicationDelegate, PendingPayloadListener, TransferListener {
    /// Surface this in development (e.g. an error screen); never swallow it.
    var hopcastIntegrationError: HopcastIntegrationError?

    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        let cache = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("hopcast", isDirectory: true)
        try? FileManager.default.createDirectory(at: cache, withIntermediateDirectories: true)
        do {
            try HopcastSDK.builder(deviceId: storedDisplayName(), cacheDirectory: cache)   // ADAPT
                .setServiceId("acmeshare")
                // .setBluetoothMaxFileBytes(262_144)   // default; 0 = never send files over Bluetooth
                .setAutoAcceptConnections(true)
                .buildOrThrow()
        } catch let error as HopcastIntegrationError {
            hopcastIntegrationError = error     // e.g. "missing: Info.plist: UIBackgroundModes must contain bluetooth-peripheral"
            assertionFailure("Hopcast integration incomplete: \(error.missing)")
            return true
        } catch {}
        HopcastSDK.setPendingPayloadListener(self, tag: "app")
        HopcastSDK.setTransferListener(self, tag: "app")
        if HopcastSDK.isProvisioned { HopcastSDK.enableOfflineMode() }
        return true
    }

    func onPendingPayload(_ pending: PendingPayload) { /* receiver: post a local notification */ }

    /// Sender (optional, default no-op): this send waits for Wi-Fi with that iPhone.
    func onOutgoingPendingPayload(transferId: String, recipient: Neighbor, expiresAt: Date,
                                  upgrade: PendingPayload.Upgrade) { /* show "waiting for Wi-Fi" */ }

    func onTransferEvent(_ event: TransferEvent) {
        if case .transferFailed(let id, false, .tooLargeForBluetooth, let peer) = event {
            // discovered after the start (Android peer, Wi-Fi off or lost): shrink or give up
            print("\(id) too large for Bluetooth with \(peer.displayName)")
        }
    }
}
```

**Typed send (0.6.0).** Prefer `trySendFiles` to `sendFiles`:

```swift
func send(_ file: URL, to peer: Neighbor) {
    switch HopcastSDK.trySendFiles(endpointIds: [peer.endpointId], files: [file]) {
    case .started(let transferId):
        print("started \(transferId)")              // outcome per recipient on TransferListener
    case .refused(.tooLargeForBluetooth):
        // Android peer (no Wi-Fi between iPhone and Android), or Wi-Fi impossible
        let cap = HopcastSDK.peerInfo(endpointId: peer.endpointId)?.maxFileBytes ?? 262_144
        print("shrink below \(cap) bytes, or do not send")   // the app decides
    case .refused(let reason):
        print("not sent: \(reason)")                // notReady, sourceUnreadable, noConnectedRecipient
    @unknown default:
        break                                       // binary framework: required in Swift 6 mode
    }
}
```

**Sending to a discovered neighbour (0.7.2).** Send straight to an
`endpointId` from `onNeighborsChanged`: **no `inviteNeighbors` first**.

| Recipient at the call | 0.6.0 – 0.7.0 | 0.7.2 |
|---|---|---|
| Connected | sent | sent (unchanged) |
| Discovered, not connected | `refused(.noConnectedRecipient)` (if no recipient connected) | the SDK connects to it, `.started(transferId)`, sent once linked; not linked within **25 s** → `.failed` + `transferFailed(.connectionTimeout)` for that recipient |
| Unknown or lost (out of range) | skipped; `refused(.noConnectedRecipient)` if nothing else | unchanged: refused immediately |

- `noConnectedRecipient` now means "no id is connected or known". Handle
  `transferFailed(.connectionTimeout)` per recipient ("could not reach",
  offer a retry); `.started` no longer means "the peer is connected".
- A mixed send (some recipients connected, some not) leaves once, for all,
  when every recipient is linked or after 25 s: connected recipients may wait
  up to 25 s. Send separately if that matters.
- `tooLargeForBluetooth` for a not-yet-linked recipient is decided once linked
  (`transferFailed(.tooLargeForBluetooth)`). `cancelTransfer` during the wait
  reports only `.cancelled`.
- `inviteNeighbors` stays available, e.g. to pre-connect before `sendBytes`
  (connected neighbours only). Apps that invite and wait for `.established`
  keep working.
- Sender-side change: a 0.6.x / 0.7.0 sender keeps the old behaviour. Android
  0.7.2 behaves the same, except that a lost but remembered peer waits the
  25 s and then fails, instead of being refused at once.

Before sending media, `peerInfo(endpointId:)` tells the app what will happen:
`maxFileBytes` (cap now; `nil` = Wi-Fi open) and `canUpgradeToWifi` (`true` =
a larger send waits for Wi-Fi; `false` = refused). Show
`peerInfo(endpointId:)?.alias ?? neighbor.displayName` (in online / hybrid mode
the advertised name is the backend device id). The legacy `sendFiles` above the
cap returns an id, then `.failed` + `transferFailed(.tooLargeForBluetooth)`.

**Swift 6 language mode**: the listener protocols carry no actor annotation;
declare main-actor conformances `@preconcurrency` (e.g.
`final class AppDelegate: NSObject, UIApplicationDelegate, @preconcurrency TransferListener`).
The SDK always calls listeners on the main thread.

- Building after provisioning is mandatory in online and hybrid modes, because
  the advertised name is fixed at build time and must be the provisioned device
  id. It is harmless in offline mode.
- Listeners registered **before** `build()` are silently dropped.
- `build()` runs only once. Later calls are ignored until `HopcastSDK.release()`.
- The `provision` completion thread is unspecified, so hop to the main queue.

## API reference (public surface)

**Identity**
```swift
static func provision(sdkKey: String, userId: String, completion: @escaping (Result<Void, Error>) -> Void)
static var isProvisioned: Bool
static func clearIdentity()
static var deviceUuid: String   // "unknown" until provisioned
```
Errors: `HopcastIdentityError.notProvisioned`, `.invalidResponse`,
`.server(statusCode:)`, `.sdkDisabled` (0.6.1, key revoked), or `URLSession`
errors. Calling `provision` again when
already provisioned succeeds immediately.

**Setup**
```swift
static func builder(deviceId: String, cacheDirectory: URL) -> Builder
// Builder (all @discardableResult, chainable):
//   setMode(_ mode: Mode)                       default .offlineOnly
//   setServiceId(_ serviceId: String)           ALWAYS set it
//   setAutoAcceptConnections(_ enabled: Bool)   default false; set true for online/hybrid
//   setAutoAcceptTransfers(_ enabled: Bool)     default false (offline flow only)
//   setOnlineConfig(_ config: OnlineConfig)     REQUIRED for .onlineOnly/.hybrid — use OnlineConfig()
//   setBluetoothMaxFileBytes(_ bytes: Int)      0.6.0; default 262_144, clamped 0…2_097_152
//   setBackgroundWifiUpgrade(_ enabled: Bool)   0.6.0; default true (~25 s Wi-Fi window on a Bluetooth wake)
//   setWatchTogetherEnabled(_ enabled: Bool)   0.7.0+; default false (opt-in, watch-together.md)
//   setOfflineTransport(_:)                     DEPRECATED: migration escape hatch only (migration-0.6.0.md)
//   build()                                     missing requirements → no engine + integrationError
//   buildOrThrow() throws                       0.6.0; throws HopcastIntegrationError
static var integrationError: HopcastIntegrationError?   // 0.6.0; nil = integration complete
static var isDisabled: Bool                      // 0.6.1; true once the SDK key was revoked (kill switch)
static func setSdkDisabledListener(_ l: SdkDisabledListener?)   // 0.6.1; register BEFORE build()
static var mode: Mode
static var offlineTransport: OfflineTransport?   // 0.6.0: read-only diagnostics
static var requiredPermissions: [String]
static func release()

struct HopcastIntegrationError: Error { let missing: [IntegrationRequirement] }
enum IntegrationRequirement { case infoPlistKey(String), backgroundMode(String), bonjourService(String) }
```
Use `OnlineConfig()` with its default values. Do not override `brokerUrl`
unless Hopcast support explicitly asks for it.

**Mode toggles.** They are idempotent. The `enable` calls do nothing until the
device is provisioned.
```swift
static func enableOfflineMode();  static func disableOfflineMode()
static func enableOnlineMode();   static func disableOnlineMode()
```

**Offline (manual) flow**
```swift
static func startSharing(listener: DeviceDiscoveryListener? = nil)  // = set discovery listener + enableOfflineMode
static func stopSharing()
static func inviteNeighbors(endpointIds: [String])   // optional since 0.7.2 (pre-connect)
static func acceptInvitation(endpointId: String)
static func rejectInvitation(endpointId: String)
@discardableResult static func trySendFiles(endpointIds: [String], files: [URL], metadata: Data? = nil) -> SendFilesResult   // 0.6.0
@discardableResult static func sendFiles(endpointIds: [String], files: [URL], metadata: Data? = nil) -> String?          // too large for Bluetooth: id + failed events
static func acceptTransfer(transferId: String)
static func rejectTransfer(transferId: String)
static func cancelTransfer(transferId: String)   // any sender-side state; then only `.cancelled` per recipient
static var connectedPeers: [Neighbor]             // 0.6.0
static func peerInfo(endpointId: String) -> PeerInfo?   // 0.6.0
@discardableResult static func sendBytes(endpointIds: [String], bytes: Data) -> Bool   // 0.6.0, ≤ 24 000 bytes
```

**Online flow**
```swift
static func reportDownloadedFile(infraType: InfraType, contentIds: [String])
static func reportRemovedFile(contentIds: [String])
@discardableResult static func declareNeed(contentId: String, ttlSeconds: Int) -> String?
static func cancelNeed(needId: String)
static func handleFcmToken(_ token: String)
static func handleFcmMessage(_ data: [String: String])
```

**Listeners.** All callbacks arrive on the main queue, and every protocol is
`AnyObject`. The tagged registries accept several observers, one per tag.
```swift
static func setDeviceDiscoveryListener(_ l: DeviceDiscoveryListener?)          // single slot
static func setConnectionListener(_ l: ConnectionListener, tag: String);  static func removeConnectionListener(tag: String)
static func setTransferListener(_ l: TransferListener, tag: String);      static func removeTransferListener(tag: String)
static func setOnlineEventListener(_ l: OnlineEventListener, tag: String); static func removeOnlineEventListener(tag: String)
// 0.6.0
static func setPeerLinksListener(_ l: PeerLinksListener, tag: String)              // onPeerLinksChanged(_ info: PeerInfo)
static func setPendingPayloadListener(_ l: PendingPayloadListener, tag: String)    // onPendingPayload(_:) receiver;
                                                                                   // onOutgoingPendingPayload(transferId:recipient:expiresAt:upgrade:) sender, default no-op
static func setOnAppBytesReceivedListener(_ l: OnAppBytesReceivedListener, tag: String)  // onAppBytesReceived(from:bytes:)
static func removeOnAppBytesReceivedListener(tag: String)
// (setAppBytesListener / removeAppBytesListener: deprecated aliases from 0.6.0 development builds)

protocol DeviceDiscoveryListener { func onNeighborsChanged(_ neighbors: [Neighbor]) }   // full snapshot
protocol ConnectionListener {      // default empty impls
    func onIncomingConnectionRequest(neighbor: Neighbor)
    func onConnectionStateChanged(state: ConnectionState, neighbor: Neighbor)
}
protocol TransferListener {        // default empty impls
    func onTransferInvitation(_ invitation: TransferInvitation)
    func onTransferStateChanged(transferId: String, isReceiver: Bool, state: TransferState, peer: Neighbor)
    func onTransferEvent(_ event: TransferEvent)
}
protocol OnlineEventListener {     // default empty impls
    func onFilesToBeDownloaded(fileIds: [String])
    func onCloudReady(deviceUuid: String)
    func onCloudDisconnected()
    func onCloudError(reason: String)
}
```

**Types**
```swift
enum Mode { case offlineOnly, onlineOnly, hybrid }
enum InfraType: String { case d2d, wifi, cellular, stored }
enum ConnectionState { case discovering, initiated, onHold, established, rejected, disconnected }
enum TransferState { case idle, invited, accepted, inProgress, finished, cancelled, failed }
enum TransferErrorReason { case peerDisconnected, invitationRejected, sourceUnreadable, storageFailure,
                                payloadFailure, cancelled, connectionTimeout /* 0.6.0 */,
                                tooLargeForBluetooth /* 0.6.0 */, backendError,
                                controlChannelError, unknown }   // always add `@unknown default`
// 0.6.0
enum SendFilesResult { case started(transferId: String), refused(SendRefusalReason) }   // + var transferId: String?
enum SendRefusalReason { case notReady, sourceUnreadable, noConnectedRecipient, tooLargeForBluetooth }
struct PeerInfo { neighbor: Neighbor; platform: PeerPlatform /* .ios/.android/.unknown */;
                  links: Set<PeerLink> /* .wifi/.bluetooth */; wifiCapabilities: Set<String>;
                  maxFileBytes: Int64? /* nil = no limit */; canUpgradeToWifi: Bool;
                  isForeground: Bool; alias: String? /* show alias ?? neighbor.displayName */ }
struct PendingPayload { transferId; sender; totalBytes; fileCount; mimeType; customMetadata;
                        preferredWifi; expiresAt: Date; upgrade /* inProgress/deferredUntilForeground/unavailable */ }
enum TransferEvent {
    case transferProgress(transferId: String, isReceiver: Bool, bytesTransferred: Int64, totalBytes: Int64, peer: Neighbor)
    case fileProgress(transferId: String, isReceiver: Bool, file: TransferFileInfo, bytesTransferred: Int64, totalBytes: Int64, peer: Neighbor)
    case fileCompleted(transferId: String, isReceiver: Bool, file: TransferFileInfo, localPath: String?, fileIndex: Int, fileTotal: Int, peer: Neighbor)
    case fileFailed(transferId: String, isReceiver: Bool, file: TransferFileInfo, reason: TransferErrorReason, peer: Neighbor)
    case transferFailed(transferId: String, isReceiver: Bool, reason: TransferErrorReason, peer: Neighbor)
}   // completion = TransferState.finished (there is no "completed" event case)
struct Neighbor { let endpointId: String; let displayName: String }
struct TransferFileInfo { let id: String; let name: String; let size: Int64; let mimeType: String? }
struct TransferInvitation { let transferId: String; let sender: Neighbor; let files: [TransferFileInfo];
                            let totalBytes: Int64; let customMetadata: Data? }
```

## Key revocation (kill switch, 0.6.1+)

When the partner revokes the SDK key (`pk_live_…`) in the Hopcast console, the
SDK shuts itself down **cleanly and durably** on every phone enrolled with
that key, and comes back by itself when an app update ships a **new key**.
Other refusals (suspended workspace, one revoked device, network or server
errors) are **not** a kill switch and follow the usual retry behaviour.

What the app sees once disabled:
- `HopcastSDK.isDisabled == true`, `isProvisioned == false`.
- Every public call is a **silent no-op**, never an exception or a crash:
  `trySendFiles` → `.refused(.notReady)`, `sendFiles` / `declareNeed` → `nil`,
  `provision` fails with `HopcastIdentityError.sdkDisabled`; Watch Together
  calls throw `WatchTogetherError.sdkDisabled` and a running session ends with
  `.ended(.sdkDisabled)`. `build()` starts no engine and makes no request.
- The app is notified **once** through `SdkDisabledListener`. A process that
  starts already disabled is **not** notified again: read `isDisabled`.

```swift
final class HopcastStatus: SdkDisabledListener {
    func onSdkDisabled(reason: SdkDisabledReason) {
        // Hide the sharing UI / log it. Nothing else is required.
    }
}

let status = HopcastStatus()                     // keep a strong reference
HopcastSDK.setSdkDisabledListener(status)        // BEFORE build()
HopcastSDK.builder(deviceId: name, cacheDirectory: cache).build()   // plus the usual settings
if HopcastSDK.isDisabled { /* started disabled: hide the sharing UI */ }

// At every launch: needs no network when already provisioned, and is the call that
// revives the SDK when a new build ships a new key.
if !HopcastSDK.isProvisioned {
    HopcastSDK.provision(sdkKey: Secrets.hopcastKey, userId: user.id) { _ in }
}
```

- **Recovery**: `provision` compares the key with the revoked one. The **same
  key** is refused locally (no network request); a **different key** (new
  build) enrolls normally, clears the disabled state and restarts the engine.
  Do not loop on `provision` with a revoked key, and do not treat `isDisabled`
  as a bug to work around.
- **Detection is not instant**: the SDK does not poll. It reacts when a token
  refresh is refused, which happens at start and when connectivity returns once
  the token has expired (tokens last about 24 h). A revoked phone that reaches
  the network at least once is switched off within about 24 hours; a phone that
  never gets network again keeps working offline, a known limit.
- Nothing sensitive is logged (neither the key nor tokens).
- Android 0.7.2 has the same kill switch (`platforms/android.md`). Flutter:
  see `platforms/flutter.md` ("Not in `hopcast_flutter` 0.7.2").

## iOS-specific behaviour
- Received files are written to `cacheDirectory/<transferId>/<fileName>`. Use
  `fileCompleted.localPath` and move the file out.
- In offline mode, a multi-recipient send uses one stream per peer, so the
  bandwidth needed grows with the number of recipients.
- The published `HopcastKit` contains **no log strings**. For field debugging,
  Hopcast can provide a diagnostic build for test devices (logs under
  `log stream --predicate 'subsystem == "fr.hopcast.sdk"'`; its Info.plist has
  `HopcastDiagnosticLogs = true`). Never ship or archive an app linked to it.
- A force-quit app (swiped away) is not relaunched by Bluetooth until the user
  opens it again.
- Testing needs **two physical iPhones** (plus an Android phone on 0.7.2 for
  cross-platform tests).
- Xcode 27 notes seen on partner apps: deployment target iOS 15+; some
  third-party packages may fail to build (not Hopcast-related).
