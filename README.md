# AmbiHue Sync TV

**Ambilight on your screen. Hue around your room. Control it all from your TV.**

[![Android TV](https://img.shields.io/badge/Android%20TV-API%2026%2B-3DDC84?logo=android&logoColor=white)](#requirements) [![Status](https://img.shields.io/badge/status-experimental%20alpha-orange)](#important) [![License](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

[English](#whats-new-in-this-fork) · [Français](#français) · [Download / Télécharger](https://github.com/mindbreaker2/ambihue-sync/releases)

An unofficial fork of [doc-clemens/ambihue-sync](https://github.com/doc-clemens/ambihue-sync), an excellent Android TV app that reads a Philips TV’s Ambilight colours and sends them to Philips Hue lights through the Hue Bridge. Synchronisation runs **on the television**, without a PC, a home automation server or a cloud service.

This fork focuses on **remote-control navigation, local lamp placement and easily accessible synchronisation settings**. The Hue Bridge is still required.

<p align="center"><img src="docs/screenshots/fork-tv-settings.png" width="900" alt="French TV-mode settings UI with synchronisation mode, light strip and room controls"></p>
<p align="center"><sub>Current fork UI, rendered in a WebKit browser at 1920 × 1080 with simulated data (scaled to 1280 × 720). Not a photograph or a physical Android TV capture. The room, bridge and update rate shown are examples.</sub></p>

## What's new in this fork

| Feature | Original app | This fork |
|---|---|---|
| Setup and settings | Phone via QR code | Settings directly on the TV with the remote; phone QR remains optional |
| Enable / disable synchronisation | Sync mode in phone settings | Dedicated on/off control on TV home screen; restores previous active mode |
| Lamp positions | Positions from the Hue Entertainment area | Local X/Z adjustment, room diagram, quick position presets, save and reset per supported lamp |
| Hue Entertainment configuration | Defined in Hue | Still defined in Hue; local position overrides leave the bridge configuration unchanged |
| Colour and movement | Brightness and existing smoothing engine | Exposed brightness, saturation and smoothing controls; Cinema (150 ms) and Game (60 ms) presets |
| Language | English and German | English, German and French |
| Sync reliability | Basic stream and frame handling | Valid-black frame handling, stale-input recovery, stricter stream ownership and area-limited restoration |
| App identity | Original package and port | Separate test package and local port 8100; independent pairing and preferences |

### Place your lights without changing Hue

<p align="center"><img src="docs/screenshots/fork-tv-positions.png" width="900" alt="TV-mode lamp position editor showing editable example Play lights, protected gradient strip, room map, sliders, save and restore"></p>
<p align="center"><sub>Actual fork HTML/CSS and JavaScript rendered with synthetic example lamps. No real Hue bridge or private network details are used.</sub></p>

Choose a lamp and fine-tune its horizontal (**X**, left −1 to right +1) and vertical (**Z**, bottom −1 to top +1) position. Save the mapping in AmbiHue Sync, or restore its original Hue position. Depth is not used by the colour mapper. Multi-channel devices and gradient strips retain their existing geometry. The Hue Entertainment area defines membership and remains unchanged.

**Cinema · 150 ms / Game · 60 ms** adjust the smoothing setting only. They are not timing measurements and do not guarantee 60 Hz, 120 Hz or 144 Hz synchronisation; actual update cadence and latency depend on the TV, Ambilight API, Hue Bridge, network and light strip mode. The upstream engine targets about 25 updates/s in the normal Entertainment path. Gradient strip *Fast* uses fewer colour segments; *Precise* uses five colour points and may be slower.

<p align="center"><img src="docs/screenshots/fork-phone-profiles.png" width="300" alt="Scrolled mobile settings page showing brightness, saturation, smoothing and Film or Game presets"></p>
<p align="center"><sub>Current phone-mode UI, 430 × 932 WebKit viewport scrolled to the response presets; synthetic values, not a physical phone screenshot.</sub></p>

## Requirements

- Philips Android TV or Google TV with compatible Ambilight API (Android 8 / API 26 minimum).
- A square Philips Hue Bridge with colour lamps and a **Hue Entertainment area** created in the Hue app.
- TV, Hue Bridge and optional configuration phone on the same local network.

<h2 id="important">Important · experimental alpha</h2>

> **Compatible hardware testing is still needed.** The APK has been built and checked for signing and alignment, with automated position, lifecycle, TV/phone web UI tests and Android lint. Actual Philips TV/Hue behaviour, latency, remote focus and image colour accuracy are not yet verified on physical hardware.
>
> The fork has its own package, `io.github.doc_clemens.ambihue.tristan`. It uses local web port `8100` and does not import the original pairings. **Stop or disable the original app before opening/pairing the fork**. Both apps use a foreground service and boot receiver; only one synchronisation app can control a Hue Entertainment area at a time. Stop the fork before re-enabling the original.

### Install

1. Download `AmbiHueSyncTV-0.9.0-tv-alpha.1.apk` from the fork's [alpha release](https://github.com/mindbreaker2/ambihue-sync/releases/tag/tv-alpha-0.9.0.1).
2. On the TV, enable developer options (usually *Settings → System → About → Build*, press seven times), then enable USB/Network debugging. The exact menus vary by TV.
3. Install ADB on your computer. Replace `TV_IP` in the commands with the TV’s actual local address, approve the connection prompt on your TV, then install:
   ```bash
   adb connect TV_IP:5555
   adb install -r AmbiHueSyncTV-0.9.0-tv-alpha.1.apk
   ```
4. Open **AmbiHue Sync TV**, then choose *Settings on TV*. Pair the Hue Bridge (physical button), choose the existing Entertainment area, pair the TV with its displayed code, set screen size and test with Ambilight on. Or scan the optional QR code on a phone.

The local release APK has a new fork-specific signing key. An Android update requires the same package and signing certificate. A debug/CI build with a different signature cannot replace the signed alpha with `adb install -r`. Do not uninstall a working version just to bypass this check without considering the loss of that app’s settings/pairings.

### Build and privacy

Open `android/` in Android Studio or build with JDK 17, Android SDK 34 and compatible Gradle (`gradle --no-daemon assembleRelease`). CI/debug builds may use a different signing key; the fork's release private key is not distributed.

Settings on the TV use loopback. The optional phone page uses port 8100 and the QR token; keep both on your LAN. Do not expose the port to the Internet or share the QR token. The app does not modify Hue position/zone configuration when saving a local position.

---

## Français

**L’Ambilight sur l’écran, les couleurs Hue autour de vous, les réglages au bout de la télécommande.**

Ce fork expérimental d’[AmbiHue Sync par doc-clemens](https://github.com/doc-clemens/ambihue-sync) conserve la synchronisation locale : l'application lit les couleurs de l'Ambilight et les transmet au pont Hue directement depuis le téléviseur Android/Google TV. Aucun PC, serveur Home Assistant ou service cloud n'est nécessaire.

| Original | Nouveautés du fork |
|---|---|
| Assistant de configuration sur téléphone | Accès aux réglages directement sur la TV : navigation à la télécommande, QR facultatif |
| Modes dans les réglages | Bouton activer/désactiver sur l’écran principal de la TV, avec restauration du mode actif précédent |
| Positions de la zone Hue | Carte des lampes, réglage X/Z local, raccourcis de position, enregistrement et restauration de la position Hue |
| Luminosité et moteur de lissage | Luminosité, saturation, lissage réglable et profils **Film 150 ms / Jeu 60 ms** |
| Anglais / allemand | Français, anglais, allemand |
| Gestion du flux d’origine | Images noires valides préservées, détection de données périmées, vérification de propriété du flux et restauration limitée à la zone |

Le pont Hue et une zone de divertissement déjà créée dans Hue restent nécessaires. Seules les lampes à canal unique compatibles disposent de positions locales modifiables ; les rubans gradient et autres géométries multicanal gardent leur placement d’origine. X représente gauche/droite, Z bas/haut, sans modification de la zone Hue physique.

Les profils Film/Jeu définissent **uniquement la durée du lissage**, pas la latence mesurée ni un rafraîchissement à 144 Hz. Les performances réelles dépendent du téléviseur, du pont Hue et du mode de ruban. Le premier build alpha a passé les tests automatisés, la compilation, le lint et la vérification de signature d'APK, mais n'a pas encore été testé sur une TV Philips physique avec des lampes Hue.

### Installation de l’alpha

- Télécharger [`AmbiHueSyncTV-0.9.0-tv-alpha.1.apk`](https://github.com/mindbreaker2/ambihue-sync/releases/tag/tv-alpha-0.9.0.1), puis l’installer par ADB (commandes ci-dessus) sur une Philips Android/Google TV compatible, Android 8 ou plus récent.
- **Arrêter ou désactiver l’app originale avant de lancer et configurer le fork.** Une seule app doit piloter une même zone Hue à la fois. Le fork utilise un package séparé et ses propres associations ; il ne remplace pas l'app originale. Pour revenir à l'original, arrêter le fork d'abord.
- Depuis **AmbiHue Sync TV**, ouvrir les réglages TV, associer le pont Hue et choisir la zone de divertissement, associer le téléviseur, vérifier la diagonale et lancer le test Ambilight. Le QR reste disponible pour la configuration mobile.
- Maintenir le port local 8100 et le jeton du QR sur le réseau privé. Une mise à jour Android doit être signée avec le même certificat ; une version CI/debug signée différemment n'est pas interchangeable.

## Credits and license / Crédits et licence

- Original project: [doc-clemens/ambihue-sync](https://github.com/doc-clemens/ambihue-sync). Copyright © 2026 doc-clemens.
- TV pairing scheme based on [Pylips](https://github.com/eslavnov/pylips), credited by the upstream author.
- Fork: [mindbreaker2/ambihue-sync](https://github.com/mindbreaker2/ambihue-sync).
- Released under the original [MIT license](LICENSE).

<sub>Unofficial community project, not affiliated with or endorsed by Philips, TP Vision or Signify. Philips, Ambilight and Hue are trademarks of their respective owners. Projet communautaire non officiel, sans affiliation ni approbation par leurs marques.</sub>
