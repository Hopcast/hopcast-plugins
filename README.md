# Hopcast plugins for coding agents

*English below · [Version française plus bas](#en-français).*

The official Hopcast marketplace. It contains the **`hopcast-integration`**
skill, which integrates the Hopcast device-to-device file-sharing SDK into a
Flutter, native iOS or native Android app, in offline, online or hybrid mode,
over Bluetooth LE and peer-to-peer Wi-Fi, including iPhone ↔ Android. On iOS it
also covers **Watch Together** (synced group playback).

## Install (Claude Code)

```
/plugin install hopcast-integration --marketplace Hopcast/hopcast-plugins
```

Before Claude Code 2.1.275, use two commands instead:

```
/plugin marketplace add Hopcast/hopcast-plugins
/plugin install hopcast-integration@hopcast
```

Then ask, for example: *"Integrate Hopcast into this app in offline mode"*.

All three modes (offline, online, hybrid) are covered on every platform. SDK
versions targeted by the current skill (v1.6.0): iOS `HopcastKit` 0.7.0,
`hopcast_flutter` 0.6.0, Android `fr.hopcast:sdk-hopcast-android` 0.6.0, plus
migration checklists from 0.4.1 / 0.5.2 / 0.6.0-rc1 / 0.6.x (iOS to 0.7.0).

What the skill covers in 0.6.0: one automatic Bluetooth LE + peer-to-peer
Wi-Fi mode (no transport to choose), integration requirements checked at build
(`buildOrThrow` / `integrationError`), iPhone ↔ Android over Bluetooth only
(256 KiB per send, `tooLargeForBluetooth`), "waiting for Wi-Fi" for large
same-platform sends, background operation, and "the SDK proposes, the app
decides".

> **0.6.0 is published (2026-11-04)** on all three channels: iOS tag `0.6.0`
> (SPM, GitHub Release asset), Android Maven `0.6.0`, Flutter tag `0.6.0`.
> **iOS 0.7.0** adds Watch Together and includes the 0.6.1 key-revocation kill
> switch; Android and Flutter stay on 0.6.0 (Watch Together on Android: coming
> in 0.7.x).

What the skill covers in iOS 0.7.0:
- **Watch Together** (opt-in): nearby iPhones watch one video in sync, from one
  phone's file or from an HTTP media server. Nearby phones share the load, the
  session survives the host leaving, credentials stay on the device, rights and
  DRM are preserved. Covers the builder flag, host / invitations / join, the
  playback URL with AVPlayer and VLC adapters, the server source (per-device
  headers, `sourceGroupId`), host-lost / master-changed events, counters and
  limits (iOS only for now; mixed iPhone + Android groups need a server both
  can reach), with a compilable example.
- **Key revocation (kill switch)**: `isDisabled`, `SdkDisabledListener`,
  recovery with a new key.

**Updates:** run `/plugin marketplace update hopcast`, or turn on auto-update for
the `hopcast` marketplace in `/plugin` → Marketplaces.

## Other agents (Cursor, Codex, Copilot, Gemini CLI…)

The skill follows the open [Agent Skills](https://agentskills.io) format. Copy
the folder `plugins/hopcast-integration/skills/hopcast-integration/` into your
agent's skills directory. Each release also attaches it as a zip.

## What you need from Hopcast

Only an **SDK key** (`pk_live_…`), from https://console.hopcast.io. The SDK
packages are public, but do nothing until a valid key provisions the device.

Support: contact@hopcast.io

---

## Maintainers

| Path | Role |
|---|---|
| `.claude-plugin/marketplace.json` | Marketplace catalog |
| `plugins/hopcast-integration/.claude-plugin/plugin.json` | Plugin manifest. **Bump `version` on every change**, otherwise installed copies are not updated. |
| `plugins/hopcast-integration/skills/hopcast-integration/` | The skill: `SKILL.md`, then `concepts`, `distribution`, `transports`, `watch-together`, `migration-0.6.0`, `migration-0.7.0`, `platforms/`, `modes/`, `examples/`, `troubleshooting` |

The skill is written in English (it is read by the agent, which answers in
the developer's language). This README is bilingual.

Release checklist:
1. `grep -rn "TODO(hopcast)" plugins/`. Every published channel must be filled in.
   Before announcing a new SDK version, check that its three channels resolve
   (iOS tag + release asset, Android Maven version, Flutter tag).
2. Bump `version` in `plugin.json`.
3. Run `claude plugin validate .`
4. Commit, tag `vX.Y.Z` and push.
5. Optionally, attach the zip to a GitHub release:
   ```bash
   (cd plugins/hopcast-integration/skills && zip -r ../../../hopcast-integration.zip hopcast-integration)
   ```

The `examples/` sources are compile-checked against the real SDKs (`flutter
analyze`, `xcodebuild`, Gradle). Re-check them after every SDK API change. As
of v1.6.0, the iOS examples (`examples/ios/WatchTogetherManager.swift`,
`examples/ios/HopcastManager.swift`) compile and link against the iOS 0.7.0
release binary; the other examples were last checked against
Android 0.5.2 / Flutter 0.4.1 (APIs kept by 0.6.0); re-run the checks against
the published releases.

---

## En français

Le marketplace officiel Hopcast. Il contient la skill **`hopcast-integration`**,
qui intègre le SDK Hopcast de partage de fichiers d'appareil à appareil dans
une app Flutter, iOS native ou Android native, en mode hors ligne, en ligne ou
hybride, en Bluetooth LE et Wi-Fi pair à pair, y compris iPhone ↔ Android. Sur
iOS, elle couvre aussi **Watch Together** (lecture de groupe synchronisée).

### Installation (Claude Code)

```
/plugin install hopcast-integration --marketplace Hopcast/hopcast-plugins
```

Avant Claude Code 2.1.275 : `/plugin marketplace add Hopcast/hopcast-plugins`
puis `/plugin install hopcast-integration@hopcast`. Demandez ensuite par exemple :
*« Intègre Hopcast dans cette app en mode hors ligne »*.

Versions ciblées (skill v1.6.0) : iOS `HopcastKit` 0.7.0, `hopcast_flutter`
0.6.0, Android `fr.hopcast:sdk-hopcast-android` 0.6.0, avec des listes de
migration depuis 0.4.1 / 0.5.2 / 0.6.0-rc1 / 0.6.x (iOS vers 0.7.0).

> **La 0.6.0 est publiée (2026-11-04)** sur les trois canaux : tag iOS `0.6.0`
> (SPM, asset de release GitHub), Maven Android `0.6.0`, tag Flutter `0.6.0`.
> **iOS 0.7.0** ajoute Watch Together et inclut le kill switch de révocation de
> clé (0.6.1) ; Android et Flutter restent en 0.6.0 (Watch Together sur Android :
> prévu en 0.7.x).

Ce que la skill couvre en iOS 0.7.0 :
- **Watch Together** (opt-in) : des iPhone proches regardent une même vidéo en
  synchronisation, depuis le fichier d'un téléphone ou depuis un serveur
  média HTTP. Les téléphones proches se partagent la charge, la session survit
  au départ de l'hôte, les identifiants restent sur l'appareil, les droits et
  le DRM sont préservés. Couvre le flag du builder, hôte / invitations /
  rejoindre, l'URL de lecture avec adaptateurs AVPlayer et VLC, la source
  serveur (en-têtes par appareil, `sourceGroupId`), les événements hôte perdu /
  meneur changé, les compteurs et les limites (iOS seulement pour l'instant ;
  un groupe mixte iPhone + Android exige un serveur joignable par les deux),
  avec un exemple compilable.
- **Révocation de clé (kill switch)** : `isDisabled`, `SdkDisabledListener`,
  reprise avec une nouvelle clé.

Ce que la skill couvre en 0.6.0 :
- **Un seul mode automatique, aucun transport à choisir** : Bluetooth LE pour
  la découverte, le réveil, les messages et les petits fichiers ; bascule
  silencieuse en Wi-Fi pair à pair pour les gros fichiers entre téléphones de
  même plateforme (iOS Network.framework / AWDL, Android Wi-Fi Direct / Aware) ;
  iPhone ↔ Android en Bluetooth uniquement. `setOfflineTransport` /
  `offlineTransport` sont dépréciés (migration seulement).
- **Prérequis vérifiés au build** : s'il en manque, le moteur ne démarre pas et
  `integrationError` / `buildOrThrow` les nomment (iOS : 4 éléments
  `Info.plist` ; Android : API ≥ 26, permissions fusionnées, service
  `connectedDevice`).
- **Arrière-plan** : modes d'arrière-plan Bluetooth et construction du SDK dans
  `didFinishLaunching` sur iOS ; service de premier plan `connectedDevice`
  (à déclarer dans la Play Console) sur Android.
- **Limites** : 256 Kio par envoi en Bluetooth (le bourrage du chiffrement de
  bout en bout compte), lien Bluetooth non chiffré, Wi-Fi Direct sans TLS,
  identifiant constructeur de test `0xFFFF`.
- **Le SDK propose, l'app décide** : `trySendFiles` et ses refus typés
  (`tooLargeForBluetooth`…), `canUpgradeToWifi`, `alias`, attente du Wi-Fi
  signalée à l'émetteur, `cancelTransfer`, raisons d'échec typées ; l'app
  compresse, affiche « en attente du Wi-Fi » et annule les copies périmées.
- Le Wi-Fi point d'accès Android → iPhone n'existe plus dans l'API publique ;
  ne jamais livrer d'artefact de diagnostic (`-debug`).

Pour les autres agents (Cursor, Codex, Copilot, Gemini CLI…), copiez le dossier
`plugins/hopcast-integration/skills/hopcast-integration/` dans le répertoire de
skills de l'agent. La skill elle-même est rédigée en anglais ; l'agent répond
dans la langue du développeur.

Seule une **clé SDK** (`pk_live_…`) est nécessaire, sur
https://console.hopcast.io. Support : contact@hopcast.io
