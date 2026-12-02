# Watch Together (iOS `HopcastKit` 0.7.2, Android `sdk-hopcast-android` 0.7.2)

Read this when the developer wants **synced group playback / co-viewing**:
nearby phones watching the same video or audio at the same position, with
shared play, pause, seek and rate. Behaviour and public API only; the
implementation is not documented and must not be guessed.

**Availability.** Native iOS and native Android:
- **iOS** `HopcastKit` 0.7.0+ (target **0.7.2**, which brings Watch Together
  fixes: stable leadership when some phones can only reach other guests, no
  false "host lost", convergence when two devices took the lead, synced pause /
  seek frames, lower memory and network use; no API change). Copy
  `examples/ios/WatchTogetherManager.swift`.
- **Android** `fr.hopcast:sdk-hopcast-android` **0.7.2** (first public 0.7.x),
  package `fr.hopcast.sdk.watchtogether`, same concepts in idiomatic Kotlin
  (section "Android API" below). Copy `examples/android/WatchTogetherManager.kt`.
- iPhones and Android phones can share one session (interoperable): control
  crosses platforms, media data does not (see the limits).
- **Flutter** (`hopcast_flutter` 0.7.2) has **no** Watch Together API: do not
  invent one, and do not reach the native APIs through a custom platform
  channel. Say it is not available in Flutter.

The steps below use the Swift names; the Android equivalents are listed in
"Android API".

## When to use it

- Use it for "watch together", "synced playback", "co-viewing", "everyone
  presses play at the same time", "one phone's video on several phones".
- It is a **separate feature** from file sharing and from online mode: it
  needs the same provisioned SDK and running D2D engine, but not the offline
  transfer flow.
- Not for plain file transfer (`modes/offline.md`) and not a streaming
  service: the app keeps its own player, its own content and its own rights.
  Hopcast moves the bytes the app gives it. **Rights and DRM are preserved**:
  protected content stays protected, and each device needs its own licence from
  the app's own service.

## What the developer gets

One device **hosts** a media (a local file, or an HTTP(S) origin). Nearby
devices running the same app see an **invitation** ("Alice is watching
*Movie*: Join"), **join**, open a local playback URL in the app's own player
and watch **in sync**. Any participant can play, pause, seek or change the
rate for everyone.

- **Nearby phones share the load.** For a server stream, the origin is
  downloaded about once for the whole group. For a local file, the host's copy
  is never modified or uploaded; guests receive copies from nearby devices.
  Received media is checked before it is used.
- **Resilient to the host leaving.** If the leading device leaves the session
  (`leave()`), it hands the lead over at once: the others get `masterChanged`,
  with no `hostLost` and no pause. If it locks, crashes or goes out of range,
  playback continues and another participant takes the lead within seconds.
  The original host can come back and take the lead again.
- **Anyone can stop for everyone.** `session.end()` works from any participant
  (host, lead or guest); the others learn who stopped.
- **Credentials stay on the device.** HTTP headers (an authorization token)
  go only to the origin, never to other participants, and are never logged.
  Each guest uses its own URL and credentials for the same media.
- **Your player.** AVPlayer, VLCKit or any other: the session drives it through
  a small `PlayerClock` adapter.

## Step 1 — Opt in and enable

Watch Together is **off by default**. No new `Info.plist` key is needed: the
iOS requirements of `platforms/ios.md` are enough. Android: no new manifest
entry either (the 0.6.0 requirements of `platforms/android.md` apply).

1. `Builder.setWatchTogetherEnabled(true)` on **every** launch, in the same
   `build()` as the rest (in `application(_:didFinishLaunchingWithOptions:)`).
2. The SDK must be **provisioned** (`provision`, `platforms/ios.md`).
3. Start the D2D engine: `HopcastSDK.startSharing()` (or the offline mode)
   after provisioning, as for any other exchange. Call it again after a first
   successful `provision`.

```swift
HopcastSDK.builder(deviceId: storedDisplayName(), cacheDirectory: cache)
    .setServiceId("acmeshare")
    .setWatchTogetherEnabled(true)       // opt-in, every launch
    .build()
```

It works with the default transport. With a Bluetooth-only configuration,
sessions carry playback control but no media data. Never set a transport
option for Watch Together (`setOfflineTransport` stays deprecated).

All entry points and **all callbacks run on the main thread**.

`WatchTogether.isAvailable` tells whether `host` and `join` can run now: use it
to enable the "Watch together" button. When they cannot, they throw
`WatchTogetherError`, checked in this order:

| Error | Cause |
|---|---|
| `sdkDisabled` | The SDK key was revoked (kill switch, `platforms/ios.md`). |
| `notProvisioned` | `provision` has not succeeded yet. |
| `notEnabled` | `setWatchTogetherEnabled(true)` missing, SDK not built, `integrationError` set, or the SDK released. |

## Step 2 — Host

```swift
let media = WatchTogetherMedia(title: "Holiday video",
                               duration: 5_400,            // seconds, when known
                               contentType: "video/mp4",   // nil: derived from the extension
                               metadata: Data("item-42".utf8))  // opaque, ≤ WatchTogether.maxMetadataBytes
session = try WatchTogether.host(source: .file(fileURL), media: media, listener: self)
```

- `host` returns at once; the session is `.preparing` until
  `onPlaybackURLReady`. Then open the URL in the player and attach it (step 4).
- Sources: `.file(URL)` (checked immediately: `fileNotFound`, `emptyFile`) or
  `.http(WatchTogetherHTTPSource)` (step 5).
- One session per device at a time (`alreadyInSession`). `metadata` is an
  opaque app payload (for example an item id) delivered with the invitation.
- `listener` is held weakly: keep the controller alive.
- `session.end()` stops playback for everyone (any participant can call it);
  `session.leave()` takes only this device out while the others keep watching.
  See "Leave vs stop for everyone" below.

## Step 3 — Invitations and join

```swift
try WatchTogether.setInvitationListener(banner)   // nil to stop; held weakly
// WatchTogetherInvitationListener: onInvitation(_:), onInvitationWithdrawn(_:)
// WatchTogether.invitations: EVERY nearby session known right now, in discovery order

session = try WatchTogether.join(invitation, listener: self)
```

- An invitation carries `hostName`, `title`, `duration`, `participantCount`
  (devices in the session, the leading one included; `nil` when unknown), the
  host's `metadata`, `isServerStream` and `sourceGroupId`. Use `metadata` to
  check the guest owns the same content.
- **Show every nearby invitation, not just the first.** Several sessions can
  run nearby at once. On each `onInvitation` / `onInvitationWithdrawn`, re-read
  `WatchTogether.invitations` and render them all: a single banner when there is
  one, a list when there are several ("Alice is watching *Movie* · 3 devices").
  Never auto-join `invitations.first`.
- `join` throws `invitationExpired` when the session is already gone.
- **Automatic connections.** While a device hosts, takes part in or listens for
  sessions, the SDK connects to nearby Watch Together devices by itself:
  `ConnectionListener.onIncomingConnectionRequest` is **not** called for them.
  Listen only while a screen can show the banner; call
  `setInvitationListener(nil)` and leave sessions when it goes away.
- A device on 0.6.x keeps exchanging files with 0.7.x devices, but does not
  take part in Watch Together. iOS 0.7.0 devices interoperate with 0.7.2 ones;
  the 0.7.2 fixes apply fully when the devices involved run iOS 0.7.2 or
  Android 0.7.2.

## Step 4 — Playback URL and player adapters

On `onPlaybackURLReady(_:url:)`: open `url` in the player **first**, then
`session.attach(player:)`. Keep a **strong reference** to the adapter (the
session does not own it) and call `session.detach()` before releasing the
player.

- The URL is a local address (`http://127.0.0.1:<port>/…`), valid for this
  session on this device only: never persist it. If the player refuses plain
  HTTP to the loopback address, add `NSAllowsLocalNetworking` under
  `NSAppTransportSecurity`. Playback starts while the media still arrives.
- **Route the player's own controls through the session** (`session.play()`,
  `pause()`, `seek(to:)`, `setRate(_:)`), not the player directly, so everyone
  follows.
- `PlayerClock` contract (main thread): `currentTime`, `isPlaying`,
  `isBuffering` (default `false`: tell the session when the player stalls, no
  correction is applied meanwhile), `play()`, `pause()`, `seek(to:)`,
  `setRate(_:)`. `setRate` is used for **small corrections while playing**: it
  must **not** change the play/pause state.
- **AVPlayer**: store the requested rate and apply it only while playing
  (setting `rate` starts AVPlayer); `isPlaying` is
  `timeControlStatus != .paused`, `isBuffering` is
  `.waitingToPlayAtSpecifiedRate`. Full adapter: `AVPlayerClock` in
  `examples/ios/WatchTogetherManager.swift`.
- **VLC (VLCKit / `VLCMediaPlayer`)**: VLC reports its time a few times per
  second, so feed `WatchTogetherCoarseClock` (`report(_:)` from the time
  callback, `setPlaying(_:)`, `setRate(_:)`, `didSeek(to:)` right after
  seeking) and read `currentTime` / `isStalled` from it. Some builds only seek
  once playback has started. The VLC adapter is given as a **commented
  template** in the example (VLCKit is not a Hopcast dependency).

## Step 5 — Server source (HTTP origin)

```swift
let origin = WatchTogetherHTTPSource(
    url: streamURL,                                  // must honour byte ranges (206 Partial Content)
    headers: ["Authorization": "Bearer \(token)"],   // this device only, never shared, never logged
    sourceGroupId: "media-server-7")                 // app-defined: same value = may share the download
session = try WatchTogether.host(source: .http(origin), media: media, listener: self)
```

- The origin is checked **before** the session is announced. A failure ends the
  session with `.ended(.failed(.sourceUnreachable))` or
  `.ended(.failed(.rangeNotSupported))`: handle it in `onStateChanged`.
- `sourceGroupId` is the app's own opaque id (for example a media-server id).
  Only devices announcing the same value can help download from that origin;
  `nil` keeps the origin private to the host (guests then only get the media
  from nearby devices).
- **Per-peer headers.** Each guest may use **its own** URL and credentials for
  the same media, either up front or later:

```swift
var options = WatchTogetherOptions()
options.serverSource = { info in            // main thread, once the session is known
    guard info.isServerStream, info.sourceGroupId == "media-server-7" else { return nil }
    return WatchTogetherHTTPSource(url: myURL(forItem: info.metadata),
                                   headers: ["Authorization": "Bearer \(myOwnToken)"],
                                   sourceGroupId: info.sourceGroupId)
}
session = try WatchTogether.join(invitation, options: options, listener: self)

// or later:
session.enableServerSource(source) { error in /* nil = success */ }
```

  The `sourceGroupId` must match the session's and the origin must deliver the
  **same file** (same size), otherwise `sizeMismatch` / `wrongRole`. The outcome
  is also the event `serverSourceEnabled` / `serverSourceFailed`. A device
  **without** server access still plays, fed by nearby devices.
  `participant.isServerCapable` shows who has access.

Other options (`WatchTogetherOptions`): `cacheDirectory`, `keepCacheOnEnd`
(default `false`: the received copy is deleted at the end),
`probesUnknownDevices` (default `true`).

## Step 6 — State, events and host departure

`WatchTogetherListener` (all methods optional): `onStateChanged`,
`onPlaybackURLReady`, `onSessionInfo`, `onParticipantsChanged`, `onEvent`.

| State | Meaning | App action |
|---|---|---|
| `.preparing` | Host checking the source / guest joining. | Spinner. |
| `.active` | Playing together. | |
| `.hostLost` | The leading device is unreachable. Playback **continues**. | Optionally "reconnecting…". |
| `.needsServerOrSamePlatformPeer` | This device cannot receive the media (see limits). Control still works. | "Move closer to a device that has the video", or enable a server source. |
| `.ended(reason)` | `.left` (this device left), `.endedBy(participantId:name:)` (another participant stopped playback for everyone), `.sdkDisabled`, `.failed(error)`. | `session.detach()`, leave the player screen; for `.endedBy` show "\(name) stopped playback". |

Events (`onEvent`): `participantJoined`, `participantLeft`, `hostLost`,
`hostRecovered`, `masterChanged(participantId:isLocal:)`, `stalled(seconds:)`,
`resynced`, `serverSourceEnabled`, `serverSourceFailed`, `complete` (this
device holds the whole media).

- **Leader leaves → master changed at once.** When the leading device calls
  `leave()`, the others get `masterChanged` immediately: no `hostLost`, no grace
  period, playback does not pause.
- **Leader lost → master changed.** When the leading device disappears without
  leaving (locked, crashed, out of range): `hostLost` then, within seconds,
  `masterChanged` (state back to `.active`; `session.isMaster` is `true` on the
  new leader), or `hostRecovered` if the leader came back in time. Nothing is
  required from the app beyond updating its UI.
- The original host that returns rejoins as a normal participant; call
  `session.claimMaster()` on it ("Resume control" button) to lead again.
- If any participant calls `end()`, everyone else gets
  `.ended(.endedBy(participantId:name:))` and this device `.ended(.left)`; if
  the host `leave()`s or just disappears, the others keep watching.
- Keep an `@unknown default` in every `switch` over these public enums.
- **Foreground**: call `session.resumeAfterForeground()` every time the app
  becomes active again. Watch Together is a foreground feature: do not rely on
  a session surviving a long time in the background; leave sessions the app no
  longer displays.

## Offer two actions: leave the session vs stop playback for everyone

Every player screen in a session needs **two distinct actions**, on every
device (host and guests alike):

| Action | Call | Effect |
|---|---|---|
| **Leave** ("Leave the session") | `session.leave()` | Only this device stops. The others keep watching. If this device was leading, it hands the lead over **at once**: the others get `masterChanged`, with no `hostLost` and no pause. |
| **Stop for everyone** ("Stop playback for everyone") | `session.end()` | Playback stops on every device. Any participant can do it. The others get `.ended(.endedBy(participantId:name:))`: show "\(name) stopped playback". |

- Closing the player is **not** automatically "stop for everyone": decide which
  one the close button means, and make the other one reachable (for example a
  confirmation sheet with both choices).
- Do not wait for `hostLost` after a leader's `leave()`: it does not happen.
  `hostLost` only means the leader disappeared without leaving.

## Step 7 — Counters and statistics

- `session.counters` (`WatchTogetherByteCounters`): `peerReceived`,
  `peerSent`, `serverReceived` for **this device** since the session started:
  use them for energy and data accounting.
- `session.stats` (`WatchTogetherStats`): whole-session view for a dashboard,
  refreshed regularly (poll it from a timer while the dashboard is visible):
  per participant `progress`, `bufferedAhead`, `position`, `driftMs`, `stalls`,
  `bytes`, and `flows` (who fed whom, `WatchTogetherFlow.originId` for the HTTP
  origin). `onParticipantsChanged` is not called for progress changes alone.

## Android API (`fr.hopcast.sdk.watchtogether`, 0.7.2)

Same behaviour and steps as above. Gradle (repository: `distribution.md`):

```kotlin
dependencies {
    implementation("fr.hopcast:sdk-hopcast-android:0.7.2")
    // Optional, only with Media3 / ExoPlayer: ready-made PlayerClock
    implementation("fr.hopcast:sdk-hopcast-android-media3:0.7.2")
    implementation("androidx.media3:media3-exoplayer:1.2.1")   // or the app's Media3 version
}
```

- **Opt in**: `HopcastSDK.Builder(...).setWatchTogetherEnabled(true)` on every
  `build()`, then `provision`, then `HopcastSDK.enableOfflineMode()` (or
  `startSharing()`). Needs the automatic Bluetooth LE + Wi-Fi mode: with the
  deprecated `NEARBY` transport every entry point throws `NotEnabled`.
- **Main thread** for every call; every callback comes on the main thread.
- Gating errors, in order: `WatchTogetherError.SdkDisabled`,
  `NotProvisioned`, `NotEnabled`; `WatchTogether.isAvailable` sums them up.

| Swift (iOS) | Kotlin (Android) |
|---|---|
| `WatchTogether.host(source:media:options:listener:)` | `WatchTogether.host(source, media, options = WatchTogetherOptions(), listener)` |
| `.file(URL)` / `.http(WatchTogetherHTTPSource(url:headers:sourceGroupId:))` | `WatchTogetherSource.LocalFile(File)` / `WatchTogetherSource.Http(url: String, headers: Map<String,String>, sourceGroupId: String?)` |
| `WatchTogetherMedia(title:duration:contentType:metadata:)` | `WatchTogetherMedia(title, duration: Double?, contentType: String?, metadata: ByteArray?)` |
| `WatchTogether.maxMetadataBytes` | `WatchTogether.MAX_METADATA_BYTES` (16 384) |
| `setInvitationListener(_:)` (held weakly), `invitations`, `join(_:options:listener:)`, `currentSession` | `setInvitationListener(l)`, `invitations`, `join(invitation, options, listener)`, `currentSession` |
| `onPlaybackURLReady(_:url: URL)` | `onPlaybackUrlReady(session, url: String)`; also `session.playbackUrl` |
| `session.attach(player:)`, `detach()`, `play()`, `pause()`, `seek(to:)`, `setRate(_:)` | `attach(player)`, `detach()`, `play()`, `pause()`, `seek(seconds)`, `setRate(rate)` (0 < rate ≤ 4) |
| `enableServerSource(_:completion:)`, `claimMaster()`, `resumeAfterForeground()`, `leave()`, `end()` | `enableServerSource(source) { error -> }`, `claimMaster()`, `resumeAfterForeground()` (from `Activity.onStart`), `leave()`, `end()` |
| `.preparing`, `.active`, `.hostLost`, `.needsServerOrSamePlatformPeer`, `.ended(reason)` | `WatchTogetherState.Preparing`, `Active`, `HostLost`, `NeedsServerOrSamePlatformPeer`, `Ended(reason)` |
| `.left`, `.endedBy(participantId:name:)`, `.sdkDisabled`, `.failed(error)` | `WatchTogetherEndReason.Left`, `EndedBy(participantId, name)`, `SdkDisabled`, `Failed(error)` |
| events `.hostLost`, `.masterChanged(participantId:isLocal:)`… | `WatchTogetherEvent.HostLost`, `MasterChanged(participantId, isLocal)`, `ParticipantJoined`, `ParticipantLeft`, `HostRecovered`, `Stalled(seconds)`, `Resynced`, `ServerSourceEnabled`, `ServerSourceFailed(error)`, `Complete` |
| `PlayerClock` (`currentTime`, `isPlaying`, `isBuffering`, `play`, `pause`, `seek(to:)`, `setRate`) | `PlayerClock` (`currentTime: Double`, `isPlaying`, `isBuffering`, `play()`, `pause()`, `seek(seconds)`, `setRate(Float)`); `WatchTogetherCoarseClock` for players that report time a few times per second (libVLC) |
| `AVPlayerClock` (example) | `fr.hopcast.sdk.watchtogether.media3.Media3PlayerClock(player)` from `sdk-hopcast-android-media3` |
| `@unknown default` | an `else` branch in every `when` over the sealed classes |

```kotlin
val session = WatchTogether.join(invitation, WatchTogetherOptions(), object : WatchTogetherListener {
    override fun onPlaybackUrlReady(session: WatchTogetherSession, url: String) {
        player.setMediaItem(MediaItem.fromUri(url)); player.prepare()   // open the URL FIRST
        session.attach(Media3PlayerClock(player))                       // then attach
    }
    override fun onStateChanged(session: WatchTogetherSession, state: WatchTogetherState) {
        if (state is WatchTogetherState.Ended && state.reason is WatchTogetherEndReason.EndedBy)
            toast("${(state.reason as WatchTogetherEndReason.EndedBy).name} stopped playback")
    }
})
```

- With a `PlayerView`, route its controls through the session: wrap the
  player in a `ForwardingPlayer` whose `play()`, `pause()`, `seekTo()`,
  `setPlaybackSpeed()` call the session, and give the plain player to
  `Media3PlayerClock` (the example does this).
- The playback URL is `http://127.0.0.1:<port>/…`: cleartext to `127.0.0.1`
  must stay allowed (default; if the app's network security config forbids
  cleartext, add a `domain-config` for `127.0.0.1`).
- Local file: copy a `content://` document to app storage first.
- While an invitation listener is set or a session runs, nearby Watch
  Together devices connect without `ConnectionListener.onIncomingConnectionRequest`.
- Data between Android phones uses Wi-Fi Direct / Aware: Wi-Fi on, no mobile
  hotspot.

## Limits to tell the developer

- **Native iOS and Android only.** Flutter has no Watch Together API.
- **Media moves only over fast local links.** A device reachable only over
  Bluetooth gets playback control (and the session information) but no media.
- **Mixed iPhone + Android groups**: playback control works across platforms,
  but each platform needs at least one device that can reach the media: a
  server stream with server access, or a device of the same platform that
  already holds it. **The media server must therefore cross platforms**; a
  device in that situation reports `.needsServerOrSamePlatformPeer`.
- **One session per device** at a time. Sources: a local file, or an HTTP(S)
  origin that honours byte ranges.
- **A local file hosted on an iPhone cannot reach Android guests** (and the
  reverse): host a server stream for mixed groups.
- iOS: validated with unit tests, on simulators and on three real iPhones
  (local file, server stream, host leaving, stop for everyone from the host or
  a guest, two sessions nearby). Android 0.7.2: multi-phone radio behaviour and
  long background suspension validated on JVM tests only. **Not yet validated
  on real devices**: more than two devices in one session, long background
  suspension and mixed iPhone / Android sessions. Tell the developer to test
  their own scenarios on real devices.
- Revoked SDK key: the session ends with `.ended(.sdkDisabled)` /
  `Ended(SdkDisabled)` and later calls throw `sdkDisabled` / `SdkDisabled`
  (`platforms/ios.md` / `platforms/android.md`, "Key revocation").

## Hard rules

- Do not describe or guess how the sharing, lead handover or synchronisation
  work internally, and never invent tuning parameters: only the API above
  exists.
- Never put a token or header in the invitation `metadata` (it is shared with
  nearby devices). Credentials belong in `WatchTogetherHTTPSource.headers`
  (Android: `WatchTogetherSource.Http.headers`).
- Do not touch, strip or re-encode protected content: the app's player and
  licence flow stay as they are.
- Do not add `onIncomingConnectionRequest` handling for Watch Together
  devices: the SDK connects to them itself.
