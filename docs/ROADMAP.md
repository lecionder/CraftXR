# CraftXR roadmap

Legend: ✅ done & verified · 🟡 done, not verified on headset · ⬜ not started

## Milestone 1 — Architecture & environment ✅ (on-device check pending)
- ✅ Toolchain survey; build via Unity 2022.3.62f3 bundled JDK 11 / SDK 34 / Gradle 7.5.1 (`tools/gradle.ps1`)
- ✅ Upstream research (Pojlib, QCXR-XR-Wrapper) and license review → `docs/THIRD_PARTY.md`
- ✅ Architecture & process model → `docs/ARCHITECTURE.md`
- ✅ Gradle multi-module project (`app`, `core`, `minecraft`, `vr`), arm64-v8a, targetSdk 34
- ✅ Core: config store, logging, crash reports, paths, launch contract (unit-tested)
- ✅ Mojang version manifest client with offline cache; curated Vivecraft-capable versions (unit-tested)
- 🟡 2D launcher panel UI (dark/purple-blue, version list, account card, PLAY, progress, settings)
- 🟡 Hybrid manifest: 2D `LauncherActivity` + immersive `GameActivity` in `:game` process
- 🟡 Developer "immersive transition test" (2D → VR → 2D)
- ✅ **Ran on Quest 3S** (Horizon OS / API 34, 2026-12-06): installs, cold start 0.8 s, 2D panel sizing OK,
  transition test enters immersive (72 Hz) and returns to the panel automatically

## Milestone 2 — Functional flatscreen launcher ✅ (on-device check pending)
- ✅ Download engine (`core.download`): parallel, `.part` resume via HTTP Range, SHA-1 + size verify,
  skip-if-valid, transient retry with backoff, prompt cancel, free-space pre-check (9 tests against a local server)
- ✅ User-facing error mapping (`core.error.UserError`): network / server / storage / corrupt / internal, retryable flag
- ✅ Instances (`minecraft.InstanceStore`): create / rename / per-instance memory / delete (with path guard),
  validation, corrupt-index recovery, schema-1 config migration
- ✅ PLAY "prepare" step downloads and verifies the per-version JSON from Mojang (metadata only, no account needed)
- 🟡 Launcher: instance list with ⋯ menu, create/rename/memory/delete dialogs, inline progress with Cancel/Retry/Details
- 🟡 Downloads screen (per-file state, bytes, attempts, errors; retry failed / cancel)
- 🟡 Diagnostics screen: launcher + game logs and crash reports; view (tail 256 KB), copy, share via FileProvider
- 🟡 Offline banner (ConnectivityManager callback); error dialogs with Retry / View log
- 🟡 Focus/hover states and ≥44dp targets for controller pointer
- ✅ Verified on Quest 3S: launcher + selection highlight, PLAY prepare (version JSON download + verify,
  status → "Metadata ready"), settings, logs viewer
- ⬜ Still to verify on device: New-instance dialog + system keyboard, ⋯ menu actions, offline banner,
  Share/Copy targets
- ⬜ Instrumented UI test (needs emulator image or device; emulator install requires approval)
- ✅ Downloads run in a `dataSync` foreground service (M3)

## Milestone 3 — Microsoft auth & installation ✅ code complete (sign-in needs an approved client ID)
- 🟡 **User action:** Azure app registration done (2026-12-06, personal accounts, ID in the git-ignored
  `android/secrets.properties`); **Mojang approval pending**. On Quest 3S the device-code sign-in passes Microsoft
  and Xbox Live and stops at `login_with_xbox` with "App not approved by Mojang", as expected before approval
- ✅ Device-code OAuth → Xbox Live → XSTS (XErr mapping) → Minecraft token → profile ownership check;
  silent refresh; 10 tests with a scripted transport
- ✅ Account stored encrypted (Android Keystore AES-256-GCM), sign-out, skin-face avatar
- ✅ Install planner: version JSON + asset index (SHA-1 verified), client jar, rule-filtered libraries
  (desktop natives excluded), log config, deduplicated assets, Fabric loader (newest stable) + libraries,
  Vivecraft + required deps + optional Sodium from Modrinth; markers; stale managed-mod cleanup; 7 tests
- ✅ Live API check (opt-in): all 4 supported versions resolve; Vivecraft 1.3.15 Fabric exists for each
- 🟡 Sign-in dialog (code, link, QR, open Quest browser), install confirmation with size, dataSync
  foreground service with progress notification
- ✅ On Quest 3S (2026-12-06, driven over ADB): account card renders; "Sign-in not configured" without an
  ID; with a placeholder ID the real Microsoft device-code request is rejected and shown as
  "Sign-in app misconfigured"; PLAY while signed out verifies metadata and offers "Sign in to install"
- ⬜ Not yet seen on device: sign-in dialog with code/QR, install confirmation, download notification
- ⬜ End-to-end on Quest: sign-in, full install (~650–850 MB per version), resume after reboot

## Milestone 4 — Java runtime (in progress)
- ✅ Pinned ARM64 JRE 21 (QuestCraft++ `jre22-6.0.0/JRE-21.zip`, SHA-1 + size) → `runtimes/jre-21`,
  zip-slip-safe unpack, marker tied to the archive hash; also added to the signed-in install batch (6 tests)
- ✅ `libcraftxr.so` (ndk-build, NDK r23b): preloads the JRE's libraries by absolute path, dlopens libjvm,
  `JNI_CreateJavaVM` on an 8 MB-stack thread, stdout/stderr + HotSpot vfprintf/exit/abort hooks → logcat
  `CraftXR/JVM` and the game log
- ✅ **Ran on Quest 3S (2026-12-06):** "Java runtime test" downloads + unpacks JRE 21, boots OpenJDK 64-Bit
  Server VM 21.0.3 in `:game` (VM creation ~120 ms), probe passes (6 threads, SHA-256, zlib, file I/O,
  HTTPS 200 from Mojang; 1.5 s), result shown on the panel after returning from immersive
- ⬜ Launch Fabric's Knot with the real Minecraft classpath (headless smoke test up to GL init)
- ✅ LWJGL 3.3.3 natives built from source for Android arm64 (`tools/build-lwjgl.ps1`: core with static
  libffi 3.4.6, opengl, stb, tinyfd); Minecraft's own LWJGL jars stay unchanged
- ✅ `libglfw.so`: CraftXR's GLFW 3.4 API (all 117 entry points LWJGL resolves) on MobileGlues' EGL —
  pbuffer-backed window, 3.2 core context from hints, monitor/time/callbacks, host input queue
  (`craftxr_glfw_push_*`, wired to controllers in M7)
- ✅ **Ran on Quest 3S (2026-12-06):** the self-test runs LWJGL 3.3.3 in the JVM: `glfwInit`, GLFW error
  callback into Java (libffi closure), 854×480 window, `GL.createCapabilities()` (GL 3.2 core), clear +
  `glReadPixels` = 51,153,255, stb module; all checks passed (whole run ≈ 2 s). LWJGL prints a harmless
  "Incompatible Java and native library versions" warning because our natives' SHA-1 differs from the
  official linux-arm64 build it compares against
- ✅ Fonts and audio natives (`tools/build-lwjgl.ps1`): FreeType 2.13.2 (`libfreetype.so`, all 210 functions
  LWJGL resolves) and OpenAL Soft 1.23.1 with OpenSL ES output (`libopenal.so`)
- ✅ **Ran on Quest 3S (2026-12-06):** self-test loads Roboto from memory through LWJGL FreeType and renders
  'A' (21×22 px); OpenAL Soft opens the OpenSL device (48 kHz stereo) and plays a 250 ms silent buffer to
  completion in 243 ms; all checks passed
- ✅ GL layer chosen: **MobileGlues** (LGPL-2.1, GL 4.x on GLES 3.2), built from source with a project-local
  NDK r27d + CMake + Ninja (`tools/fetch-toolchain.ps1`, `tools/build-mobileglues.ps1`)
- ✅ **Ran on Quest 3S (2026-12-06):** in `:game`, MobileGlues gives an OpenGL 3.2 core context ("4.0.0
  MobileGlues 2.0.1" on Adreno 740 / GLES 3.2); GLSL 150 core shaders compile (86 ms), texture FBO is
  complete, drawn pixel reads back exactly (51,153,255,255), no GL errors
- ✅ Fabric launch (builds + unit-tested, **not yet run on the headset**): `minecraft/launch/LaunchPlanner` turns the
  installed Fabric profile + vanilla JSON into Knot's classpath (child libraries override parent ones), JVM options
  (`-cp` → `-Djava.class.path`, Mojang rules evaluated, APK natives, JNA/netty extraction into app-private cache)
  and game arguments (placeholders filled, unknown values like xuid/clientId dropped with their flag, token
  redacted in logs). Refuses Minecraft versions whose LWJGL is not 3.3.3 (1.20.x) with a clear message.
  `GameActivity` game mode reads the encrypted account in `:game` (no token in the intent); PLAY on an installed
  instance refreshes the session and launches; a failed start is explained on the panel
- 🟡 Developer test path while sign-in waits (builds + unit-tested): `tools/dev-import-minecraft.ps1` pushes the
  owner's own PC install of a version (only the files its JSON lists) to the headset; the debug-only
  `dev_play_offline` intent verifies every Mojang file (`InstallPlanner.planLocalImport`, no Mojang downloads),
  installs Fabric + Vivecraft, and launches with an offline singleplayer session
- ✅ **Ran on Quest 3S (2026-12-06, offline dev session with files imported from the owner's PC):** Minecraft 1.21.1 +
  Fabric 0.20.1 + upstream Vivecraft (+ Sodium) boots in `:game`: LWJGL 3.3.3 / MobileGlues GL 4.0 / OpenAL sound
  engine; with `vrEnabled` Vivecraft's OpenVR backend starts through OpenComposite → OpenXR session FOCUSED,
  1680×1760 swapchains, both Touch controllers (oculus/touch_controller profile). Fixes found on the device: the
  placeholder regex needed `\}` for Android's ICU regex; the process must `chdir` into the instance folder
- ⬜ JNA (OSHI system info, narrator) loads a glibc native: needs an Android `libjnidispatch.so` (non-fatal today)
- ⬜ Default `vrEnabled=true` (written by the launcher into `config/vivecraft-client-config.json`)
- ⬜ Boot to the title screen with a signed-in account (needs a signed-in install: waiting for Mojang's app ID approval)
- ⬜ LWJGL 3.3.3 for 1.20.x instances (swap Mojang's 3.3.1/3.3.2 jars at install time) or drop 1.20.x from the list

## Milestone 5 — Vivecraft & OpenXR (in progress)
- ✅ Khronos OpenXR loader for Android 1.1.65 (Maven Central AAR, prefab) packaged; `libcraftxr_xr.so` links it
- ✅ **Ran on Quest 3S (2026-12-06):** native OpenXR self-test in `:game` (first stage of the developer runtime
  test): loader init with the app's JavaVM/activity → "Oculus 210.164.0" runtime, "Meta Quest 3S" system →
  GLES session on an EGL ES 3 context → session `FOCUSED` in 0.34 s → two 1680×1760 SRGB8_ALPHA8 swapchains →
  287 frames (purple → blue) in 4 s (≈72 fps measured, runtime reports 90 Hz) → clean `STOPPING` exit. The JVM
  test then passes in the same process (the XR session is destroyed first: one session per process)
- ✅ Research: upstream Vivecraft (LGPL-3.0) has **no OpenXR backend**, only OpenVR (`MCOpenVR` via LWJGL
  openvr). QuestCraft runs that OpenVR path on Quest through `libopenvr_api.so` built from its fork of
  OpenComposite (OpenVR→OpenXR, **GPL-3.0**), fed with JavaVM/activity/EGL handles by host glue; its Vivecraft
  fork adds one hook (`VLoader.setEGLGlobal()`). **Decision (2026-12-06): OpenComposite**, so APKs that include it
  are distributed under GPL-3.0 terms (docs/THIRD_PARTY.md)
- ✅ `libopenvr_api.so`: `tools/build-opencomposite.ps1` builds the pinned
  OpenComposite fork (`d24f50ae`) with NDK r27d and links it with CraftXR's glue (`android/native/opencomposite`).
  The glue defines `pojav_environ` and exports `craftxr_openvr_set_android` (ART JavaVM + activity, called from
  `OpenVrHost` before the JVM starts), `craftxr_openvr_bind_current_egl` (EGL display/config/context of the
  current GLES context), and `VLoader.setEGLGlobal` for QuestCraft's Vivecraft fork. Exports are limited to `VR_*`
  plus the glue
- ✅ `liblwjgl_openvr.so` (LWJGL 3.3.3 openvr module); `org.lwjgl.openvr.libname` is set for the game and the self-test
- ✅ **Ran on Quest 3S (2026-12-06):** OpenVR self-test stage (`OpenVrProbe`, after the LWJGL stage) follows Vivecraft's
  path: VR_InitInternal → OpenVR.create → 1680×1760 per eye → GL eye textures on MobileGlues → EGL bind →
  OpenComposite re-creates the OpenXR session with the GLES binding → session FOCUSED, 1680×1760 swapchains → 4 s of
  WaitGetPoses + Submit per eye (≈430 frames, HMD pose valid in every frame) → clean shutdown; all checks passed.
  A MobileGlues texture read back through native GLES has the same contents (51,153,255): texture names are shared,
  so OpenComposite's GLES copy sees the game's eye images. **Confirmed visually** with the Quest's own screenshot:
  the OpenVR stage fills the view with the probe's green. OpenComposite picks the highest refresh rate (HUD:
  120 Hz display, ~105 fps reached). `adb screencap` shows immersive layers as black, so use the Quest capture
- Patch `0002-capture-egl-context-on-first-submit`: upstream Vivecraft has no EGL hook, so OpenComposite asks the glue
  to capture the current EGL context on the first Submit (render thread) — no Vivecraft fork needed
- Patch `0001-unsupported-interface-not-fatal`: LWJGL 3.3.3's `OpenVR.create()` asks for every interface
  (IVRHeadsetView_001, IVROverlay_027, …); the fork aborted on unknown ones, now it returns InterfaceNotFound
- ✅ Stereo (patch `0004`): Quest 3S changes each eye's FOV after startup (lens/IPD position) while Vivecraft caches
  its projection; frames are now submitted with the FOV the projection was built from. Eyes fuse in the headset
  (owner-confirmed 2026-12-06). Patch `0003` logs view FOV/IPD (first frames, then every 1000)
- ✅ Refresh rate follows the launcher setting (default 90 Hz; ~72 fps in the 1.21.1 main menu). Still open: one
  run with an unfocused session showed WaitGetPoses unthrottled (~8600 loops in 4 s)
- ✅ New instances start in VR: the game process writes `config/vivecraft-client-config.json` with `vrEnabled`
  only when the file does not exist yet (`VivecraftDefaults`)
- ✅ Debug builds, signed out: PLAY offers the offline developer test when the version was imported from the PC
- ✅ Crash while playing (both 2 and 4 GB): OpenComposite left the bound-source `count` of
  `xrEnumerateBoundSourcesForAction` uninitialized; on non-XR_SUCCESS success codes (session not focused) it held
  garbage, giving XR_ERROR_PATH_INVALID aborts or a SIGSEGV past the array. Patch `0005-bound-sources-count` fixes
  `GetActionOrigins` and `GetActionBindingInfo` (also skips unconvertible paths)
- ✅ Logs: each session's log moves to `logs/history` and `logs/game/history`; logs and crash reports older than 7 days
  are deleted (also Minecraft's archived logs and crash reports per instance). Diagnostics lists earlier sessions
- ✅ Content browser ("Mods & packs"): Modrinth (and CurseForge with an API key) search for Fabric mods, modpacks
  and resource packs of the selected instance; required dependencies; SHA-1-verified downloads; Installed tab with
  remove; modpacks (.mrpack, CurseForge zip) become a new instance (Fabric + supported versions only). CraftXR's own
  Vivecraft/Sodium are skipped when the pack brings them. Search + install confirmed in the headset (owner, 2026-12-06)
- ⬜ Content browser: updates for installed content, pack's own Fabric loader version, shader packs (Iris on GLES?)
- ✅ Meta button no longer crashes the game: with the system menu open the controllers are inactive and
  OpenComposite's `GetOriginTrackedDeviceInfo` returned InvalidHandle, which Vivecraft turns into a crash. Patch
  `0006` reports "no device" instead
- ✅ Launcher while the game runs: "Minecraft is running" chip and the big button turns into a red STOP GAME (kills
  the :game process after a warning about unsaved progress). Resume was dropped: moving the game task to the front
  did nothing on Horizon OS. Selected card shortened so the button is fully visible
- ✅ Vivecraft jar: **upstream** (Modrinth) works thanks to patch 0002; QuestCraft's fork is not needed
- 🟡 Launcher: worlds of the selected instance and an added-content summary per instance (confirmed in the headset
  is pending)
- 🟡 Performance profiles (Battery / Balanced / Quality / custom): render scale (now really applied, as Vivecraft's
  `renderScaleFactor`), refresh rate, render + simulation distance, particles (options.txt), CPU/GPU level
  (XR_EXT_performance_settings, patch `0007`). Builds + unit-tested
- 🟡 VR comfort settings (turning, seated, smooth-only, move where I look, vignette, left-handed) written into
  Vivecraft's config. `GameTuning` writes a value only when it changed in the launcher, so in-game changes stay.
  Builds + unit-tested
- 🟡 Content updates: "Check for updates" in Installed → newer files from the same source, old files replaced.
  Builds + unit-tested
- 🟡 Skin preview: tap the avatar → front/back of the signed-in skin, or look up any player's skin by name
  (Mojang's public profile API). Builds + unit-tested
- 🟡 One-window launcher: Mods and Settings are panes (no activity switch, which delayed or hid the page
  transitions on Horizon OS). Installed and started on the headset; transitions to be confirmed by the owner
- 🟡 Quick play: tap a world in My Worlds → Minecraft opens straight into it (`--quickPlaySingleplayer`).
  Builds + unit-tested
- 🟡 Instance settings: own memory, performance profile and render distance per instance. Builds + unit-tested
- 🟡 Settings → Storage: usage per folder, Clear cache. Builds + unit-tested
- 🟡 News from `news.json` in the repository (bundled fallback) and a notice when a newer GitHub release exists
  (link only, nothing installed automatically). Builds + unit-tested; live once news.json is pushed
- 🟡 Crash help: known causes from the game logs (Fabric dependency/conflict/mixin, duplicates, memory, graphics,
  storage, damaged files) with a one-tap fix. Builds + unit-tested
- 🟡 Turkish UI (Settings → Language; also sets Minecraft's language). Launcher started in Turkish on the headset;
  core error texts (UserError) and developer/diagnostic screens are still English
- 🟡 CraftXR Menu (CraftXR Tools mod, `android/toolsmod`, 1.21.1 only): "CraftXR Menu" binding added once to Vivecraft's
  radial menu (replaces the handheld-camera slot when it still holds the default). Submenus: F3 functions (all 8 tried
  on the headset), quick commands (time, weather, heal, night vision, teleport to last death), game rules (live
  on/off in singleplayer), game mode; Bedrock-style coordinates and day counter on the HUD, hide HUD, last death
  point. v2 loads on the headset and renamed the v1 radial slot; the new submenus are not tried yet
- 🟡 Settings → "CraftXR mods" switch: off removes CraftXR Tools from the instance at the next launch (builds +
  unit-tested)
- 🟡 World backups: My Worlds → ⋯ → back up now / list / restore / delete (zip in the instance's `backups/`, same
  layout as Minecraft's "Make Backup"); automatic backup of changed worlds before each launch, newest 3 kept
  (Settings switch). Restore backs up the current state first. WorldBackups unit-tested; not tried on the headset
- 🟡 Play time: sessions per instance (`craftxr-sessions.txt`, refreshed every 30 s by GameService) and per world
  (Minecraft's own stats) in My Worlds. PlayStats unit-tested; not tried on the headset
- 🟡 Crash help: one-tap fixes that also start the game again (turn off the mod, more memory, shorter render
  distance, repair), plus "turn off the mod you added last" when nothing more specific is known. Builds; not tried
- 🟡 Performance suggestion after a session: CraftXR Tools logs fps per second in a world
  (`config/craftxr-perf.json`); PerfAdvisor (unit-tested) suggests 72 Hz / a lighter profile / shorter distance, or a
  heavier profile when there was room. Needs CraftXR mods on. Not tried on the headset
- 🟡 First-launch guide (3 pages; Settings → show again). Builds; not seen on the headset
- 🟡 Wrist panel (CraftXR Tools 2.1, VR): back of the off hand towards the face shows real time, world day/time,
  position and facing above the wrist (Vivecraft public API + WorldRenderer TAIL). Builds; not tried on the headset
- 🟡 Own widget set (`launcher/ui`): dialogs, toasts, menus, switches, sliders, segmented choices, chips, text fields
  and spinner replace Material/system widgets; Material Components dependency removed (builds + lint; not yet seen
  on the headset)
- ⬜ Verify supported-version list against Vivecraft releases

## Milestone 6 — Flatscreen → VR transition
- 🟡 PLAY → prepare → immersive → in-game; loading feedback during JVM boot: the game boots in GameService behind
  a loading screen on the panel (stages from the game log, creeping bar, Cancel); GameActivity opens when Vivecraft
  connects. Tried on the headset: black gap went from ~28 s to ~1 s
- ⬜ Game exit / crash → back to panel with result + crash report

## Milestone 7 — Quest 3S controllers
- ⬜ Touch Plus controller bindings via OpenXR interaction profile (`/interaction_profiles/meta/touch_controller_plus`)
- ⬜ Haptics, keyboard (system keyboard overlay), hand-tracking fallback

## Milestone 8 — Performance & release
- ⬜ CPU/GPU levels (XR_FB_performance_settings), foveation (XR_FB_foveation), refresh-rate switching
- ⬜ Memory tuning (GC flags, heap vs Quest 3S 8 GB), thermal testing, release signing
