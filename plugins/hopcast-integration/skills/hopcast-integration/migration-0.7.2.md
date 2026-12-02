# Migrating an existing integration to 0.7.2 (iOS, Android, Flutter)

Use this when the project pins iOS `HopcastKit` 0.6.x / 0.7.0, Android
`fr.hopcast:sdk-hopcast-android` 0.6.0, or Flutter `hopcast_flutter` 0.6.0.
From 0.4.x / 0.5.x / a 0.6.0 release candidate, do `migration-0.6.0.md`
first. 0.7.2 is published on all three channels (`distribution.md`).

## What 0.7.2 is

| Platform | From | What 0.7.2 brings | API change |
|---|---|---|---|
| iOS `HopcastKit` | 0.7.0 (or 0.6.x) | The send fix (below) and Watch Together fixes prepared as an unpublished 0.7.1: stable leadership when some phones can only reach other guests, no false "host lost", convergence when two devices took the lead, synced pause / seek frames, lower memory and network use. From 0.6.x it also brings Watch Together and the kill switch (`migration-0.7.0.md`). | None |
| Android `sdk-hopcast-android` | 0.6.0 | The first public 0.7.x on Android: **Watch Together** (package `fr.hopcast.sdk.watchtogether`, opt-in with `Builder.setWatchTogetherEnabled(true)`, interoperable with iOS 0.7.x; `Media3PlayerClock` in the optional artifact `fr.hopcast:sdk-hopcast-android-media3:0.7.2`), the **kill switch** (the 0.6.1 key revocation) and the send fix. | Additions only; every 0.6.0 declaration kept |
| Flutter `hopcast_flutter` | 0.6.0 | Wraps the native SDKs 0.7.2 on both platforms; `trySendFiles` now links discovered peers by itself on both platforms. Still **no** Watch Together. | None documented here |

## The send fix (both platforms)

- `trySendFiles` / `sendFiles` now connect on their own to recipients that are
  discovered but not yet linked. The send is accepted (`.started` /
  `Started`) and the transfer begins once linked.
- The wait is capped at **25 s**. After that the recipient fails with
  `transferFailed(.connectionTimeout)` (iOS) / `TransferFailed(CONNECTION_TIMEOUT)`
  (Android).
- `noConnectedRecipient` / `NO_CONNECTED_RECIPIENT` now happens only when no
  id is connected or known.
- `inviteNeighbors` is no longer needed before sending. It stays available,
  for example to pre-connect (iOS: before `sendBytes`, which only reaches
  connected neighbours).
- A mixed send (some recipients connected, some not) waits for the
  not-yet-linked ones (up to 25 s) before starting for everyone.
- Platform difference: on iOS a lost (out-of-range) peer is refused
  immediately; on Android a lost but remembered peer waits the 25 s and then
  fails.
- Sender-side change: a 0.6.x / 0.7.0 sender keeps the old behaviour. Wire
  protocol unchanged: 0.7.2 devices exchange files with 0.6.x / 0.7.0 devices.

## Checklist

1. **Bump the versions** (`distribution.md`): iOS `exact: "0.7.2"`, Android
   `implementation("fr.hopcast:sdk-hopcast-android:0.7.2")` (same Maven
   repository), Flutter `ref: 0.7.2`. Resolve and build.
2. **Simplify sends (all platforms).**
   - Call `trySendFiles` directly with ids from the latest neighbour snapshot.
     Remove "invite, wait for `established`, then send" queues and any retry
     path built on `noConnectedRecipient` (apps that keep them still work).
   - Handle `connectionTimeout` / `CONNECTION_TIMEOUT` per recipient: "could
     not reach <peer>", offer a retry.
   - Do not read `started` / `Started` as "the peer is connected": the
     transfer may still be waiting for the link.
   - Keep handling `noConnectedRecipient` (peer gone) and
     `tooLargeForBluetooth`, now also as a failure after the start for a peer
     that was not linked at the call.
   - If connected recipients must not wait up to 25 s, send to connected and
     not-yet-connected recipients in separate calls.
   - Reference code: `examples/ios/HopcastManager.swift`,
     `examples/android/HopcastManager.kt` (`send`, `preconnect`).
3. **Android: kill switch (recommended for every app).** Register
   `HopcastSDK.setSdkDisabledListener` **before** `build()`, read
   `HopcastSDK.isDisabled` at launch, hide the sharing UI when disabled, keep
   calling `provision` at launch with the key of the current build, and treat
   `HopcastIdentityException.SdkDisabled` as "hide, do not retry"
   (`platforms/android.md`, "Key revocation"). Remove any workaround written
   for "Not in Android 0.6.0".
4. **Android: Watch Together (only if the app wants it).** Follow
   `watch-together.md` ("Android API") and copy
   `examples/android/WatchTogetherManager.kt`. Add
   `sdk-hopcast-android-media3:0.7.2` only with Media3. No new manifest entry.
   Mixed iPhone + Android groups: host a server stream.
5. **iOS from 0.6.x**: also follow `migration-0.7.0.md` (kill switch, Watch
   Together), targeting 0.7.2. **iOS from 0.7.0**: nothing else to change.
6. **Flutter**: bump `ref`, drop app-side invite-before-send code, handle
   `connectionTimeout` in `errorReason`. Do not add Watch Together through
   platform channels. Kill switch: see `platforms/flutter.md`.
7. **Enums**: public enums and sealed classes are not frozen. Keep
   `@unknown default` (Swift), an `else` branch (Kotlin), `default` (Dart).
8. **Test on real devices**: sends to a discovered but not-yet-connected peer
   (iPhone ↔ iPhone, Android ↔ Android, iPhone ↔ Android ≤ 256 KiB), the 25 s
   timeout with a peer out of range, and Watch Together scenarios. The 0.7.2
   send change was validated with unit tests; Android Watch Together
   multi-phone behaviour on JVM tests only.
