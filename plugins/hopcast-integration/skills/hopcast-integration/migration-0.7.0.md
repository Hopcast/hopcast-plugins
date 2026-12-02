# Migrating an existing iOS integration from 0.6.x to 0.7.x

Use this when the project pins iOS `HopcastKit` **0.6.0** (or 0.6.1). It covers
what 0.7.0 added on iOS (kill switch, Watch Together). **Target 0.7.2**, the
current release: read `migration-0.7.2.md` first (all platforms, the send fix);
this page is its iOS 0.6.x complement. Android and Flutter: `migration-0.7.2.md`.
From 0.4.x / 0.5.x / a 0.6.0 release candidate, do `migration-0.6.0.md` first.

## What 0.7.x (and 0.6.1) bring on iOS

- **0.6.1: SDK key revocation (kill switch).** When the partner revokes the key
  in the console, the SDK switches itself off on the enrolled phones and revives
  when an app update ships a new key. `HopcastSDK.isDisabled`,
  `setSdkDisabledListener(_:)` / `SdkDisabledListener`,
  `HopcastIdentityError.sdkDisabled`. Included in 0.7.x.
- **0.7.0: Watch Together.** Synced group playback on nearby phones, from one
  phone's file or an HTTP media server. Opt-in, `WatchTogether*` namespace,
  `Builder.setWatchTogetherEnabled(_:)`. Interoperable with Android 0.7.2.
- **0.7.2**: Watch Together fixes and the send fix, no API change
  (`migration-0.7.2.md`).

## Compatibility

- **The 0.6.x API is unchanged**: no declaration was removed or changed. An app
  that does not call `setWatchTogetherEnabled(true)` behaves exactly as on
  0.6.x, and the device neither takes part in nor announces Watch Together.
- **No new `Info.plist` key.** The 0.6.0 requirements (Bluetooth usage, local
  network usage, Bonjour service, `bluetooth-central` / `bluetooth-peripheral`)
  are enough.
- 0.6.x devices keep exchanging files and messages with 0.7.x devices as
  before; they simply do not take part in Watch Together sessions.
- Public enums are not frozen: keep `@unknown default`.

## Checklist

1. **Bump the package** to `exact: "0.7.2"` (SwiftPM, XcodeGen / Tuist spec or
   the Xcode "Exact Version" rule: `distribution.md`), then resolve and build.
2. **Kill switch (recommended for every iOS app).**
   - Register a `SdkDisabledListener` **before** `build()` and hide the sharing
     UI in `onSdkDisabled(reason:)`.
   - Read `HopcastSDK.isDisabled` at launch: a process that starts already
     disabled is not notified again.
   - Keep calling `provision(sdkKey:userId:completion:)` at launch with the key
     of the current build, so a new key revives the SDK. Do not loop on a
     revoked key (same key: refused locally).
   - `HopcastIdentityError` gained `.sdkDisabled`: handle it in `provision`
     completions and in any exhaustive `switch` (`@unknown default`).
   - Details: `platforms/ios.md`, "Key revocation".
3. **Watch Together (only if the app wants it).** Follow `watch-together.md`:
   `setWatchTogetherEnabled(true)` on every `build()`, provisioned SDK,
   `startSharing()`, then host / invitations / join, the playback URL in the
   app's player with an adapter, events, `resumeAfterForeground()`. Reference
   code: `examples/ios/WatchTogetherManager.swift`. In particular:
   - offer **two actions** on the player screen: "Leave" (`session.leave()`,
     only this device; a leader hands the lead over at once) and "Stop for
     everyone" (`session.end()`, available to any participant);
   - handle `.ended(.endedBy(participantId:name:))` ("Léa stopped playback");
     any participant can stop playback, not only the host;
   - show **every** nearby invitation from `WatchTogether.invitations`
     (discovery order; a list when there are several), with
     `participantCount` when it is not `nil`.
4. **Flutter apps**: bump to `ref: 0.7.2` (`migration-0.7.2.md`). The plugin
   has no Watch Together API. Do not bypass it with native calls.
5. **Android apps**: `migration-0.7.2.md` (0.6.0 → 0.7.2: Watch Together,
   kill switch, send fix).
6. **Mixed groups**: Watch Together sessions mixing iPhone and Android phones
   (Android 0.7.2) need a media server reachable by both platforms; see
   `watch-together.md`.
7. **Test on real devices**: more than two devices in one session, long
   background suspension and mixed iPhone + Android sessions are not yet
   validated on real devices.
