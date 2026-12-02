# Offline mode — user-driven D2D sharing

The app drives everything: discover peers, pick some, send, accept incoming
transfers. Apart from the one-time `provision` and the automatic deferred
reports, nothing touches the network.

## Integration sequence (same on every platform)

```
requestPermissions ─▶ build(deviceId, serviceId) ─▶ isProvisioned? ──no──▶ provision(sdkKey, userId)
                                                          │yes                     │
                                                          ▼                        ▼
                                  attach neighbour + transfer listeners  ◀─────────┘
                                                          ▼
                                                   startSharing
                                                          ▼
                     send: resolve endpointIds fresh ─▶ trySendFiles ─▶ (SDK links the peer) ─▶ progress … finished/failed
                     receive: invitation ─▶ accept/reject ─▶ progress … fileCompleted(localPath)
                                                          ▼
                                          teardown: cancel listeners ─▶ stopSharing ─▶ release
```

Rules the integration must respect:
1. Attach the listeners **before** `startSharing`. Transfer events are not
   buffered.
2. Resolve `endpointId`s from the **latest** neighbour snapshot right before
   each send. Never store them.
3. Answer **every** invitation, with either accept or reject. An invitation left
   unanswered blocks the sender.
4. Move received files out of the SDK inbox: it is a cache.
   - iOS: `<Application Support>/hopcast_inbox/…`
   - Android: `filesDir/hopcast_inbox/…`
5. For large or many-recipient sends, send to one peer, wait for the end of
   that send (`trySendFiles`: the recipient's terminal state `finished` /
   `cancelled` / `failed`, Flutter `stateChanged`; legacy `sendFiles`:
   `bulkFinished`), then send to the next.
6. Before a large send, check Wi-Fi (`isWifiEnabled()` on Android) and ask the
   user to turn it on if it is off. On Android, a phone with its **mobile
   hotspot** on cannot use Wi-Fi Direct: ask the user to turn it off.
7. **Links are automatic.** Neighbours are linked over Bluetooth and kept;
   large files switch to Wi-Fi by themselves. Do not disconnect after each
   transfer. A large send to a same-platform peer reachable only over
   Bluetooth **waits for Wi-Fi**: show "waiting" on
   `onOutgoingPendingPayload` / `outgoingPendingPayloads`.
8. **Send straight to a discovered neighbour: no invite first (0.7.2).**
   `trySendFiles` / `sendFiles` connect on their own to a recipient that is
   discovered but not linked yet: the send is accepted (`started` /
   `Started`) and the transfer begins once linked. The wait is capped at
   **25 s**; after that the recipient fails with `transferFailed`
   `connectionTimeout` (iOS) / `CONNECTION_TIMEOUT` (Android): show "could not
   reach" and offer a retry. `noConnectedRecipient` /
   `NO_CONNECTED_RECIPIENT` now only means that no id is connected or known.
   A mixed send (some recipients connected, some not) waits for the
   not-yet-linked ones (up to 25 s) before starting for everyone.
   `inviteNeighbors` stays available, only to pre-connect. On iOS a lost
   (out-of-range) peer is refused immediately; on Android a lost but
   remembered peer waits the 25 s, then fails. Sender-side change: a
   0.6.x / 0.7.0 sender keeps the old behaviour (invite and wait for
   `established` first).
9. **Send with `trySendFiles` (0.6.0) and handle every refusal.** A refusal
   creates nothing and emits no event. `tooLargeForBluetooth` (typically
   iPhone ↔ Android, above 256 KiB) is an app decision: compress under
   `peerInfo(...).maxFileBytes`, send a thumbnail, or tell the user
   (`transports.md`). It can also arrive **after** the start as
   `transferFailed(tooLargeForBluetooth)`: handle both. Show peer names as
   `alias ?? displayName` (Flutter `peer.label`).
10. A recipient that rejects ends in `failed` + `invitationRejected` (not
   `cancelled`); `cancelled` now only means `cancelTransfer` was called.

---

## Flutter

Use `examples/flutter/hopcast_service.dart`. It is a complete, analyzer-clean
service class that implements every rule above. Typical wiring in the app:

```dart
import 'package:flutter/material.dart';
import 'package:hopcast_flutter/hopcast_flutter.dart';
import 'services/hopcast_service.dart';

class ShareScreen extends StatefulWidget {
  const ShareScreen({super.key, required this.userId, required this.deviceName});
  final String userId;
  final String deviceName; // persisted, stable
  @override
  State<ShareScreen> createState() => _ShareScreenState();
}

class _ShareScreenState extends State<ShareScreen> {
  late final HopcastService _hopcast = HopcastService(deviceName: widget.deviceName);
  HopcastStartResult? _status;

  @override
  void initState() {
    super.initState();
    _hopcast.receivedFiles.listen((path) {
      // move/copy `path` into app storage, refresh UI…
    });
    _hopcast.start(userId: widget.userId).then((r) {
      if (mounted) setState(() => _status = r);
    });
  }

  @override
  void dispose() {
    _hopcast.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    switch (_status) {
      case null:
        return const Center(child: CircularProgressIndicator());
      case HopcastStartResult.permissionDenied:
        return const Center(child: Text('Nearby permissions are required.'));
      case HopcastStartResult.notProvisioned:
        return const Center(child: Text('Connect to the internet once to enable sharing.'));
      case HopcastStartResult.ready:
        return StreamBuilder<List<HopcastNeighbor>>(
          stream: _hopcast.neighbors,
          initialData: _hopcast.currentNeighbors,
          builder: (context, snap) {
            final peers = snap.data ?? const [];
            if (peers.isEmpty) return const Center(child: Text('Looking for nearby devices…'));
            return ListView(
              children: [
                for (final p in peers)
                  ListTile(
                    title: Text(p.displayName),
                    onTap: () => _hopcast.send(
                      peerNames: [p.displayName],
                      filePaths: const ['/path/to/file'], // from a file picker
                    ),
                  ),
              ],
            );
          },
        );
    }
  }
}
```

Progress UI: listen to `_hopcast.events` and use `e.progressFraction`. On
`bulkFinished`, `e.outcomes` gives the result for each recipient.

Platform setup: `platforms/flutter.md`.

---

## iOS (native)

Use `examples/ios/HopcastManager.swift` with `mode: .offlineOnly`.

**Send directly (0.7.2).** Call `trySendFiles` with an `endpointId` from the
latest `onNeighborsChanged` snapshot. The SDK connects to the peer itself (the
peer gets `onIncomingConnectionRequest` unless it auto-accepts connections),
returns `.started(transferId)` and sends once linked:

```swift
switch HopcastSDK.trySendFiles(endpointIds: [peer.endpointId], files: [fileURL]) {
case .started(let id):  track(id)          // not linked within 25 s → transferFailed(.connectionTimeout)
case .refused(let why): show(why)          // notReady, sourceUnreadable, tooLargeForBluetooth,
                                           // noConnectedRecipient (peer no longer known / out of range)
@unknown default:       break
}
```

`trySendFiles` returns a typed `.refused(reason)` when no recipient is
connected or known, the file cannot be read, the device is not ready, or the
files exceed the Bluetooth cap of an already-connected peer with no possible
Wi-Fi (`platforms/ios.md`). `inviteNeighbors(endpointIds:)` is optional: use it
to open a link ahead of time (for example before `sendBytes`, which only
reaches connected neighbours). The example's `send(_:to:)` does exactly this.

Builder for offline-only:

```swift
HopcastSDK.builder(deviceId: displayName, cacheDirectory: cacheDir)
    .setMode(.offlineOnly)
    .setServiceId("acmeshare")             // == NSBonjourServices
    .setAutoAcceptConnections(false)       // AirDrop-style: the receiver confirms
    .setAutoAcceptTransfers(false)         // invitations go through onTransferInvitation
    .build()                               // then check HopcastSDK.integrationError (or buildOrThrow())
// then: listeners → HopcastSDK.enableOfflineMode()  (or startSharing(listener:))
```

Receiving side:
1. `onIncomingConnectionRequest`: call `acceptInvitation(endpointId:)` or
   `rejectInvitation(endpointId:)`.
2. `onTransferInvitation`: call `acceptTransfer(transferId:)` or
   `rejectTransfer(transferId:)`.
3. `onTransferEvent(.fileCompleted(…, localPath:, …))`: the file has arrived.

Platform setup: `platforms/ios.md`.

---

## Android (native)

Use `examples/android/HopcastManager.kt` with `Mode.OFFLINE_ONLY`.

Same as iOS: call `HopcastSDK.trySendFiles(listOf(endpointId), files)` with a
discovered `endpointId`, no invite first (0.7.2). The SDK links the peer, the
send returns `Started`, and a peer not linked within 25 s fails with
`TransferFailed(CONNECTION_TIMEOUT)`. `NO_CONNECTED_RECIPIENT` only when none
of the ids is connected or known (`platforms/android.md`).
`inviteNeighbors(listOf(endpointId))` is optional (pre-connect).

Builder for offline-only:

```kotlin
HopcastSDK.Builder(displayName, applicationContext, lifecycleOwner, File(filesDir, "hopcast"))
    .setMode(Mode.OFFLINE_ONLY)
    .setServiceId("acmeshare")
    .setAutoAcceptConnections(false)
    .setIncomingTransferPolicy(IncomingTransferPolicy.MANUAL)
    .buildOrThrow()                          // requirements checked (HopcastIntegrationException)
// then: provision (if needed) → listeners → HopcastSDK.enableOfflineMode()
```

Android-only helpers:
- `IncomingTransferPolicy.AUTO_ACCEPT_TRUSTED` together with
  `setTrustStore(SharedPrefsTrustStore(context))` auto-accepts trusted senders.
- `HopcastSDK.connectedPeers`, `activeTransfers` and
  `isTransferInProgress(endpointId)` (0.5.2+) tell what is connected and
  running.
- `HopcastSDK.getMissingPermissions()` before `startSharing()`.

Platform setup: `platforms/android.md`.
