# CraftXR architecture

## 1. Process & lifecycle model (Meta Horizon OS hybrid app)

```
┌───────────────────────── process: dev.craftxr ─────────────────────────┐
│ LauncherActivity  (2D panel: MAIN+LAUNCHER, <layout 1024x640dp>)       │
│   sign-in · version select · install/download · settings · PLAY        │
│   PLAY: loading screen (LoadingPane follows the game log) while bound  │
└──────────────┬──────────────────────────────────────────────▲─────────┘
               │ startService(LaunchContract JSON) + bind        │ process ends →
               ▼                                               │ panel is shown again
┌───────────────────────── process: dev.craftxr:game ──────────┴────────┐
│ GameService   (no window): dlopen JRE → JNI_CreateJavaVM → Fabric Knot  │
│   → Minecraft. GLFW renders to a pbuffer, so the game boots behind the  │
│   panel instead of in front of a black immersive view (~25 s).          │
│ Vivecraft connects → OpenComposite (patch 0008) asks the host for the   │
│   activity → OpenVrHost starts GameActivity and waits for it            │
│ GameActivity  (VR category, singleTask, focusaware, landscape)          │
│   hands itself to OpenComposite; Vivecraft (via OpenComposite) creates  │
│   the one XrInstance/XrSession (XR_KHR_android_create_instance)         │
│   On JVM exit: finish() + killProcess → Horizon OS returns to the panel │
└─────────────────────────────────────────────────────────────────────────┘
```

**Why the game boots in a service (verified on a Quest 3S, 2026-12-06):** Horizon OS shows its own loading
splash only once an immersive app's XR session starts. With the JVM in `GameActivity`, the headset showed
nothing for ~28 s (activity start → Vivecraft's session). Booting in `GameService` keeps the panel (with its
loading screen) up for that time; the immersive view now opens ~1 s before the session begins.

Why two processes:
- Minecraft ends with `System.exit`, which would kill the launcher in a shared process
  (Pojlib works around this with bhook exit trapping; a separate process makes that unnecessary).
- A crashed/OOM'd JVM, GL driver state and native heap are discarded completely.
- The 2D panel and immersive activity have different window/compositor requirements.

Verified from Meta docs (create-app, mobile-native-manifest, panel sizing):
2D panel = MAIN+LAUNCHER without the VR category, sized with `<layout>`; immersive =
`com.oculus.intent.category.VR`, `singleTask`, `resizeableActivity=false`, landscape, black theme;
`uses-feature android.hardware.vr.headtracking required=true`; `com.oculus.supportedDevices`
accepts `quest3|quest3s`.
**Verified on a Quest 3S (2026-12-06):** starting `GameActivity` from the panel switches Horizon OS to
immersive; when it finishes (and its process exits) the launcher panel comes back on its own.
Note: on Quest 3S, `hasSystemFeature("android.hardware.vr.headtracking")` returns **false**, so device
detection uses the manufacturer and Oculus/Meta-prefixed system features (`XrDevice`).
**JVM in `:game` (verified on Quest 3S):** HotSpot (JRE 21) coexists with ART in the same process via
`JNI_CreateJavaVM` from `libcraftxr.so`. The app's class-loader linker namespace (`clns-*`) ignores
`android_update_LD_LIBRARY_PATH`, so the JRE's own `.so` files are preloaded by absolute path
(`RTLD_GLOBAL`) before VM creation; their soname dependencies then resolve to the loaded copies.
Mojang moved to year-based release numbers (latest release seen on device: `26.3`); `Version` parses
them, but Java requirements must come from each version JSON's `javaVersion` (M3), not the fallback table.

## 2. Components

| Component | Module | Responsibility | Status |
|---|---|---|---|
| A. Launcher | `app` | 2D UI, instances, settings, account UI, downloads screen, diagnostics, PLAY, error dialogs | M2 done (device check pending) |
| B. Minecraft runtime | `minecraft` (+ native in M4) | Mojang manifest, version JSON, instances, libraries/assets download, Fabric meta, Vivecraft mod install, JVM args | manifest, instances, version JSON |
| C. VR runtime | `vr` (+ native in M5) | device detection, OpenXR loader, refresh rate / CPU-GPU levels, controller profile config passed to Vivecraft | contract only |
| D. Shared core | `core` | config, logging, crash reports, paths, launch contract, versions, download engine, error mapping | done |
| Auth | `minecraft.auth` + app `Accounts` | Microsoft OAuth device-code → Xbox Live → XSTS → Minecraft services token, profile ownership check, Keystore-encrypted store | M3 done; needs approved client ID |

### Install pipeline (M3)
PLAY → `Accounts.ensureFresh` (silent refresh) → `InstallPlanner.plan` (metadata only: version JSON,
asset index, Fabric profile, Modrinth listings) → confirm size → one `Downloads` batch (client, libraries,
assets, Fabric libs, mods; all hashed) → `InstallPlanner.finish` (markers, stale managed mods removed).
Game files are planned only for an account whose Minecraft profile exists. Shared files live in
`minecraft/`; mods per instance in `instances/<id>/mods/`. Per instance CraftXR also keeps `backups/` (world
zips, WorldBackups), `craftxr-sessions.txt` (play time, PlayStats) and, written by CraftXR Tools,
`config/craftxr-perf.json` (fps per second in a world, read by PerfAdvisor after the session).

### Download pipeline
`DownloadManager` (pure Java, 4 workers) → `DownloadBatch` snapshots every 200 ms → app `Downloads`
coordinator (one active batch, main-thread observers) → launcher progress row / `DownloadsActivity`.
Files land as `name.part`, are verified (size, SHA-1), then renamed. Cancel keeps `.part` for resume.
Errors are mapped once by `UserError.from()` and shown through `ErrorDialogs`.

### Shared core details
- `ConfigStore` — atomic JSON write (`config/launcher.json`), clamps via `LauncherConfig.sanitize()`.
- `Log` — sink-based facade; `FileLogSink` rotates `latest.log` → `previous.log`.
- `CrashReporter` — per-process uncaught-exception reports in `crashes/`, newest shown on next start.
- `LaunchContract` — launcher→game handoff as a JSON intent extra.
- JNI: M4 adds `libcraftxr.so` (NDK r23b, c++_shared) for JVM bootstrap & env setup; Java↔native
  boundary will be kept in one class per module (`NativeBridge`).

## 3. On-device data layout

See `CraftXRPaths`:
- `filesDir/runtimes/jre-21`, `jre-17` — ARM64 JREs (exec-capable internal storage).
- `externalFilesDir/` — `config/` (`launcher.json`, `instances.json`), `logs/`, `crashes/`, `cache/`, `minecraft/` (shared libraries,
  assets, versions), `instances/<name>/` (mods, saves, options).

## 4. Version matrix (chosen)

| Item | Version | Why |
|---|---|---|
| Unity | 2022.3.62f3 (installed) | Same LTS as QCXR wrapper; used only as toolchain source today |
| JDK (build) | 11.0.14 (Unity bundle) | No system JDK; AGP 7.4.x supports JDK 11 |
| Gradle / AGP | 7.5.1 / 7.4.2 | Matches Unity bundle and Pojlib; offline-capable |
| compileSdk / targetSdk / minSdk | 34 / 34 / 32 | Meta store requires target 34; Quest 3/3S run Android 12L+ |
| NDK | r23b (23.1.7779620) | Bundled; Pojlib uses r26 — upgrade with standalone SDK if needed |
| ABI | arm64-v8a | Quest 3S (Snapdragon XR2 Gen 2) |
| Minecraft | 1.21.1 recommended; 1.21.4, 1.20.4, 1.20.1 | Fabric + Vivecraft availability (re-verify in M5) |
| Game JRE | Java 21 (MC ≥ 1.20.5), Java 17 (1.18–1.20.4) | Mojang `javaVersion` requirement; ARM64 Android JRE builds (PojavLauncher/QuestCraft lineage, GPL-2.0+CE) |
| LWJGL | 3.3.3 natives built from source for Android (M4); Mojang's jars unchanged | `org.lwjgl.librarypath` = APK lib dir; `org.lwjgl.glfw.libname` = CraftXR `libglfw.so`; `org.lwjgl.opengl.libname` = `libmobileglues.so`; `allocator=system` |
| OpenXR | Khronos `openxr_loader` 1.0.x for Android (Meta's runtime) | Vivecraft's OpenXR backend via LWJGL `org.lwjgl.openxr` |
| Rendering | Desktop GL 3.2+ via **MobileGlues** (LGPL-2.1) on GLES 3.2 | Verified on Quest 3S (GL 3.2 core context, GLSL 150). gl4es stops at GL 2.1; Mesa Zink depends on the Adreno Vulkan driver. **Not** LightThinWrapper. |
| Native toolchain (deps) | NDK r27d, CMake 4.5.1, Ninja 1.13.2 in `android/.toolchain` | Needed for MobileGlues (C++20). App's own JNI still builds with Unity's NDK r23b |

## 5. Unity's role (decision)

The brief lists Unity + OpenXR. QuestCraft uses Unity because its launcher UI is in VR. CraftXR's
launcher is a 2D panel, and Vivecraft owns the only OpenXR session in `:game`, so Unity would either
duplicate the XR session (not allowed) or sit idle while adding ~40 MB and a Unity license dependency.
**Decision:** Unity is not in the runtime path. `unity/` is reserved for an optional immersive
loading environment, which could only be shown *before* the JVM takes the XR session.
Revisit if Vivecraft's OpenXR backend turns out to need an externally created session.

## 6. Risks / open questions

1. **Microsoft sign-in client ID.** Calling `api.minecraftservices.com` requires an Azure app that
   Mojang has approved for Minecraft login. CraftXR needs its own registration — reusing QuestCraft's
   client ID is not acceptable. User action required before M3 can be completed end-to-end.
2. **GL translation layer.** LightThinWrapper (PolyForm Shield) is excluded; MobileGlues passes the basic
   GL 3.2 core test on Quest 3S. Still unproven: Minecraft's full shader set, Sodium, and frame time in VR.
3. **Vivecraft on OpenXR.** Checked in M5: upstream Vivecraft only speaks OpenVR. QuestCraft bridges it with a
   GPL-3.0 OpenComposite fork (OpenVR implemented on OpenXR) plus host glue. CraftXR's own OpenXR path (loader,
   instance, GLES session, swapchains, frame loop) is verified on Quest 3S by the native self-test; the
   OpenVR→OpenXR layer is the open decision (GPL-3.0 OpenComposite vs an original shim).
4. **JRE distribution.** ARM64 Android JRE zips must be downloaded at first run (GPL-2.0+CE: provide
   source offer / link).
