# Troubleshooting

Check the items in order. Most "nothing happens" reports come from the first
three.

**First check: the SDK versions.** Target iOS `HopcastKit` **0.6.0**, Android
`fr.hopcast:sdk-hopcast-android` **0.6.0**, Flutter `hopcast_flutter`
**0.6.0** (or iOS 0.4.1 / Android 0.5.2 / Flutter 0.4.1 if 0.6.0 is not
published yet, see `distribution.md`). Several field bugs below exist only in
Android 0.5.1 / plugin 0.4.0: the fix is the upgrade, not app-side rules or
extra dependencies. Also check the **transport** in use
(`offlineTransport`): most 0.6.0 surprises come from it.

**Release builds have no SDK logs** (0.6.0). To diagnose on test devices, ask
Hopcast for the diagnostic build; never ship it.

## Nothing happens / no device discovered
1. **Not provisioned.** The SDK is inert until `provision` has succeeded once.
   Check `isProvisioned()`. The native logs show a warning on every ignored call.
2. **`serviceId` mismatch.** Both devices must use the same value. On iOS,
   `NSBonjourServices` must contain `_<serviceId>._tcp` and `_<serviceId>._udp`
   exactly.
3. **iPhone with Android.** They only see each other when **both** run a
   Bluetooth transport: iOS `.networkAndBluetooth` / `.bluetooth` (needs
   `NSBluetoothAlwaysUsageDescription`), Android `BLE_WIFI_DIRECT` /
   `BLE_WIFI_AWARE` / `BLE` on API 26+. The Android default `NEARBY` never sees
   iPhones; Flutter: `offlineTransport: HopcastOfflineTransport.bluetoothAndWifi`.
4. **Two Android phones on different transports.** A `NEARBY` phone and a
   `BLE*` phone never see each other: build them all the same way.
5. **A 0.6.0 iPhone and a 0.4.1 iPhone.** 0.4.1 only speaks
   MultipeerConnectivity: pin `.both` / `.multipeer` (Flutter
   `iosNetworkAndMultipeer`) during the rollout.
6. **`startSharing()` not called**, or the app is in the background on a
   transport that pauses there (Wi-Fi-only transports; Android without a
   `connectedDevice` foreground service; Flutter Android without
   `keepSharingInBackground: true`). See the matrix in `transports.md`.
7. **Android permissions denied.** Check `requestPermissions()` /
   `getRequiredPermissions()`. If the user chose "Don't ask again", send them to
   the app settings. On some OEM builds, location must be turned on system-wide.
8. **iOS Local Network or Bluetooth denied.** Settings → the app → Local
   Network / Bluetooth.
9. **Radios off.** Bluetooth must be on (both devices) and Wi-Fi should be on.
10. **Simulator or emulator.** Use real devices.
11. Wait a few seconds, or call `startSharing()` again: it is safe and refreshes
    discovery. In the background, iOS discovery is slower (overflow area).

## The receiver never gets the file
- The invitation was never accepted. Is the transfer-event listener attached
  **before** `startSharing()`? Events are not buffered.
- iOS: the first send to a new peer waits up to about 25 s while the connection
  is set up. Move the devices closer and retry.
- Look at the `bulkFinished` outcomes for `FAILED` and read the `reason`.
- Android **release** build only (transfers never complete,
  `ClassCastException: …LinkedTreeMap cannot be cast to …` on file receipt, or
  `Can't find '[toLeakAwareBuffer]'` from Netty): SDK 0.5.1 was broken by the
  app's R8 full-mode pass. Upgrade to 0.5.2 (Flutter 0.4.1), remove any
  Hopcast keep rules added as a workaround, and confirm with
  `HopcastSDK.runProtocolSelfCheck()` (native Android: `passed == true`, same
  `fingerprint` in debug and release).
- A need (`declareNeed`) and a direct `sendFiles` between the same two devices
  both fail (`CONNECTION_REJECTED`, `PAYLOAD_FAILURE`, `PEER_DISCONNECTED`):
  Android 0.5.1. Upgrade to 0.5.2, which serializes and reuses the connection,
  and do not `declareNeed` during your own send to that peer
  (`modes/online.md`, rule 8).

## `sendFiles` returns null / `trySendFiles` is refused
Use `trySendFiles` to get the reason; a refusal emits no event.
- `notReady`: not provisioned or not built.
- `sourceUnreadable`: no readable, non-empty file. Check the paths.
- `noConnectedRecipient`: resolve `endpointIds` fresh from the latest neighbour
  snapshot; on Wi-Fi-only transports connect first (`inviteNeighbors`).
- `tooLargeForBluetooth`: the call's total size exceeds the Bluetooth cap
  (256 KiB by default, `peerInfo(...).maxFileBytes`) and the peer shares no
  Wi-Fi technology (typically iPhone ↔ Android). Expected behaviour, not a bug:
  the app compresses under the cap, sends a thumbnail, sends fewer files per
  call, or tells the user. If the app encrypts and pads, the padded ciphertext
  counts. Do not "fix" it with the experimental access point.

## A rejected send shows `failed`, not `cancelled` (0.6.0)
Expected: a rejected invitation now ends in `failed` + `invitationRejected`,
and a recipient that leaves in `failed` + `peerDisconnected`. `cancelled`
only follows `cancelTransfer`. Update the UI mapping.

## Large file to a Bluetooth-only peer stays `invited`, then `connectionTimeout`
Same platform, peer reachable only over Bluetooth: the SDK woke it with a
`pending` and waits up to 10 min for the Wi-Fi channel. iOS receiver in the
background: fetched in a ~25 s window or when it returns to the foreground;
Android receiver: Wi-Fi must be on (else `payloadFailure`). Use
`pendingPayloads` / `PendingPayloadListener` to notify the receiving user.

## iOS: nothing received after the app was killed or in the background
- `UIBackgroundModes` `bluetooth-central` + `bluetooth-peripheral` missing.
- The SDK is not built (with its listeners) in `didFinishLaunching` on every
  launch, so the event that relaunched the app was lost. Flutter: build as
  early as possible in `main()` (known 0.6.0 limitation).
- The user force-quit the app: iOS does not relaunch it until it is opened.

## Android: background stops after a while, or `startForeground` crashes
- No `connectedDevice` foreground service, or it was started from the
  background / before the Bluetooth permissions (Android 14+ refuses both).
- The task was swiped away: `HopcastService` stops itself.
- Play Console rejects the release: declare the `connectedDevice` foreground
  service type (targetSdk 34+), or remove the permission with
  `tools:node="remove"` if the app never runs one.

## Transfers are extremely slow
- Wi-Fi is off on one side, so the transfer fell back to Bluetooth.
- Android 13+: `NEARBY_WIFI_DEVICES` was not granted, so the transfer cannot
  switch to Wi-Fi.
- Sends to **different** peers are fired in a tight loop. Serialize them: wait
  for the end of each send (`bulkFinished`, or on Android the last sender-side
  `fileCompleted` / `TRANSFER_FINISHED` for a send to an already-connected
  peer) before the next one.
- The transfer went over Bluetooth (no Wi-Fi channel with that peer): 256 KiB
  take 7–20 s. Check `peerInfo(...).links` / `maxFileBytes`.

## Every send to the same peer takes 13–16 s (or more) to start (Android `NEARBY`)
- The link is dropped after each transfer, so every send pays a new connection
  plus the Wi-Fi Direct upgrade (13–16 s when one phone is on 4G / another
  network). Keep it: `setAutoDisconnectAfterTransfer(false)` (Flutter:
  `build(autoDisconnectAfterTransfer: false)`), connect once, send over the open
  link or batch files in one `sendFiles`, disconnect when the session ends. Do
  not add `disconnect` calls after each transfer.
- **Mobile hotspot on** (either phone): Nearby reports `MEDIUM_ERROR`
  `WIFI_HOTSPOT_ENABLED` and falls back to a slower medium (about 38 s to
  start observed). OS limitation, not fixable by the SDK or the app: ask the
  user to turn tethering off.
- Android: the AAR was shrunk or re-processed. Integrate it as is.

## Build errors
| Error | Fix |
|---|---|
| Android: *"Dependency 'fr.hopcast:sdk-hopcast-android:…' requires core library desugaring to be enabled"* | Mandatory whatever the minSdk: set `isCoreLibraryDesugaringEnabled = true` and add `coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:…")` (see the platform guide). Flutter: in `android/app/build.gradle(.kts)`. |
| Android: *"N files found with path 'META-INF/INDEX.LIST'"* (or `io.netty.versions.properties`, `DEPENDENCIES`, `LICENSE`, `NOTICE`…) | Duplicates from the MQTT client's netty jars. Add the packaging `excludes` / `pickFirsts` block from the platform guide. |
| Android release / R8: *"Missing class org.conscrypt…"* (or `org.bouncycastle.jsse…`, `org.openjsse…`) | Covered by the SDK's consumer rules since 0.5.2: upgrade (Flutter: plugin 0.4.1). Do not add keep rules or shrink the AAR. |
| Android online: `onCloudReady` never fires, MQTT/WebSocket connection errors | SDK 0.5.1 (Flutter 0.4.0) missed `io.netty:netty-codec-http`. Upgrade to 0.5.2 (Flutter 0.4.1), where it is transitive, and remove any manual netty dependency. Only if stuck on 0.5.1: `implementation("io.netty:netty-codec-http:4.1.99.Final")`. |
| Android native: cannot resolve `fr.hopcast:sdk-hopcast-android` | Declare `maven("https://raw.githubusercontent.com/Hopcast/hopcast-sdk-android/main/maven")` where the project resolves dependencies: `dependencyResolutionManagement` in `settings.gradle(.kts)`, or `allprojects` in legacy projects. Declaring it only in `app/build.gradle` fails under `FAIL_ON_PROJECT_REPOS`. |
| Flutter Android: cannot resolve `fr.hopcast:sdk-hopcast-android` | Plugin 0.6.0 resolves the AAR from `https://raw.githubusercontent.com/Hopcast/hopcast-sdk-android/main/maven`, injected into every project. Under `RepositoriesMode.FAIL_ON_PROJECT_REPOS`, declare that URL in `dependencyResolutionManagement`; behind a restricted network, allow it. Version `0.6.0` not found: not published yet (`distribution.md`). |
| iOS: SwiftPM cannot resolve `0.6.0`, or reports a checksum mismatch for `HopcastKit.xcframework.zip` | Version not found: 0.6.0 is not published yet (`distribution.md`). Checksum mismatch: do not edit anything; clear the SwiftPM caches (`~/Library/Caches/org.swift.swiftpm`, DerivedData) and retry, then contact Hopcast. |
| Swift 6 language mode: errors on SDK listener conformances or on a `switch` over an SDK enum | Declare the conformances `@preconcurrency`; add `@unknown default` (the xcframework's enums are non-frozen). |
| Flutter: deprecation warnings on `sendFiles` / `reason` | 0.6.0 deprecations: use `trySendFiles` and `errorReason`. |
| Android online / hybrid: unresolved `FirebaseMessagingService` / `RemoteMessage`, `ClassNotFoundException` on `HopcastFirebaseMessagingService`, or no push wake-ups | The SDK declares `firebase-messaging` as `compileOnly`. Add `com.google.firebase:firebase-messaging` (Flutter: `firebase_messaging`) plus the `google-services` setup. Offline-only apps do not need it. |
| iOS: *"requires a higher minimum iOS deployment version"*, or Xcode refuses a deployment target below 15.0 | Set the deployment target to 15.0: `platform :ios, '15.0'` in the Podfile (Flutter) and `IPHONEOS_DEPLOYMENT_TARGET = 15.0` on the Runner / app target, then `pod install`. |

## `provision` fails
- Flutter: `HopcastIdentityException`. `error == transport`: offline, retry
  later. `error == server` with `statusCode` 401/403: the key was rejected.
  `error == notBuilt`: `provision` was called before `build`.
- Android: `HopcastIdentityException.Server(statusCode)`, `.InvalidResponse`, an
  `IOException` (offline), or `IllegalStateException` (called before `build()`;
  use `provision(context, …)` to enroll earlier).
- iOS: `HopcastIdentityError.server(statusCode:)`, `.invalidResponse`, or a
  `URLSession` error.
- Keep the app usable and retry on the next launch or when connectivity
  returns.
- Key rejected repeatedly: check the `sdkKey` with Hopcast (see
  `distribution.md`).

## The user changed but the device is still enrolled for the old one
`provision` is idempotent and ignores its arguments while an identity exists.
Call `clearIdentity()` first, then `provision(...)` with the new user.

## Online transfers fail on the first launch only (Flutter, iOS)
In online / hybrid mode, peers are addressed by the provisioned device id, and
iOS fixes the advertised name at `build()`. If the SDK was built before the
first `provision`, it advertises a per-install id instead. Call `release()` then
`build()` once right after the first successful `provision` (the reference
service does it).
