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

### Key revocation: the kill switch (iOS 0.6.1+, Android 0.7.2)
The partner can revoke an SDK key in the console. The SDK then shuts down on
every enrolled phone (radios off, transfers cancelled, credentials deleted),
every public call becomes a silent no-op and `HopcastSDK.isDisabled` is
`true`; a **new key** shipped in an app update revives it. The app registers a
`SdkDisabledListener` before `build()` and hides its sharing UI. Detection can
take up to about 24 hours. Details: `platforms/ios.md`,
`platforms/android.md`. Flutter: the native cores 0.7.2 include it; no Dart
notification API is documented here (`platforms/flutter.md`).

### Exchange reporting (automatic)
Every transfer is recorded on the device and uploaded once connectivity is
available. Nothing to integrate.

### `serviceId`: discovery namespace
Only devices built with the **same** `serviceId` see each other. On iOS it must
match `NSBonjourServices` in `Info.plist` (`_<serviceId>._tcp`); `build()`
reports a mismatch as an integration error.

### `deviceId` / display name
The name peers see. Generate it **once and persist it**. Do not regenerate it on
every launch.

### `endpointId`: volatile
A peer's transport id is valid only for the current discovery session.
**Never persist it.** Resolve it from the latest neighbour snapshot right
before sending. Since 0.7.2 a discovered id can be sent to directly: the SDK
links the peer itself (no invite first), within 25 s or the recipient fails
with `connectionTimeout`.

### Manual acceptance
Every incoming offline transfer arrives as an **invitation**. Nothing is received
until the app accepts it. Build the trust policy (allow list, block list, ask
the user) on top of that.

### Integration requirements (checked at build)
`build()` checks the app's setup (iOS: Bluetooth usage, Bluetooth background
modes, local network usage, Bonjour service; Android: device API ≥ 26, merged
permissions, `connectedDevice` foreground service). Missing → the engine does
not start and `integrationError` / `buildOrThrow` name each item. Runtime
permissions the user has not granted are a separate state (Android
`getMissingPermissions`).

### Watch Together (iOS 0.7.x, Android 0.7.2, opt-in)
Synced group playback: one device **hosts** a media (a local file, or an
HTTP(S) origin), nearby devices get an invitation, join and watch the same
media at the same position; any participant controls play, pause, seek and
rate. Nearby phones share the load, the session survives the leading device
leaving, credentials stay on the device and rights/DRM are untouched. It is
off unless `setWatchTogetherEnabled(true)`, needs the provisioned SDK, and
exists natively on iOS and Android (interoperable; not in Flutter). Media data
moves only over fast local links (a Bluetooth-only device gets playback control
but no media), and mixed iPhone + Android groups need a server reachable by
both platforms.
Details: `watch-together.md`.

### Transport facts
- **One automatic mode, nothing to choose**: Bluetooth LE for discovery,
  wake-up, messages and small files; silent switch to peer-to-peer Wi-Fi for
  large files between phones of the same platform.
- **iPhone ↔ Android works over Bluetooth LE only.** Files are capped at
  **256 KiB per send** by default and larger ones are **refused / failed**
  (`tooLargeForBluetooth`): the app compresses or gives up.
- **The SDK proposes, the app decides**: it reports capabilities
  (`peerInfo`, `maxFileBytes`, `canUpgradeToWifi`, `alias`) and typed
  outcomes; compression, "waiting for Wi-Fi" UI, cancelling stale copies are
  app policy.
- **Wi-Fi must be on** for speed. Over Bluetooth, 256 KiB take 7–20 s.
- 0.6.0 phones do not see 0.4.1 iPhones nor 0.5.2 Android phones
  (mixed rollouts: `migration-0.6.0.md`).
- **Background**: Bluetooth keeps working in the background (iOS:
  `UIBackgroundModes` + build in `didFinishLaunching`, relaunched by
  CoreBluetooth after a system termination, not after a user force-quit;
  Android: a `connectedDevice` foreground service). Matrix: `transports.md`.
- **Security**: the Bluetooth link is not encrypted and Wi-Fi Direct / Aware has
  no TLS (protocol v1). Encrypt private content end to end in the app.
- Up to 8 simultaneous Bluetooth links; Android: one Wi-Fi Direct group at a
  time. Serialize large or many-recipient sends.
- Android: a phone with its **mobile hotspot** on cannot use Wi-Fi Direct;
  large files cannot switch to Wi-Fi. Ask users to turn it off.
- Testing needs **two real devices**. Simulators and emulators build and link,
  but cannot discover peers.
