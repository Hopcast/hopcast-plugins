# Troubleshooting

Check the items in order. Most "nothing happens" reports come from the first
three.

**First check: the SDK versions.** Target iOS `HopcastKit` **0.7.2**, Android
`fr.hopcast:sdk-hopcast-android` **0.7.2**, Flutter `hopcast_flutter`
**0.7.2** (`ref: 0.7.2`), see `distribution.md`. A send refused with
`noConnectedRecipient` to a peer that is in the neighbour list usually means
the **sender** is still on 0.6.x / 0.7.0: upgrade it (`migration-0.7.2.md`). Several field bugs below exist only in
Android 0.5.1 / plugin 0.4.0: the fix is the upgrade, not app-side rules or
extra dependencies. Then check **`integrationError`** (Flutter
`integrationError()`): with a missing requirement the engine never starts.

**Release builds have no SDK logs** (0.6.0+). To diagnose on test devices, ask
Hopcast for the diagnostic build; never ship it.

## Nothing happens / no device discovered
0a. **Key revoked (kill switch: iOS 0.6.1+, Android 0.7.2, Flutter 0.7.2).**
   `HopcastSDK.isDisabled` (Flutter `isDisabled()`) is `true`: every call is a
   silent no-op, `provision` fails with `HopcastIdentityError.sdkDisabled`
   (Android `HopcastIdentityException.SdkDisabled`). See the section below.
0. **Integration requirement missing.** `HopcastSDK.integrationError` (Flutter
   `integrationError()`) is set: the engine did not start. Its `missing` list
   names each item (iOS Info.plist keys / background modes / Bonjour service;
   Android `MinApiLevel`, a removed manifest permission, no `connectedDevice`
   service). Fix and relaunch. Use `buildOrThrow()` in development.
1. **Not provisioned.** The SDK is inert until `provision` has succeeded once.
   Check `isProvisioned()`. The native logs show a warning on every ignored call.
2. **`serviceId` mismatch.** Both devices must use the same value. On iOS,
   `NSBonjourServices` must contain `_<serviceId>._tcp` exactly.
3. **A leftover transport option.** `setOfflineTransport` / `offlineTransport:`
   (e.g. `NEARBY`, `.network`, `.both`) on some phones only: they no longer see
   the automatic-mode phones (nor iPhone ↔ Android). Remove it everywhere,
   except during a documented mixed-version rollout.
4. **A 0.6.0 phone and a 0.4.1 iPhone / 0.5.2 Android phone.** They never see
   each other: see the rollout escape hatch in `migration-0.6.0.md`.
5. **`startSharing()` not called**, or the app is in the background without
   background support (Android without a running `connectedDevice` foreground
   service; Flutter Android without `keepSharingInBackground: true`). See the
   matrix in `transports.md`.
6. **Android permissions denied.** Check `getMissingPermissions()` (Flutter
   `missingPermissions()` / `requestPermissions()`). If the user chose "Don't ask again", send them to
   the app settings. On some OEM builds, location must be turned on system-wide.
7. **iOS Local Network or Bluetooth denied.** Settings → the app → Local
   Network / Bluetooth.
8. **Radios off.** Bluetooth must be on (both devices) and Wi-Fi should be on.
9. **Simulator or emulator.** Use real devices.
10. Wait a few seconds, or call `startSharing()` again: it is safe and refreshes
    discovery. In the background, iOS discovery is slower (overflow area).

## `isDisabled` is true, or everything stopped after working (key revoked)
Applies to iOS 0.6.1+ and Android 0.7.2 (same contract; Android names in
parentheses below).
The partner revoked the SDK key (`pk_live_…`) in the console. This is
intentional, not a bug, and there is no workaround.
- `HopcastSDK.isDisabled` is `true`, `isProvisioned` is `false`,
  `provision` with the **same** key fails locally with
  `HopcastIdentityError.sdkDisabled` (`HopcastIdentityException.SdkDisabled`)
  with no network request, `trySendFiles` is `.refused(.notReady)`
  (`Refused(NOT_READY)`), `sendFiles` / `declareNeed` return `nil` (`null`),
  Watch Together calls throw `WatchTogetherError.sdkDisabled` (`SdkDisabled`)
  and a running session ends with `.ended(.sdkDisabled)` (`Ended(SdkDisabled)`).
- The `SdkDisabledListener` is notified **once**; a process that starts
  already disabled is not notified again (read `isDisabled`). Register the
  listener **before** `build()`.
- Fix: the partner creates a new key in https://console.hopcast.io, ships an
  app update embedding it, and the app calls `provision` at launch with that
  key. Ask Hopcast (contact@hopcast.io) if the revocation was unexpected.
- A device that never reaches the network keeps working offline until it does
  (detection takes about 24 hours after the revocation, not instant).
- Other 403 refusals (suspended workspace, one revoked device) are not the
  kill switch and just retry.
- Android 0.6.0 has no kill switch: upgrade to 0.7.2. Flutter (0.7.2): listen
  to `HopcastFlutter.instance.sdkDisabled` (a `Stream<HopcastSdkDisabledReason>`,
  emits once), read `await isDisabled()` at launch (nothing is emitted when the
  app starts already disabled), and expect `provision` to throw
  `HopcastIdentityException` with `error == HopcastIdentityError.sdkDisabled`
  (`platforms/flutter.md`).

## Watch Together does not start or not in sync (iOS 0.7.x, Android 0.7.2)
Swift names below; Android uses the same names in Kotlin style
(`WatchTogetherError.NotEnabled`, `WatchTogetherState.HostLost`,
`Ended(Failed(SourceUnreachable))`…).
- `WatchTogetherError.notEnabled`: `setWatchTogetherEnabled(true)` is missing
  from the `build()` of **every** launch, the SDK was not built, was released,
  or `integrationError` is set. `notProvisioned`: `provision` not done.
  `sdkDisabled`: key revoked (section above). `WatchTogether.isAvailable`
  reflects all three.
- No invitation appears: both devices need the same `serviceId`, Watch
  Together enabled, the D2D engine running (`startSharing()`) and, on the
  guest, `setInvitationListener` set (and held weakly: keep the object
  alive). Bluetooth and Wi-Fi on; two real devices.
- `ConnectionListener.onIncomingConnectionRequest` is never called for them:
  expected, the SDK connects to Watch Together devices by itself while hosting,
  listening or in a session.
- `alreadyInSession`: one session per device; `leave()` or `end()` first.
- `.ended(.failed(.sourceUnreachable))` / `.rangeNotSupported` (HTTP origin
  does not answer or does not honour `Range` with `206`), `fileNotFound` /
  `emptyFile` (local file), `metadataTooLarge` (above
  `WatchTogether.maxMetadataBytes`), `sizeMismatch` / `wrongRole` for a
  guest's own server source (same `sourceGroupId`, same file).
- `.needsServerOrSamePlatformPeer`: this device cannot receive the media (no
  same-platform device over a fast link, no server source). Playback control
  still works. Move closer, or provide `serverSource`. Mixed iPhone + Android
  groups need a server both platforms can reach.
- The player does not follow: the playback URL must be opened **before**
  `attach(player:)`; keep the adapter strongly; `setRate` must not change
  play/pause; controls must go through the session; expose `isBuffering`.
  The playback URL is loopback HTTP: add `NSAllowsLocalNetworking` if the
  player refuses it.
- Session `.hostLost` or frozen after the app was in the background: call
  `resumeAfterForeground()` on `didBecomeActive`. It is a foreground feature.
- Android: Watch Together needs 0.7.2, `setWatchTogetherEnabled(true)`, the
  automatic Bluetooth LE + Wi-Fi mode (never `NEARBY`: `NotEnabled`), Wi-Fi on
  and no mobile hotspot for media between Android phones, and cleartext
  allowed to `127.0.0.1` (a strict network security config blocks the
  playback URL). Call `resumeAfterForeground()` from `Activity.onStart()`.
  With Media3, use `Media3PlayerClock` from `sdk-hopcast-android-media3`.
- Mixed iPhone + Android: media never moves between the two platforms. A local
  file hosted on an iPhone cannot reach Android guests (and the reverse): host
  a server stream.
- Flutter app: no Watch Together API (`platforms/flutter.md`).
- Details and limits: `watch-together.md`.

## The receiver never gets the file
- The invitation was never accepted. Is the transfer-event listener attached
  **before** `startSharing()`? Events are not buffered.
- Read the per-recipient outcome: `stateChanged(failed)` + `transferFailed`
  `errorReason` (legacy `sendFiles`: `bulkFinished` outcomes).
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
- `noConnectedRecipient` (`NO_CONNECTED_RECIPIENT`): since 0.7.2 it means
  that **none** of the ids is connected or known (discovered). Resolve
  `endpointIds` fresh from the latest neighbour snapshot; the peer may have
  left (on iOS a lost, out-of-range peer is refused at once). There is no need
  to invite or wait for a link first. On a 0.6.x / 0.7.0 sender it also meant
  "discovered but not linked yet": upgrade the sender to 0.7.2.
- `tooLargeForBluetooth`: the call's total size exceeds the Bluetooth cap
  (256 KiB by default, `peerInfo(...).maxFileBytes`) and no Wi-Fi is possible
  with that peer (`canUpgradeToWifi == false`: iPhone ↔ Android, Wi-Fi off,
  Android API < 29). Expected behaviour, not a bug: the app compresses under
  the cap, sends a thumbnail, sends fewer files per call, or tells the user. If
  the app encrypts and pads, the padded ciphertext counts. There is no
  iPhone ↔ Android Wi-Fi.
- The legacy `sendFiles` does not return `null` for this: it returns an id,
  then `failed` + `transferFailed(tooLargeForBluetooth)`.

## A started send fails with `connectionTimeout` (0.7.2)
The recipient was discovered but no link came up within 25 s (or, on Android,
the peer refused the connection, or a lost but remembered peer never came
back). Show "could not reach <peer>" and offer a retry; check that the peer is
still in range, its app running, Bluetooth on, and that it answers
`onIncomingConnectionRequest` (or auto-accepts connections). In a mixed send,
connected recipients wait for this deadline too: send to them in a separate
call if that matters. `connectionTimeout` still also means "a `pending` never
got its Wi-Fi channel" (section below).

## Large file failed with `tooLargeForBluetooth` when the recipient accepted late (Android, fixed in 0.7.2)
On the Bluetooth LE transports (Android sender, any recipient needing Wi-Fi),
a recipient that took more than 30 s to accept made the send fail: the Wi-Fi
channel was torn down as idle while the invitation was pending, and the sender
got a misleading `TOO_LARGE_FOR_BLUETOOTH` (the recipient `PAYLOAD_FAILURE`
about 10 s later). Present since 0.6.0. Fix: upgrade to 0.7.2 (no API change).
Both sides keep the fast link while the decision is pending (up to 5 min;
released on accept, reject, cancel or failure); if it is gone at acceptance the
sender re-upgrades to Wi-Fi and fails only if that does not succeed within 45 s
(`CONNECTION_TIMEOUT`). On 0.6.x, ask the recipient to accept quickly. If it
still fails on 0.7.2, the recipient's Wi-Fi is off or unusable (next section).

## A started send fails with `tooLargeForBluetooth`
Discovered after the start: the recipient's Wi-Fi is off, Wi-Fi was lost before
the file left, the recipient was not linked yet at the call (0.7.2: its cap is
known only once linked), or (online / hybrid) the server instructed an iPhone ↔ Android
transfer above the Bluetooth cap. Same app decision as the refusal.

## A rejected send shows `failed`, not `cancelled` (0.6.0)
Expected: a rejected invitation now ends in `failed` + `invitationRejected`,
and a recipient that leaves in `failed` + `peerDisconnected`. `cancelled`
only follows `cancelTransfer`. Update the UI mapping.

## Large file to a Bluetooth-only peer stays `invited`, then `connectionTimeout`
Same platform, peer reachable only over Bluetooth: the SDK woke it with a
`pending` and waits up to 10 min for the Wi-Fi channel. iOS receiver in the
background: fetched in a ~25 s window or when it returns to the foreground;
Android receiver: Wi-Fi must be on (else `tooLargeForBluetooth`). Use
`pendingPayloads` / `onPendingPayload` to notify the receiving user, and
`outgoingPendingPayloads` / `onOutgoingPendingPayload` to show "waiting for
Wi-Fi" on the sender.

## iOS: nothing received after the app was killed or in the background
- `UIBackgroundModes` `bluetooth-central` + `bluetooth-peripheral` missing.
- The SDK is not built (with its listeners) in `didFinishLaunching` on every
  launch, so the event that relaunched the app was lost. Flutter: the plugin's
  early native build handles it unless `HopcastEarlyBuild = NO`, or
  `release()` was called (it forgets the configuration).
- The user force-quit the app: iOS does not relaunch it until it is opened.

## Android: background stops after a while, or `startForeground` crashes
- No `connectedDevice` foreground service, or it was started from the
  background / before the Bluetooth permissions (Android 14+ refuses both).
- The task was swiped away: `HopcastService` stops itself.
- Play Console rejects the release: declare the `connectedDevice` foreground
  service type (targetSdk 34+). Never remove the permission with
  `tools:node="remove"`: the SDK then reports an integration error.

## Transfers are extremely slow
- Wi-Fi is off on one side, so the transfer fell back to Bluetooth.
- Android 13+: `NEARBY_WIFI_DEVICES` was not granted, so the transfer cannot
  switch to Wi-Fi.
- Sends to **different** peers are fired in a tight loop. Serialize them: wait
  for each recipient's terminal state before the next one.
- The transfer went over Bluetooth (no Wi-Fi channel with that peer): 256 KiB
  take 7–20 s. Check `peerInfo(...).links` / `maxFileBytes`.

## Large files never switch to Wi-Fi (Android)
- **Mobile hotspot on** (either phone): Wi-Fi Direct cannot be created. OS
  limitation: ask the user to turn tethering off.
- API 26–28: Bluetooth only (`canUpgradeToWifi == false`).
- Android: the AAR was shrunk or re-processed. Integrate it as is.

## Build errors
| Error | Fix |
|---|---|
| Android: *"Dependency 'fr.hopcast:sdk-hopcast-android:…' requires core library desugaring to be enabled"* | Mandatory whatever the minSdk: set `isCoreLibraryDesugaringEnabled = true` and add `coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:…")` (see the platform guide). Flutter: in `android/app/build.gradle(.kts)`. |
| Android: *"N files found with path 'META-INF/INDEX.LIST'"* (or `io.netty.versions.properties`, `DEPENDENCIES`, `LICENSE`, `NOTICE`…) | Duplicates from the MQTT client's netty jars. Add the packaging `excludes` / `pickFirsts` block from the platform guide. |
| Android release / R8: *"Missing class org.conscrypt…"* (or `org.bouncycastle.jsse…`, `org.openjsse…`) | Covered by the SDK's consumer rules since 0.5.2: upgrade (Flutter: plugin 0.4.1). Do not add keep rules or shrink the AAR. |
| Android online: `onCloudReady` never fires, MQTT/WebSocket connection errors | SDK 0.5.1 (Flutter 0.4.0) missed `io.netty:netty-codec-http`. Upgrade to 0.5.2 (Flutter 0.4.1), where it is transitive, and remove any manual netty dependency. Only if stuck on 0.5.1: `implementation("io.netty:netty-codec-http:4.1.99.Final")`. |
| Android native: cannot resolve `fr.hopcast:sdk-hopcast-android` | Declare `maven("https://raw.githubusercontent.com/Hopcast/hopcast-sdk-android/main/maven")` where the project resolves dependencies: `dependencyResolutionManagement` in `settings.gradle(.kts)`, or `allprojects` in legacy projects. Declaring it only in `app/build.gradle` fails under `FAIL_ON_PROJECT_REPOS`. |
| Flutter Android: cannot resolve `fr.hopcast:sdk-hopcast-android` | Plugin 0.7.2 resolves the AAR from `https://raw.githubusercontent.com/Hopcast/hopcast-sdk-android/main/maven`, injected into every project. Under `RepositoriesMode.FAIL_ON_PROJECT_REPOS`, declare that URL in `dependencyResolutionManagement`; behind a restricted network, allow it. Version `0.7.2` not found: check the spelling and that the build is not pinned to an older plugin version. |
| iOS: SwiftPM cannot resolve `0.7.2`, or reports a checksum mismatch for `HopcastKit.xcframework.zip` | Version not found: check the URL `https://github.com/Hopcast/hopcast-sdk-ios` and the version rule (`exact: "0.7.2"`). Checksum mismatch: do not edit anything; clear the SwiftPM caches (`~/Library/Caches/org.swift.swiftpm`, DerivedData) and retry, then contact Hopcast. |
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
  `distribution.md`). iOS: if `HopcastSDK.isDisabled` is `true`, the key was
  revoked (`.sdkDisabled`, see "key revoked" above): use the new key.

## The user changed but the device is still enrolled for the old one
`provision` is idempotent and ignores its arguments while an identity exists.
Call `clearIdentity()` first, then `provision(...)` with the new user.

## Online transfers fail on the first launch only (Flutter, iOS)
In online / hybrid mode, peers are addressed by the provisioned device id, and
iOS fixes the advertised name at `build()`. If the SDK was built before the
first `provision`, it advertises a per-install id instead. Call `release()` then
`build()` once right after the first successful `provision` (the reference
service does it).
