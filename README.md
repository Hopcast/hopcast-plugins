# Hopcast plugins for coding agents

*English below · [Version française plus bas](#en-français).*

The official Hopcast marketplace. It contains the **`hopcast-integration`**
skill, which integrates the Hopcast device-to-device file-sharing SDK into a
Flutter, native iOS or native Android app, in offline, online or hybrid mode,
over Bluetooth LE and peer-to-peer Wi-Fi, including iPhone ↔ Android.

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
versions targeted by the current skill (v1.3.0): `hopcast_flutter` 0.6.0, iOS
`HopcastKit` 0.6.0, Android `fr.hopcast:sdk-hopcast-android` 0.6.0, plus
migration checklists from 0.4.1 / 0.5.2.

> **0.6.0 is a release candidate (rc1), not published yet.** <!-- flip-at-0.6.0-publication -->
> Until it is, the skill tells the agent that `0.6.0` will not resolve and
> offers the latest published versions (iOS 0.4.1, Android 0.5.2, Flutter
> 0.4.1) instead.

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
| `plugins/hopcast-integration/skills/hopcast-integration/` | The skill: `SKILL.md`, then `concepts`, `distribution`, `transports`, `migration-0.6.0`, `platforms/`, `modes/`, `examples/`, `troubleshooting` |

The skill is written in English (it is read by the agent, which answers in
the developer's language). This README is bilingual.

Release checklist:
1. `grep -rn "TODO(hopcast)" plugins/`. Every published channel must be filled in.
   Once the SDKs 0.6.0 are published (iOS tag + release asset, Android Maven
   `0.6.0`, Flutter tag), run `grep -rn "flip-at-0.6.0-publication" .` and
   remove or rewrite each release-candidate note (`README.md`,
   `SKILL.md`, `distribution.md`), then bump the patch version.
2. Bump `version` in `plugin.json`.
3. Run `claude plugin validate .`
4. Commit, tag `vX.Y.Z` and push.
5. Optionally, attach the zip to a GitHub release:
   ```bash
   (cd plugins/hopcast-integration/skills && zip -r ../../../hopcast-integration.zip hopcast-integration)
   ```

The `examples/` sources are compile-checked against the real SDKs (`flutter
analyze`, `xcodebuild`, Gradle). Re-check them after every SDK API change. As
of v1.3.0 they were last checked against iOS 0.4.1 / Android 0.5.2 / Flutter
0.4.1 (APIs kept by 0.6.0); re-run the checks against the published 0.6.0.

---

## En français

Le marketplace officiel Hopcast. Il contient la skill **`hopcast-integration`**,
qui intègre le SDK Hopcast de partage de fichiers d'appareil à appareil dans
une app Flutter, iOS native ou Android native, en mode hors ligne, en ligne ou
hybride, en Bluetooth LE et Wi-Fi pair à pair, y compris iPhone ↔ Android.

### Installation (Claude Code)

```
/plugin install hopcast-integration --marketplace Hopcast/hopcast-plugins
```

Avant Claude Code 2.1.275 : `/plugin marketplace add Hopcast/hopcast-plugins`
puis `/plugin install hopcast-integration@hopcast`. Demandez ensuite par exemple :
*« Intègre Hopcast dans cette app en mode hors ligne »*.

Versions ciblées (skill v1.3.0) : `hopcast_flutter` 0.6.0, iOS `HopcastKit`
0.6.0, Android `fr.hopcast:sdk-hopcast-android` 0.6.0, avec des listes de
migration depuis 0.4.1 / 0.5.2.

> **La 0.6.0 est une release candidate (rc1), pas encore publiée.** <!-- flip-at-0.6.0-publication -->
> En attendant, la skill indique à l'agent que `0.6.0` ne se résoudra pas et
> propose les dernières versions publiées (iOS 0.4.1, Android 0.5.2,
> Flutter 0.4.1).

Ce que la skill couvre en 0.6.0 :
- **Transports** : Bluetooth LE + Network.framework sur iOS (défaut avec
  `NSBluetoothAlwaysUsageDescription`), Bluetooth LE + Wi-Fi Direct / Aware ou
  Nearby (défaut) sur Android ; iPhone ↔ Android en Bluetooth uniquement.
- **Arrière-plan** : modes d'arrière-plan Bluetooth et construction du SDK dans
  `didFinishLaunching` sur iOS ; service de premier plan `connectedDevice`
  (à déclarer dans la Play Console) sur Android.
- **Limites** : 256 Kio par envoi en Bluetooth (le bourrage du chiffrement de
  bout en bout compte), lien Bluetooth non chiffré, Wi-Fi Direct sans TLS,
  identifiant constructeur de test `0xFFFF`.
- **Le SDK propose, l'app décide** : `trySendFiles` et ses refus typés
  (`tooLargeForBluetooth`…), `cancelTransfer`, raisons d'échec typées ; l'app
  compresse, choisit le transport et annule les copies périmées.
- Le Wi-Fi expérimental point d'accès Android → iPhone reste **désactivé** ;
  ne jamais livrer d'artefact de diagnostic (`-debug`).

Pour les autres agents (Cursor, Codex, Copilot, Gemini CLI…), copiez le dossier
`plugins/hopcast-integration/skills/hopcast-integration/` dans le répertoire de
skills de l'agent. La skill elle-même est rédigée en anglais ; l'agent répond
dans la langue du développeur.

Seule une **clé SDK** (`pk_live_…`) est nécessaire, sur
https://console.hopcast.io. Support : contact@hopcast.io
