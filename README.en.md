<div align="center">

<img width="150" src=".github/images/icon.svg" alt="BrasilLauncher icon">

# BrasilLauncher

> [!WARNING]
> **⚠️ NOTICE ABOUT THIS FORK**
>
> This repository is a temporary fork of the [original BrasilLauncher](https://github.com/MatheusTGP/BrasilLauncher-Android), a project developed by Matheus. The changes here are intended to fix issues and add improvements that are not yet available in the original project. Once those fixes and improvements are incorporated upstream, this fork may become obsolete and stop receiving updates. Please follow the [original repository](https://github.com/MatheusTGP/BrasilLauncher-Android) for the official, up-to-date version. This fork is not intended to permanently replace the original project.

### Minecraft: Java Edition on your Android phone — simple, fast and fully translated.

[![License: GPL v3](https://img.shields.io/badge/license-GPL%20v3-blue.svg)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![ABIs](https://img.shields.io/badge/ABIs-arm64%20%7C%20arm%20%7C%20x86__64%20%7C%20x86-informational)
![Languages](https://img.shields.io/badge/languages-9-orange)
![Minecraft](https://img.shields.io/badge/Minecraft-Alpha%20%E2%86%92%2026.4-62B47A)

**[Download](../../releases)** · **[Features](#-features)** · **[Screenshots](#-screenshots)** · **[Checklist](#-checklist)** · **[Renderers](#-renderers)** · **[Build](#-build-from-source)** · **[FAQ](#-faq)** · **[Português](README.md)**

<br>

<img src="docs/screenshots/01-inicio.jpg" width="900" alt="BrasilLauncher home screen">

</div>

---

## ✨ What is it

**BrasilLauncher** is a **Minecraft: Java Edition launcher for Android**, made by
[Matheus TGP](https://www.youtube.com/@matheustgamerproofc), with a Brazilian-Portuguese-first interface (translated into 9 languages)
that aims to be **easy to use** without giving up advanced features. It runs old versions (Alpha, Beta, 1.0) up to the newest
(**26.x**), with mods, modpacks, customizable on-screen controls and several renderers so you can pick the best one for your device.

> ⚠️ **Unofficial version**, modified from [ZalithLauncher](https://github.com/ZalithLauncher/ZalithLauncher) (MovTery), which in turn
> grew out of [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher). It is not affiliated with Mojang or Microsoft.
> To play with a Microsoft account you need to own **Minecraft: Java Edition**.

## 📥 Download and install

1. Open **[Releases](../../releases)** and download the APK of the latest version.
2. Pick the right file:

   | File | For |
   |---|---|
   | `BrasilLauncher-x.y.z-arm64-v8a.apk` | **Almost every modern phone** (64-bit). Start with this one. |
   | `BrasilLauncher-x.y.z-armeabi-v7a.apk` | Old 32-bit phones |
   | `BrasilLauncher-x.y.z-x86_64.apk` / `-x86.apk` | Emulators and some tablets |
   | `BrasilLauncher-x.y.z.apk` | Universal (all architectures in one file, the largest) |

3. Install the APK (Android will ask to allow installs from this source).
4. On first launch the app unpacks its components (Java and libraries). It takes a moment, **first run only**.

Every release includes a **`SHA256SUMS.txt`** so you can verify the APKs.

**Requirements:** Android 8.0 or newer, **4 GB of RAM or more** recommended (the more the better) and free storage: the game and the bundled JREs take a few GB.

## 📸 Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/01-inicio.jpg" width="440" alt="Home"></td>
    <td align="center"><img src="docs/screenshots/02-versoes.jpg" width="440" alt="Versions"></td>
  </tr>
  <tr>
    <td align="center"><b>Home</b><br>Greeting, active account, renderer, news and the Play button.</td>
    <td align="center"><b>Versions</b><br>Download releases, snapshots, beta, alpha, specials and Rust.</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/07-servidores.jpg" width="440" alt="Servers"></td>
    <td align="center"><img src="docs/screenshots/11-jogo-toque-horizon.jpg" width="440" alt="In game"></td>
  </tr>
  <tr>
    <td align="center"><b>Servers</b><br>List with search, edition, sorting and categories (Pvp, Skyblock...).</td>
    <td align="center"><b>In game</b><br>Minecraft 1.20.1 with Horizon touch: joystick, attack, jump, sneak and sprint.</td>
  </tr>
</table>

➡️ More screenshots (Instances, Mods, Textures, Skin Studio, Accounts, Renderer, Settings and the first run) in **[docs/screenshots](docs/screenshots/README.md)**.

## 🎮 Features

**Versions and instances**
- Official releases, snapshots, old versions and Mojang's **joke editions** (Potato, Craftmine, Infinite...).
- **Forge, NeoForge (including 26.x), Fabric, Quilt and OptiFine** in one tap (if a loader fails it shows a warning and you can retry), plus **LabyMod** (experimental).
- Editable instances: icon, name, Java, arguments, `options.txt`, servers and worlds, with per-instance **isolation**.
- Android home-screen shortcut to open an instance directly, with its icon.
- **Run `.jar`** files: run installers (OptiFine, Forge, Fabric...) right from the phone.

**Mods, modpacks and content**
- Download **mods, resource packs and shaders from Modrinth and CurseForge** straight into an instance, with dependency handling.
- Install **modpacks** (Modrinth and CurseForge) or import `.mrpack` / `.zip`: the launcher builds the ready-to-play instance.
- **Server** list with search, filters, ping and banners, plus a button to send a server to an instance.
- **Play with friends (LAN)** on the same Wi‑Fi or remotely (by code), with no port forwarding.

**Accounts and skins**
- **Offline** account (with your own skin, even on LAN), **Microsoft** account and **authentication-server login** (authlib-injector).
- **Cape and skin gallery** for offline accounts: the cape shows in game, even on LAN.
- **Skin Studio**: a skin editor with a 3D preview, and skin lookup by player name.
- Texture viewer and world tools.

**Controls**
- **Horizon touch** (default): touch controls designed for Minecraft, with a joystick that does not jitter and action buttons in the right places.
- On-screen controls with many layouts, a **full editor** (multi-select, undo/redo, align and distribute), a **Bedrock** button style,
  keyboard, virtual joystick, gesture **touchpad** and a customizable mouse cursor.
- **Gamepad**, **gyroscope** (sensitivity, smoothing, axis inversion) and physical mouse and keyboard support.

**Performance**
- **Automatic renderer choice** according to the Minecraft version.
- **Power-saver mode** (less heat and battery), **custom resolution**, FPS limit and **Low / Medium / High** profiles with OptiFine tweaks.
- Java garbage collector tuned for fewer stutters and **fast file verification** (does not re-read the whole game on every launch).

**Look and languages**
- A new splash and first-run install screen in the game's style, plus pixel-art "nothing here" notices on empty screens.
- **Classic** (Minecraft) theme by default, 13 theme colors, light mode, dark mode and **AMOLED black**, home backgrounds and an option to use a **Minecraft-style font** across the whole app.
- Translated into **Portuguese**, English, Arabic, German, French, Russian, Vietnamese and Chinese (Simplified and Traditional).

## 🖼️ Renderers

The renderer is the "translator" between Minecraft's OpenGL and your phone's GPU. The launcher's **Renderer** screen explains each one in
plain language and shows which versions it suits. When in doubt, leave it on **Auto**.

| Renderer | Minecraft versions | What for |
|---|---|---|
| **Auto** | chosen per version | Recommended: Krypton up to 1.12.2 and MobileGlues from 1.13 on |
| **Krypton** (NG-GL4ES) | all | All-rounder: good compatibility on most devices |
| **MobileGlues** | 1.17 or newer | OpenGL 4.0; required on 26.2+ and good for shaders |
| **GL4ES** | up to 1.16 | Weak devices and old versions |
| **LTW** | 1.17 or newer | Thin, light and fast translator (experimental) |
| **VulkanZink / Kopper Zink** | all | Through Vulkan (Mesa 25 and Mesa 26.3), on devices with a good driver. The 60 FPS cap goes away with in-game VSync off |
| **VirGL** | all | Alternative path |

## ✅ Checklist

**Working today**
- [x] Releases, **snapshots**, beta and alpha, up to **26.4**
- [x] **Modpacks** from Modrinth and CurseForge (install and `.mrpack` / `.zip` import)
- [x] Forge, NeoForge (26.x), Fabric, Quilt and OptiFine
- [x] Mods, resource packs and shaders from Modrinth and CurseForge
- [x] Offline, Microsoft and authlib-injector accounts; skins and **capes** for offline accounts
- [x] Horizon touch, customizable controls, gamepad and gyroscope
- [x] Automatic renderer (Krypton up to 1.12.2, MobileGlues from 1.13 on)
- [x] Servers with search and category filters
- [x] Play with friends (LAN) and 9 languages

**In progress / to do**
- [ ] Releases published on GitHub (per-architecture APKs + `SHA256SUMS.txt`)
- [ ] Show names next to the loader icons when installing mods
- [ ] Translate the new screens into every language (today only Portuguese and English)
- [ ] Stable LabyMod (experimental) on old versions
- [ ] "Minecraft in Rust" engine (experimental)

## 🧩 Build from source

**You need:** Android Studio (or just Gradle), **JDK 21**, Android SDK 36 and **NDK 27.3.13750724**.

```bash
# 1) The LWJGL jars the app embeds (generated from jre_lwjgl3glfw/)
./gradlew :jre_lwjgl3glfw:lwjgl-3.3.3:jar :jre_lwjgl3glfw:lwjgl-3.4.1:jar

# 2) Debug APK
./gradlew :BrasilLauncher:assembleDebug
```

> Use **JDK 21**: JDK 25 does not work with the project's Gradle version.

**Release signing.** With no setup, the release APK is signed with the debug key (it runs, but it is not the official one). To sign with your
own key, create `keystore.properties` in the project root (already in `.gitignore`):

```properties
storeFile=my-release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

**CurseForge.** CurseForge mod search needs an API key: put it in `curseforge_key.txt` at the root (in `.gitignore`) or in the
`CURSEFORGE_API_KEY` environment variable. Without it everything else works and CurseForge search is turned off.

**The Rust engine.** The `RustEngine` module (an experimental "Minecraft in Rust") produces its binaries with `RustEngine/tools/sync_engine.py`;
they are not part of the repository.

### Project layout

| Folder | What it is |
|---|---|
| `BrasilLauncher/` | The app: screens, accounts, instances, the game engine (JVM, input, renderers) and native C code (`src/main/jni`) |
| `jre_lwjgl3glfw/` | GLFW/LWJGL layer for Android (produces the `merged-modules` jars) |
| `SkinStudio/`, `TextureViewer/`, `MeshViewer/`, `WorldManager/` | Skin, texture, 3D mesh and world modules |
| `RustEngine/`, `RustEngineDemo/` | The experimental Rust engine and its demo app |

## ❓ FAQ

**Do I need to buy Minecraft?** To play online and with a Microsoft account, yes. With an offline account you can play locally and on
servers that allow it.

**The game stutters or is slow. What can I do?** Try, in this order: (1) the **Auto** renderer; (2) **Power-saver mode** in Settings;
(3) a shorter render distance; (4) the **Low** profile in the instance's Performance tab. If it still struggles, open an
[issue](../../issues) with your `latestlog.txt`.

**Which renderer is best?** It depends on the device and version. **Auto** already picks a good default; the Renderer screen explains the alternatives.

**Does it work on an emulator?** The launcher opens, but MobileGlues does not run on emulators (use Krypton or GL4ES).

**Where are the game files?** In the game folder (`.minecraft`) inside the app data; you can change it in Settings.

**Can I use LabyMod?** There is an **experimental** LabyMod 4 install (build 4.0.2) for some versions. It downloads everything from LabyMod's own
servers and may still fail on older versions.

## 🤝 Contributing

Ideas, bug reports and translations are very welcome. Open an [issue](../../issues/new/choose) (there are templates for bugs and
suggestions) or a pull request. Translations live in `BrasilLauncher/src/main/res/values-*/strings.xml`.

## 💚 Support the project

Enjoying it? Check out the [YouTube channel](https://www.youtube.com/@matheustgamerproofc) and support the project at
[buymeacoffee.com/matheustgp](https://buymeacoffee.com/matheustgp).

## 📜 License and credits

BrasilLauncher is free software under the **GNU GPL v3** (see [`LICENSE`](LICENSE)). It is built on the work of many open-source
projects: **ZalithLauncher** and **ZalithLauncher 2** (MovTery), **PojavLauncher**, **Amethyst**, **MobileGlues**, **LTW**,
**NG-GL4ES**, **SimpleFPEWrapper**, **GL4ES**, **Mesa**, **ANGLE**, **LWJGL**, **SDL**, **OpenAL Soft**, **OpenJDK**, **Monocraft** (font),
**authlib-injector**, **Terracotta/EasyTier** and many more.

➡️ The full list, with each license and source link, is in **[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)** and on the app's **About** screen.

> **Minecraft** is a trademark of Mojang Synergies AB. BrasilLauncher is not affiliated with, approved or endorsed by Mojang or Microsoft and
> **does not distribute the game**: Minecraft's files are downloaded from Mojang's official servers. **LabyMod** is a trademark of LabyMedia
> GmbH, which has no relation to this project.
