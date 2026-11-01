# iOS (native) — HopcastKit setup

Supports **offline, online and hybrid** modes. `HopcastKit` 0.6.0, iOS 14+,
Xcode 15+, Swift 5.9. Module: `import HopcastKit`. Every entry point is static
on the `HopcastSDK` facade. Transports, background and limits: `transports.md`.

## Step 1 — Add the binary package

Follow the **iOS** section of `distribution.md`. It is public SwiftPM, with no
credentials. It covers three project types: `Package.swift`,
XcodeGen/Tuist, and a plain `.xcodeproj`.

```swift
.package(url: "https://github.com/Hopcast/hopcast-sdk-ios", exact: "0.6.0")
// target dependency:
.product(name: "HopcastKit", package: "hopcast-sdk-ios")
```

The binary ships without doc comments. The API semantics are described in this
skill, so rely on it rather than on Xcode quick help.

## Step 2 — Info.plist

Replace `acmeshare` with the app's `serviceId`:

```xml
<key>NSLocalNetworkUsageDescription</key>
<string>$(PRODUCT_NAME) uses the local network to exchange content with nearby devices.</string>
<key>NSBluetoothAlwaysUsageDescription</key>
<string>$(PRODUCT_NAME) uses Bluetooth to exchange with nearby phones, without a network.</string>
<key>NSBonjourServices</key>
<array>
    <string>_acmeshare._tcp</string>
    <string>_acmeshare._udp</string>   <!-- only needed for .multipeer / .both -->
</array>
<key>UIBackgroundModes</key>
<array>
    <string>bluetooth-central</string>
    <string>bluetooth-peripheral</string>
</array>
```

| Key | Needed for |
|---|---|
| `NSBluetoothAlwaysUsageDescription` | Bluetooth transports. With it the default is `.networkAndBluetooth`; without it the SDK never touches CoreBluetooth and falls back to `.network` (Wi-Fi only, iPhone ↔ iPhone, foreground). |
| `UIBackgroundModes` `bluetooth-central` + `bluetooth-peripheral` | Bluetooth in the background and CoreBluetooth state restoration (relaunch after a system termination). Info.plist keys: no entitlement needed. |
| `NSLocalNetworkUsageDescription`, `NSBonjourServices` | Wi-Fi (Network.framework / AWDL) |
| Entitlement `com.apple.developer.networking.HotspotConfiguration` | **only** the experimental Android access point (off by default, `transports.md`). Do not add it otherwise. |

- **Always call `.setServiceId(...)` explicitly.** The default comes from the
  bundle id and will not match the plist.
- The service id is normalized: lowercase, `a-z0-9-` only, at most 15
  characters. Choose a value that is already normalized, so the plist matches it
  exactly.
- There is no runtime permission API. iOS shows the Bluetooth and Local
  Network prompts on first use. Local notifications (for `PendingPayload`) are
  the app's job: ask `UNUserNotificationCenter` authorization in the foreground.
- `HopcastSDK.requiredPermissions` lists the required plist keys.
- Without `UIBackgroundModes`, or on `.network` / `.multipeer` / `.both`, the
  SDK pauses in the background and resumes when the app becomes active.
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

**Build at every launch (Bluetooth transports).** iOS may relaunch the app in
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
    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        let cache = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("hopcast", isDirectory: true)
        try? FileManager.default.createDirectory(at: cache, withIntermediateDirectories: true)
        HopcastSDK.builder(deviceId: storedDisplayName(), cacheDirectory: cache)   // ADAPT
            .setServiceId("acmeshare")
            // .setOfflineTransport(.networkAndBluetooth)  // default with NSBluetoothAlwaysUsageDescription
            // .setBluetoothMaxFileBytes(262_144)          // default; 0 = never send files over Bluetooth
            .setAutoAcceptConnections(true)
            .build()
        HopcastSDK.setPendingPayloadListener(self, tag: "app")
        HopcastSDK.setTransferListener(self, tag: "app")
        if HopcastSDK.isProvisioned { HopcastSDK.enableOfflineMode() }
        return true
    }

    func onPendingPayload(_ pending: PendingPayload) { /* post a local notification */ }
}
```

**Typed send (0.6.0).** Prefer `trySendFiles` to `sendFiles`:

```swift
func send(_ file: URL, to peer: Neighbor) {
    switch HopcastSDK.trySendFiles(endpointIds: [peer.endpointId], files: [file]) {
    case .started(let transferId):
        print("started \(transferId)")              // outcome per recipient on TransferListener
    case .refused(.tooLargeForBluetooth):
        let cap = HopcastSDK.peerInfo(endpointId: peer.endpointId)?.maxFileBytes ?? 262_144
        print("shrink below \(cap) bytes, or wait for Wi-Fi")   // the app decides
    case .refused(let reason):
        print("not sent: \(reason)")                // notReady, sourceUnreadable, noConnectedRecipient
    @unknown default:
        break                                       // binary framework: required in Swift 6 mode
    }
}
```

On Bluetooth transports neighbours are linked automatically; on `.network` /
`.multipeer` connect first (`inviteNeighbors`, see `modes/offline.md`).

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
`.server(statusCode:)`, or `URLSession` errors. Calling `provision` again when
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
//   setOfflineTransport(_ t: OfflineTransport)  0.6.0; default .networkAndBluetooth (Bluetooth key) else .network
//   setBluetoothMaxFileBytes(_ bytes: Int)      0.6.0; default 262_144, clamped 0…2_097_152
//   setBackgroundWifiUpgrade(_ enabled: Bool)   0.6.0; default true (~25 s Wi-Fi window on a Bluetooth wake)
//   setCrossPlatformWifi(_ s: WifiSecretSealer?) 0.6.0 EXPERIMENTAL; nil = off (default). Do not use in production
//   build()
static var mode: Mode
static var offlineTransport: OfflineTransport?   // 0.6.0: transport actually in use
static var requiredPermissions: [String]
static func release()

enum OfflineTransport { case networkAndBluetooth, bluetooth, network, multipeer, both }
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
static func inviteNeighbors(endpointIds: [String])
static func acceptInvitation(endpointId: String)
static func rejectInvitation(endpointId: String)
@discardableResult static func trySendFiles(endpointIds: [String], files: [URL], metadata: Data? = nil) -> SendFilesResult   // 0.6.0
@discardableResult static func sendFiles(endpointIds: [String], files: [URL], metadata: Data? = nil) -> String?          // nil on any refusal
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
static func setPendingPayloadListener(_ l: PendingPayloadListener, tag: String)    // onPendingPayload(_ p: PendingPayload)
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
                                payloadFailure, cancelled, connectionTimeout /* 0.6.0 */, backendError,
                                controlChannelError, unknown }   // always add `@unknown default`
// 0.6.0
enum SendFilesResult { case started(transferId: String), refused(SendRefusalReason) }   // + var transferId: String?
enum SendRefusalReason { case notReady, sourceUnreadable, noConnectedRecipient, tooLargeForBluetooth }
struct PeerInfo { neighbor: Neighbor; platform: PeerPlatform /* .ios/.android/.unknown */;
                  links: Set<PeerLink> /* .wifi/.bluetooth */; wifiCapabilities: Set<String>;
                  maxFileBytes: Int64? /* nil = no limit */; isForeground: Bool }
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
- Testing needs **two physical iPhones** (plus an Android phone on
  `BLE_WIFI_DIRECT` for cross-platform tests).
