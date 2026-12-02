# Android (native) — `sdk-hopcast-android` setup

Supports **offline**, **online** and **hybrid** modes, at parity with iOS.
Current version: `fr.hopcast:sdk-hopcast-android:0.7.2`, the first public
0.7.x on Android (previous public: 0.6.0). It keeps every 0.6.0 declaration and
adds **Watch Together** (opt-in, interoperable with iOS 0.7.x; section below
and `watch-together.md`), the **kill switch** (key revocation, the 0.6.1
work) and the **send fix** (a discovered peer is linked by the SDK itself).
No new manifest entry or permission. Transports, background and limits:
`transports.md`. From 0.6.0: `migration-0.7.2.md`.

Requirements (checked by `build()`; a gap → no engine, `HopcastSDK.integrationError`
names each `IntegrationRequirement`, `Builder.buildOrThrow()` throws a
`HopcastIntegrationException`; no silent fallback):
- **Device API 26+** (`MinApiLevel(required = 26, actual)`): set the app's
  `minSdk` to 26 (the library keeps `minSdk 21`), or handle `MinApiLevel`.
  compileSdk 34 or higher recommended. Wi-Fi Direct without a system dialog
  needs API 29+ (API 26–28: Bluetooth only, `canUpgradeToWifi == false`).
- The SDK's **merged manifest permissions** kept (`ManifestPermission(…)`):
  never `tools:node="remove"` them, especially
  `FOREGROUND_SERVICE_CONNECTED_DEVICE`.
- A **`connectedDevice` foreground service** declared by the app (checked on
  API 29+, `ForegroundService(…)`): see "Foreground service" below.
- **Physical devices** for testing: Bluetooth does not work on emulators.

## Step 1 — Dependency

Follow the **Android** section of `distribution.md`. It needs no credentials:
declare the Hopcast Maven repository in `settings.gradle(.kts)`
(`dependencyResolutionManagement`), or in `allprojects` for legacy projects, then:

```kotlin
// app/build.gradle.kts
dependencies {
    implementation("fr.hopcast:sdk-hopcast-android:0.7.2")
    // Watch Together with Media3 / ExoPlayer only (optional):
    // implementation("fr.hopcast:sdk-hopcast-android-media3:0.7.2")
}
```

Use **0.7.2** (see `distribution.md`). The SDK ships minified, with its own consumer R8 rules.
Since 0.5.2 those rules are complete for R8 full mode (the AGP 8+ default) and
the device-to-device protocol uses no reflection, so **the host needs no
Hopcast rule** (step 2). Do not re-process the AAR. 0.5.1 is affected by known
online-mode and release-build bugs: always upgrade it (see `troubleshooting.md`).

## Step 2 — Host build configuration

```kotlin
android {
    defaultConfig { minSdk = 26 /* the SDK's engine requires API 26+ */ }

    compileOptions {
        // MANDATORY, whatever the minSdk: the SDK uses java.time / CompletableFuture
        isCoreLibraryDesugaringEnabled = true
    }

    // MANDATORY: the MQTT client's transitive jars (netty…) ship duplicate META-INF files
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
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")
}
```

Groovy equivalent:

```groovy
android {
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
dependencies { coreLibraryDesugaring 'com.android.tools:desugar_jdk_libs:2.0.4' }
```

**Minified release builds (R8).** Nothing to add with 0.5.2+. The 0.7.2 AAR
also strips every SDK log call: a release app shows no Hopcast logcat output. The AAR's
consumer rules, applied automatically, cover the SDK's public API, services and
listeners, the MQTT stack (HiveMQ / Netty / JCTools, which resolve members by
name at runtime), and the `-dontwarn` entries for the optional classes those
libraries reference (OkHttp's Conscrypt / BouncyCastle / OpenJSSE providers,
Netty codecs, logging back-ends). A debug build and a release build of the app
exchange files normally.

- Do not add `-keep` / `-dontshrink` rules for the SDK, and remove any
  Hopcast-specific rule added as a 0.5.1 workaround (OkHttp `-dontwarn`,
  Netty / Gson keeps).
- Rules for the app's own code and for dependencies it adds itself (e.g.
  `firebase-messaging`, which ships its own) are still the app's business.
- To verify a release build, call `HopcastSDK.runProtocolSelfCheck()` (no
  `build()` or provisioning needed): `passed` must be `true`, and
  `fingerprint` must be identical in the debug and release variants.

```kotlin
val check = HopcastSDK.runProtocolSelfCheck()
if (!check.passed) Log.e("Hopcast", "Protocol self-check failed: ${check.failures}")
Log.i("Hopcast", "Protocol fingerprint: ${check.fingerprint}")
```

**Firebase.** The SDK declares `firebase-messaging` as `compileOnly`: it is not
pulled in. Offline-only apps do not need it. Online and hybrid apps add
`com.google.firebase:firebase-messaging` themselves (with the
`google-services` plugin and `google-services.json`) to get push wake-ups. See
`modes/online.md`. Without it, online mode still works while the app runs.

## Step 3 — Permissions

The SDK manifest declares every permission it needs, and they are merged into
the app. **Do not add `<uses-permission>` entries for them, and never remove
them with `tools:node="remove"`** (`build()` reports them missing). Runtime
permissions the user has not granted are not an integration error:
`HopcastSDK.getMissingPermissions()` lists them (empty = all granted); request
them **before** `startSharing()`:

```kotlin
private val permissionLauncher =
    registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.all { it }) startHopcast() else showPermissionRationale()
    }

fun ensurePermissionsThenStart() {
    val missing = HopcastSDK.getMissingPermissions()   // after build(); before build(): filter getRequiredPermissions()
    if (missing.isEmpty()) startHopcast() else permissionLauncher.launch(missing.toTypedArray())
}
```

`getRequiredPermissions()` returns a different set depending on the API level:

| API level | Runtime permissions | User-facing group |
|---|---|---|
| 31+ | `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`, `BLUETOOTH_ADVERTISE` (`neverForLocation`) | "Nearby devices" |
| 33+ | `NEARBY_WIFI_DEVICES` (Wi-Fi Direct / Aware; without it, transfers never switch to Wi-Fi), `POST_NOTIFICATIONS` (notifications, foreground service) | "Nearby devices", "Notifications" |
| 29–32 | `ACCESS_FINE_LOCATION` (+ `ACCESS_COARSE_LOCATION` on 31–32), for BLE scan and Wi-Fi Direct | "Location" |
| 26–28 | `ACCESS_COARSE_LOCATION` (+ install-time `BLUETOOTH`, `BLUETOOTH_ADMIN` up to 30) | "Location" |

The merged SDK manifest (0.6.0, unchanged in 0.7.2) declares Bluetooth, Wi-Fi, location (≤ API 32),
`NEARBY_WIFI_DEVICES`, `CHANGE_NETWORK_STATE`, `FOREGROUND_SERVICE`,
`FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS` and optional
`uses-feature` entries (`bluetooth_le`, `wifi.direct`, `wifi.aware`, all
`required="false"`).

## Step 4 — Inject the `sdkKey`

Do not commit it. Read it from `local.properties` or a CI secret into `BuildConfig`:

```kotlin
// app/build.gradle.kts
val localProps = java.util.Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val hopcastSdkKey = (findProperty("HOPCAST_SDK_KEY") as String?)      // -PHOPCAST_SDK_KEY=… (CI)
    ?: localProps.getProperty("HOPCAST_SDK_KEY") ?: ""

android {
    buildFeatures { buildConfig = true }
    defaultConfig {
        buildConfigField("String", "HOPCAST_SDK_KEY", "\"$hopcastSdkKey\"")
    }
}
```

Read it in code as `BuildConfig.HOPCAST_SDK_KEY`.

## Step 5 — Wire the SDK

Copy `examples/android/HopcastManager.kt`. It compiles against the SDK and covers
all three modes. Then follow the mode guide in `modes/`.

Order on Android: **`buildOrThrow()` → `getMissingPermissions()` requested →
`provision` → listeners → foreground service → `enable…Mode()` /
`startSharing()`**.

**Build (0.6.0+).** There is no transport to choose: Bluetooth LE for
discovery, messages and small files, Wi-Fi Direct / Aware for large files
between Android phones, switched automatically. Do not call
`setOfflineTransport` (deprecated; `NEARBY` only during a mixed rollout with
0.5.2 phones, `migration-0.6.0.md`). Nearby-only options
(`setAutoDisconnectAfterTransfer`, `setTransferWatchdog`, auto-sync, bulk-send
events, telemetry) do nothing in automatic mode. There, the link is dropped
after a send only when that send passes `disconnectAfterTransfer = true`.

```kotlin
try {
    HopcastSDK.Builder(displayName, applicationContext, null, File(filesDir, "hopcast"))
        .setServiceId("acmeshare")
        // .setBluetoothMaxFileBytes(262_144)            // default; 0 = never send files over Bluetooth
        .setAutoAcceptConnections(true)
        .buildOrThrow()
} catch (e: HopcastIntegrationException) {               // fr.hopcast.sdk
    // a build/manifest problem, never a user choice: fail loudly in development
    error("Hopcast integration incomplete: ${e.missing}")
}
HopcastSDK.setPendingPayloadListener(object : PendingPayloadListener {
    override fun onPendingPayload(pending: PendingPayload) {
        // receiver: a large payload waits for Wi-Fi (once per transferId): post a notification
    }
    override fun onOutgoingPendingPayload(                // optional, default no-op (Java: must implement)
        transferId: String, recipient: Neighbor, expiresAtMs: Long, upgrade: PendingPayload.Upgrade,
    ) {
        // sender: my large send waits for Wi-Fi (not refused): show "waiting for Wi-Fi"
    }
}, "app")
```

**Typed send (0.6.0; 0.7.2 contract).** Prefer `trySendFiles`, straight to a
discovered `endpointId` (no `inviteNeighbors` first):

```kotlin
fun send(file: File, peer: Neighbor) {
    when (val r = HopcastSDK.trySendFiles(listOf(peer.endpointId), listOf(file))) {
        is SendFilesResult.Started -> Log.i(TAG, "started ${r.transferId}") // outcome via TransferListener
        is SendFilesResult.Refused -> when (r.reason) {
            SendRefusalReason.TOO_LARGE_FOR_BLUETOOTH -> {
                // iPhone peer (no Wi-Fi between Android and iPhone), Wi-Fi off, or API < 29
                val cap = HopcastSDK.peerInfo(peer.endpointId)?.maxFileBytes ?: 262_144L
                // the app decides: recompress under `cap`, send a thumbnail, or tell the user
            }
            // 0.7.2: only when no id is connected or known (peer gone): refresh the list
            SendRefusalReason.NO_CONNECTED_RECIPIENT,
            SendRefusalReason.NOT_READY,
            SendRefusalReason.SOURCE_UNREADABLE -> Log.w(TAG, "not sent: ${r.reason}")
            else -> Log.w(TAG, "not sent: ${r.reason}")
        }
    }
}
```

**Sending to a discovered neighbour (0.7.2).** The ids from
`DeviceDiscoveryListener` are *discovered* neighbours. Up to 0.6.0 a send to one
that was not connected was refused with `NO_CONNECTED_RECIPIENT` (after a
`disconnectAfterTransfer` or an app restart the next send failed). In 0.7.2:

| Recipient | Result |
|---|---|
| Connected | Unchanged. |
| Known (discovered, or connected earlier, even if out of range now) but not connected | The SDK invites it itself; `Started(transferId)`; the transfer starts once linked. No link within **25 s**, or connection refused → `TRANSFER_FAILED` + `TransferFailed(CONNECTION_TIMEOUT)` for that recipient. |
| Neither connected nor known (or sharing off) | `Refused(NO_CONNECTED_RECIPIENT)`, only when **none** of the ids is connected or known. |

- Handle `CONNECTION_TIMEOUT` per recipient ("could not reach", offer a
  retry). `Started` no longer means "the peer is connected". Remove any
  "invite, then retry" path built on `NO_CONNECTED_RECIPIENT`.
- Mixed send (connected + not-yet-linked): one transfer that leaves when
  everyone is linked, or at 25 s: connected recipients may wait up to 25 s.
  Send in separate calls if that matters.
- `TOO_LARGE_FOR_BLUETOOTH` for a not-yet-linked peer is refused up front only
  when the SDK already knows its limits; otherwise it is decided once linked.
- `inviteNeighbors` is optional (pre-connect so the send starts at once).
  Legacy `sendFiles` follows the same rules. The deprecated `NEARBY`
  transport is unchanged. Unlike iOS (lost peer refused at once), a lost but
  remembered peer waits the 25 s, then fails.
- Sender-side change: a 0.6.0 sender keeps the old behaviour.

**A recipient may take its time to accept (0.7.2).** On the Bluetooth LE
transports, a file needing Wi-Fi used to fail (misleading
`TOO_LARGE_FOR_BLUETOOTH`) when the recipient accepted after more than 30 s;
present since 0.6.0. Now both sides keep the fast link while the invitation
awaits the decision (up to 5 min; released on accept / reject / cancel /
failure). If it is gone at acceptance, the sender re-upgrades to Wi-Fi and
fails only if that does not succeed within 45 s (`CONNECTION_TIMEOUT`). No API
change: do not add retry or keep-alive code for it.

Handle `TOO_LARGE_FOR_BLUETOOTH` with an explicit message on **both** paths:
the refusal above, and `TransferEvent.TransferFailed(reason = TOO_LARGE_FOR_BLUETOOTH)`
after the start (recipient's Wi-Fi off or lost; also what the legacy
`sendFiles` reports: an id, then `TRANSFER_FAILED`). Every `when` over
`TransferErrorReason` needs an `else` branch. Before sending media, read
`peerInfo(endpointId)`: `maxFileBytes` (`null` = Wi-Fi open) and
`canUpgradeToWifi` (`true` = waits for Wi-Fi, `false` = refused). Show
`peerInfo(id)?.alias ?: neighbor.displayName` (online / hybrid: `displayName`
is a backend id).

- The two-argument `provision(sdkKey, userId, callback)` requires `build()`
  first. Otherwise it fails with `IllegalStateException("HopcastSDK not built…")`.
- To enroll **before** building (e.g. right after login, elsewhere in the app),
  use the overload `provision(context, sdkKey, userId, callback)`. It is also
  safe after `build()`.
- `build()` creates a process-wide singleton. Later builds return the same
  instance and ignore the new configuration until `HopcastSDK.release()`.
- Listener setters called before `build()` are silently ignored.

## Foreground service (background operation)

**Mandatory** (integration requirement, checked on API 29+): the app declares a
foreground service of type `connectedDevice`. It keeps Bluetooth links, scan
and advertising alive in the background and in Doze. Either the app already
runs its own foreground service with
`android:foregroundServiceType="connectedDevice"`, or it declares the SDK's one
(the permissions come from the merged SDK manifest):

```xml
<!-- AndroidManifest.xml, inside <application> -->
<service
    android:name="fr.hopcast.sdk.service.HopcastService"
    android:exported="false"
    android:foregroundServiceType="connectedDevice" />
```

- Start it from a **visible** activity, **after** the Bluetooth permissions are
  granted: Android 14+ refuses `startForeground(connectedDevice)` otherwise and
  forbids starting it from the background.
- **Play Console**: an app targeting API 34+ that runs a `connectedDevice`
  foreground service must declare it (foreground service type declaration).
  Tell the developer. **Never** remove
  `FOREGROUND_SERVICE_CONNECTED_DEVICE` with `tools:node="remove"`: `build()`
  reports it missing and the engine does not start.
- Swiping the task away stops `HopcastService` (`onTaskRemoved`): nothing runs
  until the app is opened again. No wakelock is needed.

```kotlin
// Customize before starting:
NotificationParameters.notificationTitle = "Nearby sharing"
NotificationParameters.notificationText = "Listening for nearby devices"
NotificationParameters.smallIconRes = R.drawable.ic_share

ContextCompat.startForegroundService(this,
    Intent(this, HopcastService::class.java).setAction(ServiceActions.INIT))
```

- On API 33+, make sure `POST_NOTIFICATIONS` is granted (request it yourself
  if `getRequiredPermissions()` does not list it).
- Toggle a subsystem from the service by starting it with an intent whose
  action is `ServiceActions.ENABLE_ONLINE`, `DISABLE_ONLINE`, `ENABLE_OFFLINE` or
  `DISABLE_OFFLINE` (all handled since 0.5.2), or call
  `HopcastSDK.enable…Mode()` / `disable…Mode()` directly.

## API reference (public surface, `object HopcastSDK`)

Every call is synchronous. Only `provision` takes a callback.

**Identity**
```kotlin
fun provision(sdkKey: String, userId: String, callback: (Result<Unit>) -> Unit)   // after build(); callback on main thread
fun provision(context: Context, sdkKey: String, userId: String, callback: (Result<Unit>) -> Unit)   // usable before build()
val isProvisioned: Boolean
fun clearIdentity()
val deviceUuid: String   // "unknown" until provisioned
```
- `provision` is **idempotent**: while an identity is stored it succeeds
  immediately, without a network call, and **ignores** its arguments. To switch
  user or rotate the key, call `clearIdentity()` first, then `provision(...)`.
- Failures (in the `Result`): `HopcastIdentityException.Server(statusCode)`
  (HTTP error; 401/403 usually means a wrong key),
  `HopcastIdentityException.InvalidResponse`, a `java.io.IOException` (network),
  or `IllegalStateException` (called before `build()` without the `Context`
  overload). `HopcastIdentityException` is in package `fr.hopcast.sdk`.

**Setup**
```kotlin
HopcastSDK.Builder(deviceId: String, context: Context, lifecycleOwner: LifecycleOwner?, cacheDirectory: File)
HopcastSDK.Builder(deviceId: String, activity: Activity, lifecycleOwner: LifecycleOwner, cacheDirectory: File)
  .setMode(Mode)                                  // default OFFLINE_ONLY
  .setServiceId(String)                           // default = packageName; peers must match
  .setAutoAcceptConnections(Boolean)              // default false; true for online/hybrid
  .setIncomingTransferPolicy(IncomingTransferPolicy) // MANUAL (default) | AUTO_ACCEPT_ALL | AUTO_ACCEPT_TRUSTED
  .setTrustStore(TrustStore)                      // needed by AUTO_ACCEPT_TRUSTED (SharedPrefsTrustStore provided)
  .setAutoDisconnectAfterTransfer(Boolean)        // NEARBY migration mode only (no effect in automatic mode: there, a link is dropped after a send only when that send passes disconnectAfterTransfer = true)
  .setTransferWatchdog(stalledTimeoutMs: Long?)   // NEARBY migration mode only
  .setOnWifiStateChangedListener(OnWifiStateChangedListener)
  .setOnlineConfig(OnlineConfig)                  // REQUIRED for ONLINE_ONLY/HYBRID — OnlineConfig() or OnlineConfig(isSecondaryFcm = true)
  .setOfflineTransport(OfflineTransport)          // DEPRECATED: migration escape hatch only (NEARBY)
  .setBluetoothMaxFileBytes(Long)                 // 0.6.0; default 262_144, clamped 0…2_097_152
  .setWatchTogetherEnabled(Boolean)               // 0.7.2; default false (opt-in, watch-together.md)
  .build()                                        // requirement missing → no engine + integrationError
  .buildOrThrow()                                 // 0.6.0; throws HopcastIntegrationException
val integrationError: HopcastIntegrationException?   // 0.6.0; null = integration complete
val isDisabled: Boolean                            // 0.7.2; true once the SDK key was revoked (kill switch)
fun setSdkDisabledListener(l: SdkDisabledListener?)   // 0.7.2; register BEFORE build()
fun getRequiredPermissions(): List<String>
fun getMissingPermissions(): List<String>         // 0.6.0; runtime permissions still to request
fun isWifiEnabled(): Boolean
val mode: Mode
fun release()
fun runProtocolSelfCheck(): ProtocolSelfCheckResult   // (passed, failures, fingerprint); works before build()
```
`lifecycleOwner` binds discovery to that lifecycle. Pass `null` to keep it running
until `release()`. `setAutoAcceptTransfers` is deprecated; use
`setIncomingTransferPolicy`.

`OnlineConfig(brokerUrl, isSecondaryFcm = false, runAsService = false)`
(`fr.hopcast.sdk.model`): never pass `brokerUrl` (keep the SDK default).
`isSecondaryFcm = true` when the app has its own `FirebaseMessagingService`
(see `modes/online.md`). `runAsService = true` signals that the host keeps the
optional foreground service running.

**Mode toggles.** They are idempotent. The `enable` calls do nothing until the
device is provisioned.
```kotlin
fun enableOfflineMode(); fun disableOfflineMode()
fun enableOnlineMode();  fun disableOnlineMode()
```

**Offline (manual) flow**
```kotlin
fun startSharing(listener: DeviceDiscoveryListener? = null); fun stopSharing()
fun inviteNeighbors(endpointIds: List<String>)      // optional since 0.7.2 (pre-connect)
fun acceptInvitation(endpointId: String); fun rejectInvitation(endpointId: String)
fun disconnect(endpointId: String)
fun sendFiles(endpointIds: List<String>, files: List<File>, metadata: ByteArray? = null): String?
fun sendFiles(endpointIds: List<String>, files: List<File>, metadata: ByteArray?, disconnectAfterTransfer: Boolean): String?
fun acceptTransfer(transferId: String); fun rejectTransfer(transferId: String); fun cancelTransfer(transferId: String)
fun sendBytes(endpointIds: List<String>, bytes: ByteArray): Boolean   // small app messages (≤ 24 000 bytes) to connected peers
// 0.6.0
fun trySendFiles(endpointIds: List<String>, files: List<File>, metadata: ByteArray? = null,
                 disconnectAfterTransfer: Boolean? = null): SendFilesResult
fun peerInfo(endpointId: String): PeerInfo?
val offlineTransport: OfflineTransport            // read-only diagnostics
```
`cancelTransfer` covers every sender-side state (waiting for acceptance,
waiting for Wi-Fi, in flight); then only `TRANSFER_CANCELLED` per recipient
follows, so the source file can be deleted right after.
Prefer `trySendFiles`. The legacy `sendFiles` returns a transfer id; above
the Bluetooth cap of a Bluetooth-only peer it returns an id followed by
`TRANSFER_FAILED` + `TransferFailed(TOO_LARGE_FOR_BLUETOOTH)`. Bulk sends
(`BulkSendStarted` / `BulkSendFinished`) only exist in the deprecated `NEARBY`
migration mode.

**Read-only state (Android only, since 0.5.2).** Snapshots; use the listeners
to react to changes.
```kotlin
val connectedPeers: List<Neighbor>                    // established links
val activeTransfers: List<ActiveTransfer>             // running + queued orchestrated transfers
fun isTransferInProgress(endpointId: String): Boolean // anything running / queued / being set up with that peer
data class ActiveTransfer(val transferId: String, val isReceiver: Boolean,
                          val peer: Neighbor, val isQueued: Boolean)   // fr.hopcast.sdk.model
```

**Online flow**
```kotlin
fun reportDownloadedFile(infraType: InfraType, contentIds: List<String>)
fun reportRemovedFile(contentIds: List<String>)
fun declareNeed(contentId: String, ttlSeconds: Int): String?
fun cancelNeed(needId: String)
fun handleFcmMessage(data: Map<String, String>)   // only when OnlineConfig(isSecondaryFcm = true)
fun handleFcmToken(token: String)                 // idem
```

**Listeners.** `ConnectionListener`, `TransferListener` and
`OnlineEventListener` methods have default empty bodies.
```kotlin
fun setDeviceDiscoveryListener(l: DeviceDiscoveryListener?)
fun setConnectionListener(l: ConnectionListener, tag: String);   fun removeConnectionListener(tag: String)
fun setTransferListener(l: TransferListener, tag: String);       fun removeTransferListener(tag: String)
fun setOnlineEventListener(l: OnlineEventListener, tag: String); fun removeOnlineEventListener(tag: String)
fun setNeighborArrivalListener(l: NeighborArrivalListener, tag: String)
fun setOnAppBytesReceivedListener(l: OnAppBytesReceivedListener, tag: String)
fun setTransferHandoffListener(l: TransferHandoffListener, tag: String); fun removeTransferHandoffListener(tag: String)
// 0.6.0
fun setPeerLinksListener(l: PeerLinksListener, tag: String)          // onPeerLinksChanged(peer: PeerInfo)
fun setPendingPayloadListener(l: PendingPayloadListener, tag: String) // onPendingPayload(pending) receiver;
    // onOutgoingPendingPayload(transferId, recipient, expiresAtMs, upgrade) sender, default no-op
    // (Java implementers must implement it)

interface DeviceDiscoveryListener { fun onNeighborsChanged(neighbors: List<Neighbor>) }
interface ConnectionListener {
    fun onIncomingConnectionRequest(neighbor: Neighbor) {}
    fun onConnectionStateChanged(state: ConnectionState, neighbor: Neighbor) {}
}
interface TransferListener {
    fun onTransferInvitation(invitation: TransferInvitation) {}
    fun onTransferStateChanged(transferId: String, isReceiver: Boolean, state: TransferState, peer: Neighbor) {}
    fun onTransferEvent(event: TransferEvent) {}
}
interface OnlineEventListener {   // main thread
    fun onFilesToBeDownloaded(fileIds: List<String>) {}
    fun onCloudReady(deviceUuid: String) {}
    fun onCloudDisconnected() {}
    fun onCloudError(reason: String) {}
}
fun interface TransferHandoffListener {   // main thread; orchestrated (online) transfers only
    fun onTransferHandoff(handoff: TransferHandoff)
}
```
The single-argument `setTransferHandoffListener(listener)` is deprecated (it also
reports user-driven transfers); use the tagged variant.
Do not assume which thread discovery, connection and transfer callbacks run on.
Post to the main thread before touching the UI, as the example does.

**Types** (packages `fr.hopcast.sdk.enums` and `fr.hopcast.sdk.model`)
```kotlin
enum class Mode { OFFLINE_ONLY, ONLINE_ONLY, HYBRID }
enum class InfraType { D2D, WIFI, CELLULAR, STORED }
enum class IncomingTransferPolicy { AUTO_ACCEPT_ALL, AUTO_ACCEPT_TRUSTED, MANUAL }
enum class ConnectionState { CONNECTION_DISCOVERING, CONNECTION_INITIATED, CONNECTION_ON_HOLD,
                             CONNECTION_ESTABLISHED, CONNECTION_REJECTED, CONNECTION_DISCONNECTED }
enum class TransferState { TRANSFER_IDLE, TRANSFER_INVITED, TRANSFER_ACCEPTED, TRANSFER_IN_PROGRESS,
                           TRANSFER_FINISHED, TRANSFER_CANCELLED, TRANSFER_FAILED }
enum class TransferErrorReason { PEER_DISCONNECTED, INVITATION_REJECTED, SOURCE_UNREADABLE, STORAGE_FAILURE,
    PAYLOAD_FAILURE, CANCELLED, STALLED, BACKEND_ERROR, CONTROL_CHANNEL_ERROR, CONNECTION_TIMEOUT,
    TOO_LARGE_FOR_BLUETOOTH /* 0.6.0 */, UNKNOWN }   // `when` needs an `else` branch
// 0.6.0
class HopcastIntegrationException(val missing: List<IntegrationRequirement>) : Exception   // fr.hopcast.sdk
sealed class IntegrationRequirement {   // MinApiLevel(required, actual), ManifestPermission(name),
                                        // ForegroundService(serviceClass, type)
}
enum class SendRefusalReason { NOT_READY, SOURCE_UNREADABLE, NO_CONNECTED_RECIPIENT, TOO_LARGE_FOR_BLUETOOTH }
sealed class SendFilesResult { data class Started(val transferId: String); data class Refused(val reason: SendRefusalReason) }
                                                   // + val transferIdOrNull: String?
data class PeerInfo(neighbor, platform /* IOS, ANDROID, UNKNOWN */, links /* WIFI, BLUETOOTH */,
                    wifiCapabilities: Set<String>, maxFileBytes: Long? /* null = no limit */,
                    canUpgradeToWifi: Boolean, isForeground: Boolean, alias: String? /* show alias ?: displayName */)
data class PendingPayload(transferId, sender, totalBytes, fileCount, mimeType, customMetadata,
                          preferredWifi, expiresAtMs: Long, upgrade)
sealed interface TransferEvent {   // all have transferId + isReceiver
    TransferProgress(bytesTransferred, totalBytes, peer)
    FileProgress(file, bytesTransferred, totalBytes, peer)
    FileCompleted(file, localPath: String?, fileIndex, fileTotal, peer)
    FileFailed(file, reason, peer)
    TransferFailed(reason, peer)
    BulkSendStarted(totalPeers, totalFiles)
    BulkSendFinished(outcomes: List<BulkPeerOutcome>)
}   // always keep an `else ->` branch; completion = TransferState.TRANSFER_FINISHED
data class Neighbor(val endpointId: String, val displayName: String)
data class TransferFileInfo(val id: String, val name: String, val size: Long, val mimeType: String?)
data class TransferInvitation(val transferId: String, val sender: Neighbor, val files: List<TransferFileInfo>,
                              val totalBytes: Long, val customMetadata: ByteArray?)
data class BulkPeerOutcome(val peer: Neighbor, val perPeerTransferId: String?, val status: Status,
                           val errorReason: TransferErrorReason?)   // Status { SUCCESS, FAILED }
data class OnlineConfig(val brokerUrl: String = DEFAULT_BROKER_URL, val isSecondaryFcm: Boolean = false,
                        val runAsService: Boolean = false)
data class TransferHandoff(val instructionId: String?, val sessionId: String, val status: HandoffStatus,
                           val reason: String?, val bytesTotal: Long, val files: List<HandoffFile>,
                           val peerDeviceId: String, val startedAt: String, val completedAt: String)
data class HandoffFile(val fileId: String, val bytes: Long, val direction: TransferDirection)
data class ProtocolSelfCheckResult(val passed: Boolean, val failures: List<String>, val fingerprint: String)
enum class HandoffStatus { SUCCESS, FAILURE }          // fr.hopcast.sdk.enums
enum class TransferDirection { UPLOAD, DOWNLOAD }      // fr.hopcast.sdk.enums
sealed class HopcastIdentityException : Exception {   // fr.hopcast.sdk
    class NotProvisioned; class InvalidResponse; class Server(val statusCode: Int)
    class SdkDisabled                                  // 0.7.2: provision with the revoked key
}
enum class SdkDisabledReason { SDK_KEY_REVOKED }       // fr.hopcast.sdk.enums, 0.7.2
fun interface SdkDisabledListener { fun onSdkDisabled(reason: SdkDisabledReason) }   // fr.hopcast.sdk.listeners
```

## Key revocation (kill switch, 0.7.2)

When the partner revokes the SDK key in the console, the SDK shuts itself down
for good on the enrolled phones (on `403 {"error":"sdk key revoked"}` at a token
refresh): no network, no device-to-device, credentials purged, local reporting
queue kept, every API a silent no-op (`trySendFiles` → `Refused(NOT_READY)`,
`sendFiles` / `declareNeed` → `null`). It never throws to the app. A build that
ships a **new** key revives it through `provision`.

```kotlin
// BEFORE build(): told once, on the main thread.
HopcastSDK.setSdkDisabledListener { reason ->     // SdkDisabledReason.SDK_KEY_REVOKED
    hideSharingUi()
}
HopcastSDK.Builder(displayName, applicationContext, null, File(filesDir, "hopcast")).buildOrThrow()

// A process that starts already disabled is not notified again:
if (HopcastSDK.isDisabled) hideSharingUi()

// Every launch, with the key of the current build: no network when already
// provisioned or disabled for this key; a new key revives the SDK.
if (!HopcastSDK.isProvisioned) {
    HopcastSDK.provision(BuildConfig.HOPCAST_SDK_KEY, userId) { result ->
        // failure HopcastIdentityException.SdkDisabled = same revoked key: hide, do not retry
    }
}
```

- Same key → refused locally, no network call. Do not loop on `provision`.
- Detection is not instant (no polling): within about 24 h for a phone that
  reaches the network; a phone that never does keeps working offline.
- A running Watch Together session ends with `Ended(SdkDisabled)`; later
  Watch Together calls throw `WatchTogetherError.SdkDisabled`.
- Reference code: `examples/android/HopcastManager.kt` (`onDisabled`).

## Watch Together (0.7.2, optional)

Synced group playback of one media on nearby phones, interoperable with iOS
`HopcastKit` 0.7.x. Package `fr.hopcast.sdk.watchtogether`; opt-in with
`HopcastSDK.Builder.setWatchTogetherEnabled(true)` on every `build()`, SDK
provisioned, offline mode / sharing started, automatic Bluetooth LE + Wi-Fi
mode (never `NEARBY`). Call everything on the main thread. Media3 users add
`fr.hopcast:sdk-hopcast-android-media3:0.7.2` for `Media3PlayerClock`. Full
guide: `watch-together.md`; reference code:
`examples/android/WatchTogetherManager.kt`. No new manifest entry; cleartext
to `127.0.0.1` must stay allowed for the loopback playback URL (default).

## Android-specific behaviour
- Received files are written to `cacheDirectory/<transferId>/<fileName>`. Use
  `FileCompleted.localPath` and move the file out.
- Background operation comes from the `connectedDevice` foreground service
  (pass `lifecycleOwner = null`).
- Per-recipient outcomes (0.6.0+): a rejected invitation ends in
  `TRANSFER_FAILED` + `TransferFailed(INVITATION_REJECTED)` (0.5.2:
  `TRANSFER_CANCELLED`); a recipient leaving mid-send always gets
  `TRANSFER_FAILED` + `TransferFailed(PEER_DISCONNECTED)`.
- Never depend on `fr.hopcast:sdk-hopcast-android-debug` (diagnostic, local
  builds only) in an app.

## Wi-Fi tethering

A phone with its **mobile hotspot** on cannot create the Wi-Fi Direct / Aware
link: large files to a Bluetooth-only peer cannot switch to Wi-Fi. This is an
OS limitation no SDK can fix: ask users to turn the hotspot off.

## Concurrency (since 0.5.2)

The app, the online orchestrator and auto-sync can target the same peer at the
same time. The SDK arbitrates: duplicate connection requests are ignored
(“already connected” counts as success), cloud-orchestrated sends are
serialized per peer on the open link, and the SDK never tears down a link that
another transfer, or a queued send, still uses. The app's own `sendFiles` calls
to a connected peer are not delayed and may run in parallel.

Still, **do not call `declareNeed` for content that the same peer would serve
while your own `sendFiles` to that peer is running**: wait for the transfer to
finish (`TRANSFER_FINISHED`), or check
`HopcastSDK.isTransferInProgress(endpointId)` / `activeTransfers` first. With
0.5.1 this overlap failed on both sides (`CONNECTION_REJECTED`,
`PAYLOAD_FAILURE`, `PEER_DISCONNECTED`).
