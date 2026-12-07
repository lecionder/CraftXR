# CraftXR

**Minecraft: Java Edition in VR, standalone on Meta Quest.** CraftXR is a launcher for Meta Quest headsets
(developed on a **Meta Quest 3S**). A normal 2D Horizon OS panel handles sign-in, versions, mods and settings.
PLAY starts Minecraft + Fabric + Vivecraft right on the headset, in VR. No PC is involved at runtime.

- Players sign in with their own Microsoft account, which proves they own Minecraft: Java Edition.
- Game files come only from Mojang's official servers, and only after that check.
- CraftXR never ships or redistributes game files, and it does not bypass ownership checks.

> **Status: early development (Milestone 5).** Minecraft 1.21.1 runs in VR on a Quest 3S with the full
> stack below. Microsoft sign-in works up to Mojang's final step and is waiting for Mojang to approve
> CraftXR's app ID, so **public builds cannot install the game yet**. See [`docs/ROADMAP.md`](docs/ROADMAP.md).

---

## Design

<p align="center"><img src="docs/images/launcher-layout.svg" width="720" alt="Schematic drawing of the CraftXR launcher: a sidebar on the left (Home, Mods &amp; packs, Account, Versions, My worlds, Settings), a purple header, the instance card with the PLAY button, a status card and a news card"></p>
<p align="center"><sub>Schematic drawing of the home screen (not a screenshot).</sub></p>

### Flatscreen first
The launcher is a genuine 2D panel (`LauncherActivity`). You can resize it and keep it open next to other
apps, like any Horizon OS window. It is not a fake panel drawn inside a VR scene. VR only starts when you press
PLAY. The game runs in its own process (`:game`), so quitting Minecraft never takes the launcher down.

### Visual language
- **Dark surfaces, purple → blue accents.** Background `#0A0A12`, cards `#14141F`, accents `#8B5CF6` → `#3B82F6`.
  Status colours appear only where they carry meaning: ready, running, warning, error.
- **Rounded glass cards.** 20 dp corners, 16 dp gaps, a thin outline instead of heavy shadows.
- **Built for a controller pointer.** Every target is at least 44 dp and has clear hover and focus states.
  The default panel size is 1024 × 640 dp.
- **Own widgets only.** Buttons, dialogs, toasts, menus, switches, sliders, segmented controls, chips, text
  fields and spinners (`launcher/ui`) are all CraftXR's own. There are no Material or system dialogs, so every
  surface looks the same.
- **Turkish and English**, following the system language or chosen in Settings.

### Screens
| Screen | What it does |
|---|---|
| **Home** | Instance picker, PLAY (turns into a red STOP while the game runs), download progress with retry and cancel, status card (ready, running, last played, account), news. |
| **Mods & packs** | Search Modrinth (and CurseForge with an API key) for Fabric mods, modpacks, resource packs and shaders. Install, update and remove per instance; runs a compatibility check before PLAY. |
| **Account** | Microsoft device-code sign-in (code, link and QR), skin preview front and back, look up any player's skin. |
| **Versions** | Instances: create, rename, memory per instance, import and export, delete (guarded). |
| **My worlds** | Worlds with play time and backups (automatic and manual, restore), servers, screenshots. Tap a world to open Minecraft straight into it. |
| **Settings** | Performance profiles (Battery, Balanced, Quality, Custom), render scale, refresh rate, render and simulation distance. VR comfort: turning, seated, smooth-only movement, move where you look, vignette, left-handed. Memory, performance mods, 3D menu world, language. |
| **Diagnostics** | Launcher and game logs and crash reports: view, copy, share. Crash advice in plain words. |

### In the game: CraftXR Tools
A small Fabric mod adds VR-native tools that work without taking off the headset:
- **CraftXR Menu** on Vivecraft's radial menu: quick settings, performance overlay and tools.
- **Wrist watch** on the left wrist, placed automatically from Vivecraft's own arm model. It fades in when you
  look at it and shows the time, FPS, battery and the in-game day, time and direction.
- **Camera** that floats in the world: a handheld or fixed view, a first-person lens, FOV and smoothing,
  photos and video recording. The controls sit on the camera itself and you grab it by its handles.

---

## Performance

<p align="center"><img src="docs/images/startup-time.svg" width="760" alt="Bar chart: CraftXR start time on Meta Quest 3S fell from 47.0 s to 28.0 s from launch to a usable VR menu. The world backup no longer runs before the game (5.6 s to 0.2 s) and Vivecraft's 3D menu world is off by default (14.1 s to 1.0 s). The Java, mod-loading and resource phases stay about the same."></p>

Measured on a Meta Quest 3S (7 December 2026) from the game's own logs, one run each. Setup: Minecraft 1.21.1 +
Fabric 0.20.1 + Vivecraft 1.3.15 + Sodium. "After" also has Lithium and FerriteCore.

| Phase (seconds) | Before | After | What changed |
|---|---:|---:|---|
| Prepare + world backup | 5.6 | 0.2 | The automatic world backup runs alongside the boot and uses fast compression. A copy the game wrote into meanwhile is dropped. |
| Java + Fabric start | 2.3 | 2.1 | |
| Mods + Minecraft bootstrap | 13.8 | 13.4 | |
| Window, textures, sounds | 11.2 | 11.4 | |
| VR start + menu ready | 14.1 | 1.0 | Vivecraft's 3D menu world (≈11 s of every CPU core and ≈150 MB) is off by default; switch it on in Settings. |
| **Total** | **47.0** | **28.0** | |

What else is tuned for the Quest:
- **Performance mods.** Sodium (rendering), Lithium (game logic and the singleplayer server) and FerriteCore
  (memory) are installed by default.
- **Graphics stack.** MobileGlues (desktop OpenGL on GLES 3.2) and LWJGL 3.3.3, built from source for arm64.
- **Refresh rate and comfort.** Refresh rate (72, 90 or 120 Hz), render scale and distances come from the
  launcher's performance profile.
- **Automatic advice.** After a session, the launcher compares the measured frame rate with the refresh rate and
  suggests lighter or heavier settings.

### Compared with QuestCraft
These numbers come from the logs of real sessions on one Meta Quest 3S (Horizon OS build of 30 November 2026,
December 2026), not from a controlled benchmark.
- The setups differ: QuestCraft ran with its own mod sets, and each row is a single run.
- Treat the table as a first impression; a controlled test (same version, same mods, several runs) is still to do.
- No public measurements of QuestCraft start times were found to compare with.

**Opening the launcher** (tap the app → menu visible)

| | Time |
|---|---:|
| QuestCraft 6.0.0 (Unity VR menu) | ~6 s (from the system log, approximate) |
| CraftXR (2D panel) | 0.8 s |

**Starting the game** (from Fabric starting to load; "game window" is when Minecraft's render thread starts)

| Session | Setup | Game window | VR ready | Outcome |
|---|---|---:|---:|---|
| QuestCraft, Dec 4 #1 | 1.21.5, Quasar pack (190 mods) | 39 s | – | Did not reach VR |
| QuestCraft, Dec 4 #2 | 1.21.5, Quasar pack (190 mods) | 25 s | 64 s | Played ~10 min |
| QuestCraft, Dec 6 | 1.21.5, Quasar pack (190 mods) | – | – | Closed during startup |
| QuestCraft, Dec 8 | 1.21.1, default mods (84 incl. Fabric API modules), 2 GB | 23 s | – | Closed 2 s after the window opened (GPU page fault) |
| CraftXR, Dec 7 | 1.21.1, Vivecraft + Sodium, Lithium, FerriteCore (26), 4 GB | 13 s | 26 s | Played; every session that evening reached VR |

The only like-for-like figure is the same Minecraft version, 1.21.1, up to the game window: 23 s for QuestCraft against
13 s for CraftXR, with QuestCraft loading more mods.

---

## How it works

```
2D panel (LauncherActivity)                   :game process
  sign-in · versions · mods · settings  ──►   GameService: JRE 21 + Fabric (Knot) + Minecraft + Vivecraft
                                                 │  OpenGL → MobileGlues → GLES 3.2
                                                 │  OpenVR → OpenComposite → OpenXR (Meta runtime)
                                              GameActivity (immersive) opens when Vivecraft connects to VR
```

- **One OpenXR session per process.** Vivecraft (through OpenComposite) owns it.
- **Java 21 ARM64 runtime.** Loaded by `libcraftxr.so` inside the app process.
- **Upstream Vivecraft from Modrinth.** No fork is needed. CraftXR's OpenComposite patches handle EGL capture,
  eye FOV changes and interfaces the Quest does not provide.

Details are in [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## Building

The machine needs no standalone JDK or Android SDK: the build uses the toolchain bundled with Unity 2022.3.62f3.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/gradle.ps1 test assembleDebug
```

Native libraries (MobileGlues, LWJGL, OpenComposite) have their own scripts in `tools/`; see [`CLAUDE.md`](CLAUDE.md).
Sign-in needs your own Mojang-approved Azure app ID in `android/secrets.properties`; see
[`docs/MICROSOFT_AUTH.md`](docs/MICROSOFT_AUTH.md).

## License

CraftXR's own code is under the MIT License (`LICENSE`). Third-party components keep their own licenses.
- MobileGlues and OpenAL Soft are LGPL and ship as separate, replaceable libraries.
- VR uses OpenComposite (GPL-3.0) inside `libopenvr_api.so`, so **APK builds that include it are distributed under
  GPL-3.0 terms**. The full source is in this repository, together with the pinned upstream sources; see
  [`docs/THIRD_PARTY.md`](docs/THIRD_PARTY.md).

Not affiliated with Mojang Studios or Microsoft. "Minecraft" is a trademark of Mojang Studios. No game files are
included; you need a Microsoft account that owns Minecraft: Java Edition.
