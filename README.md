# AmbiHue Sync

**Extend your Philips TV's Ambilight to the Hue lights around your room.**

[![Release](https://img.shields.io/badge/release-0.8.3--HomeKit-3DDC84)](https://github.com/mindbreaker2/ambihue-sync/releases/tag/tv-0.8.3-homekit) [![Android TV](https://img.shields.io/badge/Android%20TV-API%2026%2B-3DDC84?logo=android&logoColor=white)](#requirements) [![License](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

[Download APK](https://github.com/mindbreaker2/ambihue-sync/releases/download/tv-0.8.3-homekit/AmbiHueSync-0.8.3-homekit.apk) · [Release notes](https://github.com/mindbreaker2/ambihue-sync/releases/tag/tv-0.8.3-homekit) · [Français](#français)

An unofficial fork of [doc-clemens/ambihue-sync](https://github.com/doc-clemens/ambihue-sync). AmbiHue reads the TV's Ambilight colours and sends them to Philips Hue through a Hue Bridge. Synchronisation runs on the TV; no always-on computer or home automation server is needed during playback.

> **Current release: 0.8.3-homekit.** This is the original APK that worked in the maintainer's physical test. The 0.9.0 alphas are experimental and have known regressions; they are not recommended for installation. Future development starts from the [0.8.3 source snapshot](https://github.com/mindbreaker2/ambihue-sync/tree/baseline/homekit-0.8.3), not from those alphas.
>
> **Security warning:** 0.8.3 is a historical release with an unauthenticated local web configuration interface on port 8099 and older networking dependencies. Use on a trusted isolated LAN only. Never expose this port to the Internet. Updating security without breaking the known working behaviour is a priority.

<p align="center"><img src="docs/screenshots/tv-ready.jpg" alt="Illustration of the original TV status screen and settings QR code" width="800"></p>
<p align="center"><sub>Original project illustration of the TV status screen. Example QR and IP; the HomeKit version includes additional controls and a pairing-code label.</sub></p>

## Available in 0.8.3-homekit

- **Ambilight → Hue:** compatible colour lamps follow the TV's Ambilight edge colours. The Hue Entertainment area supplies light membership and positions.
- **Three sync modes:** With Ambilight, Always, Off. Shared brightness adjustment and Fast / Precise gradient strip behaviour.
- **Phone setup and settings:** the TV displays a QR code leading to its local web assistant. Bridge pairing, Entertainment area selection, TV pairing and TV size are managed here.
- **Quick on/off:** launcher toggle restores the previous active sync mode. A quick-settings tile is included on TVs that support third-party Android tiles.
- **Apple Home / HomeKit switch:** the TV app shows a pairing code while unpaired. Add the accessory in Apple Home and control the sync mode. HomeKit was tested in one real setup; discovery and background operation can vary by TV/network.

No local room editor, individual lamp calibration, independent Film/Game profiles, or 144 Hz lighting update guarantee is included in this release. These remain possible future improvements, not shipped features.

## Setup and controls

<table align="center">
  <tr><th>Setup / Configuration</th><th>Settings / Réglages</th></tr>
  <tr><td valign="top"><img src="docs/screenshots/legacy-083-welcome.png" width="290" alt="0.8.3-homekit setup assistant rendered at mobile width"></td><td valign="top"><img src="docs/screenshots/legacy-083-settings.png" width="290" alt="0.8.3-homekit actual web interface with sync modes, strip modes and brightness"></td></tr>
</table>
<p align="center"><sub>Captures of the exact 0.8.3-homekit web interface rendered in WebKit at mobile width using synthetic data. Example area, reserved documentation address and update rate shown are fixtures, not a physical TV/phone measurement.</sub></p>

1. Install the APK and open AmbiHue Sync on the TV.
2. Scan the TV's QR code with a phone on the same local network.
3. Connect the Hue Bridge, select an existing Entertainment area, pair the TV and confirm screen size.
4. Select With Ambilight, Always or Off, and adjust brightness / gradient strip mode.
5. For HomeKit, open Apple Home, choose Add Accessory → More Options, select AmbiHue Sync and enter the code shown on the TV.

## Requirements

- Philips Android TV or Google TV with a compatible Ambilight API (Android 8.0+, API 26 minimum).
- Philips Hue Bridge and compatible colour lights, plus an Entertainment area configured in the Hue app.
- TV, Bridge and phone on the trusted local network.

Do not run two synchronisation apps against the same Hue Entertainment area simultaneously. The app does not directly sample screen pixels: it uses the TV's Ambilight colour endpoints. Timing, colours and compatibility depend on the physical TV firmware, bridge and lamps; no physical refresh rate is guaranteed.

## Installation

Download the [original 0.8.3-homekit APK](https://github.com/mindbreaker2/ambihue-sync/releases/tag/tv-0.8.3-homekit). Install using your usual Android TV sideload method, or with ADB after explicitly enabling network debugging on your own television. Turn debugging off afterwards. The original signed APK uses application ID `io.github.doc_clemens.ambihue` (version code 10002); the incompatible 0.9.0 test releases use a separate package.

## Source and validation

This README describes the **downloadable 0.8.3-homekit release**, not the experimental code on the default branch. The historical source has been recovered and frozen in [baseline/homekit-0.8.3](https://github.com/mindbreaker2/ambihue-sync/tree/baseline/homekit-0.8.3). The APK is retained as originally built, with matching SHA-256; byte-for-byte reproducibility from the recovered source has not been demonstrated.

A [separate QA branch](https://github.com/mindbreaker2/ambihue-sync/tree/qa/homekit-083-baseline) is used for isolated regression testing. The original synchronization worker was exercised with a simulated Philips TV and real encrypted DTLS traffic to a mock Hue bridge; the historical HAP library was exercised through actual cryptographic pairing, switching and reconnect after restart. Android TV emulator validation remains a separate check, and none of these replaces physical lamp/TV testing. No testing is performed against the maintainer's parents' TV.

---

## Français

**AmbiHue Sync étend les couleurs Ambilight de la télévision aux lampes Philips Hue.**

[Télécharger la version 0.8.3-HomeKit](https://github.com/mindbreaker2/ambihue-sync/releases/tag/tv-0.8.3-homekit). C'est le binaire original confirmé fonctionnel sur une installation réelle. Les alphas 0.9.0 restent expérimentales et ne sont pas recommandées.

Fonctions disponibles : synchronisation avec Ambilight, mode Toujours ou Arrêt, réglage de la luminosité, modes Fast/Precise pour les rubans compatibles, configuration web via QR code, raccourci d'activation/désactivation sur la TV et interrupteur Apple Home (HomeKit). La disponibilité du raccourci et de HomeKit dépend du firmware. Les positions des lampes sont configurées dans la zone de loisir de l'application Hue, pas dans un éditeur propre à AmbiHue.

**Non disponible dans cette release :** éditeur de pièce, profils Film/Jeu indépendants, calibration individuelle et fréquence d'éclairage 144 Hz. Ces fonctions sont des pistes à valider ultérieurement.

**Sécurité :** utiliser uniquement sur un réseau local de confiance. La configuration web historique n'authentifie pas les clients. Ne jamais exposer le port 8099 sur Internet. Cette release ne constitue pas un correctif de sécurité.

Les futures modifications partent du [code de référence 0.8.3](https://github.com/mindbreaker2/ambihue-sync/tree/baseline/homekit-0.8.3), avec des tests isolés avant tout nouvel APK. La vraie télévision et le pont restent nécessaires pour valider la compatibilité matérielle finale.

## Credits and license

Based on [AmbiHue Sync by doc-clemens](https://github.com/doc-clemens/ambihue-sync) (MIT). TV pairing is based on [Pylips](https://github.com/eslavnov/pylips). HomeKit support uses HAP-Java (MIT, included in the historical source and release license). See [LICENSE](LICENSE).

Unofficial project, not affiliated with Philips, TP Vision, Signify or Apple.
