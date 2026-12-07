# CraftXR — guide for Claude Code

CraftXR is a standalone Meta Quest 3S app that launches **Minecraft: Java Edition in VR**.
It opens as a genuine **2D Horizon OS panel** (the launcher), and PLAY hands off to a separate
**immersive activity** where Minecraft + Fabric + Vivecraft (OpenXR) run. No PC is involved at runtime.

Read `docs/ARCHITECTURE.md` before changing module boundaries, and `docs/ROADMAP.md` for what is done.

## Non-negotiables

- **Flatscreen first.** `LauncherActivity` is a normal 2D activity (MAIN + LAUNCHER, *no*
  `com.oculus.intent.category.VR`). Never fake the launcher as a canvas inside an immersive scene.
- **Immersive work lives in `GameActivity`** (`:game` process, VR category). Minecraft boots in `GameService`
  (same process, no window) behind the panel's loading screen; GameActivity opens when Vivecraft connects
  (OpenComposite patch 0008 → `OpenVrHost.awaitActivity`). Exiting Minecraft ends that process; the launcher
  panel survives because it is in a different process.
- **One OpenXR session per process.** Vivecraft (inside the JVM) owns it. Nothing else in `:game`
  may create an XR session (this is why Unity is not in the runtime path — see ARCHITECTURE).
- **No Mojang files in the repo or APK.** Game jars/assets/libraries are downloaded at runtime from
  Mojang's servers, only after Microsoft sign-in confirms ownership.
- **Licenses.** Pojlib and QCXR-XR-Wrapper are LGPL-3.0. Any code copied/adapted from them keeps its
  header and goes in a module that is distributed under LGPL-3.0 terms; record it in
  `docs/THIRD_PARTY.md`. Do **not** ship LightThinWrapper (`libltw.so`, PolyForm Shield) — see THIRD_PARTY.
- Never claim something works on a headset unless it was run on one. Say "builds + unit-tested" otherwise.

## Repository layout

```
CLAUDE.md                 this file
docs/ARCHITECTURE.md      components, process model, data layout, version matrix
docs/ROADMAP.md           milestones and status
docs/THIRD_PARTY.md       upstream licenses & attribution obligations
tools/gradle.ps1          build entry point (uses Unity's bundled JDK/SDK/Gradle)
android/                  Gradle root (AGP 7.4.2, Gradle 7.5.1, JDK 11)
  app/                    dev.craftxr.launcher — launcher, settings, downloads, diagnostics, GameActivity
  core/                   dev.craftxr.core — config, logging, crash reports, paths, launch contract,
                          download/ (engine), error/ (UserError mapping)
  minecraft/              dev.craftxr.minecraft — version manifest, supported versions, instances, install state
  vr/                     dev.craftxr.vr — device detection, VrRuntime contract (OpenXR prep in M5)
unity/                    reserved; optional VR loading environment (not in the runtime path)
upstream/                 git-ignored read-only clones of Pojlib / QCXR-XR-Wrapper for reference
```

Package/application id: `dev.craftxr`. Java 11 source level. ABI: `arm64-v8a` only.

## Build & test

The machine has **no standalone JDK or Android SDK**. Builds use the toolchain bundled with
Unity 2022.3.62f3 (OpenJDK 11.0.14, SDK platforms 34–36, build-tools 34.0.0, NDK r23b, Gradle 7.5.1).

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/gradle.ps1 test assembleDebug
```

- APK: `android/app/build/outputs/apk/debug/app-debug.apk`
- Unit tests: `core` and `minecraft` (pure-Java classes; keep Android APIs out of tested code).
- Native code: `app/src/main/jni` (ndk-build). `tools/gradle.ps1` points Gradle at a junction
  `android/.toolchain/ndk-r23b` because ndk-build.cmd breaks on the space in "Program Files".
- Third-party native libs: `tools/fetch-toolchain.ps1` once (NDK r27d/CMake/Ninja into
  `android/.toolchain`), then `tools/build-mobileglues.ps1` and `tools/build-lwjgl.ps1` (CMake project
  `android/native/lwjgl`, libffi config in `android/native/lwjgl/config`; also FreeType + OpenAL Soft) → `android/native-out/arm64-v8a`
  (git-ignored, packaged via jniLibs). Without them the app still builds; the self-test skips those stages.
- `libopenvr_api.so` (VR): `tools/build-opencomposite.ps1` (needs Python 3) → OpenComposite (GPL-3.0) + glue in
  `android/native/opencomposite`; the exports are limited by `exports.map`. Shipping it makes the APK GPL-3.0 (THIRD_PARTY).
- `libglfw.so` (`app/src/main/jni/glfw`) is CraftXR's own GLFW 3.4 API for LWJGL; it must export every
  `glfw*` function LWJGL's `GLFW` class resolves (LWJGL fails at class init otherwise).
- libffi closures need executable memory: keep `FFI_MMAP_EXEC_WRIT 1` (malloc'd closures segfault).
- Install on headset: `adb install -r <apk>` with the `adb.exe` in Unity's `SDK/platform-tools`.
- "Exception while marshalling … package.xml. Probably the SDK is read-only" warnings are harmless
  (the SDK lives under Program Files).
- From the Bash tool, run the script through `powershell -NoProfile -ExecutionPolicy Bypass -File`
  and redirect output to a file; PowerShell's native-stderr wrapping hides Gradle errors otherwise.
- Upgrading AGP to 8.x requires JDK 17 → needs a standalone JDK install (ask the user first).

## Secrets

- Microsoft client ID: `android/secrets.properties` → `BuildConfig.MSA_CLIENT_ID` (see docs/MICROSOFT_AUTH.md).
  Never commit it, never hardcode another launcher's ID, never log tokens.
- Account data: `filesDir/auth/account.bin`, encrypted via `KeystoreCipher`.
- CurseForge API key (content browser): `android/secrets.properties` `craftxr.curseforgeApiKey` →
  `BuildConfig.CURSEFORGE_API_KEY`. Never commit it. Without it the browser is Modrinth-only. Files whose author
  forbids third-party downloads (`downloadUrl` null) are never fetched another way.

## Conventions

- Log through `dev.craftxr.core.Log` (sinks: logcat `CraftXR/<tag>`, `logs/latest.log`, `logs/game/latest.log`).
- Persist settings only via `ConfigStore`/`LauncherConfig`; add fields with defaults, clamp in `sanitize()`.
- Background work: launcher uses a single-thread executor + main `Handler`; no network on the UI thread.
- All file downloads go through `DownloadManager` via the app's `Downloads` coordinator (one batch at a time).
  Always pass a SHA-1 when the source publishes one.
- Show failures with `ErrorDialogs.show(activity, throwable, retry)` — never raw exception text alone.
- Instances: mutate only through `InstanceStore`; it guards deletes to `instances/`.
- Unit tests needing HTTP use `TinyHttpServer` (core tests); `com.sun.net.httpserver` is not on
  Android's unit-test classpath.
- HTTP APIs go through `core.net.Transport` (fake it in tests with minecraft's `FakeTransport`).
- Game files only via `InstallPlanner` for a signed-in owner; metadata may be fetched anonymously.
  Sole exception (owner-approved 2026-12-06): `tools/dev-import-minecraft.ps1` copies the owner's own PC install to the
  headset and the **debug-only** `dev_play_offline` path verifies (never downloads) Mojang files and launches an offline
  singleplayer session. Keep it out of release builds (every entry checks `BuildConfig.DEBUG`); in debug builds, signed
  out, PLAY offers it when the instance's version jar was imported (owner-requested 2026-12-06). Imported files never
  enter the repo/APK.
- Live API check (metadata only): `tools/gradle.ps1 :minecraft:testDebugUnitTest -Pcraftxr.live=true --tests '*LiveApiCheck*'`
- Lint: `tools/gradle.ps1 lintDebug` must report 0 errors (i18n warnings are tolerated for now).
- UI: colors/dimens/styles in `res/values` (`cx_*` tokens, `CX.*` styles). Dark, purple→blue accents,
  rounded 20dp cards. Panel default size 1024×640dp. Keep it original — do not copy QuestCraft's UI.
- Widgets: only CraftXR's own (`app/.../launcher/ui`: CxButton, CxDialog, CxToast, CxMenu, CxSwitch, CxSlider,
  CxSegmented, CxChips, CxTextField, CxSpinner). No Material Components (the dependency is gone) and no system
  dialogs, toasts, popup menus, switches or spinners; AppCompat stays only as the activity base class.
- Commit per logical step; message ends with the Co-Authored-By line the session provides.

## Ask the user before

Installing system-wide software (JDK 17, Android Studio, emulator images), deleting user data,
publishing the repo, changing global settings, or registering/using any Microsoft Azure client ID.
