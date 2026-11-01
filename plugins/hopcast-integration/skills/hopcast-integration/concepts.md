# Hopcast — core concepts (all platforms)

Hopcast lets nearby phones exchange files **device to device (D2D)**, the way
AirDrop does. Since 0.6.0, Bluetooth LE carries discovery, messages and small
files (also between an iPhone and an Android phone) and peer-to-peer Wi-Fi
carries large files between phones of the same platform (`transports.md`). The
proprietary core ships as **hardened binaries**: the host app only
sees a thin, typed API.

## The three modes

| Mode | Who decides what is sent | Network needs | Platforms |
|---|---|---|---|
| **Offline** | The **app/user**: discover, pick peers, send, accept. | Online only for the one-time enrollment. Reports are uploaded later. | Flutter, iOS, Android |
| **Online** | The **Hopcast backend**: it tells devices what to fetch from which neighbour, and the SDK executes. | Persistent control connection to the Hopcast backend. Data still flows D2D. | Flutter, iOS, Android |
| **Hybrid** | Both. The app turns either subsystem on or off at runtime (e.g. a user toggle). | As online, when online is enabled. | Flutter, iOS, Android |

The mode is fixed when the SDK is built: through the Builder (`setMode`) on
native, or the `mode:` argument of `build()` in Flutter. In every mode, **file data never goes
through a server**: online mode adds a control plane, not a second data path.

## Concepts shared by every mode

### Provisioned identity (mandatory)
- `provision(sdkKey, userId)` enrolls the device once against the Hopcast
  backend. It needs connectivity, so call it typically **right after the app's
  login**.
- `sdkKey` (`pk_live_…`) is issued by Hopcast to the partner. `userId` is the
  **partner's own** user identifier.
- The identity is stored in the platform secure store (Keychain or Keystore). It
  survives restarts and stays valid **offline indefinitely**.
- **The SDK is inert until it is provisioned.** Every D2D call silently does
  nothing. This is the #1 cause of "nothing happens". Guard the call with
  `isProvisioned()`.
- `provision` is idempotent: while an identity is stored it succeeds at once and
  ignores its arguments. To switch user or rotate the key, call
  `clearIdentity()` and then `provision(...)` again (all platforms).
- The backend URL belongs to the SDK. **The app never configures it.**

### Exchange reporting (automatic)
Every transfer is recorded on the device and uploaded once connectivity is
available. Nothing to integrate.

### `serviceId`: discovery namespace
Only devices built with the **same** `serviceId` see each other. On iOS it must
match `NSBonjourServices` in `Info.plist` (`_<serviceId>._tcp`,
`_<serviceId>._udp`), otherwise discovery is blocked silently.

### `deviceId` / display name
The name peers see. Generate it **once and persist it**. Do not regenerate it on
every launch.

### `endpointId`: volatile
A peer's transport id is valid only for the current discovery session.
**Never persist it.** Resolve it from the latest neighbour snapshot right
before sending.

### Manual acceptance
Every incoming offline transfer arrives as an **invitation**. Nothing is received
until the app accepts it. Build the trust policy (allow list, block list, ask
the user) on top of that.

### Transport facts
- **iPhone ↔ Android works over Bluetooth LE only**, when both phones run a
  Bluetooth transport (iOS `.networkAndBluetooth`, the default with the
  Bluetooth usage key; Android `BLE_WIFI_DIRECT`, opt in: the Android default
  stays `NEARBY`, which never sees iPhones). Across platforms, files are capped
  at **256 KiB per send** by default and larger ones are **refused**
  (`tooLargeForBluetooth`): the app compresses or gives up.
- **The SDK proposes, the app decides**: it reports capabilities
  (`peerInfo`, `maxFileBytes`) and typed outcomes; compression, waiting for
  Wi-Fi, cancelling stale copies are app policy.
- **Wi-Fi must be on** for speed. Over Bluetooth, 256 KiB take 7–20 s.
- iOS 0.6.0 no longer uses MultipeerConnectivity by default, so it does not see
  0.4.1 iPhones unless the transport is pinned to `.both` / `.multipeer`.
- **Background**: Bluetooth transports keep working in the background (iOS:
  `UIBackgroundModes` + build in `didFinishLaunching`, relaunched by
  CoreBluetooth after a system termination, not after a user force-quit;
  Android: a `connectedDevice` foreground service). Wi-Fi-only transports run
  in the foreground. Matrix: `transports.md`.
- **Security**: the Bluetooth link is not encrypted and Wi-Fi Direct / Aware has
  no TLS (protocol v1). Encrypt private content end to end in the app.
- Android `NEARBY`: **one D2D link at a time** per device. Serialize large or
  many-recipient sends. For repeated sends to the **same** peer, keep the link
  open instead of reconnecting each time (a new connection costs 13–16 s of
  Wi-Fi upgrade across networks); see the platform guides. Bluetooth
  transports hold up to 8 Bluetooth links.
- Android: a phone with its **mobile hotspot** on cannot use Wi-Fi Direct;
  transfers fall back to a much slower path. Ask users to turn it off.
- Testing needs **two real devices**. Simulators and emulators build and link,
  but cannot discover peers.
